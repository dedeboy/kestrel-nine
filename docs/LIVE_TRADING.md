# Live trading runbook

## Before you connect

1. Confirm the account is the one you intend to trade. Use a broker account you can afford to lose.
2. Have ready: broker provider, MT5 login, MT5 **master** password (investor password is read-only and cannot trade), exact server name. If you know your broker’s Web Terminal host, keep it handy as an optional override.
3. No broker API key or Windows PC is needed. The desk connects with your MT5 login, password and exact server name through the broker’s MT5 Web Terminal. The protocol is unofficial; start on a demo account.
4. Decide the guardrails: risk per trade, daily loss latch, max open positions, minimum agents, allowed symbols.
5. Keep the desk process online (Linux/VPS or the Android terminal) and deploy it behind HTTPS/WSS for a physical phone.

## Start the desk

```bash
cd backend
cp .env.example .env
# edit .env:
# KESTREL_API_KEY=<long random value>
../scripts/run_backend.sh
```

Verify:

```bash
curl http://127.0.0.1:8787/api/v1/health
curl -H "Authorization: Bearer $KESTREL_API_KEY" http://127.0.0.1:8787/api/v1/snapshot | head -c 400
```

For Docker:

```bash
docker build -t kestrel-desk backend
docker run -d --name kestrel -p 127.0.0.1:8787:8787 \
  -e KESTREL_API_KEY=... \
  -v kestrel-data:/data kestrel-desk
```

Put Caddy/Nginx/Cloudflare Tunnel in front for TLS and WebSocket.

## First live connection

1. Start `./scripts/run_mobile.sh`, open the app (it connects to the local desk automatically), choose broker, enter credentials (add the optional Web Terminal host if automatic discovery fails), set risk, press **Connect live account**.
2. Wait for the Web Terminal login. If it fails, the error detail appears; check your MT5 login/password/server name, whether your broker offers an MT5 Web Terminal, and the Web Terminal host override.
3. Confirm the app shows **CONNECTED · STANDBY**, correct broker/server (and resolved Web Terminal host in Settings), symbols streaming (tick count rising), and no error banner.
4. Watch the Crew screen: five voting agents publish signals as ticks arrive. Confirm the probability gates behave.
5. Only then press **START AGENTS**. Start with minimum size and a small risk percentage.

## While running

- The phone is only the cockpit; closing it does not stop the desk.
- **Disarm** stops new entries; open positions keep broker stops and Talon management on the desk.
- **Flatten** (confirmed) disarms the desk and sends market closes.
- **Risk latch** disarms, flattens and blocks re-arm until next UTC day.
- If the desk or network dies, broker-side stop losses remain on open positions but early break-even and trailing management pauses. Reconnect the desk as soon as possible; reconciliation will adopt open positions and close missing trades.

## Backups

Back up `data/kestrel.sqlite3` (plus `-wal`/`-shm` when running, or use SQLite online backup) and `data/desk.key` (or your `KESTREL_ENCRYPTION_KEY`). Losing `desk.key` means the stored MT5 password cannot be decrypted; memory in SQLite is unaffected, but you must re-enter credentials.

## Incident checklist

- **Order rejected:** read the Desk tape / event log (`order_rejected`) for broker message; verify symbol, market hours, margin and trade permissions.
- **`effect_unknown`:** do not repeat the order manually until you check the broker terminal. The desk checks by client id and logs resolution.
- **Stale quote skip:** normal when price moves more than 0.35R between decision and dispatch.
- **Latency skip:** internal cycle exceeded budget; check VPS CPU, symbol count, SQLite load. Reduce symbols or raise the budget up to 9 ms.
- **Daily latch:** next UTC day, re-arm; review the Book and Lab before increasing risk.
- **Broker password change:** disconnect and reconnect with the new master password from the app. The direct connector opens a new Web Terminal session; memory is preserved.

## What to verify before risking meaningful capital

1. Direct connector status connected and broker account type is REAL (or intentionally DEMO, labelled).
2. Tick counters increment on all selected symbols.
3. Crew rationale responds to live tape; no stale signals.
4. Latency p95 inside budget; broker round-trip visible.
5. A manually confirmed single minimum-size trade opens with its stop loss visible at the broker and appears in the Book with five votes.
6. Close that trade; confirm P&L, deal source and learning updates in Lab.
7. Only then increase risk gradually.
