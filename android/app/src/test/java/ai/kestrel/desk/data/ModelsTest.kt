package ai.kestrel.desk.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    @Test
    fun parsesLiveSnapshotWithVotesAndAgents() {
        val sample = """
            {
              "server_time": "2026-12-28T10:00:00+00:00",
              "mode": "LIVE_ONLY",
              "state": "LIVE · ARMED",
              "account": {
                "paired": true, "provider_name": "IC Markets", "login": "12345678", "server": "ICMarketsSC-Live01",
                "broker": "IC Markets", "currency": "USD", "account_type": "REAL", "leverage": 500,
                "balance": 10000, "equity": 10012.5, "free_margin": 9900, "trade_allowed": true,
                "connected": true, "status": "connected", "armed": true, "state": "LIVE · ARMED",
                "daily_pnl": 12.5, "daily_pnl_pct": 0.125, "daily_loss_limit_pct": 2.0, "daily_halted": false
              },
              "desk": {"target_cycle_ms": 9.0, "ticks_processed": 4021, "active_symbols": ["XAUUSDm", "BTCUSD.raw"]},
              "latency": {"budget_ms": 9.0, "cycle_p95_ms": 2.4, "within_budget_pct": 99.8, "exec_p50_ms": 82.1},
              "stats": {"total_trades": 2, "closed_trades": 1, "open_trades": 1, "wins": 1, "losses": 0, "win_rate": 100.0, "total_pnl": 18.4, "profit_factor": 18.4, "realized_curve": [18.4]},
              "positions": [{"id": "55", "symbol": "XAUUSDm", "side": "BUY", "volume": 0.12, "open_price": 2000.0, "current_price": 2001.2, "stop_loss": 1999.2, "take_profit": 2001.0, "profit": 14.4, "opened_at": "2026-12-28T09:59:00+00:00", "partial_done": true}],
              "signals": [{"symbol": "XAUUSDm", "direction": 1, "side": "BUY", "score": 0.71, "consensus": 0.71, "agreeing": 4, "active": 5, "tradeable": true, "reason": "Consensus cleared every gate", "regime": "trend", "spread": 0.2, "votes": [{"agent": "trend", "callsign": "K1 · VECTOR", "direction": 1, "confidence": 0.8, "horizon_seconds": 24, "rationale": "EMA slope", "features": {"z": 1.2}}]}],
              "agents": [{"id": "trend", "callsign": "K1 · VECTOR", "name": "Trend", "role": "Structure", "weight": 1.12, "wins": 3, "losses": 1, "accuracy": 75.0, "pnl": 12.0, "signal": "long", "direction": 1, "confidence": 0.8, "rationale": "EMA slope"}],
              "strategies": [{"id": 1, "symbol": "XAUUSDm", "name": "Kestrel Fusion · XAUUSDm", "version": 2, "params": {"weights": {"trend": 1.12}}, "trades": 25, "wins": 15, "pnl": 44.2, "weight": 1.0, "active": 1, "win_rate": 60.0}],
              "events": [{"id": 1, "ts": "2026-12-28T09:59:00+00:00", "type": "trade_opened", "payload": {"symbol": "XAUUSDm"}}],
              "ledger": {"trades": 2, "events": 10, "trade_events": 4, "learning_events": 8, "strategies": 2, "append_only": true, "retention": "permanent"},
              "config": {"symbols": ["XAUUSD", "BTCUSD"], "risk_per_trade_pct": 0.5, "max_daily_loss_pct": 2.0, "max_open_positions": 3, "min_agreeing_agents": 3, "target_cycle_ms": 9.0},
              "equity_curve": [{"ts": "2026-12-28T09:50:00+00:00", "equity": 10000.0}, {"ts": "2026-12-28T10:00:00+00:00", "equity": 10012.5}],
              "learning_events": [{"id": 1, "agent": "trend", "symbol": "XAUUSDm", "outcome": 1.2, "weight_before": 1.0, "weight_after": 1.12, "pnl": 18.4, "note": "agreed"}],
              "providers": [{"id": "icmarkets", "name": "IC Markets", "region": "Global", "servers": ["ICMarketsSC-Live01"]}]
            }
        """.trimIndent()
        val snapshot = json.decodeFromString<Snapshot>(sample)
        assertEquals("LIVE_ONLY", snapshot.mode)
        assertEquals("LIVE · ARMED", snapshot.state)
        assertTrue(snapshot.account.armed)
        assertEquals("XAUUSDm", snapshot.desk.activeSymbols.first())
        assertEquals(2.4, snapshot.latency.cycleP95Ms, 0.001)
        assertEquals(1, snapshot.positions.size)
        assertTrue(snapshot.positions[0].partialDone)
        assertEquals(1, snapshot.signals[0].votes.size)
        assertEquals("K1 · VECTOR", snapshot.signals[0].votes[0].callsign)
        assertEquals(9, snapshot.ledger.tradeEvents + 5)
        assertTrue(snapshot.ledger.appendOnly)
        assertNotNull(snapshot.strategies[0].params)
        assertEquals(1.12, snapshot.learningEvents[0].weightAfter, 0.001)
    }

    @Test
    fun parsesMinimalAndUnknownFieldsSafely() {
        val snapshot = json.decodeFromString<Snapshot>("""{"mode":"LIVE_ONLY","future_field":42}""")
        assertEquals("UNPAIRED", snapshot.state)
        assertFalse(snapshot.account.connected)
        assertEquals(0, snapshot.agents.size)
        assertEquals("LIVE_ONLY", snapshot.mode)
    }

    @Test
    fun baseUrlPolicyAllowsHttpsAndEmulatorOnly() {
        val client = ApiClient()
        assertEquals("https://desk.example.com", client.normalizedBase("https://desk.example.com/"))
        assertEquals("http://10.0.2.2:8787", client.normalizedBase("http://10.0.2.2:8787/"))
        val remoteHttp = runCatching { client.normalizedBase("http://192.168.1.50:8787") }
        assertTrue(remoteHttp.isFailure)
        val invalid = runCatching { client.normalizedBase("not a url") }
        assertTrue(invalid.isFailure)
        val ws = client.websocketUrl("https://desk.example.com")
        assertEquals("wss://desk.example.com/ws/live", ws)
    }
}
