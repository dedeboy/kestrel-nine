from __future__ import annotations

import asyncio
import logging
import os
from contextlib import asynccontextmanager
from typing import Annotated

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request, WebSocket, WebSocketDisconnect
from fastapi.middleware.gzip import GZipMiddleware

from .brokers.base import BrokerError, BrokerNotConfigured
from .brokers.factory import create_live_connector
from .config import PROVIDERS, DeskSettings
from .db import Database
from .engine.desk import TradingDesk
from .models import iso
from .schemas import ArmRequest, ConnectRequest, SettingsPatch
from .security import SecretBox, constant_time_equals

log = logging.getLogger("kestrel.api")


def create_app(
    settings: DeskSettings | None = None,
    connector_factory=create_live_connector,
    auto_connect: bool = True,
) -> FastAPI:
    cfg = settings or DeskSettings()
    logging.basicConfig(level=getattr(logging, cfg.log_level.upper(), logging.INFO))
    cfg.data_dir.mkdir(parents=True, exist_ok=True)
    db = Database(cfg.data_dir / "kestrel.sqlite3")
    box = SecretBox(cfg.data_dir, cfg.encryption_key)
    desk = TradingDesk(cfg, db, box, connector_factory=connector_factory)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        await desk.start(auto_connect=auto_connect)
        try:
            yield
        finally:
            await desk.stop()
            db.close()

    app = FastAPI(
        title=cfg.app_name,
        version=cfg.version,
        description="Live-only multi-agent MT5 scalping desk. No paper trading, no simulator.",
        lifespan=lifespan,
    )
    app.state.desk = desk
    app.state.settings = cfg
    app.add_middleware(GZipMiddleware, minimum_size=1200)

    def require_key(
        request: Request,
        authorization: Annotated[str | None, Header()] = None,
        x_desk_key: Annotated[str | None, Header()] = None,
    ) -> None:
        token = ""
        if authorization and authorization.lower().startswith("bearer "):
            token = authorization[7:].strip()
        elif x_desk_key:
            token = x_desk_key.strip()
        if not token or not constant_time_equals(token, app.state.settings.api_key):
            raise HTTPException(status_code=401, detail="Invalid or missing desk access key")

    @app.exception_handler(BrokerNotConfigured)
    async def _not_configured(_: Request, exc: BrokerNotConfigured):
        from fastapi.responses import JSONResponse

        return JSONResponse(status_code=503, content={"detail": str(exc), "code": "BROKER_NOT_CONFIGURED"})

    @app.exception_handler(BrokerError)
    async def _broker_error(_: Request, exc: BrokerError):
        from fastapi.responses import JSONResponse

        return JSONResponse(status_code=502, content={"detail": str(exc), "code": exc.code})

    @app.get("/api/v1/health")
    async def health() -> dict:
        return {
            "ok": True,
            "service": "kestrel-nine-desk",
            "version": cfg.version,
            "mode": "LIVE_ONLY",
            "time": iso(),
            "connector_ready": desk.connector is not None,
            "connector_error": desk.connector_error,
            "state": desk.state_label(),
        }

    @app.get("/api/v1/snapshot")
    async def snapshot(_auth: None = Depends(require_key)) -> dict:
        return desk.snapshot()

    @app.get("/api/v1/providers")
    async def providers(_auth: None = Depends(require_key)) -> dict:
        return {"providers": PROVIDERS}

    @app.post("/api/v1/account/connect")
    async def connect_account(payload: ConnectRequest, _auth: None = Depends(require_key)) -> dict:
        try:
            await desk.connect_account(payload)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        return desk.snapshot()

    @app.post("/api/v1/account/disconnect")
    async def disconnect_account(_auth: None = Depends(require_key)) -> dict:
        await desk.disconnect_account()
        return desk.snapshot()

    @app.post("/api/v1/trading/arm")
    async def arm(payload: ArmRequest, _auth: None = Depends(require_key)) -> dict:
        try:
            await desk.arm(payload.armed, flatten=payload.flatten)
        except ValueError as exc:
            raise HTTPException(status_code=409, detail=str(exc)) from exc
        return desk.snapshot()

    @app.post("/api/v1/trading/flatten")
    async def flatten(_auth: None = Depends(require_key)) -> dict:
        await desk.arm(False, flatten=True)
        return desk.snapshot()

    @app.post("/api/v1/trading/close/{position_id}")
    async def close_position(position_id: str, _auth: None = Depends(require_key)) -> dict:
        await desk.close_position(position_id, "manual")
        return desk.snapshot()

    @app.patch("/api/v1/settings")
    async def patch_settings(payload: SettingsPatch, _auth: None = Depends(require_key)) -> dict:
        try:
            await desk.update_config(payload)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        return desk.snapshot()

    @app.get("/api/v1/trades")
    async def trades(
        _auth: None = Depends(require_key),
        limit: Annotated[int, Query(ge=1, le=500)] = 100,
        offset: Annotated[int, Query(ge=0)] = 0,
        symbol: str | None = None,
        status: str | None = None,
    ) -> dict:
        return {
            "items": db.list_trades(limit=limit, offset=offset, symbol=symbol, status=status),
            "stats": db.trade_stats(),
        }

    @app.get("/api/v1/trades/{trade_id}")
    async def trade_detail(trade_id: int, _auth: None = Depends(require_key)) -> dict:
        detail = db.trade_detail(trade_id)
        if detail is None:
            raise HTTPException(status_code=404, detail="Trade not found")
        return detail

    @app.get("/api/v1/events")
    async def events(_auth: None = Depends(require_key), limit: Annotated[int, Query(ge=1, le=500)] = 100) -> dict:
        return {"items": db.list_events(limit)}

    @app.get("/api/v1/agents")
    async def agents(_auth: None = Depends(require_key)) -> dict:
        return {"agents": desk.snapshot()["agents"], "learning": db.learning_events(100)}

    @app.get("/api/v1/strategies")
    async def strategies(_auth: None = Depends(require_key)) -> dict:
        return {"items": db.list_strategies()}

    @app.get("/api/v1/ledger")
    async def ledger(_auth: None = Depends(require_key)) -> dict:
        return {"summary": db.ledger_summary(), "trades": db.trade_stats(), "agent_stats": db.agent_stat_rows()}

    @app.get("/api/v1/ledger/export")
    async def export_ledger(_auth: None = Depends(require_key)) -> dict:
        return db.export_ledger()

    @app.websocket("/ws/live")
    async def live_socket(websocket: WebSocket, token: str = Query(default="")) -> None:
        auth = websocket.headers.get("authorization", "")
        provided = auth[7:].strip() if auth.lower().startswith("bearer ") else token
        if not provided or not constant_time_equals(provided, app.state.settings.api_key):
            await websocket.accept()
            await websocket.close(code=4401)
            return
        await websocket.accept()
        try:
            while True:
                await websocket.send_json(desk.snapshot())
                await asyncio.sleep(0.5)
        except WebSocketDisconnect:
            return
        except Exception:
            try:
                await websocket.close()
            except Exception:
                pass

    return app


def run() -> None:
    import uvicorn

    host = os.environ.get("KESTREL_HOST", "127.0.0.1")
    port = int(os.environ.get("KESTREL_PORT", "8787"))
    uvicorn.run("kestrel.main:create_app", factory=True, host=host, port=port, log_level="info", proxy_headers=True)


if __name__ == "__main__":
    run()
