# Architecture

## System boundary

```text
┌──────────────────────────┐        HTTPS + WSS         ┌──────────────────────────────┐        MT5 Web Terminal WSS      ┌────────────────────┐
│  Kestrel Nine (Android)  │  Bearer desk key, JSON      │  Execution Desk (FastAPI)     │  MT5 login/password/server      │  Broker MT5 server │
│  Kotlin + Compose        │──────────────────────────▶│  agents · risk · ledger       │──────────────────────────────▶│  via Web Terminal  │
│  cockpit only, no crypto │◀──────────────────────────│  SQLite WAL append-only       │◀──────────────────────────────│  quotes / orders   │
└──────────────────────────┘        snapshots           └──────────────────────────────┘        ticks / orders           └────────────────────┘
```

The phone never holds the broker password after onboarding and never keeps trading by itself. The desk is the always-on execution authority and is the only holder of the MT5 credentials. `Mt5DirectBroker` signs in to the broker’s own MT5 Web Terminal directly — no broker API key, no desktop helper. `brokers/webterm.py` resolves the Web Terminal host from `known_hosts`/learned registry entries, probes candidates, and falls back to web discovery; resolved hosts are persisted in `data/webterm_hosts.json` and discovery patterns in `data/webterm_patterns.json`. An explicit host override can be supplied when connecting.

## Tick → order pipeline

1. `Mt5DirectBroker` receives live ticks from the direct MT5 Web Terminal connection and pushes each `Tick` into a bounded asyncio queue (non-blocking; dropped ticks are counted).
2. `TradingDesk._process_loop` takes one tick and starts a high-resolution timer.
3. `MarketBook` adds the quote (duplicate bid/ask pairs are ignored).
4. **Protection first:** `_manage_open_positions` checks time stop, early break-even and stepped trail for any position on that symbol. Broker-side stop loss remains the last line of defence.
5. If armed and flat on that symbol, Conductor calls the five signal agents synchronously (no network inside the budget), applies regime multipliers and learned weights, and produces `ConsensusDecision`.
6. Sentinel (RiskManager) checks daily latch, position caps, hourly ceiling, cooldown, margin level, symbol trade mode, spread/volatility gate, stop geometry and risk-based volume.
7. If allowed and elapsed ≤ `target_cycle_ms` (3–9 ms, hard max 9), Talon re-anchors protection to the latest quote, rejects stale entries beyond 0.35R adverse move, and sends a market order with an absolute stop loss (no take profit) and a unique `clientId`.
8. If elapsed exceeded the budget, the entry is **skipped** and `latency_skip` is appended to the ledger. The cycle is measured per quote, including non-trading quotes.
9. Reconciliation runs every second: positions/account are refreshed, unknown order outcomes are adopted by `clientId`, and tracked trades that vanished from the broker are finalised.

### Latency honesty

- `latency.cycle_*` measures in-process decision time from tick dequeue to order-dispatch decision (including DB weight lookup, agent math and risk checks, excluding the broker call).
- `latency.exec_*` measures the awaited broker/cloud order call separately.
- The app shows both. The 9 ms ceiling is never represented as a broker fill guarantee.

## Execution semantics

- **Entry:** market order with an absolute stop loss only. No naked orders: RiskManager refuses non-positive or zero-distance stops. There is no take-profit target and no partial close; the position runs until its stop, trail, time stop or manual close.
- **Early break-even:** at `early_breakeven_r` × R (default 0.20R), stop moves to entry ± max(spread, 0.03R, 2 ticks), only if safe against the current exit price.
- **Trail:** when `trailing_enabled` and peak favourable excursion ≥ `trail_start_r` × R (default 0.30R), the stop locks whole `trail_step_r` × R steps (default 0.25R), holding one step back (`(steps − 1) × step`). Only improved and safe stops are sent. Failed/modify-rejected updates are logged, never hidden.
- **Time stop:** after `time_stop_seconds`, a non-profitable position is closed.
- **Manual close / flatten:** sends market close orders; UI requires confirmation. Flatten also disarms the desk.
- **Daily loss latch:** when equity ≤ day-start equity × (1 − limit), the desk latches for the UTC day, disarms, appends `daily_loss_latch` and schedules a flatten. Re-arm is refused until the next UTC day.
- **Effect unknown:** timeouts on order calls are never retried. The client id is reconciled against live positions; unresolved outcomes are appended as `effect_unknown_unresolved`.
- **P&L source:** preference is broker deals (`profit + commission + swap`); if history is not ready, the last position snapshot is used and labelled `last_snapshot` in the ledger. The initial stop, peak favourable excursion and current stop are stored per trade; final broker deals own the realised total.

