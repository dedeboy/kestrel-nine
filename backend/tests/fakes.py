from __future__ import annotations

from datetime import UTC, datetime

from kestrel.brokers.base import BrokerConnector, BrokerError
from kestrel.models import AccountInfo, OrderResult, Position, Side, SymbolSpec, Tick

SPECS = {
    "XAUUSD": SymbolSpec("XAUUSD", 0.01, 0.01, 100, 0.01, 100),
    "XAGUSD": SymbolSpec("XAGUSD", 0.001, 0.01, 100, 0.01, 5000),
    "BTCUSD": SymbolSpec("BTCUSD", 0.01, 0.01, 100, 0.01, 1),
    "ETHUSD": SymbolSpec("ETHUSD", 0.01, 0.01, 100, 0.01, 1),
    "SOLUSD": SymbolSpec("SOLUSD", 0.01, 0.01, 100, 0.01, 1),
    "EURUSD": SymbolSpec("EURUSD", 0.00001, 0.01, 100, 0.01, 100000),
    "GBPUSD": SymbolSpec("GBPUSD", 0.00001, 0.01, 100, 0.01, 100000),
    "USDJPY": SymbolSpec("USDJPY", 0.001, 0.01, 100, 0.01, 100000),
    "AUDUSD": SymbolSpec("AUDUSD", 0.00001, 0.01, 100, 0.01, 100000),
    "USDCAD": SymbolSpec("USDCAD", 0.00001, 0.01, 100, 0.01, 100000),
    "NZDUSD": SymbolSpec("NZDUSD", 0.00001, 0.01, 100, 0.01, 100000),
    "USDCHF": SymbolSpec("USDCHF", 0.00001, 0.01, 100, 0.01, 100000),
}


class FakeBroker(BrokerConnector):
    """Deterministic test double. It is never wired into the production factory."""

    def __init__(self, symbols: dict[str, SymbolSpec] | None = None) -> None:
        super().__init__()
        self.specs = symbols or dict(SPECS)
        self.connected = False
        self.subscribed: list[str] = []
        self.positions: dict[str, Position] = {}
        self.deals: dict[str, tuple[float, float, float]] = {}
        self.partial: dict[str, float] = {}
        self.prices: dict[str, tuple[float, float]] = {}
        self._next_id = 1000
        self.fail_connect = False
        self.reject_next = False
        self.connect_calls = 0
        self.account = AccountInfo(
            login="12345678", broker="Fake Live Broker", server="Fake-Live-01", currency="USD",
            balance=10000.0, equity=10000.0, margin=0.0, free_margin=10000.0, leverage=500.0,
            trade_allowed=True, account_type="REAL", connected=True,
        )

    async def connect(self, login: str, password: str, server: str, *, provider_name: str = "") -> str:
        self.connect_calls += 1
        if self.fail_connect or server == "BAD":
            raise BrokerError("test broker refused connection", "CONNECT_FAILED")
        self.connected = True
        self.account.login = login
        self.account.server = server
        return "fake-account-1"

    async def disconnect(self) -> None:
        self.connected = False

    async def get_account_info(self) -> AccountInfo:
        if not self.connected:
            raise BrokerError("not connected", "NOT_CONNECTED")
        return self.account

    async def get_positions(self) -> list[Position]:
        return list(self.positions.values())

    async def list_symbol_names(self) -> list[str]:
        return list(self.specs.keys())

    async def get_symbol_specs(self, symbols: list[str]) -> dict[str, SymbolSpec]:
        return {s: self.specs[s] for s in symbols if s in self.specs}

    async def subscribe_symbols(self, symbols: list[str]) -> None:
        self.subscribed = list(symbols)

    async def place_market_order(self, symbol: str, side: Side, volume: float, stop_loss: float,
                                 take_profit: float, client_id: str, comment: str = "",
                                 slippage: int | None = None) -> OrderResult:
        if not self.connected:
            raise BrokerError("not connected", "NOT_CONNECTED")
        if self.reject_next:
            self.reject_next = False
            return OrderResult(ok=False, message="Rejected by test broker", code="TRADE_RETCODE_REJECT")
        spec = self.specs[symbol]
        bid, ask = self.prices.get(symbol, (2000.0, 2000.03))
        entry = ask if side is Side.BUY else bid
        self._next_id += 1
        pid = str(self._next_id)
        self.positions[pid] = Position(
            position_id=pid, symbol=symbol, side=side, volume=volume, open_price=entry,
            current_price=entry, stop_loss=stop_loss, take_profit=take_profit, client_id=client_id,
            opened_at=datetime.now(UTC), initial_stop=stop_loss,
        )
        _ = spec, comment, slippage
        return OrderResult(ok=True, position_id=pid, order_id=str(self._next_id + 100000), message="Done", code="TRADE_RETCODE_DONE")

    async def modify_position(self, position_id: str, stop_loss: float | None = None,
                              take_profit: float | None = None) -> OrderResult:
        pos = self.positions.get(position_id)
        if pos is None:
            return OrderResult(ok=False, message="Position not found", code="NOT_FOUND")
        if stop_loss is not None:
            pos.stop_loss = stop_loss
        if take_profit is not None:
            pos.take_profit = take_profit
        return OrderResult(ok=True, position_id=position_id, message="Modified", code="TRADE_RETCODE_DONE")

    def _pnl(self, pos: Position) -> float:
        bid, ask = self.prices.get(pos.symbol, (pos.open_price, pos.open_price))
        exit_price = bid if pos.side is Side.BUY else ask
        return (exit_price - pos.open_price) * pos.side.direction * self.specs[pos.symbol].contract_size * pos.volume

    async def close_position(self, position_id: str, comment: str = "") -> OrderResult:
        pos = self.positions.pop(position_id, None)
        if pos is None:
            return OrderResult(ok=False, message="Position not found", code="NOT_FOUND")
        gross = self._pnl(pos) + self.partial.pop(position_id, 0.0)
        self.deals[position_id] = (gross, 0.0, 0.0)
        return OrderResult(ok=True, position_id=position_id, message="Closed", code="TRADE_RETCODE_DONE")

    async def close_position_partial(self, position_id: str, volume: float) -> OrderResult:
        pos = self.positions.get(position_id)
        if pos is None or volume >= pos.volume:
            return OrderResult(ok=False, message="Invalid partial volume", code="INVALID_VOLUME")
        full_pnl = self._pnl(pos)
        part_pnl = full_pnl * (volume / pos.volume)
        self.partial[position_id] = self.partial.get(position_id, 0.0) + part_pnl
        pos.volume -= volume
        return OrderResult(ok=True, position_id=position_id, message="Partially closed", code="TRADE_RETCODE_DONE_PARTIAL")

    async def get_position_pnl(self, position_id: str) -> tuple[float, float, float] | None:
        return self.deals.get(position_id)

    def push_price(self, symbol: str, bid: float, ask: float) -> None:
        self.prices[symbol] = (bid, ask)
        for pos in self.positions.values():
            if pos.symbol == symbol:
                pos.current_price = ask if pos.side is Side.BUY else bid
                pos.unrealized_pnl = self._pnl(pos)
                pos.profit = pos.unrealized_pnl + self.partial.get(pos.position_id, 0.0)

    def push_tick(self, symbol: str, mid: float, spread: float = 0.03, ts: datetime | None = None) -> Tick:
        tick = Tick(symbol=symbol, bid=mid - spread / 2.0, ask=mid + spread / 2.0, ts=ts or datetime.now(UTC))
        self.push_price(symbol, tick.bid, tick.ask)
        if self._tick_handler is not None:
            self._tick_handler(tick)
        return tick
