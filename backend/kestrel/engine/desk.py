from __future__ import annotations

import asyncio
import logging
import math
import time
from collections import deque
from datetime import datetime, timedelta
from typing import Any
from uuid import uuid4

from ..agents.base import AGENT_CATALOG, VOTING_AGENTS
from ..agents.coordinator import Coordinator
from ..agents.learner import Learner
from ..agents.risk import RiskManager, price_value_per_lot, round_to_tick, round_volume
from ..brokers.base import BrokerConnector, BrokerError, BrokerNotConfigured
from ..brokers.factory import create_live_connector, resolve_broker_symbols
from ..config import PROVIDERS, DeskSettings
from ..db import Database
from ..models import (
    AccountInfo,
    ConsensusDecision,
    Position,
    Side,
    SymbolSpec,
    Tick,
    TradePlan,
    iso,
    utcnow,
)
from ..schemas import ConnectRequest, DeskConfig, SettingsPatch
from ..security import SecretBox
from .market import MarketBook, MarketContext

log = logging.getLogger("kestrel.desk")


def _percentile(values: list[float], pct: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    idx = min(len(ordered) - 1, max(0, int(math.ceil(pct / 100.0 * len(ordered))) - 1))
    return ordered[idx]


def _mean(values: list[float]) -> float:
    return sum(values) / len(values) if values else 0.0


class TradingDesk:
    def __init__(self, settings: DeskSettings, db: Database, box: SecretBox,
                 connector: BrokerConnector | None = None,
                 connector_factory=create_live_connector) -> None:
        self.settings = settings
        self.db = db
        self.box = box
        self.connector_error: str | None = None
        if connector is None:
            try:
                connector = connector_factory(settings)
            except BrokerNotConfigured as exc:
                self.connector_error = str(exc)
                connector = None
        self.connector = connector
        self.book = MarketBook()
        self.coordinator = Coordinator()
        self.risk = RiskManager()
        self.learner = Learner(db)
        self.config: DeskConfig = db.get_config()

        self.account: AccountInfo | None = None
        self.account_status: str = "unpaired"
        self.account_status_detail: str = ""
        self.armed: bool = db.kv_get("trading_armed") == "1"
        self._positions: dict[str, Position] = {}
        self._last_known: dict[str, Position] = {}
        self._missing: dict[str, int] = {}
        self._close_reasons: dict[str, str] = {}
        self._pending_close: set[str] = set()
        self._pending_symbols: set[str] = set()
        self._pending_partial: set[str] = set()
        self._pending_modify: set[str] = set()
        self._unknown_orders: dict[str, tuple[TradePlan, float]] = {}
        self._cooldowns: dict[str, float] = {}
        self._trade_times: deque[datetime] = deque(maxlen=500)
        self._day: str = ""
        self._day_start_equity: float = 0.0

        self._symbol_map: dict[str, str | None] = {}
        self._active_symbols: list[str] = []
        self._configured_symbols: set[str] = set()
        self._specs: dict[str, SymbolSpec] = {}
        self._signals: dict[str, ConsensusDecision] = {}
        self._last_risk_reason: str = ""
        self._last_order_message: str = "No order sent yet"
        self._last_cycle: dict[str, Any] = {}
        self._latency: deque[float] = deque(maxlen=3000)
        self._exec_latency: deque[float] = deque(maxlen=500)
        self._ticks_processed: int = 0
        self._ticks_dropped: int = 0
        self._queue: asyncio.Queue[Tick] = asyncio.Queue(maxsize=20000)
        self._lock = asyncio.Lock()
        self._finalize_lock = asyncio.Lock()
        self._tasks: list[asyncio.Task] = []
        self._connect_task: asyncio.Task | None = None
        self._running = False
        self._last_equity_save: float = 0.0
        self._last_account_poll: float = 0.0

    # ------------------------------------------------------------------ lifecycle
    async def start(self, auto_connect: bool = True) -> None:
        if self._running:
            return
        self._running = True
        if self.connector is not None:
            self.connector.set_handlers(
                tick_handler=self._on_tick,
                account_handler=self._on_account,
                positions_handler=self._on_positions,
            )
        self._tasks = [
            asyncio.create_task(self._process_loop(), name="kestrel-ticks"),
            asyncio.create_task(self._reconcile_loop(), name="kestrel-reconcile"),
        ]
        if self.connector is not None:
            self._tasks.append(asyncio.create_task(self._ticker(), name="kestrel-ticker"))
        if auto_connect and self.connector is not None and self.db.get_account() is not None:
            self._connect_task = asyncio.create_task(self._reconnect_existing(), name="kestrel-reconnect")

    async def stop(self) -> None:
        self._running = False
        for task in [*self._tasks, self._connect_task]:
            if task and not task.done():
                task.cancel()
        for task in self._tasks:
            try:
                await task
            except (asyncio.CancelledError, Exception):
                pass
        if self.connector is not None:
            try:
                await self.connector.disconnect()
            except Exception:
                pass

    async def _reconnect_existing(self) -> None:
        account = self.db.get_account()
        if account is None or self.connector is None:
            return
        self.account_status = "connecting"
        self.account_status_detail = "Reconnecting stored live account..."
        try:
            password = self.box.decrypt(account["password_enc"])
            external_id = await self.connector.connect(
                login=account["login"], password=password, server=account["server"],
                provider_name=account.get("provider_name", ""),
            )
            await self._after_connected(external_id)
        except Exception as exc:
            log.exception("Reconnect failed")
            self.account_status = "error"
            self.account_status_detail = str(exc)
            self.armed = False
            self.db.kv_set("trading_armed", "0")
            self.db.upsert_account(status="error", status_detail=str(exc))
            self.db.append_event("account_reconnect_failed", {"error": str(exc)})

    async def _cancel_connect_task(self) -> None:
        task = self._connect_task
        if task and not task.done():
            task.cancel()
            try:
                await task
            except (asyncio.CancelledError, Exception):
                pass
        self._connect_task = None

    async def connect_account(self, req: ConnectRequest, wait_timeout: float = 25.0) -> dict[str, Any]:
        if self.connector is None:
            raise BrokerNotConfigured(self.connector_error or "Live broker connector is not configured")
        provider = next((p for p in PROVIDERS if p["id"] == req.provider_id), None)
        if provider is None:
            raise ValueError("Unknown broker provider")
        if self.armed:
            await self.arm(False, flatten=False)
        await self._cancel_connect_task()
        await self._disconnect_connector()
        now = iso()
        encrypted = self.box.encrypt(req.password)
        self.account = None
        self._positions.clear()
        self._last_known.clear()
        self._missing.clear()
        self._pending_symbols.clear()
        self._pending_close.clear()
        self._pending_partial.clear()
        self._pending_modify.clear()
        self._unknown_orders.clear()
        self._signals.clear()
        self.account_status = "connecting"
        self.account_status_detail = "Connecting to your broker’s MT5 Web Terminal..."
        self.db.upsert_account(
            provider_id=req.provider_id,
            provider_name=req.provider_name or provider["name"],
            login=req.login,
            server=req.server,
            password_enc=encrypted,
            status="connecting",
            status_detail=self.account_status_detail,
            broker_name="",
            currency="USD",
            account_type="UNKNOWN",
            leverage=0,
        )
        self.db.append_event("account_connect_requested", {
            "provider": provider["name"], "login": req.login, "server": req.server,
            "created_at": now,
        })
        self._connect_task = asyncio.create_task(
            self._do_connect(req, provider["name"]), name="kestrel-connect"
        )
        deadline = time.monotonic() + max(0.0, wait_timeout)
        while time.monotonic() < deadline:
            if self.account_status in ("connected", "error"):
                break
            await asyncio.sleep(0.05)
        return {
            "status": self.account_status,
            "detail": self.account_status_detail,
            "connected": self.account_status == "connected",
            "account": self._account_public(),
        }

    async def _do_connect(self, req: ConnectRequest, provider_name: str) -> None:
        assert self.connector is not None
        try:
            self.account_status = "connecting"
            self.account_status_detail = "Waiting for the MT5 Web Terminal login and broker handshake..."
            self.db.upsert_account(status="connecting", status_detail=self.account_status_detail)
            external_id = await self.connector.connect(
                login=req.login, password=req.password, server=req.server, provider_name=provider_name,
            )
            await self._after_connected(external_id)
        except Exception as exc:
            log.exception("Live account connection failed")
            message = str(exc)
            self.account_status = "error"
            self.account_status_detail = message
            self.armed = False
            self.db.kv_set("trading_armed", "0")
            self.db.upsert_account(status="error", status_detail=message)
            self.db.append_event("account_connect_failed", {"error": message})

    async def _after_connected(self, external_id: str) -> None:
        assert self.connector is not None
        info = await self.connector.get_account_info()
        available = await self.connector.list_symbol_names()
        self._symbol_map = resolve_broker_symbols(self.config.symbols, available)
        configured = [actual for actual in self._symbol_map.values() if actual]
        if not configured:
            raise BrokerError(
                "None of the selected symbols exist on this broker account. Select valid broker symbols in Settings.",
                "NO_SYMBOLS",
            )
        held = {str(t["symbol"]) for t in self.db.open_trades()}
        wanted = list(dict.fromkeys([*configured, *[s for s in held if s in available]]))
        self._specs = await self.connector.get_symbol_specs(wanted)
        self._configured_symbols = {s for s in configured if s in self._specs}
        self._active_symbols = [s for s in wanted if s in self._specs]
        if not self._active_symbols:
            raise BrokerError(
                "None of the selected symbols returned broker specifications. Select valid broker symbols in Settings.",
                "NO_SYMBOLS",
            )
        self.account = info
        self.account_status = "connected"
        self.account_status_detail = f"Live terminal connected · {len(self._active_symbols)} symbols streamed"
        self._day = utcnow().strftime("%Y-%m-%d")
        self._day_start_equity = self.db.day_start_equity(1, self._day, info.equity)
        self.db.upsert_account(
            broker_account_id=external_id, status="connected", status_detail=self.account_status_detail,
            broker_name=info.broker, currency=info.currency, account_type=info.account_type,
            leverage=info.leverage,
        )
        await self.connector.subscribe_symbols(self._active_symbols)
        self._on_positions(await self.connector.get_positions())
        self.db.save_equity(1, info.equity, info.balance, info.margin, info.free_margin)
        self.db.append_event("account_connected", {
            "broker": info.broker, "server": info.server, "login": info.login, "currency": info.currency,
            "account_type": info.account_type, "balance": info.balance, "equity": info.equity,
            "symbols": self._active_symbols,
        })

    async def _disconnect_connector(self) -> None:
        if self.connector is not None:
            try:
                await self.connector.disconnect()
            except Exception:
                pass

    # ------------------------------------------------------------------ callbacks
    def _on_tick(self, tick: Tick) -> None:
        try:
            self._queue.put_nowait(tick)
        except asyncio.QueueFull:
            self._ticks_dropped += 1

    def _on_account(self, info: AccountInfo) -> None:
        self.account = info
        if self.account_status == "connected":
            self._refresh_day(info)

    def _on_positions(self, positions: list[Position]) -> None:
        try:
            loop = asyncio.get_running_loop()
            loop.create_task(self._apply_positions(positions), name="kestrel-apply-positions")
        except RuntimeError:
            pass

    # ------------------------------------------------------------------ config + arm
    async def update_config(self, patch: SettingsPatch) -> DeskConfig:
        data = self.config.model_dump()
        for key, value in patch.model_dump(exclude_unset=True).items():
            if value is not None:
                data[key] = value
        new_config = DeskConfig.model_validate(data)
        symbols_changed = new_config.symbols != self.config.symbols
        self.config = new_config
        self.db.save_config(new_config)
        self.db.append_event("settings_updated", patch.model_dump(exclude_unset=True))
        if symbols_changed and self.account_status == "connected" and self.connector is not None:
            available = await self.connector.list_symbol_names()
            self._symbol_map = resolve_broker_symbols(self.config.symbols, available)
            configured = [a for a in self._symbol_map.values() if a]
            held = {p.symbol for p in self._positions.values()} | {str(t["symbol"]) for t in self.db.open_trades()}
            wanted = list(dict.fromkeys([*configured, *[s for s in held if s in available]]))
            old_specs = dict(self._specs)
            specs = await self.connector.get_symbol_specs(wanted)
            for symbol in held:
                if symbol not in specs and symbol in old_specs:
                    specs[symbol] = old_specs[symbol]
            self._specs = specs
            self._configured_symbols = {s for s in configured if s in specs}
            self._active_symbols = [s for s in wanted if s in specs]
            await self.connector.subscribe_symbols(self._active_symbols)
            self._signals = {s: d for s, d in self._signals.items() if s in self._active_symbols}
        return self.config

    async def arm(self, armed: bool, flatten: bool = False) -> dict[str, Any]:
        if armed:
            if self.account_status != "connected" or self.account is None:
                raise ValueError("Connect a live MT5 account before arming the desk")
            if not self.account.connected:
                raise ValueError("Broker stream is not connected. Wait for the live terminal to reconnect before arming")
            if not self.account.trade_allowed:
                raise ValueError("Broker reports trading is disabled for this account")
            if self._daily_halted():
                raise ValueError("Daily loss latch is active until the next UTC day")
            self.armed = True
            self.db.kv_set("trading_armed", "1")
            self.db.append_event("desk_armed", {"account_type": self.account.account_type, "equity": self.account.equity})
        else:
            self.armed = False
            self.db.kv_set("trading_armed", "0")
            self.db.append_event("desk_disarmed", {"flatten": flatten})
        if flatten:
            await self.flatten_all("panic_flatten")
        return {
            "armed": self.armed,
            "state": self.state_label(),
            "flattened": flatten,
            "positions": [p.to_dict() for p in list(self._positions.values())],
        }

    async def flatten_all(self, reason: str = "manual_flatten") -> list[dict[str, Any]]:
        ids = list(self._positions.keys())
        results = await asyncio.gather(*(self._close_position(pid, reason) for pid in ids), return_exceptions=True)
        return [r if isinstance(r, dict) else {"ok": False, "error": str(r)} for r in results]

    # ------------------------------------------------------------------ loops
    async def _process_loop(self) -> None:
        while self._running:
            tick = await self._queue.get()
            try:
                await self.process_tick(tick)
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                log.exception("Tick processing failed")
                self.db.append_event("engine_error", {"error": str(exc), "symbol": tick.symbol})
            finally:
                self._queue.task_done()

    async def _reconcile_loop(self) -> None:
        while self._running:
            try:
                await asyncio.sleep(1.0)
                if self.connector is None or self.account_status != "connected" or self.account is None:
                    continue
                now_mono = time.monotonic()
                if now_mono - self._last_account_poll >= 2.0:
                    info = await self.connector.get_account_info()
                    self.account = info
                    self._refresh_day(info)
                    self._last_account_poll = now_mono
                    self._check_daily_loss(info)
                    if now_mono - self._last_equity_save >= 5.0 and info.equity > 0:
                        self.db.save_equity(1, info.equity, info.balance, info.margin, info.free_margin)
                        self._last_equity_save = now_mono
                positions = await self.connector.get_positions()
                await self._apply_positions(positions)
                await self._adopt_unknown_orders(positions)
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                log.warning("Reconcile failed: %s", exc)

    async def _ticker(self) -> None:
        """Small housekeeping task; keeps the desk state honest even without ticks."""
        while self._running:
            await asyncio.sleep(1.0)
            if self.account is not None and self.account_status == "connected":
                self._refresh_day(self.account)
                self._check_daily_loss(self.account)

    # ------------------------------------------------------------------ tick pipeline
    async def process_tick(self, tick: Tick, started_ns: int | None = None) -> None:
        started = started_ns if started_ns is not None else time.perf_counter_ns()
        added = self.book.add(tick)
        if not added:
            return
        self._ticks_processed += 1
        symbol = tick.symbol
        if symbol not in self._active_symbols or symbol not in self._specs:
            return
        now = utcnow()
        self._refresh_day(self.account) if self.account else None
        if self.account:
            self._check_daily_loss(self.account)

        # Protection first: never let heavy signal math delay a stop, partial or trail.
        self._manage_open_positions(tick)

        if self.account is not None and self.account_status == "connected":
            self._evaluate_symbol(symbol, now, started)

        elapsed_ms = (time.perf_counter_ns() - started) / 1_000_000.0
        self._latency.append(elapsed_ms)
        self._last_cycle = {
            "symbol": symbol,
            "at": iso(now),
            "cycle_ms": round(elapsed_ms, 3),
            "budget_ms": self.config.target_cycle_ms,
            "decision": self._signals.get(symbol).to_dict() if self._signals.get(symbol) else None,
        }

    def _refresh_day(self, info: AccountInfo) -> None:
        day = utcnow().strftime("%Y-%m-%d")
        if day != self._day:
            self._day = day
            self._day_start_equity = self.db.day_start_equity(1, day, info.equity) if info.equity > 0 else 0.0

    def _daily_halted(self) -> bool:
        return self.db.kv_get(f"daily_halt:{self._day}") == "1"

    def _check_daily_loss(self, info: AccountInfo) -> None:
        if not self._day or self._day_start_equity <= 0 or info.equity <= 0:
            return
        floor = self._day_start_equity * (1.0 - self.config.max_daily_loss_pct / 100.0)
        if info.equity <= floor and not self._daily_halted():
            self.db.kv_set(f"daily_halt:{self._day}", "1")
            self.armed = False
            self.db.kv_set("trading_armed", "0")
            self.db.append_event("daily_loss_latch", {
                "day": self._day, "day_start_equity": self._day_start_equity, "equity": info.equity,
                "limit_pct": self.config.max_daily_loss_pct,
            })
            try:
                asyncio.get_running_loop().create_task(self.flatten_all("daily_loss_latch"), name="kestrel-daily-latch-flatten")
            except RuntimeError:
                pass

    def _evaluate_symbol(self, symbol: str, now: datetime, started_ns: int) -> None:
        window = self.book.window(symbol)
        spec = self._specs.get(symbol)
        if spec is None:
            return
        ctx = MarketContext(symbol=symbol, window=window, spec=spec, now=now)
        weights = self.db.agent_weights(symbol)
        decision = self.coordinator.decide(ctx, weights, self.config)
        self._signals[symbol] = decision

        if symbol not in self._configured_symbols:
            return
        if not self.armed or self._daily_halted():
            return
        if symbol in self._pending_symbols:
            return
        if self._now_epoch() < self._cooldowns.get(symbol, 0.0):
            return
        if any(p.symbol == symbol for p in self._positions.values()):
            return
        open_trades = self.db.open_trades()
        if any(t["symbol"] == symbol for t in open_trades):
            return
        if len(self._positions) + len(self._pending_symbols) >= self.config.max_open_positions:
            return
        if not decision.tradeable or self.account is None or decision.side is None:
            return

        self._prune_trade_times(now)
        strategy = self.db.current_strategy(symbol)
        client_id = f"K9-{''.join(ch for ch in symbol if ch.isalnum())[:6]}-{uuid4().hex[:10]}"
        verdict = self.risk.build_plan(
            ctx=ctx, decision=decision, account=self.account, config=self.config,
            strategy=strategy["name"], strategy_version=int(strategy["version"]), client_id=client_id,
            open_positions=list(self._positions.values()), day_start_equity=self._day_start_equity,
            trades_last_hour=len(self._trade_times), in_cooldown=False, now=now,
        )
        self._last_risk_reason = verdict.reason
        if not verdict.allowed:
            return

        elapsed_ms = (time.perf_counter_ns() - started_ns) / 1_000_000.0
        if elapsed_ms > self.config.target_cycle_ms:
            self.db.append_event("latency_skip", {
                "symbol": symbol, "cycle_ms": round(elapsed_ms, 3), "budget_ms": self.config.target_cycle_ms,
                "note": "Signal was valid but missed the internal decision budget; no order was sent.",
            })
            return

        plan = self.risk.to_plan(ctx, decision, verdict, strategy["name"], int(strategy["version"]), client_id)
        self._pending_symbols.add(symbol)
        self._trade_times.append(now)
        self.db.append_event("entry_approved", {
            "symbol": symbol, "side": plan.side.value, "volume": plan.volume, "entry": plan.entry,
            "stop_loss": plan.stop_loss, "take_profit": plan.take_profit, "risk_amount": round(plan.risk_amount, 2),
            "consensus": round(decision.consensus, 4), "agreeing": decision.agreeing, "regime": decision.regime,
            "strategy": plan.strategy, "strategy_version": plan.strategy_version,
            "cycle_ms": round(elapsed_ms, 3), "client_id": plan.client_id,
            "votes": [o.to_dict() for o in decision.opinions],
        })
        asyncio.create_task(self._execute_entry(plan), name=f"kestrel-entry-{symbol}")

    async def _execute_entry(self, plan: TradePlan) -> None:
        assert self.connector is not None
        started = time.perf_counter()
        try:
            if not self._refresh_plan_for_execution(plan):
                self._last_order_message = "Stale quote: entry skipped before routing"
                self.db.append_event("entry_stale", {
                    "symbol": plan.symbol, "client_id": plan.client_id,
                    "note": "Quote moved more than 0.35R before dispatch; no order was sent.",
                })
                self._pending_symbols.discard(plan.symbol)
                self._cooldowns[plan.symbol] = self._now_epoch() + 5.0
                return
            result = await self.connector.place_market_order(
                symbol=plan.symbol, side=plan.side, volume=plan.volume, stop_loss=plan.stop_loss,
                take_profit=plan.take_profit, client_id=plan.client_id, comment="K9",
                slippage=self.config.slippage_points,
            )
            self._exec_latency.append((time.perf_counter() - started) * 1000.0)
            self._last_order_message = result.message or result.code or "Order acknowledged"
            if not result.ok:
                self.db.append_event("order_rejected", {
                    "symbol": plan.symbol, "client_id": plan.client_id, "code": result.code,
                    "message": result.message, "raw": result.raw,
                })
                self._pending_symbols.discard(plan.symbol)
                self._cooldowns[plan.symbol] = self._now_epoch() + 8.0
                return
            position_id = result.position_id
            if not position_id:
                positions = await self.connector.get_positions()
                match = next((p for p in positions if p.client_id == plan.client_id), None)
                if match is not None:
                    position_id = match.position_id
            if not position_id:
                self._unknown_orders[plan.client_id] = (plan, time.monotonic())
                self.db.append_event("effect_unknown", {
                    "symbol": plan.symbol, "client_id": plan.client_id,
                    "note": "Broker acknowledged but no position id arrived; reconciliation will resolve. No retry.",
                })
                return
            self._record_open_trade(plan, position_id)
            self._pending_symbols.discard(plan.symbol)
            self._cooldowns[plan.symbol] = self._now_epoch() + max(2.0, min(8.0, self.config.cooldown_seconds / 3.0))
            try:
                positions = await self.connector.get_positions()
                await self._apply_positions(positions)
            except Exception:
                pass
        except BrokerError as exc:
            self._exec_latency.append((time.perf_counter() - started) * 1000.0)
            self._last_order_message = str(exc)
            if exc.code == "EFFECT_UNKNOWN":
                self._unknown_orders[plan.client_id] = (plan, time.monotonic())
                self.db.append_event("effect_unknown", {
                    "symbol": plan.symbol, "client_id": plan.client_id, "error": str(exc),
                    "note": "Order outcome unknown. Reconciliation checks positions; the order is never blindly retried.",
                })
            else:
                self.db.append_event("order_rejected", {
                    "symbol": plan.symbol, "client_id": plan.client_id, "code": exc.code, "message": str(exc),
                })
                self._pending_symbols.discard(plan.symbol)
                self._cooldowns[plan.symbol] = self._now_epoch() + 8.0
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            log.exception("Entry execution failed")
            self._pending_symbols.discard(plan.symbol)
            self.db.append_event("order_error", {"symbol": plan.symbol, "client_id": plan.client_id, "error": str(exc)})

    def _refresh_plan_for_execution(self, plan: TradePlan) -> bool:
        """Re-anchors protection to the quote at dispatch time and rejects stale entries."""
        tick = self.book.window(plan.symbol).last
        spec = self._specs.get(plan.symbol)
        if tick is None or spec is None:
            return False
        tick_size = max(spec.tick_size, 1e-12)
        new_entry = tick.ask if plan.side is Side.BUY else tick.bid
        if new_entry <= 0:
            return False
        direction = plan.side.direction
        stop_distance = abs(plan.entry - plan.stop_loss)
        take_distance = abs(plan.take_profit - plan.entry)
        if stop_distance <= 0 or take_distance <= 0:
            return False
        adverse = (new_entry - plan.entry) * direction
        if adverse > stop_distance * 0.35:
            return False
        plan.entry = new_entry
        plan.stop_loss = round_to_tick(new_entry - direction * stop_distance, tick_size)
        plan.take_profit = round_to_tick(new_entry + direction * take_distance, tick_size)
        value = price_value_per_lot(plan.symbol, spec, new_entry, self.account.currency if self.account else "USD")
        plan.risk_amount = abs(plan.entry - plan.stop_loss) * value * plan.volume
        return True

    def _record_open_trade(self, plan: TradePlan, position_id: str) -> None:
        existing = self.db.get_trade_by_client(plan.client_id)
        if existing is not None:
            if existing["broker_position_id"] != position_id:
                self.db.attach_position(int(existing["id"]), position_id)
            return
        trade_id = self.db.create_trade(1, plan, position_id)
        self.db.append_trade_event(trade_id, "opened", {
            "position_id": position_id, "symbol": plan.symbol, "side": plan.side.value, "volume": plan.volume,
            "entry": plan.entry, "stop_loss": plan.stop_loss, "take_profit": plan.take_profit,
            "risk_amount": round(plan.risk_amount, 2), "consensus": round(plan.decision.consensus, 4),
        })
        self.db.append_event("trade_opened", {
            "trade_id": trade_id, "position_id": position_id, "symbol": plan.symbol, "side": plan.side.value,
            "volume": plan.volume, "entry": plan.entry, "stop_loss": plan.stop_loss, "take_profit": plan.take_profit,
            "risk_amount": round(plan.risk_amount, 2), "consensus": round(plan.decision.consensus, 4),
            "strategy": plan.strategy, "strategy_version": plan.strategy_version,
        }, trade_id=trade_id, account_id=1)

    async def _adopt_unknown_orders(self, positions: list[Position]) -> None:
        if not self._unknown_orders:
            return
        now = time.monotonic()
        for client_id, (plan, created) in list(self._unknown_orders.items()):
            match = next((p for p in positions if p.client_id == client_id), None)
            if match is not None:
                self._record_open_trade(plan, match.position_id)
                self._unknown_orders.pop(client_id, None)
                self._pending_symbols.discard(plan.symbol)
                self.db.append_event("effect_reconciled", {"client_id": client_id, "position_id": match.position_id})
            elif now - created > 12.0:
                self._unknown_orders.pop(client_id, None)
                self._pending_symbols.discard(plan.symbol)
                self._cooldowns[plan.symbol] = self._now_epoch() + 15.0
                self.db.append_event("effect_unknown_unresolved", {
                    "client_id": client_id, "symbol": plan.symbol,
                    "note": "No matching live position appeared. No retry was attempted; verify the broker terminal.",
                })

    # ------------------------------------------------------------------ position management
    def _manage_open_positions(self, tick: Tick) -> None:
        for pos in list(self._positions.values()):
            if pos.symbol != tick.symbol:
                continue
            if pos.position_id in self._pending_close or pos.position_id in self._pending_partial:
                continue
            if pos.pending_modify or pos.position_id in self._pending_modify:
                continue
            trade = self.db.get_trade_by_position(pos.position_id)
            if trade is None or trade["status"] != "open":
                continue
            self._manage_one(pos, trade, tick)

    def _manage_one(self, pos: Position, trade: dict[str, Any], tick: Tick) -> None:
        if float(trade.get("partial_volume", 0.0) or 0.0) > 0:
            pos.partial_done = True
        stopped = pos.stop_loss if pos.stop_loss is not None else trade.get("stop_loss")
        if pos.initial_stop is None:
            pos.initial_stop = stopped
        if pos.initial_stop is None:
            return
        r_distance = abs(pos.open_price - pos.initial_stop)
        if r_distance <= 0:
            return
        tick_size = max(self._specs[pos.symbol].tick_size if pos.symbol in self._specs else 0.01, 1e-12)
        direction = pos.side.direction
        exit_price = tick.bid if pos.side is Side.BUY else tick.ask
        favorable = (exit_price - pos.open_price) * direction
        peak = max(pos.peak_price or 0.0, favorable)
        pos.peak_price = peak
        age = (utcnow() - pos.opened_at).total_seconds()

        if age > self.config.time_stop_seconds and favorable <= 0:
            self._spawn_close(pos.position_id, "time_stop")
            return

        if (self.config.partial_tp_enabled and not pos.partial_done
                and favorable >= r_distance * self.config.partial_tp_r):
            spec = self._specs.get(pos.symbol)
            if spec is not None:
                part = round_volume(pos.volume * self.config.partial_tp_fraction, spec)
                remaining = round_volume(pos.volume - part, spec)
                if part >= spec.min_volume and remaining >= spec.min_volume:
                    self._pending_partial.add(pos.position_id)
                    asyncio.create_task(self._partial_close(pos, trade, part, favorable), name=f"kestrel-partial-{pos.position_id}")

        best_sl: float | None = None
        if favorable >= r_distance * self.config.breakeven_r:
            buffer = max(tick.spread, r_distance * 0.04)
            candidate = round_to_tick(pos.open_price + direction * buffer, tick_size)
            best_sl = candidate
        if self.config.trailing_enabled and peak >= r_distance * self.config.trail_start_r:
            locked = peak * (1.0 - self.config.trail_lock_ratio)
            candidate = round_to_tick(pos.open_price + direction * locked, tick_size)
            if best_sl is None or (candidate > best_sl if pos.side is Side.BUY else candidate < best_sl):
                best_sl = candidate
        if best_sl is None:
            return
        current_sl = pos.stop_loss
        improved = current_sl is None or (best_sl > current_sl + tick_size * 0.5 if pos.side is Side.BUY else best_sl < current_sl - tick_size * 0.5)
        safe = (exit_price - best_sl >= tick_size * 2.0) if pos.side is Side.BUY else (best_sl - exit_price >= tick_size * 2.0)
        if not improved or not safe:
            return
        pos.pending_modify = True
        self._pending_modify.add(pos.position_id)
        asyncio.create_task(self._modify_position(pos, trade, best_sl), name=f"kestrel-trail-{pos.position_id}")

    async def _modify_position(self, pos: Position, trade: dict[str, Any], new_sl: float) -> None:
        assert self.connector is not None
        try:
            result = await self.connector.modify_position(pos.position_id, stop_loss=new_sl, take_profit=pos.take_profit)
            if result.ok:
                old_sl = pos.stop_loss
                pos.stop_loss = new_sl
                self.db.update_trade_management(
                    int(trade["id"]), new_sl, pos.peak_price or 0.0, pos.partial_done, float(trade.get("partial_pnl", 0.0)),
                    float(trade.get("partial_volume", 0.0)),
                )
                self.db.append_trade_event(int(trade["id"]), "stop_tightened", {
                    "old_stop": old_sl, "new_stop": new_sl, "peak_favorable": round(pos.peak_price or 0.0, 6),
                })
            else:
                self.db.append_trade_event(int(trade["id"]), "modify_rejected", {"message": result.message, "code": result.code})
        except Exception as exc:
            self.db.append_trade_event(int(trade["id"]), "modify_failed", {"error": str(exc)})
        finally:
            pos.pending_modify = False
            self._pending_modify.discard(pos.position_id)

    async def _partial_close(self, pos: Position, trade: dict[str, Any], volume: float, favorable: float) -> None:
        assert self.connector is not None
        try:
            result = await self.connector.close_position_partial(pos.position_id, volume)
            if result.ok:
                spec = self._specs.get(pos.symbol)
                value = price_value_per_lot(pos.symbol, spec, pos.open_price, self.account.currency if self.account else "USD") if spec else 1.0
                estimate = favorable * value * volume
                pos.volume = round_volume(pos.volume - volume, spec) if spec else max(0.0, pos.volume - volume)
                pos.partial_done = True
                live = self._positions.get(pos.position_id)
                if live is not None and live is not pos:
                    live.volume = pos.volume
                    live.partial_done = True
                trade["partial_pnl"] = float(trade.get("partial_pnl", 0.0)) + estimate
                trade["partial_volume"] = float(trade.get("partial_volume", 0.0)) + volume
                self.db.update_trade_management(
                    int(trade["id"]), pos.stop_loss, pos.peak_price or 0.0, True,
                    float(trade["partial_pnl"]), float(trade["partial_volume"]),
                )
                self.db.append_trade_event(int(trade["id"]), "partial_close", {
                    "volume": volume, "estimated_pnl": round(estimate, 2),
                    "remaining_volume": pos.volume, "note": "Estimated mark-to-market; final broker deals own the P&L.",
                })
            else:
                self.db.append_trade_event(int(trade["id"]), "partial_rejected", {"message": result.message, "code": result.code})
        except Exception as exc:
            self.db.append_trade_event(int(trade["id"]), "partial_failed", {"error": str(exc)})
        finally:
            self._pending_partial.discard(pos.position_id)

    def _spawn_close(self, position_id: str, reason: str) -> None:
        if position_id in self._pending_close:
            return
        asyncio.create_task(self._close_position(position_id, reason), name=f"kestrel-close-{position_id}")

    async def _close_position(self, position_id: str, reason: str, comment: str = "Kestrel exit") -> dict[str, Any]:
        assert self.connector is not None
        pos = self._positions.get(position_id) or self._last_known.get(position_id)
        if pos is None:
            return {"ok": False, "error": "Unknown position"}
        self._pending_close.add(position_id)
        pos.pending_close = True
        self._close_reasons[position_id] = reason
        try:
            result = await self.connector.close_position(position_id, comment=comment)
            if not result.ok:
                self._pending_close.discard(position_id)
                pos.pending_close = False
                trade = self.db.get_trade_by_position(position_id)
                if trade:
                    self.db.append_trade_event(int(trade["id"]), "close_rejected", {"reason": reason, "message": result.message, "code": result.code})
                return {"ok": False, "position_id": position_id, "error": result.message or result.code}
            await self._finalize_trade(pos, reason, closed_at=utcnow())
            return {"ok": True, "position_id": position_id, "reason": reason}
        except BrokerError as exc:
            if exc.code == "EFFECT_UNKNOWN":
                trade = self.db.get_trade_by_position(position_id)
                if trade:
                    self.db.append_trade_event(int(trade["id"]), "close_effect_unknown", {"reason": reason, "error": str(exc)})
                return {"ok": False, "position_id": position_id, "pending": True, "error": str(exc)}
            self._pending_close.discard(position_id)
            pos.pending_close = False
            trade = self.db.get_trade_by_position(position_id)
            if trade:
                self.db.append_trade_event(int(trade["id"]), "close_failed", {"reason": reason, "error": str(exc)})
            return {"ok": False, "position_id": position_id, "error": str(exc)}
        finally:
            if position_id not in self._positions:
                self._pending_close.discard(position_id)

    async def _apply_positions(self, positions: list[Position]) -> None:
        incoming = {p.position_id: p for p in positions}
        old_live = dict(self._positions)
        merged: dict[str, Position] = {}
        for pid, pos in incoming.items():
            old = old_live.get(pid)
            if old is not None:
                pos.initial_stop = old.initial_stop
                pos.peak_price = old.peak_price
                pos.partial_done = old.partial_done
                pos.pending_close = old.pending_close
                pos.pending_modify = old.pending_modify
                if not pos.partial_done:
                    trade = self.db.get_trade_by_position(pid)
                    if trade is not None and float(trade.get("partial_volume", 0.0) or 0.0) > 0:
                        pos.partial_done = True
            else:
                trade = self.db.get_trade_by_position(pid)
                if trade is not None:
                    pos.initial_stop = trade.get("stop_loss") or pos.stop_loss
                    pos.peak_price = float(trade.get("peak_favorable", 0.0) or 0.0)
                    pos.partial_done = float(trade.get("partial_volume", 0.0) or 0.0) > 0
                else:
                    pos.initial_stop = pos.stop_loss
            self._last_known[pid] = pos
            self._missing.pop(pid, None)
            merged[pid] = pos
        self._positions = merged

        for trade in self.db.open_trades():
            pid = trade.get("broker_position_id") or ""
            if not pid or pid in incoming:
                continue
            self._missing[pid] = self._missing.get(pid, 0) + 1
            if self._missing[pid] >= 2 or pid in self._pending_close:
                last = self._last_known.get(pid)
                if last is not None:
                    await self._finalize_trade(last, self._close_reasons.get(pid, "broker_closed"), closed_at=utcnow())
                else:
                    # We have no snapshot: let reconciliation fetch deals and finalize with what is known.
                    fallback = Position(position_id=pid, symbol=trade["symbol"], side=Side(trade["side"]), volume=trade["volume"],
                                        open_price=trade["entry_price"], current_price=trade["entry_price"])
                    await self._finalize_trade(fallback, self._close_reasons.get(pid, "broker_closed"), closed_at=utcnow())

        # A pending close whose position already vanished should resolve immediately rather than wait for a second miss.
        for pid in list(self._pending_close):
            if pid not in incoming and pid in self._last_known:
                await self._finalize_trade(self._last_known[pid], self._close_reasons.get(pid, "manual"), closed_at=utcnow())

    async def _finalize_trade(self, pos: Position, reason: str, closed_at: datetime | None = None) -> None:
        async with self._finalize_lock:
            await self._finalize_trade_locked(pos, reason, closed_at)

    async def _finalize_trade_locked(self, pos: Position, reason: str, closed_at: datetime | None = None) -> None:
        trade = self.db.get_trade_by_position(pos.position_id)
        if trade is None or trade["status"] != "open":
            self._pending_close.discard(pos.position_id)
            self._positions.pop(pos.position_id, None)
            return
        pnl: float | None = None
        commission = 0.0
        swap = 0.0
        source = "last_snapshot"
        if self.connector is not None:
            for _ in range(3):
                try:
                    history = await self.connector.get_position_pnl(pos.position_id)
                except Exception:
                    history = None
                if history is not None:
                    gross, commission, swap = history
                    pnl = gross + commission + swap
                    source = "broker_deals"
                    break
                await asyncio.sleep(0.25)
        last = self._last_known.get(pos.position_id) or pos
        if pnl is None:
            pnl = float(last.profit)
        exit_price = float(last.current_price) if last.current_price else float(trade["entry_price"])
        self.db.close_trade(int(trade["id"]), exit_price, pnl, reason, source, commission, swap)
        updates: list[dict[str, Any]] = []
        try:
            updates = self.learner.on_trade_closed(trade, pnl, float(trade.get("risk_amount", 0.0) or 0.0))
        except Exception as exc:
            log.exception("Learner update failed")
            self.db.append_event("learning_error", {"trade_id": trade["id"], "error": str(exc)})
        self.db.append_trade_event(int(trade["id"]), "closed", {
            "reason": reason, "exit_price": exit_price, "pnl": round(pnl, 2), "pnl_source": source,
            "commission": round(commission, 2), "swap": round(swap, 2), "closed_at": iso(closed_at),
        })
        self.db.append_event("trade_closed", {
            "trade_id": trade["id"], "position_id": pos.position_id, "symbol": trade["symbol"], "side": trade["side"],
            "pnl": round(pnl, 2), "reason": reason, "pnl_source": source,
            "learning_updates": updates, "closed_at": iso(closed_at),
        }, trade_id=int(trade["id"]), account_id=1)
        self._positions.pop(pos.position_id, None)
        self._pending_close.discard(pos.position_id)
        self._pending_partial.discard(pos.position_id)
        self._missing.pop(pos.position_id, None)
        self._cooldowns[trade["symbol"]] = self._now_epoch() + float(self.config.cooldown_seconds)

    async def disconnect_account(self) -> dict[str, Any]:
        if self.armed:
            await self.arm(False, flatten=False)
        await self._cancel_connect_task()
        await self._disconnect_connector()
        self.account_status = "disconnected"
        self.account_status_detail = "Disconnected by user. Trade memory was preserved."
        self.account = None
        self._positions.clear()
        self._last_known.clear()
        self._missing.clear()
        self._pending_close.clear()
        self._pending_partial.clear()
        self._pending_modify.clear()
        self._pending_symbols.clear()
        self._unknown_orders.clear()
        self._signals.clear()
        self.db.upsert_account(status="disconnected", status_detail=self.account_status_detail)
        self.db.append_event("account_disconnected", {"memory_preserved": True})
        return self._account_public()

    async def close_position(self, position_id: str, reason: str = "manual") -> dict[str, Any]:
        if self.account_status != "connected":
            return {"ok": False, "error": "Broker account is not connected"}
        return await self._close_position(position_id, reason, comment="Kestrel manual")

    # ------------------------------------------------------------------ helpers
    def _now_epoch(self) -> float:
        return time.time()

    def _prune_trade_times(self, now: datetime) -> None:
        cutoff = now - timedelta(hours=1)
        while self._trade_times and self._trade_times[0] < cutoff:
            self._trade_times.popleft()

    def state_label(self) -> str:
        if self.account_status == "connecting":
            return "SYNCING"
        if self.account_status == "error":
            return "CONNECTION ERROR"
        if self.account_status != "connected" or self.account is None:
            return "UNPAIRED"
        if self._daily_halted():
            return "RISK LATCH"
        if self.armed:
            return "LIVE · ARMED"
        return "CONNECTED · STANDBY"

    def _latency_stats(self) -> dict[str, Any]:
        cycles = list(self._latency)
        execs = list(self._exec_latency)
        budget = self.config.target_cycle_ms
        within = sum(1 for v in cycles if v <= budget)
        return {
            "budget_ms": budget,
            "cycle_last_ms": round(cycles[-1], 3) if cycles else 0.0,
            "cycle_p50_ms": round(_percentile(cycles, 50), 3),
            "cycle_p95_ms": round(_percentile(cycles, 95), 3),
            "cycle_p99_ms": round(_percentile(cycles, 99), 3),
            "cycle_avg_ms": round(_mean(cycles), 3),
            "cycle_max_ms": round(max(cycles), 3) if cycles else 0.0,
            "cycle_samples": len(cycles),
            "within_budget_pct": round(within / len(cycles) * 100.0, 2) if cycles else 100.0,
            "exec_p50_ms": round(_percentile(execs, 50), 1),
            "exec_p95_ms": round(_percentile(execs, 95), 1),
            "exec_samples": len(execs),
            "scope_note": "Cycle time is in-process decision time; exec time is broker/cloud round-trip. Both are measured, never assumed.",
        }

    def _account_public(self) -> dict[str, Any]:
        acc = self.account
        db_account = self.db.get_account() or {}
        daily_pnl = (acc.equity - self._day_start_equity) if (acc and self._day_start_equity > 0) else 0.0
        daily_pct = (daily_pnl / self._day_start_equity * 100.0) if self._day_start_equity > 0 else 0.0
        return {
            "paired": db_account.get("login") is not None,
            "provider_id": db_account.get("provider_id", ""),
            "provider_name": db_account.get("provider_name", ""),
            "login": db_account.get("login", ""),
            "server": db_account.get("server", ""),
            "broker": acc.broker if acc else db_account.get("broker_name", ""),
            "currency": acc.currency if acc else db_account.get("currency", "USD"),
            "account_type": acc.account_type if acc else db_account.get("account_type", "UNKNOWN"),
            "leverage": acc.leverage if acc else db_account.get("leverage", 0),
            "balance": round(acc.balance, 2) if acc else 0.0,
            "equity": round(acc.equity, 2) if acc else 0.0,
            "margin": round(acc.margin, 2) if acc else 0.0,
            "free_margin": round(acc.free_margin, 2) if acc else 0.0,
            "margin_level": round(acc.margin_level, 2) if acc else 0.0,
            "trade_allowed": bool(acc.trade_allowed) if acc else False,
            "connected": bool(acc.connected) if acc else False,
            "status": self.account_status,
            "status_detail": self.account_status_detail,
            "armed": self.armed,
            "state": self.state_label(),
            "day_start_equity": round(self._day_start_equity, 2),
            "daily_pnl": round(daily_pnl, 2),
            "daily_pnl_pct": round(daily_pct, 2),
            "daily_loss_limit_pct": self.config.max_daily_loss_pct,
            "daily_halted": self._daily_halted(),
        }

    def _agent_cards(self) -> list[dict[str, Any]]:
        focus = self._active_symbols[0] if self._active_symbols else (self.config.symbols[0] if self.config.symbols else "")
        decision = self._signals.get(focus)
        opinions = {o.agent: o for o in decision.opinions} if decision else {}
        stats_rows = self.db.agent_stat_rows()
        latency = self._latency_stats()
        cards: list[dict[str, Any]] = []
        for item in AGENT_CATALOG:
            aid = item["id"]
            weight = self.db.agent_weight(aid, focus) if focus else 1.0
            agent_rows = [r for r in stats_rows if r["agent"] == aid]
            wins = sum(int(r["wins"]) for r in agent_rows)
            losses = sum(int(r["losses"]) for r in agent_rows)
            pnl = sum(float(r["pnl"]) for r in agent_rows)
            accuracy = round(wins / (wins + losses) * 100.0, 1) if (wins + losses) else 0.0
            card: dict[str, Any] = {
                "id": aid,
                "callsign": item["callsign"],
                "name": item["name"],
                "role": item["role"],
                "focus_symbol": focus,
                "weight": round(weight, 3),
                "wins": wins,
                "losses": losses,
                "accuracy": accuracy,
                "pnl": round(pnl, 2),
                "signal": "standby",
                "direction": 0,
                "confidence": 0.0,
                "rationale": "Waiting for live tape",
                "horizon_seconds": 0.0,
            }
            if aid in VOTING_AGENTS:
                op = opinions.get(aid)
                if op:
                    card.update({
                        "signal": "long" if op.direction > 0 else ("short" if op.direction < 0 else "neutral"),
                        "direction": op.direction,
                        "confidence": round(op.confidence, 3),
                        "rationale": op.rationale,
                        "horizon_seconds": op.horizon_seconds,
                        "features": op.features,
                    })
                else:
                    card["rationale"] = "Building the first live window"
            elif aid == "risk":
                card.update({
                    "signal": "guarding" if self.account_status == "connected" else "standby",
                    "confidence": 1.0 if self.account_status == "connected" else 0.0,
                    "rationale": self._last_risk_reason or "Hard limits loaded: risk, spread, cooldown, daily loss, margin.",
                })
            elif aid == "execution":
                card.update({
                    "signal": "ready" if self.account_status == "connected" else "standby",
                    "confidence": 1.0 if self.account_status == "connected" else 0.0,
                    "rationale": f"{self._last_order_message} · in-process p95 {latency['cycle_p95_ms']} ms · broker round-trip p50 {latency['exec_p50_ms']} ms",
                })
            elif aid == "memory":
                ledger = self.db.ledger_summary()
                card.update({
                    "signal": "remembering",
                    "confidence": 1.0,
                    "rationale": f"{ledger['trades']} trades · {ledger['learning_events']} weight updates · append-only, no delete path",
                })
            elif aid == "coordinator":
                if decision:
                    card.update({
                        "signal": "long" if decision.direction > 0 and decision.tradeable else ("short" if decision.direction < 0 and decision.tradeable else "holding"),
                        "direction": decision.direction if decision.tradeable else 0,
                        "confidence": round(decision.consensus, 3),
                        "rationale": f"{decision.reason} · {decision.agreeing}/{decision.active} agents agree · {decision.regime} regime",
                    })
                else:
                    card["rationale"] = "Waiting for agent opinions"
                card["weight"] = 1.0
                card["accuracy"] = accuracy
            cards.append(card)
        return cards

    def snapshot(self) -> dict[str, Any]:
        account = self._account_public()
        stats = self.db.trade_stats()
        ledger = self.db.ledger_summary()
        signals_payload = []
        for sym in self._active_symbols:
            d = self._signals.get(sym)
            if d:
                item = d.to_dict()
                item["votes"] = item.pop("opinions")
                signals_payload.append(item)
        positions = [p.to_dict() for p in self._positions.values()]
        last_cycle = dict(self._last_cycle)
        return {
            "server_time": iso(),
            "version": self.settings.version,
            "mode": "LIVE_ONLY",
            "state": self.state_label(),
            "account": account,
            "desk": {
                "target_cycle_ms": self.config.target_cycle_ms,
                "ticks_processed": self._ticks_processed,
                "ticks_dropped": self._ticks_dropped,
                "queue_depth": self._queue.qsize(),
                "pending_symbols": sorted(self._pending_symbols),
                "active_symbols": self._active_symbols,
                "symbol_map": self._symbol_map,
                "unknown_orders": len(self._unknown_orders),
                "connector_error": self.connector_error,
            },
            "latency": self._latency_stats(),
            "stats": stats,
            "positions": positions,
            "signals": signals_payload,
            "last_cycle": last_cycle,
            "agents": self._agent_cards(),
            "strategies": self.db.list_strategies(),
            "events": self.db.list_events(60),
            "ledger": ledger,
            "config": self.config.model_dump(),
            "equity_curve": self.db.equity_curve(160),
            "learning_events": self.db.learning_events(30),
            "providers": PROVIDERS,
        }
