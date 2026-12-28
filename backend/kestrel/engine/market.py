from __future__ import annotations

import math
from collections import deque
from dataclasses import dataclass, field
from datetime import UTC, datetime

from ..models import SymbolSpec, Tick


def _mean(values: list[float]) -> float:
    return sum(values) / len(values) if values else 0.0


def _std(values: list[float]) -> float:
    if len(values) < 2:
        return 0.0
    avg = _mean(values)
    return math.sqrt(sum((v - avg) ** 2 for v in values) / (len(values) - 1))


def ema(values: list[float], period: int) -> float:
    if not values:
        return 0.0
    alpha = 2.0 / (period + 1.0)
    result = values[0]
    for value in values[1:]:
        result = alpha * value + (1.0 - alpha) * result
    return result


@dataclass(slots=True)
class SymbolWindow:
    symbol: str
    ticks: deque[Tick] = field(default_factory=lambda: deque(maxlen=600))

    def add(self, tick: Tick) -> bool:
        if self.ticks and tick.bid == self.ticks[-1].bid and tick.ask == self.ticks[-1].ask:
            return False
        self.ticks.append(tick)
        return True

    @property
    def last(self) -> Tick | None:
        return self.ticks[-1] if self.ticks else None

    def mids(self, n: int | None = None) -> list[float]:
        items = list(self.ticks)
        if n is not None:
            items = items[-n:]
        return [t.mid for t in items]

    def atr(self, n: int = 24) -> float:
        mids = self.mids(n + 1)
        if len(mids) < 3:
            return max(self.spread, 0.0)
        diffs = [abs(mids[i] - mids[i - 1]) for i in range(1, len(mids))]
        return _mean(diffs)

    def volatility(self, n: int = 30) -> float:
        return _std(self.mids(n))

    def efficiency_ratio(self, n: int = 30) -> float:
        mids = self.mids(n + 1)
        if len(mids) < 4:
            return 0.0
        path = sum(abs(mids[i] - mids[i - 1]) for i in range(1, len(mids)))
        if path <= 0:
            return 0.0
        return abs(mids[-1] - mids[0]) / path

    def zscore(self, n: int = 30) -> float:
        mids = self.mids(n)
        if len(mids) < 5:
            return 0.0
        sigma = _std(mids)
        return (mids[-1] - _mean(mids)) / sigma if sigma > 0 else 0.0

    def roc_bps(self, n: int = 6) -> float:
        mids = self.mids(n + 1)
        if len(mids) < 2 or mids[0] == 0:
            return 0.0
        return (mids[-1] - mids[0]) / mids[0] * 10000.0

    def sigma_bps(self, n: int = 24) -> float:
        mids = self.mids(n + 1)
        if len(mids) < 3:
            return 0.0
        rets = []
        for i in range(1, len(mids)):
            if mids[i - 1] > 0:
                rets.append(math.log(mids[i] / mids[i - 1]) * 10000.0)
        return _std(rets)

    def tick_imbalance(self, n: int = 20) -> float:
        mids = self.mids(n + 1)
        if len(mids) < 4:
            return 0.0
        up = down = 0
        for i in range(1, len(mids)):
            if mids[i] > mids[i - 1]:
                up += 1
            elif mids[i] < mids[i - 1]:
                down += 1
        total = up + down
        return (up - down) / total if total else 0.0

    @property
    def spread(self) -> float:
        last = self.last
        return last.spread if last else 0.0

    @property
    def regime(self) -> str:
        er = self.efficiency_ratio(32)
        if er >= 0.45:
            return "trend"
        if er <= 0.25:
            return "range"
        return "mixed"

    def session(self, now: datetime | None = None) -> str:
        hour = (now or datetime.now(UTC)).astimezone(UTC).hour
        if 0 <= hour < 7:
            return "asia"
        if 7 <= hour < 12:
            return "london"
        if 12 <= hour < 16:
            return "overlap"
        if 16 <= hour < 21:
            return "new_york"
        return "rollover"


@dataclass(slots=True)
class MarketContext:
    symbol: str
    window: SymbolWindow
    spec: SymbolSpec
    now: datetime = field(default_factory=lambda: datetime.now(UTC))

    @property
    def spread(self) -> float:
        return self.window.spread


class MarketBook:
    def __init__(self, maxlen: int = 600) -> None:
        self.maxlen = maxlen
        self.windows: dict[str, SymbolWindow] = {}

    def window(self, symbol: str) -> SymbolWindow:
        window = self.windows.get(symbol)
        if window is None:
            window = SymbolWindow(symbol=symbol, ticks=deque(maxlen=self.maxlen))
            self.windows[symbol] = window
        return window

    def add(self, tick: Tick) -> bool:
        return self.window(tick.symbol).add(tick)
