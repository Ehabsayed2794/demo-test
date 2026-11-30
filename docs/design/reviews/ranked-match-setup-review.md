# Review — "Estimation — Ranked Match" (Match Setup)

> **Status: SUPERSEDED for V1 — 2026-11-14.** Ranked is deferred out of V1
> (`docs/decisions/2026-11-13-ranked-deferred-from-v1.md`). This file is kept as a record of
> the audit method, not as active work. Its **"Must fix — frame"** section was written on the
> mistaken premise that the product frame is portrait: the frame is **932 × 430 landscape**
> (D10, confirmed by the owner 2026-11-14) and the artifact's frame is therefore **compliant**.
> The product-logic findings (P1–P10), the accessibility measurements (A1–A7) and the note on
> `Match Found` apply unchanged whenever Ranked returns.

- **Artifact:** `docs/design/incoming/ranked-match.html` (saved Claude Artifact bundle, 273 KB)
- **Source of truth reviewed:** `docs/design/incoming/extracted/script-template.txt` (template + CSS + app JS)
- **Reviewed:** 2026-11-03, DOM/computed-style inspection (browser screenshots were unavailable)
- **Verify against:** `docs/rules/CANONICAL_RULES.md` (A2.4, A3.1–A3.3), `native/engine/.../RankLadder.kt`,
  `native/services/.../MatchmakingPort.kt`, `docs/adr/0003-native-ui-rebuild.md`

## Verdict

The **visual direction is right** — the token set, the type pairing, the three-column
"settings ledger" idea and the footer summary all read like the design system. It is the best
Estemshan surface produced so far.

The **product logic is not** ready. Three of the seven controls on the screen contradict the
canonical rules, the rank header states a rank the player cannot hold, and one approved token
was darkened until it fails contrast. It cannot be built as drawn; the corrections are small,
but they are decision-level, not styling-level.

## What is genuinely good

1. **Tokens are the real ones** — `#0D0A07 / #17130E / #1D1912 / #E8A33D / #F4B860 / #A8742A /
   #F0EADA / #A89F8E / #69C87E / #F25555`, Marcellus + Saira + Spline Sans Mono. No invented palette.
2. **On-gold text is correct**: the primary button and every active segment use
   `color: #2A1D0C` over the gold gradient. This is the exact defect the shipped build has
   (gold-on-gold) and this design fixes it.
3. **Real game numbers.** `Full · 18`, `Quick Rounds from 14`, `up to 5 extensions`,
   `Mini · 10` match `Bidding.kt` `GameType` exactly — 18/14/5 and 10/6/1. Not invented.
4. **Game Type selector is legitimate.** A2.4 says Ranked supports both types and the tier pool
   is orthogonal to Game Type. Offering Full/Mini here is allowed.
5. **Bot fill for *left* seats is legitimate** — the 2026-10-16 closure keeps "continue with the
   configured bot" after a departure.
6. **The footer summary is the best idea on the screen** — one line that repeats the whole
   configuration before committing to a queue.

## Must fix — product logic (blocking)

| # | Issue | Evidence |
|---|---|---|
| P1 | **Header states an impossible rung.** "Diamond II · 2,310 RP · 190 to Diamond I". Diamond II is 1,800 RP; 2,310 RP is **Royal III**; 2,310 + 190 = 2,500 = **Royal II**. The delta is right for Royal III → Royal II; the tier labels are wrong on both ends. | `RankLadder.kt` L43–51 |
| P2 | **"Skill band — capped at your rank, ‹ Diamond ›" lets the player choose their matchmaking pool.** The pool is server-derived and the port takes no tier by design. A user-selectable band in Ranked is a smurf / farming vector, and the control misrepresents how matchmaking works. | `CANONICAL_RULES.md` A2.4; `MatchmakingPort.kt` (RD9, "search takes no tier") |
| P3 | **Bots as starting opposition in RANKED.** "Bot difficulty — fills empty / left seats" plus "Empty seats fill with bots at your chosen difficulty". The 4-minute bot-takeover rule lives in the **Unranked** section; Ranked has no vote and no pause. Bots filling a Ranked seat decide RP. At minimum this is an unapproved rule change arriving through a UI. | `CANONICAL_RULES.md` L290, L310 |
| P4 | **Mini halves RP and the screen never says so.** A2.4: Mini Ranked RP = 50 % of Full, applied to the final delta. `Mini · 10` here reads like a shorter, equal-value match. | `CANONICAL_RULES.md` L243–244 |
| P5 | **No RP-at-stake anywhere.** The screen shows 2,310 RP and never says what this match can cost or earn, while A2.4/RD5 make the delta tier-, type- and asymmetry-dependent. Even a range ("+18 … −14 RP") belongs before Search. | A2.4, RD5 |
| P6 | **Fabricated live telemetry**: "1,248 IN QUEUE", "312 PLAYING", "Est. wait ~15 s", "Widening search radius…". There is no pool resolver yet (S56 is a seam), and the tier band is deterministic — a "widening radius" cannot exist in Ranked. | `docs/agents/project-memory.md` S56; `MatchmakingPort.kt` |
| P7 | **Spectate ON in Ranked.** No spectate capability exists in the engine, and in Ranked it is a stream-sniping surface. Chat ON has the same "is this a ranked-allowed feature?" question. | grep: no `spectate` symbol in `native/` |
| P8 | **Seven player-chosen variables before Search.** Game type, timer, spectate, chat, bot difficulty, calculation, skill band, bot personality. A ranked queue should have a **fixed ruleset** plus at most one or two legitimate choices (game type). The rest is decision fatigue and competitive unfairness. | design intent vs A3 |
| P9 | **`Match Found` has no countdown and no seats.** The overlay renders "MATCH FOUND / Take Your Seat / Decline / Accept & Play" with an empty `.found-seats` (filled only by JS) and a CSS 9 s bar with no digits. A reviewer cannot see the state that matters most. | DOM: `foundSeats` empty, `.accept-bar` animation only |
| P10 | **Missing states:** no error/offline, no "queue timed out", no cancel confirmation, no leave/forfeit warning, no "you are about to lose RP" on Decline. Decline in Ranked is a real cost decision shown as a plain secondary button. | three views exist: setup / search / found |

