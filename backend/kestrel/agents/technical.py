from __future__ import annotations

import math

from ..engine.market import MarketContext, ema
from ..models import AgentOpinion
from .base import CALLSIGN, SignalAgent


def _clamp(value: float, low: float = 0.0, high: float = 1.0) -> float:
    return max(low, min(high, value))


def _opinion(agent_id: str, direction: int, confidence: float, horizon: float, rationale: str,
             **features: float) -> AgentOpinion:
    return AgentOpinion(
        agent=agent_id,
        callsign=CALLSIGN[agent_id],
        direction=direction,
        confidence=round(_clamp(confidence), 4),
        horizon_seconds=horizon,
        rationale=rationale,
        features={k: round(float(v), 6) for k, v in features.items()},
    )


class TrendAgent(SignalAgent):
    agent_id = "trend"

    def evaluate(self, ctx: MarketContext) -> AgentOpinion:
        w = ctx.window
        mids = w.mids(48)
        if len(mids) < 28:
            return _opinion(self.agent_id, 0, 0.0, 20.0, "Warming up trend window", bars=len(mids))
        fast = ema(mids[-18:], 6)
        slow = ema(mids[-36:], 24)
        diff_bps = (fast - slow) / slow * 10000.0 if slow else 0.0
        sigma = max(w.sigma_bps(28), 0.05)
        z = diff_bps / (sigma * math.sqrt(8.0))
        above = sum(1 for m in mids[-14:] if m > slow)
        consistency = above / 14.0 if diff_bps > 0 else (14 - above) / 14.0
        if abs(z) < 0.38:
            return _opinion(self.agent_id, 0, 0.12, 20.0, "EMAs compressed; no structural edge", z=z, diff_bps=diff_bps)
        direction = 1 if z > 0 else -1
        confidence = _clamp(0.18 + 0.7 * math.tanh(abs(z) / 1.45) * (0.55 + 0.45 * consistency), 0.0, 0.94)
        return _opinion(
            self.agent_id, direction, confidence, 24.0,
            f"{'Bullish' if direction > 0 else 'Bearish'} EMA slope {diff_bps:+.2f} bps, {consistency:.0%} closes aligned",
            z=z, diff_bps=diff_bps, consistency=consistency,
        )


class MomentumAgent(SignalAgent):
    agent_id = "momentum"

    def evaluate(self, ctx: MarketContext) -> AgentOpinion:
        w = ctx.window
        mids = w.mids(30)
        if len(mids) < 14:
            return _opinion(self.agent_id, 0, 0.0, 10.0, "Warming up momentum window", bars=len(mids))
        roc = w.roc_bps(6)
        sigma = max(w.sigma_bps(24), 0.05)
        z = roc / (sigma * math.sqrt(6.0))
        rets = [mids[i] - mids[i - 1] for i in range(max(1, len(mids) - 4), len(mids))]
        sign = 1 if roc > 0 else -1
        same = sum(1 for r in rets if r * sign > 0) / max(1, len(rets))
        if abs(z) < 0.55:
            return _opinion(self.agent_id, 0, 0.15, 10.0, "Impulse inside noise band", z=z, roc_bps=roc)
        confidence = _clamp(0.15 + 0.68 * math.tanh(abs(z) / 1.9) * (0.5 + 0.5 * same), 0.0, 0.92)
        return _opinion(
            self.agent_id, sign, confidence, 12.0,
            f"6-tick impulse {roc:+.2f} bps ({z:+.1f}σ), {same:.0%} of last ticks aligned",
            z=z, roc_bps=roc, same_sign=same,
        )


