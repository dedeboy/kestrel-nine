from __future__ import annotations

from datetime import datetime
from decimal import ROUND_DOWN, ROUND_HALF_UP, Decimal

from ..engine.market import MarketContext
from ..models import AccountInfo, ConsensusDecision, Position, RiskVerdict, Side, SymbolSpec, TradePlan
from ..schemas import DeskConfig


def round_to_tick(price: float, tick_size: float) -> float:
    if tick_size <= 0:
        return price
    tick = Decimal(str(tick_size))
    units = (Decimal(str(price)) / tick).quantize(Decimal(1), rounding=ROUND_HALF_UP)
    return float(units * tick)


def round_volume(volume: float, spec: SymbolSpec) -> float:
    step = spec.volume_step if spec.volume_step > 0 else 0.01
    units = Decimal(str(max(0.0, volume))) / Decimal(str(step))
    floored = units.quantize(Decimal(1), rounding=ROUND_DOWN) * Decimal(str(step))
    decimals = max(0, min(8, -Decimal(str(step)).normalize().as_tuple().exponent))
    return round(float(floored), decimals)


def price_value_per_lot(symbol: str, spec: SymbolSpec, price: float, account_currency: str = "USD") -> float:
    """Approximate account-currency value of a 1.0 price move for one lot.

    The broker is still the authority: The broker validates margin and volume. This estimate is used only
    for risk sizing and is intentionally conservative for USD-quoted symbols (the default universe).
    """
    sym = symbol.upper()
    account = (account_currency or "USD").upper()
    contract = spec.contract_size if spec.contract_size > 0 else 1.0
    if sym.startswith("USD") and not sym.endswith(account) and len(sym) >= 6:
        quote = sym[3:6]
        if quote != account and price > 0:
            return contract / price
    return contract


def notional_per_lot(symbol: str, spec: SymbolSpec, price: float, account_currency: str = "USD") -> float:
    """Approximate account-currency notional of one lot, used only to cap margin usage."""
    sym = symbol.upper()
    account = (account_currency or "USD").upper()
    contract = spec.contract_size if spec.contract_size > 0 else 1.0
    if len(sym) >= 6 and sym[:3] == account and sym[3:6] != account:
        # Account-currency base pair such as USDJPY: 1 lot is contract units of account currency.
        return contract
    return contract * max(price, 0.0)

