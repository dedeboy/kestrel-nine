from __future__ import annotations

from pathlib import Path

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class DeskSettings(BaseSettings):
    """Runtime configuration. Secrets come from the environment, never from source."""

    model_config = SettingsConfigDict(
        env_prefix="KESTREL_",
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = "Kestrel Nine Execution Desk"
    version: str = "0.4.0"
    api_key: str = Field(min_length=8)
    data_dir: Path = Path("./data")
    encryption_key: str | None = None

    magic: int = 92009

    # Hard ceiling enforced by the engine regardless of what the mobile UI requests.
    max_risk_per_trade_pct: float = 2.0
    max_daily_loss_pct_hard: float = 5.0
    max_symbols: int = 40
    cycle_budget_ms: float = 9.0

    log_level: str = "INFO"

    @field_validator("api_key")
    @classmethod
    def _reject_placeholder_key(cls, value: str) -> str:
        if value.strip().lower() in {"replace-with-a-32-byte-random-key", "changeme", "kestrel-local-dev-key"}:
            raise ValueError("Set KESTREL_API_KEY to a long random secret, not the example placeholder")
        return value


PROVIDERS: list[dict] = [
    {
        "id": "icmarkets",
        "name": "IC Markets",
        "region": "Global",
        "servers": ["ICMarketsSC-MT5", "ICMarketsSC-MT5-2", "ICMarketsSC-Demo", "ICMarketsSC-MT5-Demo03"],
    },
    {
        "id": "deriv",
        "name": "Deriv",
        "region": "Global",
        "servers": ["DerivSVG-Server", "DerivSVG-Server-02", "DerivSVG-Server-03", "Deriv-Demo"],
    },
    {
        "id": "exness",
        "name": "Exness",
        "region": "Global",
        "servers": ["Exness-MT5Real8", "Exness-MT5Real7", "Exness-MT5Trial9"],
    },
    {
        "id": "pepperstone",
        "name": "Pepperstone",
        "region": "Global",
        "servers": ["Pepperstone-MT5-Live01", "Pepperstone-MT5-Demo01"],
    },
    {
        "id": "xm",
        "name": "XM",
        "region": "Global",
        "servers": ["XMGlobal-MT5 4", "XMGlobal-MT5 5", "XMGlobal-MT5 6"],
    },
    {
        "id": "oanda",
        "name": "OANDA",
        "region": "Global",
        "servers": ["OANDA-Live-1", "OANDA-Demo-1"],
    },
    {
        "id": "fxcm",
        "name": "FXCM",
        "region": "Global",
        "servers": ["FXCM-USDReal01", "FXCM-USDDemo01"],
    },
    {
        "id": "tickmill",
        "name": "Tickmill",
        "region": "Global",
        "servers": ["Tickmill-Live", "Tickmill-Demo"],
    },
    {
        "id": "roboforex",
        "name": "RoboForex",
        "region": "Global",
        "servers": ["RoboForex-ECN", "RoboForex-Pro", "RoboForex-Demo"],
    },
    {
        "id": "vantage",
        "name": "Vantage",
        "region": "Global",
        "servers": ["VantageInternational-Live", "VantageInternational-Demo"],
    },
    {
        "id": "octafx",
        "name": "OctaFX",
        "region": "Global",
        "servers": ["OctaFX-Real", "OctaFX-Demo"],
    },
    {
        "id": "custom",
        "name": "Other MT5 broker",
        "region": "Custom",
        "servers": [],
    },
]
