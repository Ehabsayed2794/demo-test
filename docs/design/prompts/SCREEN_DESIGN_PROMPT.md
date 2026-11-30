# Screen design prompt — template

Use this for **one screen at a time**. Replace the three `{{...}}` fields in
§Screen. Everything else is locked by ADR 0003 and the shipped design system.

A filled example (Bidding, S12–S15) is at the bottom.

---

## PROMPT (copy from here)

You are designing **one** screen for **Estemshan** — a 4-player Egyptian trick-taking
card game for Android (13 tricks per round, King/Koz match titles, bidding is
Dash → Auction → Confirm → Estimates). You are replacing a screen that engineers built
without a designer; it has been rejected and is being rebuilt from scratch.

### 1. Screen

- **Name:** `{{SCREEN_NAME}}`
- **ID / route:** `{{SCREEN_ID}}`
- **The one job:** `{{WHAT THE PLAYER MUST SEE OR DECIDE IN 3 SECONDS}}`
- **Comes from:** `{{prev screen / action}}`
- **Goes to:** `{{success path}}` · `{{failure / cancel path}}`

### 2. Platform frame

- **Landscape only — 932 × 430** (D10, owner ruling; confirmed 2026-11-14). The canvas is
  fixed: every screen is authored at 932 × 430, including the artboards already in
  `docs/design/`. **No portrait artboard is produced; a portrait screen is non-compliant.**
- Draw inside the safe area the shipped artboards use: **26 px side margins, 16 px top and
  bottom**, leaving room for the status bar and the gesture bar. Keep the camera cutout in
  mind — the same screen must render with the notch on the left and on the right.
- Touch targets ≥ 48 dp. Primary action in the thumb zone of the **bottom-right** (and it
  must not be the only way to finish — a second reach at the bottom-left for the cancel).
- Must survive font-scale 1.3× and 5.5"–6.7" screens with **no clipping and no mid-word
  wrapping**. 430 dp of height is the tight axis: design to that one, not to the width.

### 3. Design language (locked — do not restyle)

"Estemshan — luxury Egyptian card club", dark OLED, black + gold.

| token | value | use |
|---|---|---|
| bg | `#0D0A07` | screen |
| surface | `#17130E` | cards/panels |
| surfaceHigh | `#1D1912` | raised panel |
| pill | `#1D1A16` | chips, tags |
| gold | `#E8A33D` | accents, primary fill |
| goldHi | `#F4B860` | hover/emphasis |
| goldDim | `#A8742A` | borders on gold |
| **on-gold text** | **`#2A1D0C`** | **any text on a gold fill** |
| ink | `#F0EADA` | primary text |
| inkDim | `#A89F8E` | secondary text |
| inkFaint | `#8A8272` | tertiary / meta |
| positive | `#69C87E` | success, +RP |
| error | `#F25555` | errors, −RP |
| hairline | `rgba(255,240,210,.07)` | dividers |

Type: **Marcellus** (titles, big numbers) · **Saira** (UI + body) ·
**Spline Sans Mono** (codes, RP, timer digits, deal labels).
Contrast: body ≥ 4.5:1, large text ≥ 3:1. Gold text on gold fill is forbidden.

### 4. Hard rules — these exact things failed on the shipped build

1. Every card the player holds must be **visible during bidding**, not only at the table.
2. A 13-card hand must fit **without clipping** — fan/overlap/scroll, never a cut-off row.
3. No label may wrap **mid-word** (this build produced "Cl ub s", "Di am on ds",
   "Beg inn er").
4. No raw Firebase UID, no `p1/p2/p3/p4`, no `Step 1 of 4`, no engine vocabulary on screen.
5. Every selected/disabled/pressed state must differ by more than colour alone.
6. At most ~15 % of the main column may be empty — the shipped screens were 60–75 % black.
7. Copy is product copy, in the game's voice, short enough to read at a glance.
8. Do not invent mechanics, stats, currencies or social features that the game does not have.

### 5. Deliverables

1. **Default state** artboard, **932 × 430 landscape**, annotated.
2. **All states:** loading, empty, your-turn, waiting-on-others, disabled, error,
   plus any state this screen owns.
3. **Spec sheet:** 4 dp spacing grid, component list with sizes, type styles used,
   and one line per region explaining why it is there.
4. **Device-parity checklist:** 10 checkboxes a reviewer can tick on a real phone.
5. **Defect-proof note:** for each of the 8 hard rules, one sentence on how this
   design satisfies it.

Ask me nothing before drafting — make the reasonable choice, mark it `ASSUMPTION`,
and list assumptions at the end.

---

## Filled example — Bidding (S12–S15)

- **Name:** Bidding
- **ID / route:** S12 Dash · S13 Auction · S14 Confirm · S15 Estimates — one screen,
  four phases
- **The one job:** decide what to call, with your hand in sight and the auction in view
- **Comes from:** Choose Level / Room start / previous round result
- **Goes to:** Table (S19) on a locked call; back to lobby on cancel

Phases to design (same frame, only the decision zone changes):

| phase | player decides | must show |
|---|---|---|
| Dash | Dash Call (0 tricks) or Decline | hand, round number, trump unknown |
| Auction | suit + trick count, or Pass | hand, current top bid, who bid it |
| Confirm | lock the call | hand, own call, min/max bounds |
| Estimates | estimate per player | hand, seats, running total |

Layout constraints for this screen:

- The **hand is permanent** — bottom third, 13 cards, overlapped fan, playable cards
  raised, illegal ones dimmed but tappable with a reason.
- The **auction strip** replaces the empty middle: seat, suit, tricks, in order.
- Suit picker: 5 pills, icon + label, **no fixed-width circle** (that is what broke
  "Clubs"). Label sits beside the icon, never under it.
- Timer ring counts at selected + 5 s (S37) — must read without covering the hand.
- Primary action = gold fill with `#2A1D0C` label; secondary = outline `#8A8272`.
