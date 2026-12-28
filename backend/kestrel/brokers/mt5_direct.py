from __future__ import annotations

import asyncio
import logging
import time
from datetime import UTC, datetime
from typing import Any

from mt5direct import (
    ConnectionFailed,
    ConnectionLost,
    LoginFailed,
    MT5Client,
    MT5Error,
    ServerNotFound,
    TradeAck,
    TradeResult,
)

from ..models import AccountInfo, OrderResult, Position, Side, SymbolSpec, Tick, utcnow
from .base import BrokerConnector, BrokerError

log = logging.getLogger("kestrel.mt5_direct")

# MT5 trade-server account modes (the web-terminal account record uses the same order).
_ACCOUNT_TYPES = {0: "REAL", 1: "CONTEST", 2: "DEMO"}
_TRADE_MODES = {
    "DISABLED": "SYMBOL_TRADE_MODE_DISABLED",
    "LONGONLY": "SYMBOL_TRADE_MODE_LONGONLY",
    "SHORTONLY": "SYMBOL_TRADE_MODE_SHORTONLY",
    "CLOSEONLY": "SYMBOL_TRADE_MODE_CLOSEONLY",
    "FULL": "SYMBOL_TRADE_MODE_FULL",
}
_SUCCESS_RETCODES = {10008, 10009, 10010}
# Known broker Web Terminal hosts used when the public server-name registry has no entry yet.
_KNOWN_WEB_HOSTS = {
    "Deriv-Demo": "mt5-demo-web.deriv.com",
    "DerivSVG-Server": "mt5-real01-web.deriv.com",
    "DerivSVG-Server-02": "mt5-real02-web.deriv.com",
    "DerivSVG-Server-03": "mt5-real03-web.deriv.com",
}


def _dt(value: Any) -> datetime:
    if isinstance(value, datetime):
        return value if value.tzinfo else value.replace(tzinfo=UTC)
    if isinstance(value, (int, float)):
        try:
            return datetime.fromtimestamp(float(value), tz=UTC)
        except (OverflowError, OSError, ValueError):
            pass
    if isinstance(value, str):
        try:
            parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
            return parsed if parsed.tzinfo else parsed.replace(tzinfo=UTC)
        except ValueError:
            pass
    return utcnow()


def _position_from_mt5(pos: Any) -> Position:
    side = Side.BUY if str(getattr(pos, "type", "BUY")).upper() == "BUY" else Side.SELL
    comment = str(getattr(pos, "comment", "") or "")
    client_id = comment if comment.startswith("K9-") else ""
    profit = float(getattr(pos, "profit", 0.0) or 0.0)
    return Position(
        position_id=str(pos.ticket),
        symbol=str(pos.symbol),
        side=side,
        volume=float(pos.volume),
        open_price=float(pos.price_open),
        current_price=float(pos.price_current),
        stop_loss=float(pos.sl) if pos.sl else None,
        take_profit=float(pos.tp) if pos.tp else None,
        unrealized_pnl=profit,
        realized_pnl=0.0,
        swap=0.0,
        profit=profit,
        opened_at=_dt(getattr(pos, "time_open", None)),
        comment=comment,
        client_id=client_id,
    )


def _spec_from_mt5(info: Any) -> SymbolSpec:
    return SymbolSpec(
        symbol=str(info.name),
        tick_size=float(info.tick_size or 10 ** (-int(info.digits))),
        min_volume=float(info.volume_min),
        max_volume=float(info.volume_max),
        volume_step=float(info.volume_step),
        contract_size=float(info.contract_size),
        trade_mode=_TRADE_MODES.get(str(info.trade_mode), "SYMBOL_TRADE_MODE_FULL"),
        execution_mode="SYMBOL_TRADE_EXECUTION_MARKET",
    )


