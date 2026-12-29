from __future__ import annotations

import json

import pytest

from kestrel.brokers import webterm
from kestrel.schemas import DeskConfig


def test_known_server_host_and_persistence(tmp_path):
    webterm.configure_discovery(tmp_path)
    assert webterm.resolve_web_host("ICMarketsSC-MT5", search=False) == "mt5web.icmarkets.com"
    stored = json.loads((tmp_path / "webterm_hosts.json").read_text())
    assert stored["servers"]["ICMarketsSC-MT5"] == "mt5web.icmarkets.com"


def test_explicit_host_is_normalized_and_probed(tmp_path, monkeypatch):
    webterm.configure_discovery(tmp_path)
    calls = []

    def probe(host, port=443, timeout=4.0):
        calls.append((host, port))
        return [{"server": "Fake-Live-01", "broker": "Fake", "build": 1}]

    monkeypatch.setattr(webterm, "probe_terminal", probe)
    resolved = webterm.resolve_web_host(
        "Fake-Live-01", host="https://MT5.Fake.Example:1951/path", timeout=2, search=False,
    )
    assert resolved == "mt5.fake.example:1951"
    assert calls == [("mt5.fake.example", 1951)]
    stored = json.loads((tmp_path / "webterm_hosts.json").read_text())
    assert stored["servers"]["Fake-Live-01"] == "mt5.fake.example:1951"


def test_discovery_extracts_pairs_and_resolves_unknown_server(tmp_path, monkeypatch):
    webterm.configure_discovery(tmp_path)
    monkeypatch.setattr(webterm, "_registry_hosts", lambda server, provider: ["guess.fake.example"])
    monkeypatch.setattr(
        webterm, "_ddg_search",
        lambda query, timeout=6.0: (
            ["https://fake.example/help"],
            '<a href="https://fake.example/webterm">x</a> [\'Other-Live-9\', \'web.fake.example\']',
        ),
    )
    monkeypatch.setattr(webterm, "fetch_text", lambda url, timeout=4.0: "Fake broker WebTrader page")
    monkeypatch.setattr(
        webterm, "probe_terminal",
        lambda host, port=443, timeout=4.0: (
            [{"server": "Other-Live-9", "broker": "Fake", "build": 1}]
            if host == "web.fake.example" else []
        ),
    )
    assert webterm.resolve_web_host("Other-Live-9", provider_name="Fake", timeout=8) == "web.fake.example"
    stored = json.loads((tmp_path / "webterm_hosts.json").read_text())
    assert stored["servers"]["Other-Live-9"] == "web.fake.example"


def test_unknown_server_without_discovery_raises(tmp_path, monkeypatch):
    webterm.configure_discovery(tmp_path)
    monkeypatch.setattr(webterm, "_registry_hosts", lambda server, provider: [])
    with pytest.raises(LookupError):
        webterm.resolve_web_host("Unknown-Live-1", search=False)


def test_trailing_config_requires_start_after_early_breakeven():
    with pytest.raises(ValueError):
        DeskConfig(early_breakeven_r=0.4, trail_start_r=0.2)
