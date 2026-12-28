from __future__ import annotations

import re

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

DEFAULT_SYMBOLS = [
    "XAUUSD",
    "XAGUSD",
    "BTCUSD",
    "ETHUSD",
    "SOLUSD",
    "XRPUSD",
    "LTCUSD",
    "EURUSD",
    "GBPUSD",
    "USDJPY",
    "AUDUSD",
    "USDCAD",
    "NZDUSD",
    "USDCHF",
]

_SYMBOL_RE = re.compile(r"^[A-Z0-9._#\-]{2,24}$")


class DeskConfig(BaseModel):
    model_config = ConfigDict(validate_assignment=True, extra="forbid")

    symbols: list[str] = Field(default_factory=lambda: list(DEFAULT_SYMBOLS), min_length=1, max_length=40)
    risk_per_trade_pct: float = Field(default=0.5, ge=0.05, le=2.0)
    max_daily_loss_pct: float = Field(default=2.0, ge=0.1, le=5.0)
    max_open_positions: int = Field(default=3, ge=1, le=10)
    max_positions_per_symbol: int = Field(default=1, ge=1, le=3)

    min_consensus: float = Field(default=0.38, ge=0.15, le=0.9)
    min_agreeing_agents: int = Field(default=3, ge=1, le=5)
    max_spread_to_vol: float = Field(default=2.2, ge=0.2, le=5.0)

    cooldown_seconds: int = Field(default=15, ge=0, le=600)
    max_trades_per_hour: int = Field(default=60, ge=1, le=240)
    target_cycle_ms: float = Field(default=9.0, ge=2.0, le=9.0)

    trailing_enabled: bool = True
    partial_tp_enabled: bool = True
    breakeven_r: float = Field(default=0.55, ge=0.15, le=2.0)
    trail_start_r: float = Field(default=0.8, ge=0.2, le=3.0)
    trail_lock_ratio: float = Field(default=0.45, ge=0.05, le=0.9)
    partial_tp_r: float = Field(default=1.0, ge=0.3, le=5.0)
    partial_tp_fraction: float = Field(default=0.5, ge=0.1, le=0.9)
    time_stop_seconds: int = Field(default=900, ge=30, le=86400)
    slippage_points: int = Field(default=20, ge=0, le=200)

    @field_validator("symbols", mode="before")
    @classmethod
    def _clean_symbols(cls, value):
        if isinstance(value, str):
            value = [part.strip() for part in value.split(",") if part.strip()]
        if not isinstance(value, list):
            raise ValueError("symbols must be a list of broker symbol names")
        cleaned: list[str] = []
        for item in value:
            symbol = str(item).strip().upper()
            if not _SYMBOL_RE.match(symbol):
                raise ValueError(f"invalid symbol name: {item!r}")
            if symbol not in cleaned:
                cleaned.append(symbol)
        return cleaned

    @model_validator(mode="after")
    def _coherent(self):
        if self.trail_start_r < self.breakeven_r:
            raise ValueError("trail_start_r must be >= breakeven_r")
        if self.partial_tp_r < self.breakeven_r:
            raise ValueError("partial_tp_r must be >= breakeven_r")
        return self


class ConnectRequest(BaseModel):
    provider_id: str = Field(min_length=2, max_length=40)
    provider_name: str = Field(default="", max_length=80)
    login: str = Field(pattern=r"^\d{3,16}$")
    password: str = Field(min_length=1, max_length=128)
    server: str = Field(min_length=2, max_length=120)

    @field_validator("login", mode="before")
    @classmethod
    def _login_str(cls, value):
        return str(value).strip()


class ArmRequest(BaseModel):
    armed: bool
    flatten: bool = False


class SettingsPatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    symbols: list[str] | None = None
    risk_per_trade_pct: float | None = Field(default=None, ge=0.05, le=2.0)
    max_daily_loss_pct: float | None = Field(default=None, ge=0.1, le=5.0)
    max_open_positions: int | None = Field(default=None, ge=1, le=10)
    max_positions_per_symbol: int | None = Field(default=None, ge=1, le=3)
    min_consensus: float | None = Field(default=None, ge=0.15, le=0.9)
    min_agreeing_agents: int | None = Field(default=None, ge=1, le=5)
    max_spread_to_vol: float | None = Field(default=None, ge=0.2, le=5.0)
    cooldown_seconds: int | None = Field(default=None, ge=0, le=600)
    max_trades_per_hour: int | None = Field(default=None, ge=1, le=240)
    target_cycle_ms: float | None = Field(default=None, ge=2.0, le=9.0)
    trailing_enabled: bool | None = None
    partial_tp_enabled: bool | None = None
    breakeven_r: float | None = Field(default=None, ge=0.15, le=2.0)
    trail_start_r: float | None = Field(default=None, ge=0.2, le=3.0)
    trail_lock_ratio: float | None = Field(default=None, ge=0.05, le=0.9)
    partial_tp_r: float | None = Field(default=None, ge=0.3, le=5.0)
    partial_tp_fraction: float | None = Field(default=None, ge=0.1, le=0.9)
    time_stop_seconds: int | None = Field(default=None, ge=30, le=86400)
    slippage_points: int | None = Field(default=None, ge=0, le=200)


class CloseRequest(BaseModel):
    reason: str = Field(default="manual", max_length=80)