## Agent design

All agents are deterministic programmatic evaluators, not free-form LLM prompts. That keeps decisions reproducible, sub-9 ms, testable and auditable.

| Agent | Inputs | Direction | Confidence rule (summary) |
|---|---|---|---|
| Trend | EMA 6 vs EMA 24, 28-tick return sigma, 14-tick alignment | sign of EMA spread | tanh of z-score × alignment |
| Momentum | 6-tick ROC, sigma, last 4 tick signs | sign of ROC | tanh z-score × follow-through |
| Mean Reversion | 30-tick z-score, 32-tick efficiency ratio | opposite extreme | gates off when efficiency > 0.42 |
| Breakout | 25-tick prior high/low, thrust in ATR, expansion | breakout direction | tanh thrust × expansion |
| Order Flow | 20-tick up/down imbalance, spread drag | imbalance direction | |imbalance| × spread penalty |
| Risk | account, positions, config, spread, ATR, spec | veto/none | deterministic rules only |
| Execution | orders, break-even, stepped trail, time stop | executes | reports broker and cycle latency |
| Memory/Learner | closed trade, votes, risk amount, P&L | none | bounded per-symbol weight updates |
| Conductor | five opinions, regime, weights, cost | final call | weighted score, agreement, conflict, edge gates |

Regime multipliers: trend tape boosts Trend/Momentum/Breakout and dampens Reversion; range tape does the reverse; mixed is neutral. Weights are per agent + symbol and bounded 0.35–2.5.

## Permanent memory schema

- `trades`: one row per executed order; never deleted. Stores entry, risk, protection, P&L source, strategy version, vote snapshot (`votes_json`) and decision snapshot (`decision_json`).
- `trade_events`: opened, stop_tightened, closed, rejections/failures. Append-only triggers.
- `events`: desk-level tape (account events, approvals, rejections, stale/latency skips, latching, promotions). Append-only triggers.
- `learning_events`: one row per agent weight change with outcome, before/after weight, P&L, agreed/opposed note. Append-only triggers.
- `agent_stats`: cumulative wins/losses/P&L and current weight per (agent, symbol).
- `strategies`: versioned per symbol; a new version every 25 closed trades; old versions stay.
- `equity_snapshots`: periodic account equity for the chart.
- `account`: single live account row with Fernet-encrypted MT5 password, broker account id and the resolved Web Terminal host.
- `settings`: current `DeskConfig` JSON.
- `desk_state`: key/value state (armed flag, day-start equity, daily halt latch).

Secrets: broker password encrypted with Fernet using `KESTREL_ENCRYPTION_KEY` or a generated 0600 `desk.key`. API access key compared in constant time. Phone access key encrypted with Android Keystore AES-GCM. Remote cleartext HTTP is blocked by both app validation and Android network security config.

## Failure model

| Failure | Behaviour |
|---|---|
| Broker has no MT5 Web Terminal / discovery fails | connect returns an explicit error; no fake state. Supply the optional host override to bypass discovery. |
| Broker Web Terminal login fails | account status `error`, desk disarmed, detail shown in app; nothing traded |
| Order rejected | `order_rejected` event, symbol released, cooldown; no retry loop |
| Order timeout | `effect_unknown`; reconcile by client id; never blind-retry |
| Stop modify rejected | `modify_rejected` trade event; position keeps existing broker stop |
| Stream drops | app shows interrupted banner while reconnecting; desk keeps protecting open trades via broker stops and keeps reconciling |
| Desk restarts | reconnects stored account, resumes armed state if it was armed; open trades are reconciled from broker positions; memory persists |
| Daily loss hit | latch + disarm + flatten for the UTC day |
