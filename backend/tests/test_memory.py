from __future__ import annotations

import sqlite3

import pytest

from kestrel.agents.learner import Learner
from kestrel.db import Database
from kestrel.models import AgentOpinion, ConsensusDecision, Side, TradePlan


def trade_plan() -> TradePlan:
    opinions = [
        AgentOpinion("trend", "K1", 1, 0.8, 20, "up", {}),
        AgentOpinion("momentum", "K2", 1, 0.7, 10, "up", {}),
        AgentOpinion("reversion", "K3", -1, 0.4, 15, "down", {}),
        AgentOpinion("breakout", "K4", 1, 0.6, 16, "up", {}),
        AgentOpinion("orderflow", "K5", 1, 0.65, 9, "up", {}),
    ]
    decision = ConsensusDecision(
        symbol="XAUUSD", direction=1, side=Side.BUY, score=0.7, consensus=0.7, agreeing=4, active=5,
        tradeable=True, reason="ok", opinions=opinions, regime="trend",
    )
    return TradePlan("XAUUSD", Side.BUY, 0.1, 2000.0, 1998.0, 2002.5, 20.0, "Kestrel Fusion · XAUUSD", 1, decision, "client-1")


def test_ledger_is_append_only_and_learning_persists(tmp_path):
    db = Database(tmp_path / "desk.sqlite3")
    plan = trade_plan()
    trade_id = db.create_trade(1, plan, "pos-1")
    assert db.get_trade_by_position("pos-1")["status"] == "open"
    before = db.agent_weight("trend", "XAUUSD")
    db.close_trade(trade_id, 2002.0, 20.0, "take_profit")
    trade = db.get_trade(trade_id)
    updates = Learner(db).on_trade_closed(trade, 20.0, 20.0)
    assert len(updates) == 5
    assert db.agent_weight("trend", "XAUUSD") > before
    assert db.agent_weight("reversion", "XAUUSD") < 1.0
    assert db.trade_stats()["wins"] == 1
    assert db.trade_stats()["win_rate"] == 100.0
    assert db.ledger_summary()["learning_events"] == 5
    assert db.ledger_summary()["append_only"] is True
    stats = {r["agent"]: r for r in db.agent_stat_rows()}
    assert stats["trend"]["wins"] == 1 and stats["trend"]["losses"] == 0
    assert stats["reversion"]["wins"] == 0 and stats["reversion"]["losses"] == 1
    assert stats["reversion"]["pnl"] < 0 < stats["trend"]["pnl"]

    with pytest.raises(sqlite3.IntegrityError):
        db._conn.execute("DELETE FROM trades WHERE id = ?", (trade_id,))
    db.append_event("test_event", {"x": 1})
    with pytest.raises(sqlite3.IntegrityError):
        db._conn.execute("DELETE FROM events")
    with pytest.raises(sqlite3.IntegrityError):
        db._conn.execute("UPDATE events SET type = 'tampered'")
    with pytest.raises(sqlite3.IntegrityError):
        db._conn.execute("DELETE FROM learning_events")

    # Reopen the database: nothing disappears across restarts.
    db.close()
    db2 = Database(tmp_path / "desk.sqlite3")
    assert db2.get_trade(trade_id)["status"] == "closed"
    assert db2.trade_stats()["total_pnl"] == 20.0
    assert len(db2.learning_events()) == 5
    exported = db2.export_ledger()
    assert len(exported["trades"]) == 1
    db2.close()


def test_strategy_versions_are_never_overwritten(tmp_path):
    db = Database(tmp_path / "desk.sqlite3")
    for i in range(25):
        db.record_strategy_result("XAUUSD", 1.0 if i % 2 == 0 else -0.5, i % 2 == 0, {"weights": {"trend": 1.0 + i / 100}})
    strategies = db.list_strategies()
    versions = [s["version"] for s in strategies if s["symbol"] == "XAUUSD"]
    assert versions == [2, 1]
    assert strategies[0]["trades"] == 0
    assert strategies[1]["trades"] == 25
    db.close()