class MeanReversionAgent(SignalAgent):
    agent_id = "reversion"

    def evaluate(self, ctx: MarketContext) -> AgentOpinion:
        w = ctx.window
        if len(w.ticks) < 32:
            return _opinion(self.agent_id, 0, 0.0, 15.0, "Warming up reversion window", bars=len(w.ticks))
        er = w.efficiency_ratio(32)
        z = w.zscore(30)
        if er > 0.42:
            return _opinion(self.agent_id, 0, 0.1, 15.0, "Trending tape; reversion stands down", z=z, efficiency=er)
        if abs(z) < 1.15:
            return _opinion(self.agent_id, 0, 0.14, 15.0, "Price near equilibrium", z=z, efficiency=er)
        direction = -1 if z > 0 else 1
        confidence = _clamp(0.12 + 0.68 * math.tanh((abs(z) - 0.9) / 1.15) * (0.62 + 0.38 * (1.0 - er / 0.42)), 0.0, 0.9)
        return _opinion(
            self.agent_id, direction, confidence, 18.0,
            f"Stretch {z:+.1f}σ with efficiency {er:.2f}; snap-back {'short' if direction < 0 else 'long'} setup",
            z=z, efficiency=er,
        )


class BreakoutAgent(SignalAgent):
    agent_id = "breakout"

    def evaluate(self, ctx: MarketContext) -> AgentOpinion:
        w = ctx.window
        mids = w.mids(32)
        if len(mids) < 28:
            return _opinion(self.agent_id, 0, 0.0, 20.0, "Warming up breakout window", bars=len(mids))
        prior = mids[-26:-1]
        high = max(prior)
        low = min(prior)
        last = mids[-1]
        atr = max(w.atr(24), w.spread, ctx.spec.tick_size)
        buffer = atr * 0.12
        up_break = last - high
        down_break = low - last
        if up_break > buffer:
            direction, thrust = 1, up_break
        elif down_break > buffer:
            direction, thrust = -1, down_break
        else:
            return _opinion(self.agent_id, 0, 0.16, 20.0, "Inside prior 25-tick range", thrust=0.0, atr=atr)
        vol = w.volatility(24)
        expansion = atr / vol if vol > 0 else 1.0
        confidence = _clamp(0.3 + 0.55 * math.tanh(thrust / (atr * 1.25 + 1e-12)) * (0.75 + 0.25 * min(1.0, expansion)), 0.0, 0.9)
        return _opinion(
            self.agent_id, direction, confidence, 16.0,
            f"{'Upside' if direction > 0 else 'Downside'} range break by {thrust / atr:.2f} ATR",
            thrust_atr=thrust / atr, expansion=expansion,
        )


class OrderFlowAgent(SignalAgent):
    agent_id = "orderflow"

    def evaluate(self, ctx: MarketContext) -> AgentOpinion:
        w = ctx.window
        if len(w.ticks) < 14:
            return _opinion(self.agent_id, 0, 0.0, 8.0, "Warming up order-flow tape", bars=len(w.ticks))
        imbalance = w.tick_imbalance(20)
        if abs(imbalance) < 0.13:
            return _opinion(self.agent_id, 0, 0.16, 8.0, "Two-way tape; no pressure skew", imbalance=imbalance)
        direction = 1 if imbalance > 0 else -1
        vol = max(w.volatility(24), w.spread, ctx.spec.tick_size)
        spread_penalty = min(0.45, w.spread / vol * 0.18)
        confidence = _clamp(0.16 + 0.72 * abs(imbalance) * (1.0 - spread_penalty), 0.0, 0.9)
        return _opinion(
            self.agent_id, direction, confidence, 9.0,
            f"Tick imbalance {imbalance:+.0%} over 20 prints, spread drag {spread_penalty:.0%}",
            imbalance=imbalance, spread_penalty=spread_penalty,
        )


SIGNAL_AGENTS: list[SignalAgent] = [
    TrendAgent(),
    MomentumAgent(),
    MeanReversionAgent(),
    BreakoutAgent(),
    OrderFlowAgent(),
]


def snapshot_agent_descriptions() -> list[dict[str, str]]:
    return list(CALLSIGN.items())
