# Visual system — "Kestrel flight deck"

Kestrel Nine is an **Operate** surface: a mission-control instrument for real money, not a marketing page. The visual language is an original night-flight instrument panel: ink-black background, warm bone text, amber signal accent, mint for profit/long, coral for loss/short, blue for system/latency. No generic gradient cards, no stock broker imagery, no other project's UI.

## Tokens

| Token | Value | Use |
|---|---|---|
| Void | `#070A0F` | canvas |
| Deep | `#0A1017` | canvas gradient |
| Surface | `#0E151E` | panels and sheets |
| Surface 2 / 3 | `#141E2A` / `#1B2836` | chips, controls, tracks |
| Line | `#223142` | 1 dp panel borders |
| Bone | `#F4EFE3` | primary text |
| Muted / Faint | `#8D9AAA` / `#5E6C7C` | secondary / tertiary text |
| Amber | `#F7B955` | brand, primary action, armed/standby, highlights |
| Mint | `#55E6B8` | positive P&L, long, ready |
| Coral | `#FF6B6B` | loss, short, danger, risk latch |
| Blue | `#7AA2FF` | latency/execution, memory |
| Violet | `#B69CFF` | crypto education accent |

Typography: bundled **Space Grotesk** variable font for display and body; **JetBrains Mono** variable font for market data, labels and numbers. All-caps mono micro-labels with 1.2–1.8 sp tracking give the instrument feel; large monospaced figures keep P&L scannable. Both fonts are OFL-licensed (see `android/licenses/`).

## Identity

The mark is a nine-feather kestrel wing drawn as nine amber strokes from a single eye point. It is rendered in Compose Canvas for the in-app header/hero and as an adaptive vector icon. The nine feathers echo the nine agents.

## Layout and motion

- 18–20 dp screen gutters, 22 dp panel radius, 1 dp borders; no drop shadows, just edge light and restrained accent borders.
- Background: vertical ink gradient, 34 dp faint grid, soft amber glow top-right and blue glow lower-left drawn behind content.
- One primary action per screen: amber (or mint for ARM). Destructive actions use coral text/outline and always confirm.
- Live elements pulse subtly (6–7 dp dots, 1.1 s alpha loop); numbers never animate distractingly.
- Bottom rail uses five tabs with an amber pill around the active icon; content scrolls underneath with bottom padding.
- Motion is limited to pulses and native Material sheet/dialog transitions; functional clarity beats decoration.

## Screen hierarchy

1. **Local boot** — the app connects to the on-device desk automatically; no URL/key pairing screen.
2. **Connect** — three-step flight plan with segmented progress: broker card grid → MT5 credentials + server chips → risk sliders + symbol chips. Connecting becomes a four-step checklist.
3. **Desk** — equity hero with sparkline, guardrail warning strips, ARM/FLATTEN, per-symbol consensus deck with five vote cells, latency instrument (internal vs broker round-trip), open book, tape.
4. **Crew** — Conductor featured card, five voters, three control agents, live learning feed.
5. **Book** — actual performance panel, filters, trade list, bottom-sheet detail with vote snapshot and ledger trail.
6. **Lab** — memory vault counters, strategy shelf with learned weight bars, learning method, guardrails in force.
7. **Academy** — editorial video cards with custom generative Canvas art per topic; in-app YouTube search browser.

## Accessibility notes

- Live status is never conveyed by color alone: text labels (ARMED, STANDBY, RISK LATCH, LONG/SHORT, HOLD) accompany every color.
- Primary controls are 48–52 dp tall; tap targets are at least 34–40 dp with spacing.
- Body text uses 13.5–15 sp with comfortable line height on a near-black background; muted text is used for supporting information only.
- Confirmation dialogs guard flatten, close-position, disconnect and forget.
- Scrollable screens work with keyboard open (`imePadding` on forms) and respect system bar insets.
