# Kestrel Nine — live multi-agent MT5 scalping desk

Kestrel Nine is a **new, standalone** project: a native Android cockpit plus an always-on Python execution desk that routes **real MetaTrader 5 orders** directly through your broker’s MT5 Web Terminal. Nine specialist agents work as one team, every decision is voted and logged, and trade memory is append-only forever.

The visual identity and UI are original to this project. No other project in this workspace was copied or reused.

---

## Read this first — what is and is not promised

- **No 98.7% accuracy promise.** No honest system can guarantee a win rate. Kestrel displays the *actual* closed-trade win rate, profit factor, average win/loss and drawdown from broker P&L. It may be below 50% at times; the risk engine exists because losses are certain to happen.
- **No guaranteed 9 ms broker fill.** Kestrel enforces a **9 ms in-process decision budget** (configurable 3–9 ms, never above 9). If a signal takes longer, the entry is skipped. The app separately shows the measured broker round-trip. Retail MT5 order round-trips depend on broker, network, terminal host and latency.
- **No "always bags every profit" claim.** The profit-protection agent moves the stop to early break-even and trails it in R-steps on every tick; there is no take-profit target or partial close. A trade can still gap through a stop or slip, especially on gold and crypto.
- **Live-only in production.** There is no paper-trading or simulator connector in the shipped backend. The only production connector is `Mt5DirectBroker`, a universal MT5 Web Terminal client that authenticates with only your broker’s MT5 login, password and server name — no broker API key and no Windows terminal required. An optional Web Terminal host override is available when automatic host discovery cannot find a broker. Broker demo accounts are clearly labelled **BROKER DEMO**; they are still routed to the broker, not simulated by Kestrel. A `FakeBroker` exists only under `backend/tests/` and can never be selected by the app.
- **Risk warning.** Trading leveraged FX, metals, indices and crypto can lose more than you expect. Start with an account you can afford to lose and keep risk per trade small. This is software, not financial advice.

---

## What you get

| Piece | Path | What it does |
|---|---|---|
| Native Android app | `android/` | Jetpack Compose, original dark "flight deck" UI, broker setup, live P&L, agent crew, trade book, learning lab, in-app video library |
| Installable APK | `dist/kestrel-nine-debug.apk` | Debug-signed APK for direct sideloading |
| Execution desk | `backend/` | FastAPI + WebSocket, universal MT5 Web Terminal connector, nine-agent voting engine, risk manager, permanent SQLite ledger |
| Tests | `backend/tests/`, `android/app/src/test/` | 33 backend tests and 3 Android JVM tests; use a test double only in tests |
| Docs | `docs/` | Architecture, live-trading runbook, visual system |
| Scripts | `scripts/` | `run_backend.sh`, `build_apk.sh` |

### The nine agents

| # | Callsign | Role | Can it block a trade? |
|---|---|---|---|
| K1 | VECTOR · Trend | EMA structure, slope, consistency | Votes |
| K2 | SURGE · Momentum | Micro-impulse z-score and follow-through | Votes |
| K3 | TIDE · Mean Reversion | Stretch from equilibrium, only in ranging tape | Votes |
| K4 | LANCE · Breakout | Range expansion and thrust | Votes |
| K5 | PULSE · Order Flow | Tick imbalance / pressure | Votes |
| K6 | SENTINEL · Risk | Position size, daily loss latch, spread, margin, cooldowns, trade caps | Hard veto |
| K7 | TALON · Execution | Live routing, early break-even, stepped trail, exits | Executes and protects |
| K8 | ARCHIVIST · Memory | Append-only ledger, per-symbol weight learning, strategy versions | Never forgets |
| K9 | CONDUCTOR · Coordinator | Weighted consensus, regime adjustments, conflict and cost gates | Final call |

A trade needs at least **3 of 5** voting agents (configurable 2–5), weighted consensus above the threshold (default 38%), edge above spread plus slippage, no strong opposing bloc, and Sentinel's approval. Details: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

---

## Quick start

### 1. Start the local desk on your phone/terminal

Live MT5 needs no broker API key, no Windows PC and no desk pairing. The desk connects directly to your broker’s MT5 **Web Terminal** using only the MT5 account number, master password and exact server name — one universal connector for any broker that offers a Web Terminal.

```bash
./scripts/run_mobile.sh
```

The desk listens only on `127.0.0.1:8787`. Health check: `curl http://127.0.0.1:8787/api/v1/health`.

> Keep the desk running in the background while agents manage live positions. If the process stops, broker-side stops remain, but Talon management pauses. For a remote/VPS desk set `KESTREL_HOST=0.0.0.0` and `KESTREL_API_KEY`, and build the APK with `-PkestrelDeskUrl=https://your-desk -PkestrelLocalKey=<same key>`.

### 2. Install and open the app

- Sideload `dist/kestrel-nine-debug.apk` on Android 8.0+ (allow install from unknown sources), **or** build it with `./scripts/build_apk.sh`.
- The app connects automatically to the local desk at `127.0.0.1:8787`; there is no URL or access-key screen.

### 3. Add your broker and start agents

1. **Choose broker** (IC Markets, Deriv, Exness, Pepperstone, XM, OANDA, FXCM, Tickmill, RoboForex, Vantage, OctaFX, or Other MT5).
2. **Enter MT5 login, master password and exact server** (for example `ICMarketsSC-MT5` or `DerivSVG-Server`). The desk resolves the broker’s MT5 Web Terminal host from the server name (cached per server, with live probe/discovery fallback) and begins streaming symbols. If discovery fails, enter the broker’s Web Terminal host in the optional **Web Terminal host** field. Switch brokers anytime by connecting another account; no broker API key is used.
3. **Set guardrails**: risk per trade, daily loss latch, max open positions, minimum agents, symbol universe (gold, silver, crypto, FX, indices, custom broker symbols up to 40).
4. **Start agents.** Tap **START AGENTS**; agents trade live only while running. Open positions are managed by Talon and broker-side stops even if you later stop agents.

