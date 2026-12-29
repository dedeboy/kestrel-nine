from __future__ import annotations

from types import SimpleNamespace

import pytest
from pydantic import ValidationError

from kestrel.agents.risk import round_to_tick
from kestrel.brokers.factory import create_live_connector, resolve_broker_symbols
from kestrel.brokers.mt5_direct import Mt5DirectBroker, _position_from_mt5, _spec_from_mt5
from kestrel.brokers.webterm import KNOWN_WEB_HOSTS as _KNOWN_WEB_HOSTS
from kestrel.config import DeskSettings
from kestrel.models import Side
from mt5direct import TradeAck, TradeResult


def test_symbol_resolution_handles_broker_suffixes_and_aliases():
    available = ["XAUUSDm", "BTCUSD.raw", "EURUSD", "XAGUSD", "GOLD", "USDJPYm"]
    resolved = resolve_broker_symbols(["XAUUSD", "BTCUSD", "EURUSD", "XAGUSD", "USDJPY", "NOSUCH"], available)
    assert resolved["XAUUSD"] == "XAUUSDm"
    assert resolved["BTCUSD"] == "BTCUSD.raw"
    assert resolved["EURUSD"] == "EURUSD"
    assert resolved["XAGUSD"] == "XAGUSD"
    assert resolved["USDJPY"] == "USDJPYm"
    assert resolved["NOSUCH"] is None


def test_round_to_tick_supports_fractional_ticks():
    assert round_to_tick(100.26, 0.5) == 100.5
    assert round_to_tick(100.24, 0.5) == 100.0
    assert round_to_tick(2000.126, 0.01) == 2000.13
    assert round_to_tick(0.0001234, 0.00001) == 0.00012


def test_example_api_key_placeholder_is_rejected():
    with pytest.raises(ValidationError):
        DeskSettings(api_key="replace-with-a-32-byte-random-key", _env_file=None)


def test_known_web_terminal_hosts_cover_deriv_demo():
    assert _KNOWN_WEB_HOSTS["Deriv-Demo"] == "mt5-demo-web.deriv.com"


def test_live_connector_is_universal_direct_client():
    connector = create_live_connector(DeskSettings(api_key="test-desk-key-123", _env_file=None))
    assert isinstance(connector, Mt5DirectBroker)


def test_direct_model_converters():
    pos = _position_from_mt5(SimpleNamespace(
        ticket=55, symbol="XAUUSD", type="SELL", volume=0.1, price_open=2000.0,
        price_current=1999.0, sl=2002.0, tp=1995.0, profit=10.0, time_open=1766916000,
        comment="K9-XAUUSD-abcdefghij",
    ))
    assert pos.side is Side.SELL and pos.stop_loss == 2002.0
    assert pos.position_id == "55" and pos.client_id == "K9-XAUUSD-abcdefghij"
    spec = _spec_from_mt5(SimpleNamespace(
        name="XAUUSD", digits=2, trade_mode="FULL", contract_size=100.0,
        tick_size=0.01, volume_min=0.01, volume_max=50.0, volume_step=0.01,
    ))
    assert spec.contract_size == 100 and spec.max_volume == 50
    assert spec.trade_mode == "SYMBOL_TRADE_MODE_FULL"


def test_direct_trade_outcome_mapping():
    done = Mt5DirectBroker._result_from_outcome(TradeResult(
        retcode=10009, retcode_str="TRADE_RETCODE_DONE", deal=1, order=2, volume=0.1,
        volume_raw=10000000, price=2000.0, bid=1999.9, ask=2000.1, comment="Done",
    ))
    assert done.ok is True and done.order_id == "2"
    rejected = Mt5DirectBroker._result_from_outcome(TradeAck(retcode=10006, retcode_str="TRADE_RETCODE_REJECT", raw=None))
    assert rejected.ok is False and "REJECT" in rejected.code
    assert Mt5DirectBroker._result_from_outcome(None).ok is False
