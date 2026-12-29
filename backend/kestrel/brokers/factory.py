from __future__ import annotations

from ..config import DeskSettings
from .base import BrokerConnector
from .mt5_direct import Mt5DirectBroker
from .webterm import configure_discovery


def create_live_connector(settings: DeskSettings) -> BrokerConnector:
    """Universal MT5 Web Terminal connector. No paper/simulator branch and no broker API key."""
    configure_discovery(settings.data_dir)
    return Mt5DirectBroker()


def resolve_broker_symbols(desired: list[str], available: list[str]) -> dict[str, str | None]:
    """Maps the desk's canonical names to this broker's actual symbol names."""
    aliases = {
        "XAUUSD": ["XAUUSD", "GOLD"],
        "XAGUSD": ["XAGUSD", "SILVER"],
        "BTCUSD": ["BTCUSD", "BTCUSDT"],
        "ETHUSD": ["ETHUSD", "ETHUSDT"],
        "SOLUSD": ["SOLUSD", "SOLUSDT"],
        "US30": ["US30", "DJ30", "WS30"],
        "NAS100": ["NAS100", "USTEC", "NDX100"],
    }
    normalized: list[tuple[str, str]] = [(s, "".join(ch for ch in s.upper() if ch.isalnum())) for s in available]
    out: dict[str, str | None] = {}
    for wanted in desired:
        key = wanted.upper()
        candidates = aliases.get(key, [key])
        found = None
        for candidate in candidates:
            exact = [raw for raw, norm in normalized if norm == candidate]
            if exact:
                found = exact[0]
                break
            prefixed = sorted([raw for raw, norm in normalized if norm.startswith(candidate)], key=len)
            if prefixed:
                found = prefixed[0]
                break
        out[wanted] = found
    return out
