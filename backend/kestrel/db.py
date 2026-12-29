from __future__ import annotations

import json
import sqlite3
import threading
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

from .models import TradePlan, iso
from .schemas import DeskConfig

SCHEMA = """
PRAGMA journal_mode=WAL;
PRAGMA synchronous=NORMAL;
PRAGMA foreign_keys=ON;
PRAGMA busy_timeout=5000;

CREATE TABLE IF NOT EXISTS account (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    provider_id TEXT NOT NULL,
    provider_name TEXT NOT NULL DEFAULT '',
    login TEXT NOT NULL,
    server TEXT NOT NULL,
    webterm_host TEXT NOT NULL DEFAULT '',
    password_enc TEXT NOT NULL,
    broker_account_id TEXT,
    status TEXT NOT NULL DEFAULT 'pending',
    status_detail TEXT NOT NULL DEFAULT '',
    broker_name TEXT NOT NULL DEFAULT '',
    currency TEXT NOT NULL DEFAULT 'USD',
    account_type TEXT NOT NULL DEFAULT 'UNKNOWN',
    leverage REAL NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS settings (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    json TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS desk_state (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS trades (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id INTEGER,
    broker_position_id TEXT,
    client_id TEXT NOT NULL UNIQUE,
    symbol TEXT NOT NULL,
    side TEXT NOT NULL,
    volume REAL NOT NULL,
    risk_amount REAL NOT NULL DEFAULT 0,
    entry_price REAL NOT NULL,
    exit_price REAL,
    stop_loss REAL,
    initial_stop REAL,
    take_profit REAL,
    opened_at TEXT NOT NULL,
    closed_at TEXT,
    pnl REAL NOT NULL DEFAULT 0,
    pnl_source TEXT NOT NULL DEFAULT 'pending',
    commission REAL NOT NULL DEFAULT 0,
    swap REAL NOT NULL DEFAULT 0,
    strategy TEXT NOT NULL,
    strategy_version INTEGER NOT NULL,
    status TEXT NOT NULL DEFAULT 'open',
    close_reason TEXT,
    votes_json TEXT NOT NULL,
    decision_json TEXT NOT NULL,
    peak_favorable REAL NOT NULL DEFAULT 0,
    partial_pnl REAL NOT NULL DEFAULT 0,
    partial_volume REAL NOT NULL DEFAULT 0,
    armed_mode TEXT NOT NULL DEFAULT 'live',
    notes TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_trades_status ON trades(status);
CREATE INDEX IF NOT EXISTS idx_trades_symbol ON trades(symbol);
CREATE INDEX IF NOT EXISTS idx_trades_opened ON trades(opened_at);
CREATE TRIGGER IF NOT EXISTS trades_no_delete BEFORE DELETE ON trades
BEGIN SELECT RAISE(ABORT, 'trade memory is append-only'); END;

CREATE TABLE IF NOT EXISTS events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts TEXT NOT NULL,
    account_id INTEGER,
    trade_id INTEGER,
    type TEXT NOT NULL,
    payload TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_events_ts ON events(ts);
CREATE TRIGGER IF NOT EXISTS events_no_update BEFORE UPDATE ON events
BEGIN SELECT RAISE(ABORT, 'event ledger is append-only'); END;
CREATE TRIGGER IF NOT EXISTS events_no_delete BEFORE DELETE ON events
BEGIN SELECT RAISE(ABORT, 'event ledger is append-only'); END;

CREATE TABLE IF NOT EXISTS trade_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts TEXT NOT NULL,
    trade_id INTEGER NOT NULL,
    type TEXT NOT NULL,
    payload TEXT NOT NULL
);
CREATE TRIGGER IF NOT EXISTS trade_events_no_update BEFORE UPDATE ON trade_events
BEGIN SELECT RAISE(ABORT, 'trade memory is append-only'); END;
CREATE TRIGGER IF NOT EXISTS trade_events_no_delete BEFORE DELETE ON trade_events
BEGIN SELECT RAISE(ABORT, 'trade memory is append-only'); END;

CREATE TABLE IF NOT EXISTS agent_stats (
    agent TEXT NOT NULL,
    symbol TEXT NOT NULL,
    wins INTEGER NOT NULL DEFAULT 0,
    losses INTEGER NOT NULL DEFAULT 0,
    pnl REAL NOT NULL DEFAULT 0,
    weight REAL NOT NULL DEFAULT 1.0,
    updated_at TEXT NOT NULL,
    PRIMARY KEY (agent, symbol)
);

CREATE TABLE IF NOT EXISTS learning_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts TEXT NOT NULL,
    trade_id INTEGER,
    agent TEXT NOT NULL,
    symbol TEXT NOT NULL,
    outcome REAL NOT NULL,
    weight_before REAL NOT NULL,
    weight_after REAL NOT NULL,
    pnl REAL NOT NULL,
    note TEXT NOT NULL DEFAULT ''
);
CREATE TRIGGER IF NOT EXISTS learning_events_no_update BEFORE UPDATE ON learning_events
BEGIN SELECT RAISE(ABORT, 'learning ledger is append-only'); END;
CREATE TRIGGER IF NOT EXISTS learning_events_no_delete BEFORE DELETE ON learning_events
BEGIN SELECT RAISE(ABORT, 'learning ledger is append-only'); END;

CREATE TABLE IF NOT EXISTS strategies (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT NOT NULL,
    name TEXT NOT NULL,
    version INTEGER NOT NULL,
    params_json TEXT NOT NULL,
    trades INTEGER NOT NULL DEFAULT 0,
    wins INTEGER NOT NULL DEFAULT 0,
    pnl REAL NOT NULL DEFAULT 0,
    weight REAL NOT NULL DEFAULT 1.0,
    created_at TEXT NOT NULL,
    active INTEGER NOT NULL DEFAULT 1,
    UNIQUE (symbol, version)
);

CREATE TABLE IF NOT EXISTS equity_snapshots (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts TEXT NOT NULL,
    account_id INTEGER,
    equity REAL NOT NULL,
    balance REAL NOT NULL,
    margin REAL NOT NULL DEFAULT 0,
    free_margin REAL NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_equity_ts ON equity_snapshots(ts);
"""