If your broker does not expose an MT5 Web Terminal, the connect call returns an explicit error and no state is faked. Nothing is simulated.

---

## What the app shows

- **Desk** — live equity, day P&L, equity curve, arm/disarm, flatten (confirmed), per-symbol consensus with all five votes, measured latency (internal cycle vs broker round-trip), open positions with broker stop loss, live tape.
- **Crew** — all nine agents: signal, confidence, rationale, learned weight, accuracy and P&L; recent weight updates.
- **Book** — actual broker P&L stats, filterable trades, full details for each trade (entry/exit, risk, vote snapshot, every ledger event). No delete action exists.
- **Lab** — permanent memory counters, strategy versions and their learned agent weights, how learning works, guardrails in force.
- **Academy** — an original illustrated video library (EA design, multi-agent desks, risk, MT5 routing, gold, crypto, latency, journaling). Cards open curated YouTube searches in an in-app browser; creators own their videos.
- **Settings** — tighten risk controls, edit symbols, or disconnect broker.

---

## How learning and memory work

- Every tick is evaluated by the five voting agents. The Conductor stores their opinions and the executed plan with the trade.
- When a trade closes, Archivist computes its realised R-multiple from broker P&L and updates each agent's weight **for that symbol**:
  - agreed and won → weight up; agreed and lost → weight down;
  - opposed and lost → weight slightly up; opposed and won → weight slightly down;
  - bounded between 0.35× and 2.5× so one trade cannot dominate.
- Every 25 closed trades a new strategy version is promoted; old versions remain forever.
- Tables `events`, `trade_events` and `learning_events` have SQLite triggers that abort any UPDATE or DELETE. `trades` aborts DELETE. There is no API endpoint or UI action to clear memory. Local mode stores the built-in localhost key in Android Keystore.
- Export/inspect with `GET /api/v1/ledger/export`; back up `backend/data/kestrel.sqlite3` and `backend/data/desk.key` together.

---

## Test and verify

```bash
# Backend (33 tests)
cd backend && .venv/bin/python -m pytest -q

# Android JVM tests (3 tests)
cd android && ./gradlew :app:testDebugUnitTest
```

Backend tests cover agent voting, risk vetoes, position sizing, append-only triggers, learning updates, strategy versioning, the full entry → early break-even → trail → close → learn flow, Web Terminal host discovery and host override, broker rejection auditing, failed connections never faking a state, API auth/connect/settings/arm/flatten/trade/ledger, symbol suffix resolution, direct MT5 Web Terminal request/result mapping and provider order options.

---

## Release assets

Each tagged release carries:

- `kestrel-nine-debug.apk` — debug-signed sideload APK
- `kestrel-nine-debug.apk.sha256` — checksum for the APK
- `kestrel-nine-backend-0.4.0.tar.gz` — installable execution desk source bundle (no `.env`, data or virtualenv)
- `kestrel-nine-source-0.4.0.zip` — full source archive
- `SHA256SUMS.txt` — checksums for all attached files

GitHub also exposes automatic source archives for every tag. `.github/workflows/ci.yml` runs backend and Android tests on pushes/PRs; the manual `release` workflow rebuilds and attaches the same asset set from a chosen tag.

## Limits you should know

- **MT5 access uses the broker’s MT5 Web Terminal** via the free `mt5direct` protocol. Your broker must expose a Web Terminal; some brokers do not. The protocol is unofficial, so test on a demo account first. You can replace `Mt5DirectBroker` with your own connector implementing `BrokerConnector`.
- **First connection** depends on your broker’s Web Terminal discovery and login; known hosts/patterns are tried first, then the desk probes candidates and can search the web, caches resolved hosts in `data/webterm_hosts.json`, and shows the phase. Supply the optional host override if discovery fails.
- **Sizing for non-USD account currencies** is approximate. Use a USD account or validate volumes in your broker terminal. The broker remains the final authority on margin and volume.
- **Gaps and slippage** can exceed planned risk on gold, crypto and news events. Broker-side stops are always attached; Sentinel refuses entries with non-positive protection.
- **Order outcome uncertainty is never retried blindly.** A timed-out broker call is marked `effect_unknown`; reconciliation looks for the live position by client id. If it never appears, the order is not re-sent automatically.
- **Broker symbol suffixes** are resolved automatically (`XAUUSD` → `XAUUSDm`, `BTCUSD` → `BTCUSD.raw`, etc.). Unavailable symbols are skipped; if none resolve, the desk reports an error and does not trade.
- **Broker server presets are starting points.** Server names change; always enter the exact server shown in your MT5 login window. "Other" lets you enter any MT5 server.
- **The APK is debug-signed.** For production distribution, build a release signed with your own keystore.

---

## Project layout

```text
kestrel-nine/
├── android/                 # Native Kotlin + Jetpack Compose app
├── backend/                 # FastAPI live execution desk
│   ├── kestrel/agents/      # Nine-agent crew, risk, learner
│   ├── kestrel/brokers/     # Universal direct MT5 Web Terminal connector, no paper connector
│   ├── kestrel/engine/      # Market tape, tick pipeline, trading desk
│   └── tests/               # FakeBroker lives ONLY here
├── dist/kestrel-nine-debug.apk
├── docs/
├── scripts/
├── .github/workflows/       # CI + manual release builder
└── README.md
```
