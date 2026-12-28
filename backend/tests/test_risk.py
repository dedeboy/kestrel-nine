from __future__ import annotations

from datetime import UTC, datetime, timedelta

from kestrel.agents.coordinator import Coordinator
from kestrel.agents.risk import RiskManager, notional_per_lot, price_value_per_lot, round_volume
from kestrel.engine.market import MarketContext, SymbolWindow
from kestrel.models import AccountInfo, Position, Side, SymbolSpec, Tick
from kestrel.schemas import DeskConfig

SPEC = SymbolSpec("XAUUSD", 0.01, 0.01, 100, 0.01, 100)


def ctx():
    window = SymbolWindow("XAUUSD")
    t0 = datetime(2026, 1, 5, 10, 0, tzinfo=UTC)
    for i in range(90):
        price = 2000 + i * 0.12 + (0.03 if i % 3 == 0 else (-0.02 if i % 3 == 1 else 0.01))
        window.add(Tick("XAUUSD", price - 0.015, price + 0.015, t0 + timedelta(milliseconds=150 * i)))
    return MarketContext("XAUUSD", window, SPEC, datetime(2026, 1, 5, 13, 0, tzinfo=UTC))


def account(**overrides):
    values = dict(login="1", broker="B", server="S", currency="USD", balance=10000, equity=10000, margin=0,
                  free_margin=10000, leverage=500, trade_allowed=True, account_type="REAL", connected=True)
    values.update(overrides)
    return AccountInfo(**values)


def plan_for(acct=None, positions=None, day_start=10000, trades_last_hour=0, cooldown=False, config=None):
    c = ctx()
    cfg = config or DeskConfig(symbols=["XAUUSD"])
    decision = Coordinator().decide(c, {}, cfg)
    return RiskManager().build_plan(
        ctx=c, decision=decision, account=acct or account(), config=cfg, strategy="Kestrel Fusion · XAUUSD",
        strategy_version=1, client_id="K9-XAUUSD-test", open_positions=positions or [],
        day_start_equity=day_start, trades_last_hour=trades_last_hour, in_cooldown=cooldown,
        now=datetime(2026, 1, 5, 13, 0, tzinfo=UTC),
    )


def test_plan_respects_risk_budget_and_protection_side():
    verdict = plan_for()
    assert verdict.allowed is True
    assert verdict.volume >= 0.01
    assert verdict.risk_amount <= 50.0 + 0.01
    assert verdict.stop_loss < 2000 + 90 * 0.12
    assert verdict.take_profit > 2000 + 90 * 0.12


def test_daily_loss_latch_blocks_plan():
    verdict = plan_for(acct=account(equity=9790, free_margin=9790), day_start=10000)
    assert verdict.allowed is False
    assert "Daily loss limit" in verdict.reason


def test_position_caps_block_plan():
    positions = [Position("1", "XAUUSD", Side.BUY, 0.1, 2000, 2000)]
    verdict = plan_for(positions=positions)
    assert verdict.allowed is False
    assert "max positions" in verdict.reason.lower()


def test_hourly_ceiling_blocks_plan():
    verdict = plan_for(trades_last_hour=60)
    assert verdict.allowed is False
    assert "Hourly trade ceiling" in verdict.reason


def test_cooldown_blocks_plan():
    verdict = plan_for(cooldown=True)
    assert verdict.allowed is False
    assert "Cooldown" in verdict.reason


def test_volume_below_broker_minimum_is_refused():
    verdict = plan_for(acct=account(equity=5, balance=5, free_margin=5), day_start=5)
    assert verdict.allowed is False
    assert "minimum volume" in verdict.reason


def test_round_volume_floors_to_step():
    assert round_volume(0.129, SPEC) == 0.12
    assert round_volume(0.009, SPEC) == 0.0


def test_price_value_for_usdquote_and_jpyquote():
    assert price_value_per_lot("XAUUSD", SPEC, 2000, "USD") == 100
    jpy = SymbolSpec("USDJPY", 0.001, 0.01, 100, 0.01, 100000)
    assert abs(price_value_per_lot("USDJPY", jpy, 150.0, "USD") - (100000 / 150.0)) < 1e-6
    assert notional_per_lot("USDJPY", jpy, 150.0, "USD") == 100000
    assert notional_per_lot("XAUUSD", SPEC, 2000.0, "USD") == 200000
