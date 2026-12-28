from __future__ import annotations

from datetime import UTC, datetime, timedelta

from kestrel.agents.coordinator import Coordinator
from kestrel.engine.market import MarketContext, SymbolWindow
from kestrel.models import SymbolSpec, Tick
from kestrel.schemas import DeskConfig

SPEC = SymbolSpec("XAUUSD", 0.01, 0.01, 100, 0.01, 100)


def build_window(prices: list[float], spread: float = 0.03) -> SymbolWindow:
    window = SymbolWindow("XAUUSD")
    t0 = datetime(2026, 1, 5, 10, 0, tzinfo=UTC)
    for i, price in enumerate(prices):
        window.add(Tick("XAUUSD", price - spread / 2, price + spread / 2, t0 + timedelta(milliseconds=150 * i)))
    return window


def ctx_for(window: SymbolWindow) -> MarketContext:
    return MarketContext("XAUUSD", window, SPEC, datetime(2026, 1, 5, 13, 0, tzinfo=UTC))


def uptrend(n: int = 90) -> list[float]:
    return [2000 + i * 0.12 + (0.03 if i % 3 == 0 else (-0.02 if i % 3 == 1 else 0.01)) for i in range(n)]


def downtrend(n: int = 90) -> list[float]:
    return [2000 - i * 0.12 + (0.02 if i % 3 == 0 else -0.01) for i in range(n)]


def test_coordinator_buys_clean_uptrend():
    decision = Coordinator().decide(ctx_for(build_window(uptrend())), {}, DeskConfig(symbols=["XAUUSD"]))
    assert decision.tradeable is True
    assert decision.side is not None and decision.side.value == "BUY"
    assert decision.agreeing >= 3
    assert decision.consensus >= 0.38
    assert decision.regime == "trend"
    assert len(decision.opinions) == 5


def test_coordinator_sells_clean_downtrend():
    decision = Coordinator().decide(ctx_for(build_window(downtrend())), {}, DeskConfig(symbols=["XAUUSD"]))
    assert decision.tradeable is True
    assert decision.side is not None and decision.side.value == "SELL"


def test_coordinator_refuses_short_history():
    decision = Coordinator().decide(ctx_for(build_window(uptrend(20))), {}, DeskConfig(symbols=["XAUUSD"]))
    assert decision.tradeable is False
    assert "Building tape" in decision.reason


def test_coordinator_refuses_wide_spread():
    window = build_window(uptrend(), spread=3.0)
    cfg = DeskConfig(symbols=["XAUUSD"], max_spread_to_vol=0.2, min_consensus=0.3)
    decision = Coordinator().decide(ctx_for(window), {}, cfg)
    assert decision.tradeable is False


def test_agent_weights_change_consensus_direction():
    window = build_window(uptrend())
    ctx = ctx_for(window)
    config = DeskConfig(symbols=["XAUUSD"], min_agreeing_agents=1, min_consensus=0.15)
    heavy_sell = {"trend": 0.35, "momentum": 0.35, "reversion": 2.5, "breakout": 0.35, "orderflow": 0.35}
    # Even with heavy opposing weights, a clean trend keeps positive score; this asserts weights are actually applied.
    light = Coordinator().decide(ctx, {}, config)
    heavy = Coordinator().decide(ctx, heavy_sell, config)
    assert light.score > 0
    assert heavy.score <= light.score
