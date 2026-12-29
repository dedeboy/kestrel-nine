from __future__ import annotations

from abc import ABC, abstractmethod
from collections.abc import Callable

from ..models import AccountInfo, OrderResult, Position, Side, SymbolSpec, Tick


class BrokerError(RuntimeError):
    def __init__(self, message: str, code: str = "BROKER_ERROR") -> None:
        super().__init__(message)
        self.code = code


class BrokerNotConfigured(BrokerError):
    def __init__(self, message: str) -> None:
        super().__init__(message, code="NOT_CONFIGURED")


class BrokerConnector(ABC):
    """Live broker boundary. Implementations must never simulate fills."""

    def __init__(self) -> None:
        self._tick_handler: Callable[[Tick], None] | None = None
        self._account_handler: Callable[[AccountInfo], None] | None = None
        self._positions_handler: Callable[[list[Position]], None] | None = None

    def set_handlers(
        self,
        tick_handler: Callable[[Tick], None] | None = None,
        account_handler: Callable[[AccountInfo], None] | None = None,
        positions_handler: Callable[[list[Position]], None] | None = None,
    ) -> None:
        self._tick_handler = tick_handler
        self._account_handler = account_handler
        self._positions_handler = positions_handler

    @abstractmethod
    async def connect(self, login: str, password: str, server: str, *, provider_name: str = "",
                      host: str | None = None) -> str:
        """Connect the live account. Returns the external account id."""

    @abstractmethod
    async def disconnect(self) -> None: ...

    @abstractmethod
    async def get_account_info(self) -> AccountInfo: ...

    @abstractmethod
    async def get_positions(self) -> list[Position]: ...

    @abstractmethod
    async def list_symbol_names(self) -> list[str]: ...

    @abstractmethod
    async def get_symbol_specs(self, symbols: list[str]) -> dict[str, SymbolSpec]: ...

    @abstractmethod
    async def subscribe_symbols(self, symbols: list[str]) -> None: ...

    @abstractmethod
    async def place_market_order(self, symbol: str, side: Side, volume: float, stop_loss: float,
                                 client_id: str, comment: str = "",
                                 slippage: int | None = None) -> OrderResult: ...

    @abstractmethod
    async def modify_position(self, position_id: str, stop_loss: float | None = None,
                              take_profit: float | None = None) -> OrderResult: ...

    @abstractmethod
    async def close_position(self, position_id: str, comment: str = "") -> OrderResult: ...

    @abstractmethod
    async def close_position_partial(self, position_id: str, volume: float) -> OrderResult: ...

    @abstractmethod
    async def get_position_pnl(self, position_id: str) -> tuple[float, float, float] | None:
        """Returns (profit, commission, swap) from broker deals, or None while history is not ready."""