def _row(row: sqlite3.Row | None) -> dict[str, Any] | None:
    return dict(row) if row is not None else None


class Database:
    def __init__(self, path: Path) -> None:
        self.path = path
        path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(str(path), check_same_thread=False, timeout=10.0)
        self._conn.row_factory = sqlite3.Row
        with self._lock:
            self._conn.executescript(SCHEMA)
            self._migrate()
            self._conn.commit()

    def _columns(self, table: str) -> set[str]:
        return {str(r["name"]) for r in self._conn.execute(f"PRAGMA table_info({table})").fetchall()}

    def _migrate(self) -> None:
        if "webterm_host" not in self._columns("account"):
            self._conn.execute("ALTER TABLE account ADD COLUMN webterm_host TEXT NOT NULL DEFAULT ''")
        if "initial_stop" not in self._columns("trades"):
            self._conn.execute("ALTER TABLE trades ADD COLUMN initial_stop REAL")
        self._conn.execute(
            "UPDATE trades SET initial_stop = stop_loss WHERE initial_stop IS NULL AND stop_loss IS NOT NULL"
        )

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    # ------------------------------------------------------------------ account
    def get_account(self) -> dict[str, Any] | None:
        with self._lock:
            return _row(self._conn.execute("SELECT * FROM account WHERE id = 1").fetchone())

    def upsert_account(self, **values: Any) -> dict[str, Any]:
        now = iso()
        with self._lock:
            existing = self._conn.execute("SELECT * FROM account WHERE id = 1").fetchone()
            if existing is None:
                self._conn.execute(
                    """INSERT INTO account (id, provider_id, provider_name, login, server, webterm_host,
                       password_enc, broker_account_id, status, status_detail, broker_name, currency,
                       account_type, leverage, created_at, updated_at)
                       VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    (
                        values["provider_id"],
                        values.get("provider_name", ""),
                        values["login"],
                        values["server"],
                        values.get("webterm_host", ""),
                        values["password_enc"],
                        values.get("broker_account_id"),
                        values.get("status", "pending"),
                        values.get("status_detail", ""),
                        values.get("broker_name", ""),
                        values.get("currency", "USD"),
                        values.get("account_type", "UNKNOWN"),
                        float(values.get("leverage", 0) or 0),
                        now,
                        now,
                    ),
                )
            else:
                allowed = {
                    "provider_id", "provider_name", "login", "server", "webterm_host", "password_enc",
                    "broker_account_id", "status", "status_detail", "broker_name",
                    "currency", "account_type", "leverage",
                }
                updates = {k: v for k, v in values.items() if k in allowed}
                updates["updated_at"] = now
                clause = ", ".join(f"{k} = ?" for k in updates)
                self._conn.execute(f"UPDATE account SET {clause} WHERE id = 1", list(updates.values()))
            self._conn.commit()
            return _row(self._conn.execute("SELECT * FROM account WHERE id = 1").fetchone())  # type: ignore[return-value]

    # ------------------------------------------------------------------ settings
    def get_config(self) -> DeskConfig:
        with self._lock:
            row = self._conn.execute("SELECT json FROM settings WHERE id = 1").fetchone()
            if row is None:
                return DeskConfig()
            try:
                raw = json.loads(row["json"])
                if not isinstance(raw, dict):
                    raise ValueError("settings must be an object")
                defaults = DeskConfig().model_dump()
                cleaned = {k: v for k, v in raw.items() if k in defaults}
                config = DeskConfig.model_validate(cleaned)
                if cleaned != raw:
                    self._conn.execute(
                        "UPDATE settings SET json = ?, updated_at = ? WHERE id = 1",
                        (config.model_dump_json(), iso()),
                    )
                    self._conn.commit()
                return config
            except Exception:
                return DeskConfig()

    def save_config(self, config: DeskConfig) -> DeskConfig:
        with self._lock:
            self._conn.execute(
                "INSERT INTO settings (id, json, updated_at) VALUES (1, ?, ?) "
                "ON CONFLICT(id) DO UPDATE SET json = excluded.json, updated_at = excluded.updated_at",
                (config.model_dump_json(), iso()),
            )
            self._conn.commit()
        return config

    # ------------------------------------------------------------------ kv state
    def kv_get(self, key: str) -> str | None:
        with self._lock:
            row = self._conn.execute("SELECT value FROM desk_state WHERE key = ?", (key,)).fetchone()
            return row["value"] if row else None

    def kv_set(self, key: str, value: str) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO desk_state (key, value, updated_at) VALUES (?, ?, ?) "
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at",
                (key, value, iso()),
            )
            self._conn.commit()

    # ------------------------------------------------------------------ events
    def append_event(self, event_type: str, payload: dict[str, Any], trade_id: int | None = None,
                     account_id: int | None = None) -> int:
        with self._lock:
            cur = self._conn.execute(
                "INSERT INTO events (ts, account_id, trade_id, type, payload) VALUES (?, ?, ?, ?, ?)",
                (iso(), account_id, trade_id, event_type, json.dumps(payload, default=str)),
            )
            self._conn.commit()
            return int(cur.lastrowid)

    def append_trade_event(self, trade_id: int, event_type: str, payload: dict[str, Any]) -> int:
        with self._lock:
            cur = self._conn.execute(
                "INSERT INTO trade_events (ts, trade_id, type, payload) VALUES (?, ?, ?, ?)",
                (iso(), trade_id, event_type, json.dumps(payload, default=str)),
            )
            self._conn.commit()
            return int(cur.lastrowid)

    def list_events(self, limit: int = 80) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM events ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
        out = []
        for row in reversed(rows):
            item = dict(row)
            try:
                item["payload"] = json.loads(item["payload"])
            except Exception:
                pass
            out.append(item)
        return out

    # ------------------------------------------------------------------ strategies
    def current_strategy(self, symbol: str) -> dict[str, Any]:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM strategies WHERE symbol = ? AND active = 1 ORDER BY version DESC LIMIT 1",
                (symbol,),
            ).fetchone()
            if row is None:
                self._conn.execute(
                    "INSERT INTO strategies (symbol, name, version, params_json, created_at, active) "
                    "VALUES (?, ?, 1, ?, ?, 1)",
                    (symbol, f"Kestrel Fusion · {symbol}", "{}", iso()),
                )
                self._conn.commit()
                row = self._conn.execute(
                    "SELECT * FROM strategies WHERE symbol = ? AND version = 1", (symbol,)
                ).fetchone()
        return dict(row)  # type: ignore[arg-type]

    def record_strategy_result(self, symbol: str, pnl: float, won: bool, new_params: dict[str, Any] | None = None) -> dict[str, Any]:
        current = self.current_strategy(symbol)
        trades = int(current["trades"]) + 1
        wins = int(current["wins"]) + (1 if won else 0)
        total_pnl = float(current["pnl"]) + pnl
        with self._lock:
            self._conn.execute(
                "UPDATE strategies SET trades = ?, wins = ?, pnl = ? WHERE id = ?",
                (trades, wins, total_pnl, current["id"]),
            )
            promoted = None
            if trades % 25 == 0:
                version = int(current["version"]) + 1
                params = new_params if new_params is not None else json.loads(current["params_json"] or "{}")
                self._conn.execute("UPDATE strategies SET active = 0 WHERE symbol = ? AND active = 1", (symbol,))
                cur = self._conn.execute(
                    "INSERT INTO strategies (symbol, name, version, params_json, created_at, active) "
                    "VALUES (?, ?, ?, ?, ?, 1)",
                    (symbol, f"Kestrel Fusion · {symbol}", version, json.dumps(params, default=str), iso()),
                )
                promoted = cur.lastrowid
            elif new_params is not None:
                # The active version tracks its live weight snapshot; completed versions are never rewritten.
                self._conn.execute(
                    "UPDATE strategies SET params_json = ? WHERE id = ?",
                    (json.dumps(new_params, default=str), current["id"]),
                )
            self._conn.commit()
            row = self._conn.execute(
                "SELECT * FROM strategies WHERE symbol = ? AND active = 1 ORDER BY version DESC LIMIT 1", (symbol,)
            ).fetchone()
        result = dict(row)
        if promoted:
            self.append_event("strategy_promoted", {"symbol": symbol, "version": result["version"]})
        return result

    def list_strategies(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM strategies ORDER BY symbol, version DESC").fetchall()
        out = []
        for row in rows:
            item = dict(row)
            try:
                item["params"] = json.loads(item.pop("params_json") or "{}")
            except Exception:
                item["params"] = {}
            item["win_rate"] = round((item["wins"] / item["trades"] * 100.0), 2) if item["trades"] else 0.0
            out.append(item)
        return out

    # ------------------------------------------------------------------ trades
    def create_trade(self, account_id: int, plan: TradePlan, broker_position_id: str, opened_at: str | None = None) -> int:
        now = opened_at or iso()
        with self._lock:
            cur = self._conn.execute(
                """INSERT INTO trades (account_id, broker_position_id, client_id, symbol, side, volume,
                   risk_amount, entry_price, stop_loss, initial_stop, opened_at, strategy, strategy_version,
                   votes_json, decision_json)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                (
                    account_id, broker_position_id, plan.client_id, plan.symbol, plan.side.value,
                    plan.volume, plan.risk_amount, plan.entry, plan.stop_loss, plan.stop_loss, now,
                    plan.strategy, plan.strategy_version,
                    json.dumps([o.to_dict() for o in plan.decision.opinions]),
                    json.dumps(plan.decision.to_dict()),
                ),
            )
            self._conn.commit()
            return int(cur.lastrowid)

    def get_open_trade_by_symbol(self, symbol: str) -> dict[str, Any] | None:
        with self._lock:
            return _row(self._conn.execute(
                "SELECT * FROM trades WHERE symbol = ? AND status = 'open' ORDER BY id DESC LIMIT 1", (symbol,)
            ).fetchone())

    def get_trade(self, trade_id: int) -> dict[str, Any] | None:
        with self._lock:
            return _row(self._conn.execute("SELECT * FROM trades WHERE id = ?", (trade_id,)).fetchone())

    def get_trade_by_position(self, position_id: str) -> dict[str, Any] | None:
        with self._lock:
            return _row(self._conn.execute(
                "SELECT * FROM trades WHERE broker_position_id = ? ORDER BY id DESC LIMIT 1", (position_id,)
            ).fetchone())

    def get_trade_by_client(self, client_id: str) -> dict[str, Any] | None:
        with self._lock:
            return _row(self._conn.execute("SELECT * FROM trades WHERE client_id = ?", (client_id,)).fetchone())

    def open_trades(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM trades WHERE status = 'open' ORDER BY id").fetchall()
        return [dict(r) for r in rows]

    def attach_position(self, trade_id: int, position_id: str) -> None:
        with self._lock:
            self._conn.execute("UPDATE trades SET broker_position_id = ? WHERE id = ?", (position_id, trade_id))
            self._conn.commit()

    def close_trade(self, trade_id: int, exit_price: float, pnl: float, close_reason: str,
                    pnl_source: str = "broker", commission: float = 0.0, swap: float = 0.0) -> None:
        with self._lock:
            self._conn.execute(
                """UPDATE trades SET status = 'closed', exit_price = ?, pnl = ?, close_reason = ?,
                   pnl_source = ?, commission = ?, swap = ?, closed_at = ? WHERE id = ? AND status = 'open'""",
                (exit_price, pnl, close_reason, pnl_source, commission, swap, iso(), trade_id),
            )
            self._conn.commit()

    def update_trade_management(self, trade_id: int, stop_loss: float | None, peak_favorable: float) -> None:
        with self._lock:
            self._conn.execute(
                """UPDATE trades SET stop_loss = COALESCE(?, stop_loss), peak_favorable = ?
                   WHERE id = ? AND status = 'open'""",
                (stop_loss, peak_favorable, trade_id),
            )
            self._conn.commit()

    def list_trades(self, limit: int = 100, offset: int = 0, symbol: str | None = None,
                    status: str | None = None) -> list[dict[str, Any]]:
        sql = "SELECT * FROM trades WHERE 1=1"
        params: list[Any] = []
        if symbol:
            sql += " AND symbol = ?"
            params.append(symbol.upper())
        if status:
            sql += " AND status = ?"
            params.append(status)
        sql += " ORDER BY id DESC LIMIT ? OFFSET ?"
        params.extend([limit, offset])
        with self._lock:
            rows = self._conn.execute(sql, params).fetchall()
        out = []
        for row in rows:
            item = dict(row)
            item.pop("take_profit", None)
            for key in ("votes_json", "decision_json"):
                try:
                    item[key.replace("_json", "")] = json.loads(item.pop(key) or "[]")
                except Exception:
                    item[key.replace("_json", "")] = None
            out.append(item)
        return out

    def trade_stats(self) -> dict[str, Any]:
        with self._lock:
            closed = [dict(r) for r in self._conn.execute(
                "SELECT pnl, closed_at FROM trades WHERE status = 'closed' ORDER BY closed_at"
            ).fetchall()]
            total = self._conn.execute("SELECT COUNT(*) AS c FROM trades").fetchone()["c"]
            open_count = self._conn.execute("SELECT COUNT(*) AS c FROM trades WHERE status = 'open'").fetchone()["c"]
        wins = [t["pnl"] for t in closed if t["pnl"] > 0]
        losses = [t["pnl"] for t in closed if t["pnl"] < 0]
        gross_profit = sum(wins)
        gross_loss = abs(sum(losses))
        equity = 0.0
        peak = 0.0
        max_dd = 0.0
        for trade in closed:
            equity += trade["pnl"]
            peak = max(peak, equity)
            max_dd = max(max_dd, peak - equity)
        return {
            "total_trades": total,
            "closed_trades": len(closed),
            "open_trades": open_count,
            "wins": len(wins),
            "losses": len(losses),
            "win_rate": round(len(wins) / len(closed) * 100.0, 2) if closed else 0.0,
            "total_pnl": round(sum(t["pnl"] for t in closed), 2),
            "gross_profit": round(gross_profit, 2),
            "gross_loss": round(gross_loss, 2),
            "profit_factor": round(gross_profit / gross_loss, 2) if gross_loss > 0 else (round(gross_profit, 2) if gross_profit else 0.0),
            "average_win": round(gross_profit / len(wins), 2) if wins else 0.0,
            "average_loss": round(-gross_loss / len(losses), 2) if losses else 0.0,
            "max_drawdown": round(max_dd, 2),
            "realized_curve": [round(t["pnl"], 2) for t in closed[-120:]],
        }

    def trade_counts(self) -> dict[str, int]:
        with self._lock:
            rows = self._conn.execute("SELECT status, COUNT(*) AS c FROM trades GROUP BY status").fetchall()
        return {r["status"]: r["c"] for r in rows}

    # ------------------------------------------------------------------ agent learning
    def agent_weight(self, agent: str, symbol: str) -> float:
        with self._lock:
            row = self._conn.execute(
                "SELECT weight FROM agent_stats WHERE agent = ? AND symbol = ?", (agent, symbol)
            ).fetchone()
        return float(row["weight"]) if row else 1.0

    def agent_weights(self, symbol: str) -> dict[str, float]:
        with self._lock:
            rows = self._conn.execute("SELECT agent, weight FROM agent_stats WHERE symbol = ?", (symbol,)).fetchall()
        return {r["agent"]: float(r["weight"]) for r in rows}

    def update_agent_stat(self, agent: str, symbol: str, pnl: float, won: bool, weight: float) -> None:
        with self._lock:
            self._conn.execute(
                """INSERT INTO agent_stats (agent, symbol, wins, losses, pnl, weight, updated_at)
                   VALUES (?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(agent, symbol) DO UPDATE SET
                     wins = wins + excluded.wins,
                     losses = losses + excluded.losses,
                     pnl = pnl + excluded.pnl,
                     weight = excluded.weight,
                     updated_at = excluded.updated_at""",
                (agent, symbol, 1 if won else 0, 0 if won else 1, pnl, weight, iso()),
            )
            self._conn.commit()

    def append_learning_event(self, trade_id: int | None, agent: str, symbol: str, outcome: float,
                              before: float, after: float, pnl: float, note: str = "") -> None:
        with self._lock:
            self._conn.execute(
                """INSERT INTO learning_events (ts, trade_id, agent, symbol, outcome, weight_before,
                   weight_after, pnl, note) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                (iso(), trade_id, agent, symbol, outcome, before, after, pnl, note),
            )
            self._conn.commit()

    def agent_stat_rows(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM agent_stats ORDER BY agent, symbol").fetchall()
        out = []
        for row in rows:
            item = dict(row)
            decided = item["wins"] + item["losses"]
            item["accuracy"] = round(item["wins"] / decided * 100.0, 1) if decided else 0.0
            out.append(item)
        return out

    def learning_events(self, limit: int = 60) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM learning_events ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
        return [dict(r) for r in rows]

    # ------------------------------------------------------------------ equity + summary
    def save_equity(self, account_id: int, equity: float, balance: float, margin: float, free_margin: float) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO equity_snapshots (ts, account_id, equity, balance, margin, free_margin) VALUES (?, ?, ?, ?, ?, ?)",
                (iso(), account_id, equity, balance, margin, free_margin),
            )
            self._conn.commit()

    def equity_curve(self, limit: int = 180) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT ts, equity FROM equity_snapshots ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
        return [dict(r) for r in reversed(rows)]

    def day_start_equity(self, account_id: int, day: str, current: float) -> float:
        key = f"day_start_equity:{account_id}:{day}"
        value = self.kv_get(key)
        if value is None:
            self.kv_set(key, str(current))
            return current
        try:
            return float(value)
        except ValueError:
            return current

    def trade_detail(self, trade_id: int) -> dict[str, Any] | None:
        trade = self.get_trade(trade_id)
        if trade is None:
            return None
        trade.pop("take_profit", None)
        for key in ("votes_json", "decision_json"):
            try:
                trade[key.replace("_json", "")] = json.loads(trade.pop(key) or "[]")
            except Exception:
                trade[key.replace("_json", "")] = None
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM trade_events WHERE trade_id = ? ORDER BY id ASC", (trade_id,)
            ).fetchall()
        events = []
        for row in rows:
            item = dict(row)
            try:
                item["payload"] = json.loads(item["payload"])
            except Exception:
                pass
            events.append(item)
        trade["events"] = events
        return trade

    def ledger_summary(self) -> dict[str, Any]:
        with self._lock:
            trades = self._conn.execute("SELECT COUNT(*) AS c FROM trades").fetchone()["c"]
            events = self._conn.execute("SELECT COUNT(*) AS c FROM events").fetchone()["c"]
            trade_events = self._conn.execute("SELECT COUNT(*) AS c FROM trade_events").fetchone()["c"]
            learning = self._conn.execute("SELECT COUNT(*) AS c FROM learning_events").fetchone()["c"]
            strategies = self._conn.execute("SELECT COUNT(*) AS c FROM strategies").fetchone()["c"]
        return {
            "trades": trades,
            "events": events,
            "trade_events": trade_events,
            "learning_events": learning,
            "strategies": strategies,
            "append_only": True,
            "retention": "permanent",
        }

    def export_ledger(self) -> dict[str, Any]:
        with self._lock:
            def all_rows(table: str) -> list[dict[str, Any]]:
                return [dict(r) for r in self._conn.execute(f"SELECT * FROM {table} ORDER BY 1").fetchall()]

            return {
                "exported_at": iso(),
                "trades": all_rows("trades"),
                "events": all_rows("events"),
                "trade_events": all_rows("trade_events"),
                "learning_events": all_rows("learning_events"),
                "strategies": all_rows("strategies"),
                "agent_stats": all_rows("agent_stats"),
                "equity_snapshots": all_rows("equity_snapshots"),
            }

    def today_utc(self) -> str:
        return datetime.now(UTC).strftime("%Y-%m-%d")
