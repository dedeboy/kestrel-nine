from __future__ import annotations

from dataclasses import asdict, dataclass, field
from datetime import UTC, datetime
from enum import Enum
from typing import Any


def utcnow() -> datetime:
    return datetime.now(UTC)


def iso(value: datetime | None = None) -> str:
    return (value or utcnow()).isoformat()


class Side(str, Enum):
    BUY = "BUY"
    SELL = "SELL"

    @property
    def direction(self) -> int:
        return 1 if self is Side.BUY else -1

    @property
    def opposite(self) -> Side:
        return Side.SELL if self is Side.BUY else Side.BUY


@dataclass(slots=True)
class Tick:
    symbol: str
    bid: float
    ask: float
    ts: datetime = field(default_factory=utcnow)

    @property
    def mid(self) -> float:
        return (self.bid + self.ask) / 2.0

    @property
    def spread(self) -> float:
        return max(0.0, self.ask - self.bid)


@dataclass(slots=True)
class SymbolSpec:
    symbol: str
    tick_size: float = 0.01
    min_volume: float = 0.01
    max_volume: float = 100.0
    volume_step: float = 0.01
    contract_size: float = 1.0
    trade_mode: str = "SYMBOL_TRADE_MODE_FULL"
    execution_mode: str = "SYMBOL_TRADE_EXECUTION_MARKET"


@dataclass(slots=True)
class AccountInfo:
    login: str = ""
    broker: str = ""
    server: str = ""
    currency: str = "USD"
    balance: float = 0.0
    equity: float = 0.0
    margin: float = 0.0
    free_margin: float = 0.0
    leverage: float = 0.0
    margin_level: float = 0.0
    trade_allowed: bool = False
    account_type: str = "UNKNOWN"
    connected: bool = False

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(slots=True)
class Position:
    position_id: str
    symbol: str
    side: Side
    volume: float
    open_price: float
    current_price: float
    stop_loss: float | None = None
    take_profit: float | None = None
    unrealized_pnl: float = 0.0
    realized_pnl: float = 0.0
    swap: float = 0.0
    profit: float = 0.0
    opened_at: datetime = field(default_factory=utcnow)
    comment: str = ""
    client_id: str = ""
    pending_close: bool = False
    pending_modify: bool = False
    initial_stop: float | None = None
    peak_price: float | None = None
    partial_done: bool = False

    @property
    def total_pnl(self) -> float:
        return self.profit

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.position_id,
            "symbol": self.symbol,
            "side": self.side.value,
            "volume": self.volume,
            "open_price": self.open_price,
            "current_price": self.current_price,
            "stop_loss": self.stop_loss,
            "take_profit": self.take_profit,
            "unrealized_pnl": round(self.unrealized_pnl, 2),
            "realized_pnl": round(self.realized_pnl, 2),
            "swap": round(self.swap, 2),
            "profit": round(self.profit, 2),
            "opened_at": iso(self.opened_at),
            "comment": self.comment,
            "client_id": self.client_id,
            "partial_done": self.partial_done,
        }


@dataclass(slots=True)
class OrderResult:
    ok: bool
    position_id: str = ""
    order_id: str = ""
    message: str = ""
    code: str = ""
    raw: dict[str, Any] = field(default_factory=dict)


@dataclass(slots=True)
class AgentOpinion:
    agent: str
    callsign: str
    direction: int
    confidence: float
    horizon_seconds: float
    rationale: str
    features: dict[str, float] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(slots=True)
class ConsensusDecision:
    symbol: str
    direction: int
    side: Side | None
    score: float
    consensus: float
    agreeing: int
    active: int
    tradeable: bool
    reason: str
    opinions: list[AgentOpinion]
    regime: str
    projected_move: float = 0.0
    spread: float = 0.0
    cost_buffer: float = 0.0
    target_r_multiple: float = 1.25

    def to_dict(self) -> dict[str, Any]:
        return {
            "symbol": self.symbol,
            "direction": self.direction,
            "side": self.side.value if self.side else None,
            "score": round(self.score, 4),
            "consensus": round(self.consensus, 4),
            "agreeing": self.agreeing,
            "active": self.active,
            "tradeable": self.tradeable,
            "reason": self.reason,
            "regime": self.regime,
            "projected_move": self.projected_move,
            "spread": self.spread,
            "cost_buffer": self.cost_buffer,
            "target_r_multiple": self.target_r_multiple,
            "opinions": [o.to_dict() for o in self.opinions],
        }


@dataclass(slots=True)
class TradePlan:
    symbol: str
    side: Side
    volume: float
    entry: float
    stop_loss: float
    take_profit: float
    risk_amount: float
    strategy: str
    strategy_version: int
    decision: ConsensusDecision
    client_id: str


@dataclass(slots=True)
class RiskVerdict:
    allowed: bool
    reason: str
    volume: float = 0.0
    risk_amount: float = 0.0
    stop_loss: float = 0.0
    take_profit: float = 0.0
