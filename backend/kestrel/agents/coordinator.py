from __future__ import annotations

from ..engine.market import MarketContext
from ..models import AgentOpinion, ConsensusDecision, Side
from ..schemas import DeskConfig
from .technical import SIGNAL_AGENTS

_REGIME_MULTIPLIER = {
    "trend": {"trend": 1.18, "momentum": 1.15, "breakout": 1.12, "reversion": 0.72, "orderflow": 1.0},
    "range": {"trend": 0.78, "momentum": 0.82, "breakout": 0.8, "reversion": 1.2, "orderflow": 1.08},
    "mixed": {"trend": 1.0, "momentum": 1.0, "breakout": 1.0, "reversion": 1.0, "orderflow": 1.0},
}


class Coordinator:
    """Collects independent agent opinions and turns them into one auditable decision."""

    def __init__(self) -> None:
        self.agents = SIGNAL_AGENTS

    def decide(self, ctx: MarketContext, weights: dict[str, float], config: DeskConfig) -> ConsensusDecision:
        window = ctx.window
        regime = window.regime
        opinions: list[AgentOpinion] = [agent.evaluate(ctx) for agent in self.agents]
        effective: list[tuple[AgentOpinion, float]] = []
        for opinion in opinions:
            base_weight = max(0.35, min(2.5, weights.get(opinion.agent, 1.0)))
            multiplier = _REGIME_MULTIPLIER[regime][opinion.agent]
            score = base_weight * multiplier * opinion.confidence if opinion.direction != 0 else 0.0
            effective.append((opinion, score))

        total = sum(score for _, score in effective)
        signed = sum(score * opinion.direction for opinion, score in effective)
        score = signed / total if total > 0 else 0.0
        consensus = abs(score)
        direction = 1 if score > 0 else (-1 if score < 0 else 0)
        agreeing = sum(1 for opinion, score in effective if score > 0 and opinion.direction == direction)
        active = sum(1 for opinion, _ in effective if opinion.direction != 0)
        side = Side.BUY if direction > 0 else (Side.SELL if direction < 0 else None)

        atr = max(window.atr(24), ctx.spec.tick_size)
        vol = max(window.volatility(30), ctx.spec.tick_size)
        spread = max(ctx.spread, 0.0)
        cost = spread + ctx.spec.tick_size * 2.0
        projected = max(atr * 2.2, vol * 0.75) * (0.55 + 0.9 * consensus)

        tradeable = True
        reason = "Consensus cleared every gate"

        def block(why: str) -> ConsensusDecision:
            return ConsensusDecision(
                symbol=ctx.symbol, direction=direction, side=side, score=score, consensus=consensus,
                agreeing=agreeing, active=active, tradeable=False, reason=why, opinions=opinions,
                regime=regime, projected_move=projected, spread=spread, cost_buffer=cost,
            )

        if len(window.ticks) < 40:
            return block(f"Building tape ({len(window.ticks)}/40 unique prints)")
        if spread <= 0 or window.last is None:
            return block("No live two-sided quote")
        if active < config.min_agreeing_agents:
            return block(f"Only {active} directional agents; need {config.min_agreeing_agents}")
        if agreeing < config.min_agreeing_agents:
            return block(f"Only {agreeing} agents agree; need {config.min_agreeing_agents}")
        if consensus < config.min_consensus or direction == 0:
            return block(f"Consensus {consensus:.0%} below {config.min_consensus:.0%}")
        if vol > 0 and spread / vol > config.max_spread_to_vol:
            return block(f"Spread {spread:.5f} is {spread / vol:.2f}x 30-tick volatility")
        if projected < cost * 1.25:
            return block("Projected move does not cover spread plus slippage")
        opposing = sum(score for opinion, score in effective if score > 0 and opinion.direction == -direction)
        opposition_share = opposing / total if total > 0 else 0.0
        if opposition_share > 0.34 and agreeing < 4:
            return block(f"Strong opposing bloc ({opposition_share:.0%} weighted)")
        if window.session(ctx.now) == "rollover":
            return block("Rollover window: spreads unreliable, standing down")

        return ConsensusDecision(
            symbol=ctx.symbol, direction=direction, side=side, score=score, consensus=consensus,
            agreeing=agreeing, active=active, tradeable=tradeable, reason=reason, opinions=opinions,
            regime=regime, projected_move=projected, spread=spread, cost_buffer=cost,
        )


def describe_agents() -> list[dict]:
    from .base import AGENT_CATALOG

    return AGENT_CATALOG