## Must fix — accessibility (all measured, not estimated)

| # | Issue | Measured |
|---|---|---|
| A1 | **An approved token was darkened below AA.** The design uses `--ink-faint: #6F685B`, not the system's `#8A8272`. | 3.35:1 on `#17130E`, 3.81:1 on black. The approved `#8A8272` would be 4.92:1 / 5.52:1. |
| A2 | **The failure is everywhere**, because `--ink-faint` carries every section label and meta line: "Game Type", "Decision Timer", "Table Options", "Bot Difficulty", "Calculation", "Skill Band", "Bot Personality", "Season of Sands · Ranked", "2,310 RP · 190 to Diamond I". | 22 text runs below 11 px in the setup view alone |
| A3 | **Tiny type by design.** Sizes present: 7.5, 8, 8.5, 9, 9.5, 10 px. "ON" is **7.5 px**. | minimum 7.5 px |
| A4 | **Touch targets are 28 px tall.** Segments (Full/Mini, 5s–20s, difficulty, calculation, personality) measure 28 px; only the primary button is 44 px. Android needs ≥ 48 dp. | `button.active` h = 28 |
| A5 | **State is signalled by colour alone.** Active vs inactive differs only in gold fill + text colour; border is 0.67 px transparent vs 0.67 px `rgba(255,240,210,.07)`; `font-weight` is 600 in both. Violates hard rule 5 in the rebuild prompt. | computed styles, active vs inactive |
| A6 | **No semantics on any control.** Not one `aria-pressed` / `aria-selected` / `role` on the 20 interactive elements. On Android this becomes "unlabelled toggle" to TalkBack. | 20/20 controls with no state attribute |
| A7 | **9 px is not a font scale that survives 1.3×** — at 1.3× a 7.5 px label becomes 9.75 px inside a 28 px control. The layout cannot absorb it. | — |

## Must fix — frame  *(withdrawn 2026-11-14 — see the status note above)*

- The artboard is **932 × 430 landscape**, auto-scaled by a `fit()` transform. **That is the
  correct product frame (D10).** This section claimed the product is 360 × 800 portrait; that
  claim is wrong and is withdrawn. The only surviving point is that the review saw the design
  through a `fit()` scale, so measurements are in artboard units, not device dp.
- Landscape also puts the primary action where a thumb cannot reach it while holding a phone.
  *(withdrawn — in landscape the bottom edge is the natural thumb zone.)*
- ~~**This is the single most expensive correction.** Either the screen is re-cut portrait, or the
  information architecture changes (see below).~~ *(withdrawn.)*

## Suggested re-cut — kept for whenever Ranked returns (not V1 work)

1. **Header:** rank badge + `2,310 RP · Royal III → Royal II in 190` (corrected ladder), season name.
   *No* pointer/hand icon that isn't a real control.
2. **One match card, not seven groups.** Ranked rules are fixed: show them as facts, not choices —
   `Full · 18 rounds`, `15 s turns`, `25+5 s bidding`, `bots only after a seat is left`.
3. **The only two choices**: Game Type (Full / Mini, with `Mini · half RP` printed under it) and
   nothing else. Everything else moves to Settings.
4. **RP at stake line** under the card: `Win +18 … Lose −14` (+ mixed-tier / private-cap note if it applies).
5. **Sticky footer**: summary line + gold `Search` with `#2A1D0C` label, ≥ 56 dp, thumb-reachable.
6. **Search state:** elapsed timer (`0:12` in mono), one honest line ("Matching Diamond III – Diamond I"),
   Cancel. No queue counters, no "widening".
7. **Found state:** four named seats with accept ticks, a mono countdown (`0:09`), Decline
   labelled with its cost (`Decline · −6 RP`).
8. **Error / timeout state:** defined before build.

## Note on process

This screen was reviewed as an **artifact**, not as an approved artboard. If Ranked returns, it
becomes buildable only when it is (a) corrected on P1–P10, and (b) signed off in `docs/design/`
as the S36 setup artboard on the 932 × 430 frame.