class RiskManager:
    """Deterministic capital protection. Every check is hard-coded, never left to an LLM."""

    AGENT_ID = "risk"

    def build_plan(
        self,
        ctx: MarketContext,
        decision: ConsensusDecision,
        account: AccountInfo,
        config: DeskConfig,
        strategy: str,
        strategy_version: int,
        client_id: str,
        open_positions: list[Position],
        day_start_equity: float,
        trades_last_hour: int,
        in_cooldown: bool,
        now: datetime,
    ) -> RiskVerdict:
        def reject(reason: str) -> RiskVerdict:
            return RiskVerdict(allowed=False, reason=reason)

        if not decision.tradeable or decision.side is None:
            return reject(decision.reason)
        if not account.connected:
            return reject("Broker account is not connected")
        if not account.trade_allowed:
            return reject("Broker reports trading disabled for this account")
        if account.equity <= 0:
            return reject("No account equity available")
        if day_start_equity > 0 and account.equity <= day_start_equity * (1.0 - config.max_daily_loss_pct / 100.0):
            return reject("Daily loss limit reached; desk latches flat until reset")
        if len(open_positions) >= config.max_open_positions:
            return reject(f"Max open positions reached ({config.max_open_positions})")
        same_symbol = sum(1 for p in open_positions if p.symbol == ctx.symbol)
        if same_symbol >= config.max_positions_per_symbol:
            return reject(f"Already at max positions for {ctx.symbol}")
        if trades_last_hour >= config.max_trades_per_hour:
            return reject(f"Hourly trade ceiling reached ({config.max_trades_per_hour})")
        if in_cooldown:
            return reject("Cooldown active after recent trade")
        if account.margin > 0 and 0 < account.margin_level < 160:
            return reject(f"Margin level {account.margin_level:.0f}% below 160% safety floor")
        if ctx.spec.trade_mode not in ("SYMBOL_TRADE_MODE_FULL", "SYMBOL_TRADE_MODE_LONGONLY", "SYMBOL_TRADE_MODE_SHORTONLY"):
            return reject(f"Broker symbol trade mode is {ctx.spec.trade_mode}")
        if decision.side is Side.BUY and ctx.spec.trade_mode == "SYMBOL_TRADE_MODE_SHORTONLY":
            return reject("Broker allows short only on this symbol")
        if decision.side is Side.SELL and ctx.spec.trade_mode == "SYMBOL_TRADE_MODE_LONGONLY":
            return reject("Broker allows long only on this symbol")

        tick = ctx.window.last
        if tick is None:
            return reject("No quote for entry")
        tick_size = max(ctx.spec.tick_size, 1e-12)
        spread = max(tick.spread, tick_size)
        atr = max(ctx.window.atr(24), tick_size)
        vol = max(ctx.window.volatility(30), tick_size)
        cost = spread + tick_size * 2.0

        stop_distance = max(spread * 2.6, atr * 2.0, vol * 0.65, tick_size * 8.0)
        tp_distance = max(stop_distance * 1.25, cost * 1.8, tick_size * 10.0)
        entry = tick.ask if decision.side is Side.BUY else tick.bid
        if entry <= 0:
            return reject("Invalid entry quote")
        if decision.side is Side.BUY:
            stop_loss = round_to_tick(entry - stop_distance, tick_size)
            take_profit = round_to_tick(entry + tp_distance, tick_size)
        else:
            stop_loss = round_to_tick(entry + stop_distance, tick_size)
            take_profit = round_to_tick(entry - tp_distance, tick_size)
        if stop_loss <= 0 or take_profit <= 0:
            return reject("Computed protection is non-positive; refusing naked risk")

        actual_stop_distance = abs(entry - stop_loss)
        if actual_stop_distance <= 0:
            return reject("Stop distance collapsed to zero")

        risk_pct = min(config.risk_per_trade_pct, 2.0)
        risk_budget = account.equity * risk_pct / 100.0
        value_per_lot = price_value_per_lot(ctx.symbol, ctx.spec, entry, account.currency)
        if value_per_lot <= 0:
            return reject("Cannot estimate contract value")
        raw_volume = risk_budget / (actual_stop_distance * value_per_lot)
        volume = round_volume(raw_volume, ctx.spec)
        notional = notional_per_lot(ctx.symbol, ctx.spec, entry, account.currency)
        if account.leverage > 0 and notional > 0 and account.free_margin > 0:
            margin_cap = (account.free_margin * 0.25 * account.leverage) / notional
            volume = min(volume, round_volume(margin_cap, ctx.spec))
        volume = min(volume, round_volume(ctx.spec.max_volume, ctx.spec))
        if volume < ctx.spec.min_volume or volume <= 0:
            return reject(
                f"Risk budget {risk_budget:.2f} {account.currency} is below broker minimum volume "
                f"({ctx.spec.min_volume}) for this stop"
            )
        actual_risk = actual_stop_distance * value_per_lot * volume
        if actual_risk > risk_budget * 1.01 + 1e-9:
            return reject("Rounded volume would exceed per-trade risk budget")

        return RiskVerdict(
            allowed=True,
            reason=f"Approved {volume} lots, risking {actual_risk:.2f} {account.currency} ({risk_pct:.2f}%)",
            volume=volume,
            risk_amount=actual_risk,
            stop_loss=stop_loss,
            take_profit=take_profit,
        )

    def to_plan(self, ctx: MarketContext, decision: ConsensusDecision, verdict: RiskVerdict,
                strategy: str, strategy_version: int, client_id: str) -> TradePlan:
        assert decision.side is not None
        tick = ctx.window.last
        assert tick is not None
        entry = tick.ask if decision.side is Side.BUY else tick.bid
        return TradePlan(
            symbol=ctx.symbol,
            side=decision.side,
            volume=verdict.volume,
            entry=entry,
            stop_loss=verdict.stop_loss,
            take_profit=verdict.take_profit,
            risk_amount=verdict.risk_amount,
            strategy=strategy,
            strategy_version=strategy_version,
            decision=decision,
            client_id=client_id,
        )
