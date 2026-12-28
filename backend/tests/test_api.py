from __future__ import annotations

import httpx
import pytest

from kestrel.config import DeskSettings
from kestrel.main import create_app

from .fakes import FakeBroker
from .test_desk import feed_trend, wait_until

KEY = "test-desk-key-123"
HEADERS = {"Authorization": f"Bearer {KEY}"}


@pytest.mark.asyncio
async def test_api_auth_connect_settings_arm_trade_and_ledger(tmp_path):
    fake = FakeBroker()
    settings = DeskSettings(api_key=KEY, data_dir=tmp_path)
    app = create_app(settings, connector_factory=lambda _s: fake, auto_connect=False)
    async with app.router.lifespan_context(app):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(transport=transport, base_url="http://kestrel.test") as client:
            health = await client.get("/api/v1/health")
            assert health.status_code == 200
            assert health.json()["mode"] == "LIVE_ONLY"
            assert health.json()["connector_ready"] is True

            assert (await client.get("/api/v1/snapshot")).status_code == 401
            assert (await client.get("/api/v1/snapshot", headers={"Authorization": "Bearer wrong-key"})).status_code == 401

            providers = await client.get("/api/v1/providers", headers=HEADERS)
            assert providers.status_code == 200
            assert any(p["id"] == "icmarkets" for p in providers.json()["providers"])

            connect = await client.post("/api/v1/account/connect", headers=HEADERS, json={
                "provider_id": "icmarkets", "provider_name": "IC Markets", "login": "12345678",
                "password": "broker-password", "server": "Fake-Live-01",
            })
            assert connect.status_code == 200, connect.text
            snap = connect.json()
            assert snap["account"]["connected"] is True
            assert snap["account"]["status"] == "connected"
            assert snap["account"]["login"] == "12345678"
            assert "password" not in str(snap).lower() or "password" not in snap["account"]
            assert "broker-password" not in connect.text

            bad = await client.patch("/api/v1/settings", headers=HEADERS, json={"target_cycle_ms": 10})
            assert bad.status_code == 422
            good = await client.patch("/api/v1/settings", headers=HEADERS, json={
                "risk_per_trade_pct": 0.75, "min_agreeing_agents": 3, "symbols": ["XAUUSD", "BTCUSD"],
            })
            assert good.status_code == 200, good.text
            assert good.json()["config"]["risk_per_trade_pct"] == 0.75
            assert good.json()["config"]["target_cycle_ms"] == 9.0

            desk = app.state.desk
            await feed_trend(desk, fake, 60, 2000.0, 0.12)
            armed = await client.post("/api/v1/trading/arm", headers=HEADERS, json={"armed": True})
            assert armed.status_code == 200, armed.text
            assert armed.json()["account"]["armed"] is True
            await feed_trend(desk, fake, 90, 2000.0, 0.12, amount=30)
            assert await wait_until(lambda: len(desk.db.open_trades()) == 1)

            trades = await client.get("/api/v1/trades", headers=HEADERS)
            assert trades.status_code == 200
            assert len(trades.json()["items"]) == 1
            trade_id = trades.json()["items"][0]["id"]
            detail = await client.get(f"/api/v1/trades/{trade_id}", headers=HEADERS)
            assert detail.status_code == 200
            assert len(detail.json()["votes"]) == 5
            assert detail.json()["events"][0]["type"] == "opened"

            pos_id = trades.json()["items"][0]["broker_position_id"]
            closed = await client.post(f"/api/v1/trading/close/{pos_id}", headers=HEADERS)
            assert closed.status_code == 200
            assert await wait_until(lambda: len(desk.db.open_trades()) == 0)

            export = await client.get("/api/v1/ledger/export", headers=HEADERS)
            assert export.status_code == 200
            assert len(export.json()["trades"]) >= 1
            assert len(export.json()["learning_events"]) >= 4
            assert export.json()["trades"][0]["status"] == "closed"

            # Dialing risk above hard ceiling is rejected by schema validation.
            too_hot = await client.patch("/api/v1/settings", headers=HEADERS, json={"risk_per_trade_pct": 9})
            assert too_hot.status_code == 422

            disarm = await client.post("/api/v1/trading/arm", headers=HEADERS, json={"armed": False})
            assert disarm.status_code == 200
            assert disarm.json()["account"]["armed"] is False



@pytest.mark.asyncio
async def test_api_flatten_disarms_and_closes_positions(tmp_path):
    fake = FakeBroker()
    settings = DeskSettings(api_key=KEY, data_dir=tmp_path)
    app = create_app(settings, connector_factory=lambda _s: fake, auto_connect=False)
    async with app.router.lifespan_context(app):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(transport=transport, base_url="http://kestrel.test") as client:
            connect = await client.post("/api/v1/account/connect", headers=HEADERS, json={
                "provider_id": "icmarkets", "provider_name": "IC Markets", "login": "12345678",
                "password": "broker-password", "server": "Fake-Live-01",
            })
            assert connect.status_code == 200, connect.text
            desk = app.state.desk
            await feed_trend(desk, fake, 60, 2000.0, 0.12)
            armed = await client.post("/api/v1/trading/arm", headers=HEADERS, json={"armed": True})
            assert armed.status_code == 200, armed.text
            await feed_trend(desk, fake, 90, 2000.0, 0.12, amount=30)
            assert await wait_until(lambda: len(desk.db.open_trades()) == 1)

            flat = await client.post("/api/v1/trading/flatten", headers=HEADERS)
            assert flat.status_code == 200, flat.text
            assert flat.json()["account"]["armed"] is False
            assert await wait_until(lambda: len(desk.db.open_trades()) == 0)
