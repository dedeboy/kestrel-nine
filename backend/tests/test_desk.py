from __future__ import annotations

import asyncio
from datetime import UTC, datetime

import pytest

from kestrel.config import DeskSettings
from kestrel.db import Database
from kestrel.engine.desk import TradingDesk
from kestrel.models import Tick
from kestrel.schemas import ConnectRequest, SettingsPatch
from kestrel.security import SecretBox

from .fakes import FakeBroker


async def wait_until(predicate, timeout=3.0):
    deadline = asyncio.get_running_loop().time() + timeout
    while asyncio.get_running_loop().time() < deadline:
        if predicate():
            return True
        await asyncio.sleep(0.01)
    return False


def make_desk(tmp_path):
    settings = DeskSettings(api_key="test-desk-key-123", data_dir=tmp_path)
    db = Database(tmp_path / "desk.sqlite3")
    box = SecretBox(tmp_path)
    fake = FakeBroker()
    desk = TradingDesk(settings, db, box, connector=fake)
    return desk, db, fake


async def connect(desk):
    req = ConnectRequest(provider_id="icmarkets", provider_name="IC Markets", login="12345678",
                         password="broker-password", server="Fake-Live-01")
    result = await desk.connect_account(req, wait_timeout=2.0)
    assert result["status"] == "connected", result


async def feed_trend(desk, fake, n, start, step, amount=None, spread=0.03):
    amount = n if amount is None else amount
    t0 = datetime.now(UTC)
    for i in range(amount):
        price = start + (n - amount + i) * step + (0.03 if i % 3 == 0 else (-0.02 if i % 3 == 1 else 0.01))
        fake.push_price("XAUUSD", price - spread / 2, price + spread / 2)
        tick = Tick("XAUUSD", price - spread / 2, price + spread / 2, t0)
        await desk.process_tick(tick)
        await asyncio.sleep(0.002)


@pytest.mark.asyncio
async def test_full_live_flow_entry_partial_close_and_learning(tmp_path):
    desk, db, fake = make_desk(tmp_path)
    await desk.start(auto_connect=False)
    try:
        await connect(desk)
        assert desk.state_label() == "CONNECTED · STANDBY"
        await feed_trend(desk, fake, 60, 2000.0, 0.12)
        decision = desk._signals.get("XAUUSD")
        assert decision is not None and decision.tradeable
        assert db.open_trades() == []

        await desk.arm(True)
        await feed_trend(desk, fake, 90, 2000.0, 0.12, amount=30)
        assert await wait_until(lambda: len(db.open_trades()) == 1), desk.snapshot()["events"][-5:]
        trade = db.open_trades()[0]
        pos_id = trade["broker_position_id"]
        assert trade["side"] == "BUY"
        assert trade["risk_amount"] > 0
        assert len(db.list_trades()[0]["votes"]) == 5
        assert fake.positions[pos_id].stop_loss is not None
        assert await wait_until(lambda: pos_id in desk._positions)

        # A favorable move should tighten the stop via the trailing stop-loss and record the peak.
        last_mid = 2000 + 89 * 0.12
        fake.push_price("XAUUSD", last_mid + 1.8 - 0.015, last_mid + 1.8 + 0.015)
        await desk.process_tick(Tick("XAUUSD", last_mid + 1.8 - 0.015, last_mid + 1.8 + 0.015))
        assert await wait_until(lambda: (db.get_trade_by_position(pos_id) or {}).get("stop_loss", 0) > trade["entry_price"])
        managed = db.get_trade_by_position(pos_id)
        assert managed["initial_stop"] == trade["initial_stop"]
        assert managed["stop_loss"] is not None and managed["stop_loss"] > trade["entry_price"]
        assert managed["peak_favorable"] > 0

        snapshot = desk.snapshot()
        assert snapshot["state"] in ("LIVE · ARMED", "RISK LATCH")
        assert snapshot["account"]["equity"] == 10000.0
        assert snapshot["latency"]["budget_ms"] == 9.0
        assert snapshot["latency"]["cycle_samples"] > 0
        assert snapshot["mode"] == "LIVE_ONLY"
        assert len(snapshot["agents"]) == 9

        closed = await desk.close_position(pos_id, "manual_test")
        assert closed["ok"] is True, closed
        assert await wait_until(lambda: len(db.open_trades()) == 0)
        done = db.list_trades()[0]
        assert done["status"] == "closed"
        assert done["pnl"] > 0
        assert done["close_reason"] == "manual_test"
        assert done["pnl_source"] == "broker_deals"
        assert db.ledger_summary()["learning_events"] >= 4
        assert db.agent_weight("trend", "XAUUSD") > 1.0
        assert db.agent_weight("reversion", "XAUUSD") <= 1.0
        assert desk.snapshot()["stats"]["total_pnl"] > 0
        # Memory survives disarm, disconnect and a fresh desk instance on the same DB.
        await desk.arm(False)
        await desk.disconnect_account()
        await desk.stop()
        db.close()

        db2 = Database(tmp_path / "desk.sqlite3")
        assert db2.trade_stats()["total_trades"] == 1
        assert db2.ledger_summary()["append_only"] is True
        assert len(db2.learning_events()) >= 4
        assert db2.agent_weight("trend", "XAUUSD") > 1.0
        db2.close()
    finally:
        if desk._running:
            await desk.stop()
        try:
            db.close()
        except Exception:
            pass


