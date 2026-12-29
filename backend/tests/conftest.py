from __future__ import annotations

from datetime import UTC, datetime

import pytest


@pytest.fixture(autouse=True)
def fixed_desk_clock(monkeypatch):
    def _now() -> datetime:
        return datetime(2026, 1, 5, 13, 0, tzinfo=UTC)

    monkeypatch.setattr("kestrel.engine.desk.utcnow", _now)