class Mt5DirectBroker(BrokerConnector):
    """Universal direct connector for any MT5 account whose broker runs an MT5 Web Terminal.

    Authentication uses only the broker's MT5 login, password and server name. The broker's
    Web Terminal host is discovered from the server name by the mt5direct client; no broker
    API key and no local Windows terminal are needed. No simulated fills exist here.
    """

    def __init__(self, *, verify_ssl: bool = True) -> None:
        super().__init__()
        self._verify_ssl = verify_ssl
        self._client: MT5Client | None = None
        self._connected = False
        self._login = ""
        self._server = ""
        self._external_account_id: str | None = None
        self._lock = asyncio.Lock()
        self._loop: asyncio.AbstractEventLoop | None = None

    @property
    def external_account_id(self) -> str | None:
        return self._external_account_id

    def _on_tick_thread(self, tick: Any) -> None:
        handler = self._tick_handler
        loop = self._loop
        if handler is None or loop is None:
            return
        try:
            model = Tick(
                symbol=str(tick.symbol),
                bid=float(tick.bid),
                ask=float(tick.ask),
                ts=_dt(getattr(tick, "timestamp", None)),
            )
            loop.call_soon_threadsafe(handler, model)
        except Exception:
            log.exception("tick dispatch failed")

    def _on_positions_thread(self, positions: list[Any]) -> None:
        handler = self._positions_handler
        loop = self._loop
        if handler is None or loop is None:
            return
        try:
            converted = [_position_from_mt5(p) for p in positions]
            loop.call_soon_threadsafe(handler, converted)
        except Exception:
            log.exception("position dispatch failed")

    def _connect_sync(self, login: str, password: str, server: str) -> tuple[MT5Client, Any]:
        try:
            client = MT5Client.from_server(server, verify_ssl=self._verify_ssl)
        except ServerNotFound:
            host = _KNOWN_WEB_HOSTS.get(server)
            if not host:
                raise
            try:
                from mt5direct import discover_from_url
                discover_from_url(f"https://{host}/terminal")
            except Exception:
                pass
            try:
                client = MT5Client.from_server(server, verify_ssl=self._verify_ssl)
            except ServerNotFound:
                client = MT5Client(host=host, server=server, verify_ssl=self._verify_ssl)
        client.on_tick(self._on_tick_thread)
        client.on_position_change(self._on_positions_thread)
        client.connect()
        try:
            client.login(int(login), password)
            summary = client.get_account_summary()
            client.start_heartbeat(30)
            return client, summary
        except Exception:
            try:
                client.close()
            except Exception:
                pass
            raise

    async def connect(self, login: str, password: str, server: str, *, provider_name: str = "") -> str:
        self._loop = asyncio.get_running_loop()
        try:
            client, summary = await asyncio.to_thread(self._connect_sync, login, password, server)
        except (ServerNotFound, LoginFailed, ConnectionFailed, ConnectionLost, MT5Error) as exc:
            raise BrokerError(f"MT5 Web Terminal could not connect {server}: {exc}", "CONNECT_FAILED") from exc
        except Exception as exc:
            raise BrokerError(f"MT5 Web Terminal could not connect {server}: {exc}", "CONNECT_FAILED") from exc
        self._client = client
        self._connected = True
        self._login = str(login)
        self._server = server
        self._external_account_id = f"{server}:{login}"
        if summary is not None:
            info = self._account_from_summary(summary)
            if self._account_handler:
                self._account_handler(info)
        if self._positions_handler:
            try:
                self._positions_handler(await self.get_positions())
            except Exception:
                log.warning("initial position sync failed", exc_info=True)
        return self._external_account_id

    async def disconnect(self) -> None:
        client = self._client
        self._connected = False
        self._client = None
        if client is None:
            return

        def _close() -> None:
            try:
                client.stop_heartbeat()
            except Exception:
                pass
            try:
                client.stop_tick_listener()
            except Exception:
                pass
            try:
                client.logout()
            except Exception:
                pass
            try:
                client.close()
            except Exception:
                pass

        try:
            await asyncio.to_thread(_close)
        except Exception:
            log.warning("MT5 direct disconnect failed", exc_info=True)

    async def _call(self, fn: Any, *args: Any, **kwargs: Any) -> Any:
        async with self._lock:
            client = self._client
            if not self._connected or client is None:
                raise BrokerError("MT5 Web Terminal is not connected", "NOT_CONNECTED")
            try:
                return await asyncio.to_thread(fn, client, *args, **kwargs)
            except BrokerError:
                raise
            except (ConnectionLost, ConnectionFailed, MT5Error) as exc:
                raise BrokerError(f"MT5 Web Terminal call failed: {exc}", "BROKER_ERROR") from exc

    @staticmethod
    def _account_from_summary(summary: Any) -> AccountInfo:
        acct = summary.account
        account_type = _ACCOUNT_TYPES.get(int(getattr(acct, "account_type", 0)), "UNKNOWN")
        return AccountInfo(
            login="",
            broker=str(getattr(acct, "company", "") or ""),
            server=str(getattr(acct, "server", "") or ""),
            currency=str(getattr(acct, "currency", "USD") or "USD"),
            balance=float(getattr(acct, "balance", 0.0) or 0.0),
            equity=float(getattr(summary, "equity", 0.0) or 0.0),
            margin=float(getattr(summary, "margin", 0.0) or 0.0),
            free_margin=float(getattr(summary, "free_margin", 0.0) or 0.0),
            leverage=float(getattr(acct, "leverage", 0.0) or 0.0),
            margin_level=float(getattr(summary, "margin_level", 0.0) or 0.0),
            trade_allowed=True,
            account_type=account_type,
            connected=True,
        )

    async def get_account_info(self) -> AccountInfo:
        summary = await self._call(lambda c: c.get_account_summary())
        if summary is None:
            raise BrokerError("MT5 account summary is not available", "NOT_CONNECTED")
        info = self._account_from_summary(summary)
        info.login = self._login
        if not info.server:
            info.server = self._server
        return info

    async def get_positions(self) -> list[Position]:
        if not self._connected:
            return []
        positions = await self._call(lambda c: c.get_positions())
        return [_position_from_mt5(p) for p in positions]

    async def list_symbol_names(self) -> list[str]:
        if not self._connected:
            return []
        symbols = await self._call(lambda c: c.get_symbols())
        return sorted(str(s.name) for s in symbols)

    async def get_symbol_specs(self, symbols: list[str]) -> dict[str, SymbolSpec]:
        if not self._connected:
            return {}
        wanted = list(symbols)
        if not wanted:
            return {}
        infos = await self._call(lambda c: c.get_symbol_info(*wanted))
        return {name: _spec_from_mt5(info) for name, info in (infos or {}).items()}

    async def subscribe_symbols(self, symbols: list[str]) -> None:
        if not self._connected:
            raise BrokerError("MT5 Web Terminal is not connected", "NOT_CONNECTED")
        await self._call(lambda c: c.subscribe_by_name(*symbols))

    @staticmethod
    def _result_from_outcome(outcome: Any, fallback_code: str = "") -> OrderResult:
        if outcome is None:
            return OrderResult(ok=False, message="No execution report from MT5", code="NO_RESULT")
        if isinstance(outcome, TradeAck):
            rc = int(getattr(outcome, "retcode", 0) or 0)
            ok = rc == 0
            return OrderResult(
                ok=ok,
                message=str(getattr(outcome, "retcode_str", "") or ""),
                code=str(getattr(outcome, "retcode_str", "") or fallback_code or rc),
                raw={"retcode": rc},
            )
        if isinstance(outcome, TradeResult):
            rc = int(getattr(outcome, "retcode", 0) or 0)
            ok = rc in _SUCCESS_RETCODES
            return OrderResult(
                ok=ok,
                order_id=str(getattr(outcome, "order", "") or ""),
                message=str(getattr(outcome, "comment", "") or getattr(outcome, "retcode_str", "") or ""),
                code=str(getattr(outcome, "retcode_str", "") or rc),
                raw={"retcode": rc, "order": getattr(outcome, "order", 0), "deal": getattr(outcome, "deal", 0)},
            )
        return OrderResult(ok=False, message=str(outcome), code=fallback_code or "UNKNOWN")

    def _place_sync(self, client: MT5Client, symbol: str, side: Side, volume: float, stop_loss: float,
                    take_profit: float, client_id: str) -> OrderResult:
        comment = client_id[:31]
        if side is Side.BUY:
            outcome = client.buy(symbol, volume, sl=stop_loss, tp=take_profit, comment=comment)
        else:
            outcome = client.sell(symbol, volume, sl=stop_loss, tp=take_profit, comment=comment)
        if outcome is None:
            raise BrokerError(f"EFFECT_UNKNOWN: no execution report for {client_id}", "EFFECT_UNKNOWN")
        result = self._result_from_outcome(outcome)
        if result.ok:
            positions = client.get_positions()
            match = next((p for p in positions if str(getattr(p, "comment", "")) == comment), None)
            if match is None:
                try:
                    client.refresh_positions()
                    positions = client.get_positions()
                    match = next((p for p in positions if str(getattr(p, "comment", "")) == comment), None)
                except Exception:
                    match = None
            if match is not None:
                result.position_id = str(match.ticket)
        return result

    async def place_market_order(self, symbol: str, side: Side, volume: float, stop_loss: float,
                                 take_profit: float, client_id: str, comment: str = "",
                                 slippage: int | None = None) -> OrderResult:
        if not self._connected or self._client is None:
            raise BrokerError("MT5 Web Terminal is not connected", "NOT_CONNECTED")
        try:
            return await asyncio.wait_for(
                self._call(self._place_sync, symbol, side, volume, stop_loss, take_profit, client_id),
                timeout=45.0,
            )
        except asyncio.TimeoutError as exc:
            raise BrokerError(f"EFFECT_UNKNOWN: order request timed out for {client_id}", "EFFECT_UNKNOWN") from exc
        except BrokerError as exc:
            if exc.code in ("TIMEOUT",):
                raise BrokerError(f"EFFECT_UNKNOWN: order request timed out for {client_id}", "EFFECT_UNKNOWN") from exc
            raise

    def _modify_sync(self, client: MT5Client, position_id: str, stop_loss: float | None,
                     take_profit: float | None) -> OrderResult:
        ticket = int(position_id)
        pos = next((p for p in client.get_positions() if int(p.ticket) == ticket), None)
        if pos is None:
            return OrderResult(ok=False, message="Position not found", code="NOT_FOUND")
        outcome = client.modify_sl_tp(
            pos.symbol, ticket,
            sl=float(stop_loss if stop_loss is not None else pos.sl),
            tp=float(take_profit if take_profit is not None else pos.tp),
        )
        if outcome is None:
            raise BrokerError(f"EFFECT_UNKNOWN: no execution report for position {position_id}", "EFFECT_UNKNOWN")
        return self._result_from_outcome(outcome)

    async def modify_position(self, position_id: str, stop_loss: float | None = None,
                              take_profit: float | None = None) -> OrderResult:
        try:
            return await asyncio.wait_for(
                self._call(self._modify_sync, position_id, stop_loss, take_profit), timeout=35.0,
            )
        except asyncio.TimeoutError as exc:
            raise BrokerError(f"EFFECT_UNKNOWN: modify timed out for position {position_id}", "EFFECT_UNKNOWN") from exc
        except BrokerError as exc:
            if exc.code == "TIMEOUT":
                raise BrokerError(f"EFFECT_UNKNOWN: modify timed out for position {position_id}", "EFFECT_UNKNOWN") from exc
            raise

    def _close_sync(self, client: MT5Client, position_id: str, volume: float | None) -> OrderResult:
        ticket = int(position_id)
        pos = next((p for p in client.get_positions() if int(p.ticket) == ticket), None)
        if pos is None:
            return OrderResult(ok=False, message="Position not found", code="NOT_FOUND")
        lots = float(volume if volume is not None else pos.volume)
        outcome = client.close_position(pos.symbol, ticket, lots=lots, pos_type=str(pos.type).upper())
        if outcome is None:
            raise BrokerError(f"EFFECT_UNKNOWN: no execution report for position {position_id}", "EFFECT_UNKNOWN")
        return self._result_from_outcome(outcome)

    async def close_position(self, position_id: str, comment: str = "") -> OrderResult:
        try:
            return await asyncio.wait_for(self._call(self._close_sync, position_id, None), timeout=45.0)
        except asyncio.TimeoutError as exc:
            raise BrokerError(f"EFFECT_UNKNOWN: close timed out for position {position_id}", "EFFECT_UNKNOWN") from exc
        except BrokerError as exc:
            if exc.code == "TIMEOUT":
                raise BrokerError(f"EFFECT_UNKNOWN: close timed out for position {position_id}", "EFFECT_UNKNOWN") from exc
            raise

    async def close_position_partial(self, position_id: str, volume: float) -> OrderResult:
        try:
            return await asyncio.wait_for(self._call(self._close_sync, position_id, volume), timeout=45.0)
        except asyncio.TimeoutError as exc:
            raise BrokerError(f"EFFECT_UNKNOWN: partial close timed out for {position_id}", "EFFECT_UNKNOWN") from exc
        except BrokerError as exc:
            if exc.code == "TIMEOUT":
                raise BrokerError(f"EFFECT_UNKNOWN: partial close timed out for {position_id}", "EFFECT_UNKNOWN") from exc
            raise

    def _pnl_sync(self, client: MT5Client, position_id: str) -> tuple[float, float, float] | None:
        now = int(time.time())
        deals, _orders = client.get_history(max(0, now - 30 * 86400), now)
        matching = [d for d in deals if str(getattr(d, "position_id", "")) == str(position_id)]
        if not matching:
            return None
        profit = sum(float(getattr(d, "profit", 0.0) or 0.0) for d in matching)
        return profit, 0.0, 0.0

    async def get_position_pnl(self, position_id: str) -> tuple[float, float, float] | None:
        if not self._connected:
            return None
        return await self._call(self._pnl_sync, position_id)

