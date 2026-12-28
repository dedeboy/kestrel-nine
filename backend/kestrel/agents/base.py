from __future__ import annotations

from abc import ABC, abstractmethod

from ..engine.market import MarketContext
from ..models import AgentOpinion

AGENT_CATALOG: list[dict[str, str]] = [
    {"id": "trend", "callsign": "K1 · VECTOR", "name": "Trend", "role": "Directional structure and slope"},
    {"id": "momentum", "callsign": "K2 · SURGE", "name": "Momentum", "role": "Micro-impulse acceleration"},
    {"id": "reversion", "callsign": "K3 · TIDE", "name": "Mean Reversion", "role": "Stretch back to equilibrium"},
    {"id": "breakout", "callsign": "K4 · LANCE", "name": "Breakout", "role": "Range expansion and new extremes"},
    {"id": "orderflow", "callsign": "K5 · PULSE", "name": "Order Flow", "role": "Tick imbalance and pressure"},
    {"id": "risk", "callsign": "K6 · SENTINEL", "name": "Risk", "role": "Veto, sizing, loss limits"},
    {"id": "execution", "callsign": "K7 · TALON", "name": "Execution", "role": "Live routing and protection"},
    {"id": "memory", "callsign": "K8 · ARCHIVIST", "name": "Memory & Learning", "role": "Permanent ledger and weight updates"},
    {"id": "coordinator", "callsign": "K9 · CONDUCTOR", "name": "Coordinator", "role": "Consensus, conflict, final call"},
]

CALLSIGN = {item["id"]: item["callsign"] for item in AGENT_CATALOG}
VOTING_AGENTS = ["trend", "momentum", "reversion", "breakout", "orderflow"]


class SignalAgent(ABC):
    agent_id: str

    @property
    def callsign(self) -> str:
        return CALLSIGN[self.agent_id]

    @abstractmethod
    def evaluate(self, ctx: MarketContext) -> AgentOpinion:
        ...