@pytest.mark.asyncio
async def test_broker_rejection_releases_symbol_and_is_audited(tmp_path):
    desk, db, fake = make_desk(tmp_path)
    await desk.start(auto_connect=False)
    try:
        await connect(desk)
        await feed_trend(desk, fake, 55, 2000.0, 0.12)
        await desk.arm(True)
        fake.reject_next = True
        await feed_trend(desk, fake, 80, 2000.0, 0.12, amount=25)
        assert await wait_until(lambda: any(e["type"] == "order_rejected" for e in db.list_events(100)))
        assert db.open_trades() == []
        assert "XAUUSD" not in desk._pending_symbols
        assert await wait_until(lambda: "XAUUSD" in desk._cooldowns)
        assert db.open_trades() == []
    finally:
        await desk.stop()
        db.close()


@pytest.mark.asyncio
async def test_removing_symbol_keeps_open_trade_managed_but_blocks_new_entries(tmp_path):
    desk, db, fake = make_desk(tmp_path)
    await desk.start(auto_connect=False)
    try:
        await connect(desk)
        await feed_trend(desk, fake, 60, 2000.0, 0.12)
        await desk.arm(True)
        await feed_trend(desk, fake, 90, 2000.0, 0.12, amount=30)
        assert await wait_until(lambda: len(db.open_trades()) == 1)
        await desk.update_config(SettingsPatch(symbols=["BTCUSD"]))
        assert "XAUUSD" in desk._active_symbols
        assert "XAUUSD" in desk._specs
        assert "XAUUSD" not in desk._configured_symbols
        assert "BTCUSD" in desk._configured_symbols
    finally:
        await desk.stop()
        db.close()


@pytest.mark.asyncio
async def test_bad_server_reports_error_and_never_fakes_connection(tmp_path):
    desk, db, fake = make_desk(tmp_path)
    await desk.start(auto_connect=False)
    try:
        req = ConnectRequest(provider_id="icmarkets", provider_name="IC Markets", login="12345678",
                             password="pw", server="BAD")
        result = await desk.connect_account(req, wait_timeout=1.0)
        assert result["status"] == "error"
        assert result["connected"] is False
        assert "refused" in result["detail"].lower()
        assert db.get_account()["status"] == "error"
        assert desk.armed is False
        snap = desk.snapshot()
        assert snap["state"] == "CONNECTION ERROR"
        assert snap["positions"] == []
    finally:
        await desk.stop()
        db.close()
