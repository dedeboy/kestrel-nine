from __future__ import annotations

import json
import math
from typing import Any

from ..db import Database


class Learner:
    """Online weight update with an append-only audit trail. Nothing is ever reset or forgotten."""

    AGENT_ID = "memory"

    def __init__(self, db: Database, eta: float = 0.11) -> None:
        self.db = db
        self.eta = eta

    def on_trade_closed(self, trade: dict[str, Any], pnl: float, risk_amount: float) -> list[dict[str, Any]]:
        symbol = trade["symbol"]
        trade_id = int(trade["id"])
        side = trade["side"]
        direction = 1 if side == "BUY" else -1
        votes_raw = trade.get("votes_json", "[]")
        votes = json.loads(votes_raw) if isinstance(votes_raw, str) else (votes_raw or [])
        r_multiple = pnl / risk_amount if risk_amount > 0 else (1.0 if pnl > 0 else -1.0)
        r_clamped = max(-3.0, min(3.0, r_multiple))
        won = pnl > 0
        updates: list[dict[str, Any]] = []

        for vote in votes:
            agent = vote.get("agent")
            agent_direction = int(vote.get("direction", 0))
            confidence = float(vote.get("confidence", 0.0))
            if not agent or agent_direction == 0 or confidence <= 0:
                continue
            agreed = agent_direction == direction
            outcome = r_clamped if agreed else -r_clamped
            if pnl == 0:
                outcome = -0.05 if agreed else 0.02
            before = self.db.agent_weight(agent, symbol)
            magnitude = min(abs(outcome), 2.5)
            if outcome > 0:
                after = before * math.exp(self.eta * min(outcome, 2.0) * max(0.25, confidence))
            else:
                after = before * math.exp(-self.eta * 0.9 * magnitude * max(0.25, confidence))
            after = max(0.35, min(2.5, after))
            agent_won = won if agreed else (not won if pnl != 0 else False)
            agent_pnl = pnl if agreed else -pnl
            self.db.update_agent_stat(agent, symbol, agent_pnl, agent_won, after)
            note = "agreed" if agreed else "opposed"
            self.db.append_learning_event(trade_id, agent, symbol, round(outcome, 4), around(before), around(after), pnl, note)
            updates.append({
                "agent": agent,
                "outcome": round(outcome, 4),
                "weight_before": around(before),
                "weight_after": around(after),
                "agreed": agreed,
                "vote_direction": agent_direction,
                "confidence": confidence,
            })

        weights = self._weight_snapshot(symbol)
        self.db.record_strategy_result(symbol, pnl, won, new_params={
            "weights": weights,
            "last_outcome_r": round(r_clamped, 4),
            "learning_rate": self.eta,
            "note": "Weights are learned from realized broker P&L; full history stays in the ledger.",
        })
        return updates

    def _weight_snapshot(self, symbol: str) -> dict[str, float]:
        weights = self.db.agent_weights(symbol)
        return {k: around(v) for k, v in sorted(weights.items())}


def around(value: float) -> float:
    return round(float(value), 6)
