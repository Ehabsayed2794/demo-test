# V1 Artboard Plan — Estemshan

- **Date:** 2026-11-14 · **Status:** PLAN ONLY — no code, no Compose, no HTML, no artboards are produced by this file.
- **Scope:** the per-screen design plan that turns the agreed build order into artboards for the **non-ranked V1**: `ROOM` + `UNRANKED` only.
- **Source of truth for order, status and track grouping:** `docs/design/SCREEN_BY_SCREEN.md` (owner ruling 2026-11-09; confirmed by `docs/decisions/2026-11-13-ranked-deferred-from-v1.md`). Where any other document disagrees on order or status, SCREEN_BY_SCREEN wins — and this plan says in each case where the other document is stale (§9).
- **Frame:** landscape, fixed **932×430 (D10)**. Safe area 26 px side margins, 16 px top/bottom, notch left and right. **No portrait artboard is produced; portrait is non-compliant** (C1 RESOLVED — owner, 2026-11-14, `SCREEN_BY_SCREEN.md:11`; `SCREEN_DESIGN_PROMPT.md:27` re-cut; C1 row).
- **Design language (locked):** Royal Egyptian Card Club — dark OLED black + gold. Tokens in `docs/UI_UX_ROADMAP.md` §4.1 / `SCREEN_DESIGN_PROMPT.md` §3; **the locked, approved token and component language lives in `docs/design/Estimation Design System Foundation.html`** (new tokens approved there: `koz #9C8FD0`, `affirm #69C87E`, `redSuit #E0545B`, `backBlue #12284A`, `backBlueHi #244B7E` — region 07). Type: Marcellus (display) · Saira (body) · Spline Sans Mono (numerals/codes).
- **One screen at a time.** The owner reviews and approves each artboard before the next is produced (`SCREEN_BY_SCREEN.md:20`; ADR 0003 items 3/5, `docs/adr/0003-native-ui-rebuild.md:50-64`). This plan is the queue, not a batch.
- **Working rules for this document:**
  - Where sources disagree, the conflict is **listed (§9), not resolved**.
  - Where sources are silent, the item is marked **OPEN** with a recommendation, and the screen is **not scheduled** until the owner rules.
  - `file:line` citations are given for every factual claim about current state. Citations to code were **verified at HEAD (2026-11-14)** unless labelled
    "per <source> — not re-verified at HEAD". Pre-2026-11 file:line references in older docs are known-stale (§9, C-f) and are never copied forward without verification.
  - Engineering-days in `SCREEN_BY_SCREEN.md:37-77` measure implementation and are **not** reused here. Design hours are my own estimates; the basis is stated in §10.1.
  - Nothing here is invented: no game rule, statistic, currency or feature appears that is not in the sources. Where the sources are silent, see OPEN rows.

---

## 1. Surface arithmetic — 27 → N

### 1.1 What the "27 surfaces" is, and what it is not

Plan V2 carries the figure across its scope table, gap audit, P7/M7/V1-C11 gates and E7 work breakdown: `:204` (Android in-V1 row), `:385` ("27 identified: 4 implemented and wired, 7 partial, 7 design-only, 9 missing"), `:436-437` (gap-audit row), `:1028` (P7 — UI design, 168–280 h), `:1279-1280` (M7/M8), `:1352`, `:1533-1554` (E7), and `docs/design/SCREEN_BY_SCREEN.md:77` (the non-ranked spine "matches Plan V2's surface count (27 surfaces: 4 wired, 7 partial, 7 design-only, 9 missing) once the deferred screens are separated out").

**The 27 is never itemized anywhere in the repository.** No file lists the 27 IDs. What exists is only the decomposition **4 wired + 7 partial + 7 design-only + 9 missing = 27** (`NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:385`). It is internally inconsistent with the plan's own design inventory: Plan V2 `:383` says **"17 HTML files / 12 distinct screens on the fixed 932×430 landscape frame, S45 included"** — twelve designed screens can never map onto "7 design-only" without also reclassifying part of "4 wired" or "7 partial", and Plan V2 never says which. The 12 designed screens are all Ranked (§2.1), which would leave the "7 design-only" bucket unidentifiable among S45–S58.

**Verdict: the 27 cannot be closed by subtraction. It is not a superset of the non-ranked spine, and it is not itemizable from any source. The number is declared superseded for V1 by the 2026-11-13 ruling itself** (`docs/decisions/2026-11-13-ranked-deferred-from-v1.md:58-60` — "the '27 surfaces' figure in Plan V2 is superseded for V1"). This plan does not carry the number forward; the programme is defined by SCREEN_BY_SCREEN's spine table instead (§1.5).

### 1.2 The subtraction that can be shown — and fails to reconcile

Plan-V2 view (2026-10-22 baseline, `7a7e65c`), using the 2026-11-13 ruling's own words (`2026-11-13-ranked-deferred-from-v1.md:55-57` — S45–S58 leave the design programme):

| Step | Surface(s) | Ruling that removes it from V1 |
|---|---|---|
| Start (Plan V2) | **27** | `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:385` |
| − Ranked surfaces counted in the 27 | S45, S46, S47, S48, S49, S50, S51, S52, S53, S54, S55, S56, S57, S58 — **14 IDs** (S45–S58) | 2026-11-13 ranked-deferred ruling (`docs/decisions/2026-11-13-ranked-deferred-from-v1.md:30-32, :55-57`); SCREEN_BY_SCREEN "Later — DEFERRED-RANKED" table (`:79-93`) |
| − Profile nine statistics | S03-stats (deferred with Ranked) | 2026-11-09 C6 (`SCREEN_BY_SCREEN.md:16`); 2026-11-13 ruling "What this does not change" (stats deferred with Ranked UI per C6) |
| = **13** | — | Plan-V2 arithmetic, if the 27 contained only what it says it contained |

**13 ≠ the spine.** SCREEN_BY_SCREEN's spine table (`:39-77`) lists **40 surface IDs** for non-ranked work alone. There is no way to make 13 meet 40; the 27 and the spine are simply not the same set, and the overlap is undocumented. If, alternatively, one tries to reconcile via the designed artboards: 12 designed screens (all Ranked) + 4 wired + 7 partial + 9 missing = 32 ≠ 27 either. **Both decompositions fail; the 27 is unusable as an arithmetic baseline and is discarded. This is recorded here as an unresolved rows problem, not worked around.**

### 1.3 The V1 surface list — reconciled to SCREEN_BY_SCREEN (the source of truth)

The spine status table (`SCREEN_BY_SCREEN.md:39-77`), expanded from group rows to IDs, gives **40**:

`S01, S02, S03, S04, S05, S06, S07, S08, S36` (9) + `S12, S13, S14, S15` (13) + `S16, S17, S18` (16) + `S19, S20` (18) + `S21, S22, S23, S24` (22) + `S25` (23) + `S26, S27` (25) + `S28, S29, S30, S31, S32, S33, S34` (32) + `S37, S38, S39, S40, S41, S42, S43, S44` (40).

Dropped / not built in V1, each with its ruling:

| Surface | Disposition | Ruling |
|---|---|---|
| **S31** Waiting for disconnected player | **Dropped — do not build.** Superseded by S42/OPEN-5; `MISSING`, estimate "—" | SCREEN_BY_SCREEN `:31`, `:64`; DEC-DISC-01 (`CANONICAL_RULES.md:418, :484-485`) |
| **S42** Paused — waiting for reconnect | **Dropped — do not build.** The pause state is superseded by DEC-DISC-01; whether any waiting state exists at all was OPEN-5 — now closed (A5.2, 2026-10-16), but the *successor artifact* (the bounded 90-second WAIT pause as a designed state) has **no owner and no artboard**. See §9 C-c and Open Q7. | SCREEN_BY_SCREEN `:73`; `CANONICAL_RULES.md:484-493, :559-569` |
| **S44** Quick Stats popover | **Deferred out of this programme** with the nine statistics | SCREEN_BY_SCREEN `:75`; C6 (`SCREEN_BY_SCREEN.md:16`) |
| **S35** Push-to-Talk voice | **Out of this programme.** V1 scope for Rooms only (Q42 / O-08) but provider/transport/moderation open (O-12) and "not in the first build" | SCREEN_BY_SCREEN `:92`; OPEN_QUESTIONS O-12 (`OPEN_QUESTIONS.md:14`); 2026-10-28 S71 §9 (`docs/decisions/2026-10-28-s71-unranked-owner-rulings.md:298-316`) |
| **S05** Lobby | **Not work.** Approved 2026-11-03 and closed; only the one disabled "Ranked / coming soon" slot (C3) is permitted, and that exception is **not yet owner-confirmed** | SCREEN_BY_SCREEN `:13, :22, :45`; 2026-11-13 ruling `:61-62` |
| **S03-stats** Profile nine statistics | **Deferred with Ranked** (C6) | SCREEN_BY_SCREEN `:91`; C6 |
| **S10** Create Ranked / **S09** Game Mode Selection / **S11** Shop | **N/A** — S10 collapses into S36 (Roadmap §1.2), S09 superseded, S11 Shop **in V1 from 2026-11-17** (Missions stay deferred; **3D-character part deferred to product Version 2, 2026-11-30** per `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; original retained) | `UI_UX_ROADMAP.md:785-797` |
| **S45–S58** (14 IDs) | **DEFERRED-RANKED** — out of this programme entirely | 2026-11-13 ruling; SCREEN_BY_SCREEN `:79-93` |

Result: **40 − 3 dropped (S31, S42, S44) − 1 dependency (S05) = 36 V1 artboards.**

### 1.4 The held Compose surfaces (S71) — folded in, no new IDs

`docs/decisions/2026-10-28-s71-unranked-owner-rulings.md` §6 ("The two Compose surfaces are HELD"): the owner ruled "hold the 2 Compose surfaces until artboards exist" — (1) **S36** the match-type picker, (2) **the Unranked waiting-room screen**. Both are held **because no artboard exists**. The Unranked pool machinery itself is implemented and merged (`native/engine/src/commonMain/kotlin/com/estemshan/engine/UnrankedMatchmaking.kt:40` `UNRANKED_FILL_MILLIS`; `native/engine/.../MatchmakingPool.kt`; `native/functions/src/jsMain/kotlin/com/estemshan/functions/UnrankedPool.kt`, `UnrankedFill.kt`, `MatchmakingSearch.kt`, `MatchmakingSearchDb.kt`, `PlayUnranked.kt` — files present at HEAD, verified 2026-11-14), with the four-minute fill window and server-created match (ruling §3–§4). The two held surfaces are therefore in the V1 programme: **as frames of the S36 and S08 artboards** — the S36 artboard must draw the V1 match-type choice, and the S08 artboard must draw both the code-invite Room waiting room and the Unranked pool waiting room. They add no new S-numbers and no new artboard count; they do add design obligation, and they are covered under those screens' effort ranges.

**Caveat, stated once:** S71 was ruled 2026-10-28, *before* Ranked left V1 (2026-11-13). The S36 picker S71 describes is three-entry (Room / Ranked / Unranked). In V1 the Ranked branch does not exist, so the picker's V1 shape is **OPEN** — see Open Question 3. The Artboard plan assumes the V1 S36 artboard draws **Room / Unranked only**, with **no Ranked affordance anywhere except the C3 disabled slot in the Lobby**. Any other reading needs the owner.

### 1.5 The number

> **27 → 36.**
> The 27 cannot be reconciled and is superseded (§1.1–1.2). The operative V1 design programme is **36 new artboards** (§3, tracks 1–7) + **1 approved dependency** (S05, C3 disabled slot, owner confirmation pending — not scheduled, not counted as work) + **0 portrait frames** + **2 owner-held frames folded into S36/S08** (§1.4).
> Engineering-time equivalent of the old spine is unchanged: "roughly 24–31 days" (`SCREEN_BY_SCREEN.md:77`) — but those are implementation days and are **not** this plan's basis (§10.1).

Unresolved rows — where the sources still cannot be closed, shown explicitly rather than papered over:

| Row | State |
|---|---|
| The composition of Plan V2's "27" (which IDs are the 4 wired? which 7 partial? which 7 design-only?) | **NOT ITEMIZED ANYWHERE.** Cannot be closed. Superseded for V1 (§1.1). |
| SCREEN_BY_SCREEN `:77` — "matches Plan V2's surface count … once the deferred screens are separated out" | **UNVERIFIABLE** as written; the subtraction it implies yields 13 ≠ 40 (§1.2). |
| S08 design status — owner-approved artboard vs `PARTIAL` (redesign) | **CONFLICT** — §9 C-b, Open Question 2 |
| S42 successor — who designs the 90-second WAIT pause (A5.2) | **OPEN** — §9 C-c, Open Question 7 |
| S36 V1 match-type picker shape (2 vs 3 entries) | **OPEN** — Open Question 3 |
| S05 C3 exception — owner has not confirmed | **OPEN** — Open Question 1 |
| S43 placement in the order (consumed by track 1, listed nowhere) | **GAP IN THE ORDER** — §9 C-g, assigned track 1 here |
| S25–S27 placement in the order (post-match, listed nowhere) | **GAP IN THE ORDER** — §9 C-g, assigned track 1 here |
| S40 placement in the order | **GAP IN THE ORDER** — §9 C-g, assigned track 7 here |
| S36 placement in the order (keystone of the create flow, S71-held, listed nowhere) | **GAP IN THE ORDER** — §9 C-g, assigned track 4 here |
| File:line drift across the whole corpus (Bidding/Settlement/RankedStats rewritten at HEAD) | **SYSTEMIC** — §9 C-f (all code citations re-verified or labelled) |

---

## 2. Artboard inventory today

### 2.1 What exists in `docs/design/` — and the honest answer

**Every artboard in `docs/design/` is a Ranked surface. There is not one V1-screen artboard in the repository.** Verified 2026-11-14 by directory listing:

| Artboard(s) | Surface | Classification |
|---|---|---|
| `Estimation Ranked Home S45.html` · `Estimation Ranked Home S45 standalone.html` · `S45 standalone src.html` | S45 Ranked Home | DEFERRED-RANKED |
| `Estimation Ranked Tier Ladder S46.html` | S46 Tier & Division | DEFERRED-RANKED |
| `Estimation Ranked Home - Placement Introduction S47.html` | S47 Placement Intro | DEFERRED-RANKED |
| `Estimation Ranked Placement Progress S48.html` | S48 Placement Progress | DEFERRED-RANKED |
| `Estimation Ranked Placement Calculating S49.html` | S49 Calculating | DEFERRED-RANKED |
| `Estimation Ranked Rank Reveal S50.html` | S50 Reveal | DEFERRED-RANKED |
| `Estimation Ranked Rank Progress S51.html` | S51 Rank Progress | DEFERRED-RANKED |
| `Estimation Ranked Rank Up S52.html` (+ `rank-up-s52.css/.js`) | S52 Rank Up | DEFERRED-RANKED |
| `Estimation Ranked Rank Down S53.html` (+ `rank-down-s53.css/.js`, `tier-ladder.css/.js`) | S53 Rank Down | DEFERRED-RANKED |
| `Estimation Season Overview S54.html` | S54 Season Overview | DEFERRED-RANKED |
| `Estimation Ranked Match v2 - Matchmaking.html` · `(standalone).html` · `src.html` | S55-class matchmaking | DEFERRED-RANKED |
| `Estimation Ranked Seasonal Leaderboard S58.html` | S58 Leaderboard | DEFERRED-RANKED |

Support artefacts, none of which is a V1 screen: `Estimation Design System Foundation.html` (the locked token/component language — **reusable**, §2.2), `GALLERY.html`, `ANDROID_REFERENCE.html`, `ANDROID_SHOTS.html`, `CURRENT_SCREENS.html` (16 device captures of the rejected build — negative reference), `NATIVE_SCREEN_PROVENANCE.md`, `prompts/SCREEN_DESIGN_PROMPT.md`, `reviews/ranked-match-setup-review.md`, `README - Estimation Ranked Home S45 package.md`, `S52_DELIVERY_NOTES.md`, `tweaks-panel.jsx`, `placement-base.css`, `Mobile app design.zip`, `Estimation Design System.pdf`, `android-shots/` (captures), `android-ref/` (5 reference captures), `incoming/` (ranked-match.html + extraction scripts).

S57 Ranked Match Result and S56 Matchmaking Failure have **no artboard** (`UI_UX_ROADMAP.md:2968-3024` rows S55–S58; S45's own spec references S56 as not drawn). All of the above are **out of this programme** and are treated as dead weight for V1 (kept in the repo, per `2026-11-13-ranked-deferred-from-v1.md:69-75`).

**The two approved designs are not in this repo at all.** S05 (Lobby) and S08 (Waiting Room) are recorded as `DONE (owner)` **Figma** artboards (`UI_UX_ROADMAP.md:785, :793`; provenance "Two of them (Lobby, Room) have an owner-approved *Figma design* — but the Compose implementations were written separately and … never checked against those designs", `NATIVE_SCREEN_PROVENANCE.md:31-34`). The Figma file is external. What exists locally is `android-shots/05-lobby.png` / `waiting-room.png` and the Compose sources. **No local, reusable, approved S05/S08 artboard file exists.**

### 2.2 What is reusable — exactly

| Reusable asset | Path | Reuse scope | Notes |
|---|---|---|---|
| Design tokens (colour, radii, motion) | `docs/design/Estimation Design System Foundation.html` §01–§02 (`:155-187`) | Layout of every artboard | 8 native owner-supplied values + approved new tokens (§2.3 note). Contrast ratios computed there; goldFails on surfaceHigh (`goldDim`) must not be body text on raised panels. |
| Core controls (Button/Primary-Secondary-Destructive, Chip, Option, Stepper, Field) | Foundation §03 (`:189-204`) | S02, S04, S06, S07, S12–S18, S36, S26, S40, S41 | 48 dp minimum touch; disabled/loading/pressed states defined. |
| Player & table primitives (Avatar 7 states, Seat, Timer Ring, King/Koz badges) | Foundation §04 (`:206-218`) | S08, S19–S24, S37, S43 | Avatar states: idle/active/bot/inactive/disconnected/kicked/you. Badge decision (region 07): **gold crown = Match King; koz #9C8FD0 shield = Koz** — adopted; goldDim rejection documented. |
| Cards & hand (Card face 13×4+SANS, SANS face, blue-gold back, one Hand treatment) | Foundation §05 (`:220-228`) | S12–S22 | **Hand visible in every bidding variant — the #1 requirement** (`UI_UX_ROADMAP.md:2846-2871`; roadmap §4.3.3 note; `NATIVE_SCREEN_PROVENANCE.md:21-25`; `SCREEN_DESIGN_PROMPT.md:73-76`). 13 cards, 52 dp wide, 26 dp overlap; RESOLVING dims hand to 60 % for the 900 ms beat; round-DONE ghosts. |
| Feedback surfaces (Scrim, Sheet, Dialog, Vote Panel, Banner/Inline, Toast, Stat Tile, Empty/Loading) | Foundation §06 (`:230-247`) | S06, S07, S25, S26, S32, S34, S27, S38, S39, S40, S41 | Vote language decided (region 07-3): affirm = yes, error = no, pill/inkFaint = disabled/voted; gold never means yes. |
| Gap resolutions 1–6 (Koz token, ring states, vote language, card back, primary-button 3-stop gradient + Gold-chip label, redSuit #E0545B) | Foundation §07 (`:249-271`) | Global | Closed decisions — do not re-litigate. |
| S45 artboard **conventions** (not content) | `Estimation Ranked Home S45.html` (`:1-83`) | Artboard format | Per-frame labels ("1 · Fresh (primary)"), multi-frame canvas layout, header kicker + Marcellus title, `.panel|.chip|.btn.p|.act` recipes, **spec tables** (copy table: element / text / source with "approved-verbatim / agent-written" attribution), **state table**, "Open decisions designed around, not resolved" panel, contrast-audit panel. The 932×430 frame with 26/16 safe area and `border-radius:20px` screen shell is the reference layout. **Content is Ranked and out of scope.** |
| S45 contrast discipline | S45 `:78-80` | Every artboard | Recomposite backdrop, worst-case (lightest) pixel, publish the ratio vs 4.5:1 — required per artboard in the spec panel. |
| D10 frame + safe area + notch-left/right | C1 RESOLVED (`SCREEN_BY_SCREEN.md:11`); `SCREEN_DESIGN_PROMPT.md:27-36` | Global | Fixed 932×430; 26 px sides, 16 px top/bottom; notch either side. |
| Hard rules checklist (hand visible; no mid-word wrap; no UID/`p1`/`Step 1 of 4`; selected ≠ by colour alone; ≤ ~15 % empty; product copy; nothing invented; touch ≥48 dp; bottom-right primary action) | `SCREEN_DESIGN_PROMPT.md:70-96` | Global | The rejection list of the shipped build — every artboard re-checked against it. |
| Six-step process (Flow → Scope → Artboard → States → Review → Owner approval) | `SCREEN_BY_SCREEN.md:22` | Process | |
| Device-parity = done | ADR 0003 item 4 (`docs/adr/0003-native-ui-rebuild.md:55-57`) | Gate | An artboard is not "done" until a device capture is compared against it. |

**Not reusable:** S45–S58 content, rank chip, tier ladder, placement, RP, season, leaderboard, Rank King — all removed from V1 (2026-11-13 ruling). The Ranked artboards are **not** "close enough to adapt"; they are out of the programme. Nothing in this plan starts from them.

---

## 3. Per-screen sheets — SCREEN_BY_SCREEN order, track by track

Format per screen: **one job** (3-second test) · **from → to** · **states it owns** · **data it reads** (`file:line`, verified at HEAD or "per <doc> — not re-verified") · **rules it displays** (`CANONICAL_RULES.md:line`) · **done-on-device** (the single comparison) · **effort** layout / states / spec (hours, range) · **blocked?**

Screens blocked by an open owner decision or missing data are marked **BLOCKED — NOT SCHEDULED** in the row. Everything else is queued in §4's order.

### Track 1 — Match screen (step 1; the playable core, `SCREEN_BY_SCREEN.md:27`)

Order-gap note (§9 C-g): S25, S26, S27, S43 and S37 are consumed here but listed in no track of the 2026-11-09 order; they are assigned to track 1 / track 7 in this plan as marked, flagged for owner ratification.

**S12 — Bidding: Dash Call (pre-bid)** · `SCREEN_BY_SCREEN.md:50`
- **Job:** the player decides, before trump exists, whether to declare zero tricks — and sees their own hand while doing it.
- **From → to:** S08/S06 flow start → round bidding (engine round opens) · **From:** Waiting Room start / next round → **To:** S13 (Auction) or S15 (fast round skips to Estimates)
- **States it owns:** default (your turn to Dash/Decline), waiting-on-others, disabled (Dash already declared by two players / you are not a Dash declarer), loading (round starting), error (rejection inline), timer-ring running / low-time / expired (S37 drawn inline — see Track 7 note)
- **Data it reads:** `BiddingScreen.kt:59-80` (sub-phase rendering, verified), `BiddingControls.kt` (`DashControls`, per SCREEN_BY_SCREEN `:50`), hand model (engine `BiddingState`, `Bidding.kt:95-104` verified), `emitDashCall` intent path (engine). No server data beyond the match doc.
- **Rules it displays:** pre-bidding Dash Call, max 2 players/round, still dealt 13, never the Risk player, fixed 0 counts in totals — `CANONICAL_RULES.md:44-48`; 13-card hand always visible — design hard rule (`SCREEN_DESIGN_PROMPT.md:73-76`); AVOID (void) tag semantics — `CANONICAL_RULES.md:41-43`; timer +5 s for Dash (RD21/S43-holding decision) — Roadmap S12 row (`UI_UX_ROADMAP.md:800-805`).
- **Done on device:** capture of a bidding round in which a Dash Call affordance, a Decline path, the 13-card hand, and the countdown ring are all visible and legible — no clipped hand, no gold-on-gold, no `p1–p4`.
- **Effort:** layout 5 / states 4 / spec 2 → **11 ± 2 h** (range 8–13)
- **Not blocked.** (The Ring ships as a frame inside S12–S15; track 7 S37 documents the component.)

**S13 — Bidding: Auction** · `SCREEN_BY_SCREEN.md:50`
- **Job:** the player sees the current top call (number, suit, bidder) and decides raise-or-pass, knowing their hand cannot be hidden.
- **From → to:** S12 → S14 (Confirm, normal rounds 1–13) ·
- **States it owns:** default (your turn: slider 4–13 + suit chips + Pass), waiting-on-others, disabled Pass-unavailable rules (none — Pass always available; disabled *confirm* until legal), loading, error (rejection inline, `ILLEGAL_BIDDING_ACTION` family — reasons listed in `UI_UX_ROADMAP.md:1003-1014`), low-time ring (+5 s).
- **Data it reads:** `BiddingScreen.kt:59-80` (verified), `BiddingControls.kt` `AuctionControls` (per SCREEN_BY_SCREEN `:50`); top bid display path exists (engine `auctionTop`/`auctionSuit`, `Bidding.kt:95-104, :195-238` verified); With-alignment hint data exists in state (`withPlayers`).
- **Rules it displays:** min bid 4; raise = number or same-number-stronger-suit; Pass = permanent exit (Hard Elimination); tie → stronger suit wins; Sans beats every suit on a tie; counter-clockwise, dealer starts — `CANONICAL_RULES.md:50-63`; suit hierarchy Sans>♠>♥>♦>♣ — `:24-31`; With-by-suit-alignment — `:79-85`; Super Call ≥ 8 declaration point — `:70-74`.
- **Done on device:** capture shows top-bid banner, your slider constrained to legal values, hand fully visible, With-alignment hint rendered when you hold the top suit.
- **Effort:** layout 4 / states 4 / spec 2 → **10 ± 2 h** (range 7–12)
- **Not blocked.**

**S14 — Bidding: Confirm (normal rounds 1–13 only)** · `SCREEN_BY_SCREEN.md:50`
- **Job:** the winning Caller decides whether to keep, raise, or re-suit the call before estimates lock in.
- **From → to:** S13 → S15 · never appears in fast rounds (no ordinary Confirmation Phase there — `CANONICAL_RULES.md:63-69, :75-78`)
- **States it owns:** default (your turn as Caller: slider floor..13, suit picker with equal-or-stronger constraint), not-your-turn (opponents see the Caller deciding), loading, error, low-time ring (+5 s)
- **Data it reads:** `BiddingScreen.kt:76` (Confirm branch, verified), `ConfirmControls` in `BiddingControls.kt` (per SCREEN_BY_SCREEN `:50`); legality (equal-or-stronger / number-raise-frees-suit) is engine-enforced (`Bidding.kt:785-830` verified — `confirmSuitTooWeak`).
- **Rules it displays:** confirmation only in normal rounds 1–13 including normal Super Calls; raising the number frees any suit; same number requires equal-or-stronger — `CANONICAL_RULES.md:60-63`; With final-vs-estimate order — `:87-106` (With/estimation context) and `:98-105` (pointer, 2026-10-29 estimation order, With seats asked first).
- **Done on device:** capture shows the floor derived correctly (e.g. 5♠ → 5♠ floor, can raise to 6 of any suit) with illegal suit chips disabled.
- **Effort:** layout 3 / states 3 / spec 2 → **8 ± 2 h** (range 6–10)
- **Not blocked.** Note: a **fast-round Super Call gets its own trump-selection + re-declaration cycle, not this screen** (`CANONICAL_RULES.md:64-69`) — design must not reuse S14 for it; see S17.

**S15 — Bidding: Estimates** · `SCREEN_BY_SCREEN.md:50`
- **Job:** each non-Caller (With players first) declares a trick estimate between 0 and the Call Cap, forced off 13 as the last estimator.
- **From → to:** S14 (or S16 fast) → S16 (fast) or play (S19) ·
- **States it owns:** default (your turn: slider 0..cap, forbidden-13 hint), With-priority seat ordering hint (display only — order is engine state), Risk Player forced-non-13 state (distinct disabled state), waiting-on-others, loading, error, low-time ring (+5 s)
- **Data it reads:** `BiddingScreen.kt:77-79` (ESTIMATES branch, verified), `EstimatesControls` in `BiddingControls.kt` (per SCREEN_BY_SCREEN `:50`); Call Cap/13 Rule/With floor present in state (`Bidding.kt:383-409, :548-570` verified — `forbiddenEstimateFor`, `estimateBelowWithFloor`).
- **Rules it displays:** Call Cap (normal rounds); no cap in fast rounds (but absolute 13 max) — `CANONICAL_RULES.md:88-91`; 13 Rule; forced 1–13 if first three total 13 — `:93, :106-108`; With-floor semantics — `:79-85, :256`; estimation order (With seats first, then counter-clockwise; Risk = last asked, may be a With seat) — `:94-105` incl. 2026-10-29 pointer; Normal Dash (0) allowed; Risk values 0/10/20/30 — `:109-117`; Combined With+Risk — `:118-119`.
- **Done on device:** capture shows cap-clamped slider, forbidden-13 messaging, and the Risk Player's distinct treatment on the last estimating seat — hand visible throughout.
- **Effort:** layout 4 / states 4 / spec 2 → **10 ± 2 h** (range 8–12)
- **Not blocked.**

**S16 — Bidding: fast round (Quick Round variant)** · `SCREEN_BY_SCREEN.md:51`
- **Job:** in forced-trump rounds, each player single-pass declares a number with no auction and no confirmation, and the forced-trump ladder is visible.
- **From → to:** S23 (round loop) → S17 on a Super Call / → play ·
- **States it owns:** default (your turn: single-pass number declaration under the round's forced trump), waiting-on-others, loading, error, low-time ring (+5 s — same estimate-phase timing)
- **Data it reads:** `initFastRound` (`Bidding.kt:211-238` verified), same composables as S12–S15 (`BiddingScreen.kt:73-80`, verified), forced trump from round number vs GameType (FULL 14=Sans…18=♣; MINI 6=Sans…10=♣; extensions repeat from Sans)
- **Rules it displays:** forced fast rounds (the Colour) rounds 14–18 (FULL) / 6–10 (MINI), single pass, no confirmation; forced trump ladder — `CANONICAL_RULES.md:120-131`; GM1 type-dependent boundary — A2.1/A2.2 (`:309-339`); Caller = highest final number, ties by suit then declaration order for exact duplicates (A7.2/A8.1) — `:256-261`; Super Call ≥ 8 re-trump — `:132-140` and A8.8 extension (`:869-877`).
- **Done on device:** capture of a full-round-16 (Hearts) fast round on both FULL and MINI shows the forced trump, single-pass control, and hand — identical layout for both types with the ladder numbers read off the match (`UI_UX_ROADMAP.md:2846-2860`).
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 4–7)
- **Not blocked.** (Variant frame in the same canvas/file as S12–S15; not a new layout.)

**S17 — Bidding: Super Call (variant)** · `SCREEN_BY_SCREEN.md:52` — status MISSING (per SCREEN_BY_SCREEN)
- **Job:** on an 8+ declaration in a fast round, the player sees the forced trump cancelled, picks the new trump, and everyone except that Super Caller re-declares.
- **From → to:** S16 (or S13 normal round ≥ 8) → re-declaration cycle → S19 · **Normal-round Super Call** uses S14 (Confirm) + S15 with cap exemption; only the fast variant and the re-declaration cycle are drawn here.
- **States it owns:** trump-selection state (Super Caller only), re-declaration interstitial (all other seats re-declare counter-clockwise, no stale estimates shown), withdrawn-estimates treatment, loading, error
- **Data it reads:** engine fast-confirm cycle (`emitConfirmCall` fast branch handles it; `Bidding.kt:785-830, :916-943` verified — `fastSuperResolved`), final Caller/With/trump all derived after the cycle. ViewModel surfaces `GeneralPass`-style; no dedicated UI today — this artboard *is* the missing UI.
- **Rules it displays:** fast Super Call cancels forced trump; Super Caller chooses trump; **every player except the Super Caller re-declares counter-clockwise, including earlier and later declarers; each higher Super Call repeats the cycle; the final Caller/trump/estimates/With derive from the final completed cycle** — `CANONICAL_RULES.md:64-69, :132-140, :220-228, :662-663`; extension only if the Caller succeeds, +1 round, combines with Sa'ayda count — Current Rules §3 (`:254`), A2.2 (`:329-339`); exact number+suit duplicates legal, first = Caller, later = With (A8.1) — `:815-821`; equal number different suits → suit ladder, never seat order (A7.2) — `:711-733`.
- **Done on device:** capture of a fast round with an 8 ♥ declaration shows trump selection, the re-declaration cycle frame, and the extension note ("one extra round if the caller succeeds") — never the plain S14 Confirm.
- **Effort:** layout 3 / states 3 / spec 2 → **8 ± 2 h** (range 6–10)
- **Not blocked** (rules decided 2026-10-21/22/23; the UI is the only missing piece). This is the highest rule-density artboard in the programme — review against `CANONICAL_RULES.md` line by line.

**S18 — Bidding: General Pass / redeal** · `SCREEN_BY_SCREEN.md:53` — status MISSING
- **Job:** when all four pass, the player learns the round is cancelled and consumed — new cards, next round number, multiplier fate — not that anything glitched.
- **From → to:** S13 → fresh deal → next round (or match end if extensions) ·
- **States it owns:** all-pass interstitial (round number, multiplier line), redeal transition (new round number, fresh 13), loading, error (redeal failure → S32)
- **Data it reads:** engine `EmitResult.GeneralPass` handled in ViewModel (per SCREEN_BY_SCREEN `:53`; current code redeals the *same* round number — engine defect, not a rule change, `CANONICAL_RULES.md:856-868`); multiplier state lives in the match doc (`currentMultiplier`, O-19 closed → persisted Option B authorized/implemented 2026-10-24, OPEN_QUESTIONS §B `:49`).
- **Rules it displays:** General Pass only in normal rounds; the round is cancelled and consumed; **fresh deal into a NEW round number**; **Normal ×2 (ladder ×2→×4→×6→×8, capped ×8); Classic no multiplier** — Current Rules §1 (`:242-247`; A8.7/Q51); Sa'ayda in the next round escalates per the ladder (§1); **Super Call extension cannot occur (no auction)** — `:242`;
- **Done on device:** capture shows "Round consumed — round 7 is played ×2" (Normal) / "Round consumed — Classic: no multiplier" (Classic) with the fresh-deal state, in both Calculation Modes.
- **Effort:** layout 3 / states 3 / spec 1 → **7 ± 2 h** (range 5–9)
- **Not blocked** (rule settled: A8.7, 2026-10-23). Do not draw the pre-A8.7 "redeal the same round number" behaviour — it is the engine's known defect.

**S19 — Table: PLAY (your turn)** · `SCREEN_BY_SCREEN.md:54`
- **Job:** the player must see the trick area, the four seats, their own playable hand, and their timer — and play a card.
- **From → to:** S15/S16 → S21 (RESOLVING) ·
- **States it owns:** default (your turn: legal/illegal card states, lifted legal card, hatched illegal), AVOID/void tag on seats, King/Koz badges live on seats (S43 component — drawn here before track 7 documents it), your-turn banner, timer ring (base timer, not +5 s), borrowed-seat treatment (if the configured bot holds a seat — distinct ring), loading, error (`ILLEGAL_CARD` inline)
- **Data it reads:** `TableScreen.kt:72-150` (state-in card-taps-out, RESOLVING 900 ms beat, borrowed-seat ring, verified); hand rendered here today (the only screen that renders one — SCREEN_BY_SCREEN `:19, :54`); plays/trick state in engine (`TablePhase.PLAY`); Scores/badges derived-not-stored (Roadmap S43 row; `CANONICAL_RULES.md:262`, A4.6/RD17 pointer).
- **Rules it displays:** trick-taking, counter-clockwise, 4 seats, 13 cards — `:17-20`; card rank/suit hierarchy — `:22-31`; follow-suit legality & AVOID never revealing the suit — `:41-43`; King/Koz re-derived per score change, shared Koz = no unique Koz = Vote Kick unavailable — `:262`; leave/departure contexts visible only via badge/banner, never by re-stating A5 charge tables on this screen.
- **Done on device:** capture of a PLAY-your-turn frame shows trick strip, four labelled seats (real names, not `p1–p4`), playable hand, your ring, both badges — nothing else on screen competing.
- **Effort:** layout 6 / states 5 / spec 2 → **13 ± 3 h** (range 10–16)
- **Not blocked.** (S43 component is designed as a frame inside this artboard and extracted for track 7.)

**S20 — Table: PLAY (opponent's turn)** · `SCREEN_BY_SCREEN.md:54`
- **Job:** the player waits — knowing whose turn it is, that their hand is dimmed but visible, and what everyone's standing is.
- **From → to:** S19 → S21 ·
- **States it owns:** waiting-on-others (opponent's ring visible, your hand dimmed/disabled), borrowed-seat (bot on opponent seat — distinct ring + seat chip), AVOID tags, badges, loading, error
- **Data it reads:** same as S19 (`TableScreen.kt:89-150` verified); turn banner state real (`TableScreen.kt:133-138` verified — `state.turn == userSeat … borrowedSeat`).
- **Rules it displays:** same rule surfaces as S19; no new rule text — the *waiting* state must not introduce a false timer for bot seats (A4.2: bots keep the fixed 2 s pace, the human timer never wears a bot seat — `CANONICAL_RULES.md:468-469`).
- **Done on device:** capture shows dimmed hand + visible opponent ring + "Waiting for \<name\>" banner — and the bot-seat variant is visually distinct but not condescending.
- **Effort:** layout 3 / states 3 / spec 1 → **7 ± 2 h** (range 5–9)
- **Not blocked.**

**S21 — Table: RESOLVING (trick complete)** · `SCREEN_BY_SCREEN.md:55`
- **Job:** the trick resolves — winner highlighted — and the hand never disappears for the 900 ms beat.
- **From → to:** S19/S20 → S22 (round DONE) or back to S19 (next trick) ·
- **States it owns:** RESOLVING beat (winner highlight, losers dim, hand at 60 % **visible**), trick-sweep animation state, loading, error
- **Data it reads:** `TableScreen.kt:103-111` (RESOLVING 900 ms, 450 ms sweep-drift + loser dim — verified); current winner id path exists (`TableScreen.kt:133` — `currentWinnerId(state)`).
- **Rules it displays:** none new — the rule surface is the 900 ms beat itself (design system `t-trick: 900 ms`, Foundation §01 `:178`); winner progression rule is engine-internal.
- **Done on device:** capture shows a RESOLVING frame with the full hand still visible at 60 % and the winning card highlighted with the gold ring (design system `.card.win`).
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 4–7)
- **Not blocked. The hand-visible requirement (#1) is unmet today on this exact screen** — the shipped build drops the hand (Roadmap §1.2 S21 row: "Hand vanishes here — design must keep it visible", `UI_UX_ROADMAP.md:814-823`; ADR 0003 item 4 context).

**S22 — Table: round DONE (trick 13)** · `SCREEN_BY_SCREEN.md:56`
- **Job:** the round is over — the player sees the transition to standings, hand slots kept as ghosts, scores banked.
- **From → to:** S21 → S23 ·
- **States it owns:** round-DONE transition (dashed ghost hand, round number, auto-advance), loading (standings computing), error (→ S32)
- **Data it reads:** `phase == DONE` path exists (engine `TablePhase.DONE`; `TableScreen.kt:107-133` verified for RESOLVING/DONE branches); standings inputs exist (`OnlineRoundStandings`, per SCREEN_BY_SCREEN `:57`).
- **Rules it displays:** round counting (rounds consumed by General Pass; Sa'ayda/extension arithmetic — FULL 18 base, MINI 10; window ladder 14–18 / 6–10; extensions repeat from Sans — A2.1, A8.8, `CANONICAL_RULES.md:309-339, :869-877`); the *display* of "14–18 (FULL) / 6–10 (MINI)" round labels is GM1 (`:316-326`).
- **Done on device:** capture shows round-DONE frame with 13 ghost slots, new round number banked, and a one-tap path to S23 — in both FULL and MINI.
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 3–6)
- **Not blocked.**

**S23 — Round Result / Round Standings** · `SCREEN_BY_SCREEN.md:57`
- **Job:** each player sees per-round scores + deltas, who made/missed what — confirm-and-explain, not discovery.
- **From → to:** S22 → S12/S16 (next round) or S24 (match end) ·
- **States it owns:** default (4-row standings, per-round delta, Sa'ayda multiplier badge when active, "Waiting for the next round…" live state), loading, error (→ S32), mixed-mode note (no RP anywhere in V1 — UNRANKED/ROOM record no RP, `CANONICAL_RULES.md:401-418, :291-290`)
- **Data it reads:** `OnlineRoundStandings` exists (per SCREEN_BY_SCREEN `:57`); per-round scores and deltas are computed engine-side (engine scoring — `Scoring.kt` exists, per Plan V2 §5.2.2 rows A normal/classic scoring); "Sa'ayda" escalation state in match doc (multiplier ×2→×4→×6→×8, `CANONICAL_RULES.md:172-178, :242-247`).
- **Rules it displays:** scoring Normal vs Classic — `:144-212`; Sa'ayda condition/zeroing/reset — `:172-178`; extension count feeds which round is final — Current Rules §2/A8.8 (`:248-253, :869-877`); per-mode "no RP" statement for UNRANKED/ROOM — `:401-414`.
- **Done on device:** capture shows the four rows with signed deltas, the active multiplier badge when ×2/×4/×6/×8, and the exact "Round 14 of 18" label for FULL — no stats, no RP, no tier anywhere.
- **Effort:** layout 3 / states 3 / spec 2 → **8 ± 2 h** (range 6–10)
- **Not blocked.** (S43 remains the live ranking surface; this screen explains — per Roadmap S23 row, `UI_UX_ROADMAP.md:1491-1515`.)

**S24 — Final Standings** · `SCREEN_BY_SCREEN.md:58`
- **Job:** the match ends — the player learns King / 2nd / 3rd / Koz and whether they left or were removed.
- **From → to:** S23 (final round) → S25 → S26/S27 or Lobby ·
- **States it owns:** default (4 rows: King / 2nd / 3rd / Koz, ties → multiple Kings, Sa'ayda badge, extension note, departure marker), loading, error (→ S32), rematch-pending (empty CTA until backend vote path lands — not an error)
- **Data it reads:** `FinalStandingsScreen.kt` real and animated (per SCREEN_BY_SCREEN `:58`; file exists, 440 lines); **the route is fed `buildStandings(emptyMap())` — always empty until wired** (`AppNav.kt:306-310` verified). 2nd/3rd/Koz are derived, not stored (per SCREEN_BY_SCREEN `:58`; Roadmap S24 row). Departure marker = options (a): +2 to career Koz count, shared (no new result value — OPEN-4 CLOSED 2026-10-16, `CANONICAL_RULES.md:511-525`); **in V1 no RP, tier or division appears** (2026-11-13 ruling; RP ranked-only, `CANONICAL_RULES.md:284-290`).
- **Rules it displays:** ties → shared King; tied-lowest all Koz (unless all four tie → all King); Koz not Second/Third — `CANONICAL_RULES.md:262`; Sa'ayda badge; extension note; departure marker (every permanent exit, every mode) — A4.1/A5.1/A6.12/A7.3/A8.3, `:438-456, :529-535, :671-677, :734-756, :828-833`; ROOM voluntary leave = 1 Koz (Q14b/A6.6), UNRANKED voluntary leave = 2 Koz, ROOM 15-timeout = 1 Koz (A8.3), UNRANKED 15-timeout = 2 Koz, a passed Vote Kick = 2 Koz in RANKED/UNRANKED and is not held in ROOM — `:529-535, :263, :737-740, :828-833`; **a bot never takes a human's row** — A7.5/A8.4 (`:766-790`).
- **Done on device:** capture shows four labelled rows with real names, at most one departure marker per row, and zero rank/RP/tier content — versus the shipped build's `1 · p1 · Sa'ayda · +0 · 0` ×4 (`NATIVE_SCREEN_PROVENANCE.md:31`; Roadmap §1.2).
- **Effort:** layout 4 / states 4 / spec 2 → **10 ± 3 h** (range 8–13)
- **Not blocked** (design). **Implementation is blocked on wiring `AppNav.kt:306-310` to real results — a code task, outside this programme; record it, do not fix it here.**

**S25 — Match Complete modal** · `SCREEN_BY_SCREEN.md:59` — status MISSING (web-only today)
- **Job:** the match is over — one celebratory modal with the King and the summary, in the game's voice.
- **From → to:** S24 → S26 · (modal over S24)
- **States it owns:** default (crown, King label, scoreboard, summary, extension note), loading, error (dismiss → S24 fallback)
- **Data it reads:** web complete (`matchCompleteModal`, per SCREEN_BY_SCREEN `:59`); no native UI. Reuse S24's derivation (no stored 2nd/3rd/Koz).
- **Rules it displays:** same result semantics as S24; Sa'ayda/extension note; King-naming (match King ≠ rank King — RD8 vocabulary, `UI_UX_ROADMAP.md:3122-3135`; Foundation §07 region 07 note).
- **Done on device:** capture of the modal over a final-standings backdrop with the King's name and crown — dismiss lands on S24.
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 4–7)
- **Not blocked.**

**S26 — Rematch Vote panel** · `SCREEN_BY_SCREEN.md:60` — status MISSING · **track 1 post-match (order-gap assignment, §9 C-g)**
- **Job:** each seat votes YES/NO on a 30-second rematch, sees the live tally, and cannot vote twice.
- **From → to:** S25 → S05 (new match) or S27 (declined/timeout) ·
- **States it owns:** default (30 s countdown, YES/NO, `0/4`-style tally labelled "players", waiting list), yours-voted (neutral tally), ALL_YES (transition out), FAILED_NO ("Rematch Declined"), FAILED_TIMEOUT, loading, error
- **Data it reads:** backend complete (`MatchService`, `VoteDoc` statuses OPEN/ALL_YES/FAILED_NO/FAILED_TIMEOUT, 30 s deadline — `UI_UX_ROADMAP.md:828-830, :1017-1021`; per SCREEN_BY_SCREEN `:60` — not re-verified at HEAD); rematch deadline is the countdown precedent (Roadmap S37 note).
- **Rules it displays:** rematch votes are YES/NO with a 30 s window; bots hold no vote slot (Vote Panel pattern) — this is the panel S40/S41 refine; the design system's Vote Panel tokens (affirm/error/disabled) are binding (Foundation §06 `:237-239`).
- **Done on device:** capture shows countdown, live tally of humans only, and a stable layout across ALL_YES/FAILED_NO/FAILED_TIMEOUT outcomes.
- **Effort:** layout 4 / states 3 / spec 2 → **9 ± 2 h** (range 7–11)
- **Not blocked. S26 is the Vote Panel pattern-setter** — S40 and S41 inherit its layout, differing only in excluded target + majority rule.

**S27 — Rematch outcomes** · `SCREEN_BY_SCREEN.md:60` — status MISSING
- **Job:** everyone learns why there is or is not a rematch — one line, no blame.
- **From → to:** S26 → S05 (ALL_YES → new match) or S24 (failed → back to standings) ·
- **States it owns:** ALL_YES interstitial, FAILED_NO ("Rematch Declined"), FAILED_TIMEOUT, loading, error
- **Data it reads:** same source as S26 (backend complete, web complete; per SCREEN_BY_SCREEN `:60`).
- **Rules it displays:** none new; voice and hierarchy per design system; "Declined" is a normal outcome, not an error — pattern: neutral empty-state treatment, not destructive styling.
- **Done on device:** captures of the three outcome frames, each decidable at a glance.
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 4–7)
- **Not blocked.**

### Track 2 — Splash + Login (step 2; `SCREEN_BY_SCREEN.md:28`)

**S01 — Splash** · `SCREEN_BY_SCREEN.md:41`
- **Job:** the player sees the game identity while the session resolves — in under a second, no inputs.
- **From → to:** cold start → S02 (signed-out) or S05 (signed-in / resumable match) · (resume path routes to the live match — cold-start resume exists, `AppNav.kt:88-112` verified)
- **States it owns:** loading (session resolving; SignedIn→Lobby / resume→match), error (init failed → designed as S32-treatment "back to lobby"; failed-init path is part of this artboard per Roadmap S01 row, `UI_UX_ROADMAP.md:2816-2828`)
- **Data it reads:** `SplashScreen.kt` (routes SignedIn→Lobby); cold-start resume with live `currentMatchId` — real (`AppNav.kt:88-112` verified; `SplashViewModel.kt` resume pointer read).
- **Rules it displays:** none (no game rule on a splash). Copy/identity only. **Logo asset does not exist** — title + spinner only in the shipped build (SCREEN_BY_SCREEN `:41`; screenshot `android-shots/01-splash.png` — gold spade in capture).
- **Done on device:** capture of cold start lands either on S05 or on S02 with no intermediate crash state; splash shows identity, not "Step 1 of 4" (SCREEN_DESIGN_PROMPT hard rule 4).
- **Effort:** layout 3 / states 2 / spec 1 → **6 ± 2 h** (range 4–8)
- **BLOCKED ON OPEN QUESTION 8** (is there an approved logo/wordmark, or a type-only splash?). **NOT SCHEDULED until answered.**

**S02 — Login (guest + email)** · `SCREEN_BY_SCREEN.md:42`
- **Job:** the player picks guest or email and lands in the Lobby — one decision, zero ceremony.
- **From → to:** S01 → S05 (SignedIn) ; errors stay on S02 ·
- **States it owns:** default (signed-out: guest button + email form), SigningIn (button spinner, form disabled), SignedIn (transient; auto-advance), Error (inline field error / auth failure message) — the four `AuthUiState`s render in the shipped build unstyled (`LoginScreen` in `AppNav.kt:331-376` verified; all four states present)
- **Data it reads:** `AppNav.kt:331-376` (verified) — **email + anonymous only; no sign-up, no Google sign-in**; Firebase auth adapters exist (`AuthRepository.kt:19-20` per Plan V2 §5.2.2 "Authentication" row — not re-verified at HEAD).
- **Rules it displays:** none. Auth is not a rules surface. **Q5 is DECIDED — "Build Google sign-in and email sign-up in Android V1 via Firebase Auth, no Play Games"** (`OPEN_QUESTIONS.md:132`) — but whether those artboards enter *this* programme now or after backend unpausing is undecided (Open Question 4).
- **Done on device:** capture shows guest path and email path, the SigningIn spinner in-button, and a legible inline error — compared against artboard, not against current.
- **Effort:** layout 4 / states 3 / spec 2 → **9 ± 2 h** (range 7–11)
- **BLOCKED ON OPEN QUESTION 4** (programme scope for sign-up/Google frames). **NOT SCHEDULED until answered.** (The guest/email states could ship from the current build, but shipping an S02 artboard without the decided auth surface defeats the review.)

### Track 3 — Lobby (step 3; `SCREEN_BY_SCREEN.md:29`)

**S05 — Lobby + disabled "Ranked / coming soon" slot (C3)** — **APPROVED DEPENDENCY, NOT WORK in this programme** · `SCREEN_BY_SCREEN.md:45`
- **Job:** unchanged from the approved Lobby. The only permitted change is one **disabled** "Ranked / coming soon" slot; no other visual change; then the screen is re-closed (C3).
- **Status:** approved 2026-11-03 ("CLOSED — do not redesign", SCREEN_BY_SCREEN `:13, :45`). **C3 itself is unconfirmed by the owner** — SCREEN_BY_SCREEN says C3 "Needs explicit owner confirmation that this exception is intended" (`:13`).
- **Action in this programme:** none until the owner confirms (Open Question 1). If confirmed, produce one frame (the disabled slot in situ), not a redesign.
- **Effort if confirmed:** layout 1 / states 0 / spec 1 → **~2–3 h** (range 2–4). Not counted in the 36.
- **BLOCKED ON OPEN QUESTION 1.**

### Track 4 — Rooms (step 4; `SCREEN_BY_SCREEN.md:30`)

Create-flow placement note: the shipped code opens **S36** from the Lobby's create action (`AppNav.kt:245-300` verified — `CREATE_GAME` block; comment `:285-288` "no Ranked creation UI exists yet"). S36 has no track in the 2026-11-09 order (§9 C-g) — **assigned to track 4, first, in this plan.** The create flow is Lobby → S36 → (created) → S06 share dialog; S06 cannot be designed honestly before S36 is.

**S36 — Create Game (shared configuration)** · `SCREEN_BY_SCREEN.md:49` — status PARTIAL; held Compose surfaces (S71 §6)
- **Job:** the host sets the match — game type, scoring mode, bots, timer — and sees exactly what the match will be before confirming.
- **From → to:** S05 → S06 (created: code dialog) ; cancel → S05 · (S08 for the joined room after start-handoff)
- **States it owns:** default (V1 match-type choice + pickers + live per-phase summary + disabled confirm-until-valid), confirming (busy), error (create failed — real `createError` exists, `LobbyUiState`), Unranked waiting-room handoff frame (S71 hold — the pool variant of the waiting experience, drawn as this screen's second frame or as an S08 frame — owner call, Open Question 3)
- **V1 match-type choice — OPEN:** S71 held S36 for artboards as a **three-entry** picker (Room / Ranked / Unranked). Ranked left V1 on 2026-11-13. The V1 picker is **two entries (Room / Unranked) or three with Ranked disabled** — Open Question 3. This plan assumes two entries, no Ranked affordance.
- **Data it reads:** `CreateGameScreen.kt` + `AppNav.kt:245-300` (verified) — game type, scoring mode, bot tier, bot personality, timer seconds **all wired** to room creation, `MatchMode.ROOM` hardcoded (`AppNav.kt:291` verified — `MatchMode.ROOM`); `CreateGameViewModel.kt:46-49` (verified) — `decisionTimerSeconds`; RD21 defaults MEDIUM/BALANCED/15 s (`CreateGameViewModel.kt:52-58` — `GameType.FULL`, `ScoringMode.NORMAL`, verified); 4-minute Unranked fill `UNRANKED_FILL_MILLIS = 240_000L` (`UnrankedMatchmaking.kt:40` — verified at HEAD); server-created bot-filled Unranked match (S71 §4) — response path exists.
- **Rules it displays:** FULL 18 / MINI 10; Normal rounds window (1–13 / 1–5); fast rounds (14–18 / 6–10); extensions repeat from Sans; Sa'ayda count rule — A2.1, A8.8 (`CANONICAL_RULES.md:309-339, :869-877`); NORMAL/CLASSIC peer scoring modes — A2.3 (`:340-347`); **decision timer configures HUMAN windows only — a bot seat (including takeover) keeps the fixed 2 s pace; copy must not read as a bot speed setting (DEC-RD21-02)** — `CANONICAL_RULES.md:468-469`; RD21 per-phase derivation (Dash/Bid/Estimates = base+5, Card Play = base; default 15 → 20/20/20/15) — Roadmap S36 row (`UI_UX_ROADMAP.md:1735-1830`); ROOM start condition = full table of four — Current Rules §10, A6.8/A7.5 (`CANONICAL_RULES.md:278-283, :656-660, :766-772`); Unranked = rank-blind shared pool, 4-minute fill then configured bots, **no vote** — A3.4 (`:392-398`) + S71 ruling §3 (`2026-10-28-s71-unranked-owner-rulings.md:57-101`).
- **Done on device:** capture shows the V1 two-entry match-type choice, the RD21-default summary (Dash 20 / Bid 20 / Estimates 20 / Play 15), pickers for game type/scoring/bots/timer, and the live summary re-deriving on every change — versus the generic `CreateGameScreen` of today.
- **Effort:** layout 6 / states 5 / spec 2 → **13 ± 3 h** (range 10–16) — includes the S71-held picker frame.
- **BLOCKED ON OPEN QUESTION 3** (V1 picker shape). **NOT SCHEDULED until answered.** (Unranked pool itself is decided — A3.4/S71; only the picker's V1 shape is open.)

**S06 — Create Room (share sheet / created-code dialog)** · `SCREEN_BY_SCREEN.md:46`
- **Job:** the host reads the room code aloud — it must survive a glance across a table.
- **From → to:** S36 → S08 (host joins roster) · dismiss → S05/S08 ·
- **States it owns:** default (code + share affordance + room settings recap), busy (creating), error (create failed — stays on S36 per code; dialog only on success)
- **Data it reads:** `CreatedRoomDialog` (`LobbyScreen.kt:237-264` verified — real code shown, big type, gold primary text `:257`); share action — **no system share intent wired today** (ASSUMPTION: share = code shown on screen; if the design calls for ACTION_SEND, that is a new dependency to flag, not to invent).
- **Rules it displays:** ROOM is code-invite only; a full table of four is the start condition (A6.8) — the share sheet must not imply bots fill open seats pre-match (mid-match bot-fill only, A7.5) — `CANONICAL_RULES.md:278-283, :656-660, :766-772`.
- **Done on device:** capture of the created-code dialog readable at 2 m distance (mono, ≥ 24 dp), dismiss→roster works, no `p1`/UID anywhere.
- **Effort:** layout 3 / states 2 / spec 1 → **6 ± 2 h** (range 5–8)
- **Not blocked** (but S36 must be designed first — same track, ordering handles it).

**S07 — Join Room (code dialog)** · `SCREEN_BY_SCREEN.md:47`
- **Job:** the player enters a 4-char code; every failure reason says what to do next.
- **From → to:** S05 → S08 · errors keep dialog open ·
- **States it owns:** default (empty focused field, 4-char mono, uppercase forced), filled, error empty / not-found / full / closed / generic (real error set — `LobbyJoinError` verified at `LobbyScreen.kt:273-318, :329-334`), busy
- **Data it reads:** `JoinRoomDialog` `LobbyScreen.kt:273-318, :329-334` (verified); join errors real (empty/not-found/full/closed); uppercases as typed; error keeps dialog open.
- **Rules it displays:** join-by-code is ROOM's only entry; **the V1 S07 draws no Ranked affordance** — there is no `RANK_INCOMPATIBLE` state in V1 (that state exists only for Ranked tables, A3.2, and Ranked is deferred) — `CANONICAL_RULES.md:371-382`.
- **Done on device:** capture shows each of the five error states with plain-language copy and a stable dialog that keeps the entered code on error.
- **Effort:** layout 3 / states 3 / spec 1 → **7 ± 2 h** (range 5–9)
- **Not blocked.** (Any `RANK_INCOMPATIBLE` variant from the Roadmap's RD29/RD30 amendment is **out of V1** — its subject does not exist.)

**S08 — Waiting Room / Room** · `SCREEN_BY_SCREEN.md:48`
- **Job:** everyone sees who is at the table, who is ready, and the host's start authority — and then the match begins.
- **From → to:** S06/S07 → (all ready) → S12 · leave → S05 ·
- **States it owns:** default (roster, code card, ready toggle — non-host sets own bit, host-first order), all-ready (host start affordance / auto-start on next poll tick), partial (2–3 players — start disabled, "waiting for players" — **this state is not designed anywhere today**; ROOM needs four, A6.8), loading (joining / poll), error (left / room closed), Unranked pool variant (seats from pool, 4-minute fill countdown anchor — first player's arrival, `UNRANKED_FILL_MILLIS` — **S71-held frame**),
- **Data it reads:** `RoomScreen.kt` — roster, code card, ready toggle, leave, host-first order, 4 s poll (`RoomScreen.kt:37-72, :118-152` verified; `RoomViewModel.POLL_INTERVAL_MS` referenced `:72`); player rows **show IDs, not names/avatars** (per SCREEN_BY_SCREEN `:48`; identity problem — same as S03/S04/S05, see Open Question 5).
- **Rules it displays:** ROOM start condition = four players (A6.8, `CANONICAL_RULES.md:656-660`); a seat vacated mid-match may be bot-filled, departed human scored Koz — **pre-match, open seats are not bot-filled** (A7.5, `:766-772`); Unranked waiting: shared pool, rank-blind, 4-minute window anchored to first arrival, configured bots fill at close, **no vote** — A3.4 + S71 §3 (`:392-398`, `2026-10-28-s71-unranked-owner-rulings.md:57-101`); voice (push-to-talk) in Rooms only, never Unranked — A3.5 (`:401-418`) — **voice artboards are out of this programme** (O-12); the layout should simply not reserve space.
- **Done on device:** capture shows the 2/4, 3/4 and 4/4 (all-ready) frames with named rows (per Open Question 5), the code card, and the host-only Start affordance — versus today's ID-rows generic list.
- **Effort:** layout 5 / states 5 / spec 2 → **12 ± 3 h** (range 9–15) — includes the Unranked pool waiting frame.
- **BLOCKED ON OPEN QUESTION 2** (S08's status conflict: owner-approved Figma artboard vs SCREEN_BY_SCREEN `PARTIAL` "redesign" verdict) **and Open Question 5** (guest identity). **NOT SCHEDULED until answered.**

### Track 5 — Basic Profile (step 5; `SCREEN_BY_SCREEN.md:31`)

**S03 — Basic Profile (name + avatar only)** · `SCREEN_BY_SCREEN.md:43`
- **Job:** the player sees their identity — who they are at this table — and nothing else.
- **From → to:** S05/S04 → back ·
- **States it owns:** default (identity card: name + avatar + member-since/UID-free meta), loading (skeleton), empty (**no identity data beyond UID — the screen must not fabricate**: the shipped build shows UID as name; the artboard draws a genuine empty/loading treatment), error (profile read failed → S32-class treatment)
- **Data it reads:** `ProfileScreen.kt` (78 lines; renders identity card from `uid` only — `ProfileScreen.kt:30, :51, :57, :65-75` verified); **name editing does not exist; avatar is 2 letters sliced from the UID; no name/avatar editing at all** (per SCREEN_BY_SCREEN `:43`); nine stats deferred (C6); **the screen is a design surface over data that must be built** (Roadmap S03 annotation; the C6 ruling).
- **Rules it displays:** none game-rules. Career statistics are **not drawn** in V1 (C6). Ranked RP/tier absent (2026-11-13).
- **Done on device:** capture shows name + avatar with real (or honestly absent) values — never a raw UID; loading skeleton matches the artboard; no fake numbers anywhere.
- **Effort:** layout 4 / states 3 / spec 2 → **9 ± 2 h** (range 7–11)
- **BLOCKED ON OPEN QUESTION 9** (is the S75 edit affordance drawn in this artboard?) **and Open Question 5** (guest identity). **NOT SCHEDULED until answered.** (Spine-approved order places Profile after Rooms — tracks 5–6 can proceed in week 2; they are not gating the first playable test, see Open Question 10.)

### Track 6 — Settings (step 6; `SCREEN_BY_SCREEN.md` step 6)

**S04 — Settings** · `SCREEN_BY_SCREEN.md:44`
- **Job:** the player finds the two things that matter — sound on/off, version, log out — and every row is honest.
- **From → to:** S05 → back · logout → S02 ·
- **States it owns:** default (sound switch live, version row, logout row), toggling (switch animation), confirming (logout confirm — destructive gate), loading, error (logout failed — inline)
- **Data it reads:** `SettingsScreen.kt` — sound switch, version, logout all live; short-UID helper `SettingsScreen.kt:103-104` (verified); **UID shown instead of account name** (per SCREEN_BY_SCREEN `:44`; same identity problem as S03 — Open Question 5); Sound switch is live (`SettingsStore`, `SettingsScreen.kt:42-101` verified).
- **Rules it displays:** none. (No monetization, no IAP-restore row — V1 ships without ads/IAP, 2026-10-28 ruling; Plan V2 §5.1.2's monetization rows are stale, §9 C-e.)
- **Done on device:** capture shows live sound toggle persisted across restart, version string, and logout — no UID visible anywhere.
- **Effort:** layout 3 / states 3 / spec 1 → **7 ± 2 h** (range 6–10)
- **Not blocked** (but identity copy depends on Open Question 5; design can proceed with the "You" placeholder).

### Track 7 — Empty and error states (step 7; `SCREEN_BY_SCREEN.md:33`)

Order-gap note: step 7 names S28–S34, S37–S39, S41. S40 and S43 (UNRANKED Vote Kick; King/Koz badges) are consumed in track 1 and listed nowhere — assigned track 7 here (§9 C-g). S44 dropped (C6). S31/S42 dropped (§1.3). S35 voice out (§1.3).

**S28 — Loading / match starting** · `SCREEN_BY_SCREEN.md:61`
- **Job:** the player is told, honestly, that the table is being set — and is never shown a fake spinner with no content.
- **From → to:** S08/S36 → fast handoff → S12 · failure → S32 ·
- **States it owns:** default (match `status: starting`, skeleton/banner, real content slot), still-waiting (> N s — escalate copy, not a fake progress bar), error (→ S32)
- **Data it reads:** `Connecting` overlay real (`MatchUiState.kt` — `Connecting` state exists; verified `MatchUiState.kt:23`); "match `status: starting` has **no distinct UI**" (per SCREEN_BY_SCREEN `:61`); one-to-three-human Unranked tables reach match only via the server fill-close (S71 §4) — waiting happens on S08, not here.
- **Rules it displays:** none.
- **Done on device:** capture shows a content-bearing starting frame; zero dead air; error path reaches S32.
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 3–6)
- **Not blocked.**

**S29 — Reconnecting** · `SCREEN_BY_SCREEN.md:62`
- **Job:** the connection blipped — the player keeps their seat and their last good frame, and knows it.
- **From → to:** any in-match → banner over live table ·
- **States it owns:** default (persistent banner, last-good frame kept visible, backoff invisible to player — "reconnecting", not a countdown), still-reconnecting (escalation copy), recovered (flash + clear), failed-terminal (→ S32)
- **Data it reads:** `reconnecting` StateFlow + overlay real; backoff 250 ms→4 s fail-open (per SCREEN_BY_SCREEN `:62`; `OnlineMatchFlow.kt:99, :150-186` verified — reconnecting overlay copy exists; `OnlineMatchViewModel.kt:131-136, :453-504` verified — fail-open reconnect, `Connecting` gap covered).
- **Rules it displays:** none — but the wait must not read as "you lost your seat" (borrowed-seat / departure vocabulary is reserved for S37–S39/S41; roadmap §2.3 exception paths kept distinct, `UI_UX_ROADMAP.md:2118-2146, :3051-3081`).
- **Done on device:** capture shows the banner over a live table frame; the frame underneath never goes blank.
- **Effort:** layout 3 / states 2 / spec 1 → **6 ± 2 h** (range 4–8)
- **Not blocked.**

**S30 — Disconnected (presence lost)** · `SCREEN_BY_SCREEN.md:63` — status MISSING; owner wants this in the first build
- **Job:** the table learns a player is gone — and the seat is taken immediately by the configured bot, permanently this match.
- **From → to:** any in-match → S41 (Rooms + Unranked) → S12 (bot plays) · player returns → reclaim state (RCD19, trick-bounded) ·
- **States it owns:** default (banner + seat chip: seat bot-controlled now), still-disconnected (timer-free persistent treatment), return-and-reclaim (seat returns at next decision point), permanent (bot forever this match; departed = Koz result), error (detection failed → S32)
- **Data it reads:** **NO PRESENCE EXISTS** — `lastSeenAt` never refreshed; `presence-service.js` a 31-line stub; state machine has 6 inbound edges and zero UI (per SCREEN_BY_SCREEN `:63`; Roadmap S30 row `UI_UX_ROADMAP.md:1604-1636`; `OpponentAwayTracker.kt:11-132` verified — client staleness heuristic only, self-described "not presence"; `OnlineMatchViewModel.kt:143-160, :1297-1312` verified — staleness publish).
- **Rules it displays:** seat taken **immediately** by the configured (not MEDIUM) bot — A4.2 path D (`CANONICAL_RULES.md:460-470`); RD19 reclaim trick-bounded — A4.3 (`:472-478`); reconnect inside the takeover window is never a departure — A6.12 (`:671-677`); permanent replacement: UNRANKED 2 Koz, ROOM none (A5.1/A7.4) — `:529-535, :757-765`; **vote is Rooms + Unranked, never Ranked** — DEC-DISC-01/A5.2 (`:484, :559-569`); voice absent (Rooms-only voice does not change) — A3.5.
- **Done on device:** capture shows the banner + bot-seat chip over the live table in the disconnect moment — never a spinner, never a full-screen takeover, never the opponent's private state to others.
- **Effort:** layout 4 / states 3 / spec 2 → **9 ± 2 h** (range 7–11)
- **BLOCKED ON OPEN QUESTION 7** (bind S30 to the self-reported RD19 signal or the client-staleness heuristic; and who owns the resulting artifact). **NOT SCHEDULED until answered.**

**S32 — Match Failed (terminal)** · `SCREEN_BY_SCREEN.md:65`
- **Job:** the match cannot continue — one honest terminal frame with a way back.
- **From → to:** any → S05 ("Back to lobby") ·
- **States it owns:** default (reason + back-to-lobby), error-detail (sync failure reason), giving-up
- **Data it reads:** `Failed` state + screen real (`OnlineMatchViewModel.kt` — `MatchUiState.Failed` exists, verified `MatchUiState.kt` enum per Roadmap `:1017-1019`; generic today — per SCREEN_BY_SCREEN `:65`).
- **Rules it displays:** the reason strings that reach this screen are engine/service reasons (e.g. `MATCH_NOT_FOUND` family) — surface a plain-language line, never the raw code (Roadmap reason list, `UI_UX_ROADMAP.md:1003-1014`).
- **Done on device:** capture shows reason + single primary action; no dead end.
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 4–7)
- **Not blocked.**

**S33 — Not In Match** · `SCREEN_BY_SCREEN.md:66`
- **Job:** "you are not in this match" is ordinary — neutral, not an error.
- **From → to:** cold link/stale notification → S05 (auto-leave) ·
- **States it owns:** default (neutral absence treatment), loading (auto-leave), error (leave failed — retry)
- **Data it reads:** `NotInMatch` state real, auto-leave real (`OnlineMatchFlow.kt` — `NotInMatch` branch exists per Roadmap `:1017-1019`; generic today — per SCREEN_BY_SCREEN `:66`).
- **Rules it displays:** an absent seat is not a departure (no Koz, no penalty) — A6.12 discriminator (`CANONICAL_RULES.md:671-677`); the frame must not borrow destructive styling.
- **Done on device:** capture shows a neutral "not your match" frame with one action back to the Lobby.
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 4–7)
- **Not blocked.**

**S34 — Invalid action / rejection feedback** · `SCREEN_BY_SCREEN.md:67`
- **Job:** rejected actions say why — engine reason, plain language, inline.
- **From → to:** bidding/table → inline feedback (no navigation) ·
- **States it owns:** default (inline rejection on S12–S20), toast variant (transient), escalation (repeated rejections → still inline, never modal)
- **Data it reads:** `rejection` StateFlow real on Bidding + Table (per SCREEN_BY_SCREEN `:67`; `OnlineMatchViewModel.kt` exposes `rejection` — referenced in `SCREEN_BY_SCREEN.md:67`; not re-verified at HEAD).
- **Rules it displays:** reason families (bidding / table / vote / room) — the verbatim `Reasons` enumeration is the copy source-of-truth (Roadmap `:1003-1014`); **never** engine vocabulary on screen (`SCREEN_DESIGN_PROMPT.md` hard rule 4); a rejected action charges nothing (no rule).
- **Done on device:** capture of each rejection family rendered inline with human copy — compared against the artboard, not the current raw-reason text.
- **Effort:** layout 3 / states 2 / spec 1 → **6 ± 2 h** (range 4–8)
- **Not blocked.**

**S37 — Decision Timer ring (overlay)** · `SCREEN_BY_SCREEN.md:68` — status MISSING
- **Job:** every human decision carries a countdown — readable peripherally, honest, never cosmetic.
- **From → to:** overlay on S12–S15 (+5 s) and S19/S20 (base) — **documented as a component here, drawn inline inside track 1's S12–S15/S19/S20** (see Track 1 notes and §9 C-g).
- **States it owns:** running (3 dp gold arc, drains clockwise), low-time (≤5 s, 6 dp error arc + 4 ticks + 600 ms pulse), expired (3 dp dashed inkFaint, broken ring), digits shown / digits hidden (peripheral variant), over a bot-borrowed seat (bot ring, not human)
- **Data it reads:** timer config exists (`CreateGameViewModel.kt:46-49` verified — `decisionTimerSeconds`; CreateGame wires it), **no ring UI exists** (per SCREEN_BY_SCREEN `:68`; grep at HEAD for ring/vote components in `ui/` returns none — verified 2026-11-14); **must be server-synchronised, not client-cosmetic — the rematch deadline is the only precedent** (Roadmap S37 row, `UI_UX_ROADMAP.md:1829-1861`). Server-side decision timestamps: **existence unverified — ASSUMPTION; design the artboard against "ring shows the shared deadline", never against client-local timers.**
- **Rules it displays:** Card Play base = selected value; Dash/Bid/Estimates = selected + 5 s (RD21/GM7) — `UI_UX_ROADMAP.md:1735-1830`; expiry → MEDIUM bot plays the decision for path A — A4.2 (`CANONICAL_RULES.md:460-463`); **a bot seat never wears the human timer** (A4.2, `:468-469`).
- **Done on device:** capture shows running/low/expired rings over a live bidding frame and over a PLAY frame, each legible with digits hidden — versus today's absent ring.
- **Effort:** layout 4 / states 3 / spec 2 → **9 ± 2 h** (range 7–11)
- **Not blocked** (design). Cross-track: S12–S15/S19/S20 cannot be finalised without it — this is why the ring is designed inside track 1 and merely *documented* here; see §6(c).

**S38 — Timeout — bot decided** · `SCREEN_BY_SCREEN.md:69` — status MISSING
- **Job:** "the bot played your decision" — what, by whom, and that it counts toward fifteen — never that the seat is lost.
- **From → to:** S37 expiry → toast over live table ·
- **States it owns:** default (toast: decision + "Medium bot" + private counter increment), escalation (approaching 15 — visible only to the player themselves), loading, error
- **Data it reads:** backend resolver exists (`OnlineMatchViewModel.kt:1337-1419` per SCREEN_BY_SCREEN `:69` — not re-verified at HEAD; the file at HEAD is 1,553 lines with timeout/copy paths present, `OnlineMatchViewModel.kt:1387-1461` verified as containing resolver logic); 15-timeout removal mechanics decided (A4.2/A6.12/A7.3/A8.3).
- **Rules it displays:** path A — MEDIUM bot pinned (nothing else); +1 counter, 15th removes (all three modes); not a departure; removal charge: UNRANKED/RANKED 2 Koz, ROOM 1 Koz (A8.3) — `CANONICAL_RULES.md:460-463, :828-833`; **counter private — never shown to opponents** (Roadmap S38 row, D6, `UI_UX_ROADMAP.md:1861-1886`); RD20/A4.2 MEDIUM pin — `:464-469`.
- **Done on device:** capture shows the toast with the bot-labelled decision and **no** opponent-visible count anywhere — versus today's silence.
- **Effort:** layout 2 / states 2 / spec 1 → **5 ± 2 h** (range 4–7)
- **Not blocked.**

**S39 — Inactive — bot takeover (50 s)** · `SCREEN_BY_SCREEN.md:70` — status MISSING
- **Job:** sustained absence → the configured bot plays your seat — visibly, persistently, reclaimably.
- **From → to:** live table → banner + seat chip → return (trick-bounded reclaim) ·
- **States it owns:** default (persistent banner + bot-seat chip), reclaim-available (you can take the seat back at the next decision point), reclaimed (banner clears), error
- **Data it reads:** backend exists; borrowed-seat marking partial in Bidding (per SCREEN_BY_SCREEN `:70`); decision-point inactivity accumulation exists engine-side (`InactivityClock.kt` — `TAKEOVER_THRESHOLD_MILLIS = 50_000L`, `ACCUMULATED_FIELD` — verified at HEAD, `InactivityClock.kt:143-157`); borrowed-seat rendering exists in the table (`TableScreen.kt:94-101, :136-138` verified — `borrowedSeats`, bot ring).
- **Rules it displays:** decision-point only, cumulative 50 s, reset on genuine interaction, **never increments the timeout counter**, configured bot (not MEDIUM), reclaim after current trick at next decision point, all three modes — A4.3/DEC-RD19 (`CANONICAL_RULES.md:472-478`); the takeover is not a departure, not a rejoin — A4.2 discriminator (`:462-465`); 7th takeover — 1 Koz ROOM / 2 Koz RANKED+UNRANKED, fires immediately even during a ballot — A7.3/A8.2 (`:734-756, :822-827, :479`).
- **Done on device:** capture shows banner + chip over the live table and the reclaimed state — versus today's invisible bot.
- **Effort:** layout 4 / states 3 / spec 2 → **9 ± 2 h** (range 7–11)
- **Not blocked.** (The banner and chip are distinct from S30's disconnect treatment — the five paths must never merge, `UI_UX_ROADMAP.md:3051-3081, :3142-3140`; the design system's banner tokens are binding.)

**S40 — Vote Kick panel (UNRANKED half only)** · `SCREEN_BY_SCREEN.md:71` — status MISSING
- **Job:** "remove the unique Koz griefing seat" — one question, live tally, no secrets spoiled.
- **From → to:** live table → toast result (passed/failed) · **RANKED half of this panel is deferred with Ranked — this artboard draws UNRANKED only** ·
- **States it owns:** default (open vote: question, target frozen, eligible humans only in denominator `2 of 3`, live tally, YES/NO), already-voted (neutral), passed (target removed permanently, Koz recorded), failed-no/timeout (5-round cooldown on same target), unavailable (shared Koz → no unique Koz → **the UI must say so**), cooldown active, loading, error
- **Data it reads:** backend only — Vote Kick service exists (callables; `DisconnectVote`-adjacent; per SCREEN_BY_SCREEN `:71` and Roadmap S40 row); no native UI at all (verified: no vote/kick components anywhere under `ui/` at HEAD).
- **Rules it displays:** UNRANKED scope (since 2026-10-17), ROOM never — `CANONICAL_RULES.md:355-369, :263-267, :420-426`; Round 8+ (Round 7 fully complete); unique Koz target; target excluded; **2 of 3 eligible humans, bots hold no slot (D7)**; purpose = griefing; frozen target for duration (DEC-OPEN2-01); failure → 5-round same-target cooldown (D8); success → permanent, no rejoin, **2 Koz (Q14d(1) supersedes the 1-Koz pointer)** — `:262-264, :596-611, :671-677`; shared Koz → unavailable, and the UI says so — `:262, :134-135`; none of this exists in ROOM — A3.5 (`:401-418`).
- **Done on device:** capture shows the panel with `2 of 3` eligible count, frozen-target copy, and the three outcome frames — never in a ROOM match.
- **Effort:** layout 4 / states 4 / spec 2 → **10 ± 2 h** (range 8–12)
- **Not blocked** (mechanics decided; UNRANKED scope decided 2026-10-17). **Component parent: S26's Vote Panel — design S26 first (same V1, track 1, then track 7).**

**S41 — Disconnect Vote (Rooms + Unranked)** · `SCREEN_BY_SCREEN.md:72` — status MISSING; wanted in the first build
- **Job:** one question — "Continue with the bot, or wait for the disconnected player?" — 30 seconds, over a live table.
- **From → to:** S30 (disconnect detected) → S12 (bot plays; no agreement) or the 90-second WAIT (agreement) ·
- **States it owns:** default (open ballot: the one question, 30-second window, 2-of-3 agreement line, disconnected seat excluded, live tally, no table pause), yours-voted, wait-verdict (90-second bounded pause begins **after** the verdict — the one pause this design owns), no-agreement (configured bot continues — default outcome), ballot-cancelled (7th takeover fires → ballot CANCELLED immediately, A8.2), loading, error
- **Data it reads:** backend (callables) only — per SCREEN_BY_SCREEN `:72`; `DisconnectVoteFlow.kt:140-147` verified at HEAD — mode gate admits ROOM/UNRANKED, refuses RANKED, fails closed; `DisconnectVote.kt:69-73, :92-95` verified — `permanentCharge` UNRANKED 2 Koz / ROOM none; the mechanics are decided (A5.2).
- **Rules it displays:** DEC-DISC-01 + A5.2 — 30 s window, 2-of-3, WAIT = bounded 90 s pause **after the verdict**, no agreement → configured bot continues, vote Rooms + Unranked only, **gameplay continues during the ballot (OPEN-2 never reopens)** — `CANONICAL_RULES.md:480-493, :559-569`; A8.2 — 7th takeover cancels the ballot immediately — `:822-827`; once-per-disconnect event — Roadmap S41 row (DEC-DISC-01 supersedes "once" wording pending OPEN-5 — now closed) — `UI_UX_ROADMAP.md:1971-2008`; permanent replacement charges: UNRANKED 2 Koz / ROOM none — A5.1/A7.4 (`:529-535, :757-765`); A3.5 — not in Ranked — `:401-418`.
- **Done on device:** capture shows the live-table ballot with 30 s countdown, the two verdict frames (WAIT-90-s / configured-bot-continue), and the cancelled frame — compared against artboard.
- **Effort:** layout 4 / states 4 / spec 2 → **10 ± 2 h** (range 8–12)
- **BLOCKED ON OPEN QUESTION 7** (artifact ownership: is the 90-second WAIT full-table state drawn here as this artboard's terminal frame, or does it succeed S42 as a separate artboard?). **NOT SCHEDULED until answered.** (Mechanics are decided — A5.2 — so the block is narrow: one frame's ownership, not a rule.)

**S43 — King / Koz badges (overlay)** · `SCREEN_BY_SCREEN.md:74` — status MISSING · **track 1 component (order-gap assignment), documented in track 7 (§9 C-g)**
- **Job:** every seat wears its live match-standing — crown for current 1st (multiple allowed on ties), Koz shield for current last.
- **From → to:** overlay on S19–S23 ·
- **States it owns:** default (crown on 1st-tied seats; Koz on last-tied when unique), tied-top (multiple crowns), tied-last (Koz suppressed + no Vote Kick), loading (scores recomputing), error, clearing (badge off on recompute)
- **Data it reads:** scores exist; badges derived, recomputed on every score change (per SCREEN_BY_SCREEN `:74`; Roadmap S43 row — `kingSeatIds`/`kozSeatId` derived; SCREEN_BY_SCREEN `:74` — not re-verified at HEAD).
- **Rules it displays:** ties at top share King; tied lowest → all Koz (unless all four → all King); Koz never rendered over a shared-Koz seat — `CANONICAL_RULES.md:262`; **Match King ≠ Rank King — the crown must stay visually distinct from any tier token** (Foundation §07 gap-1 constraint, `:256`); design-system badge tokens are binding (Foundation §04 `:212-217` — gold crown / koz shield).
- **Done on device:** captures of PLAY frames showing crown(s)/Koz updating after trick 13 resolves, with the tied-last suppression state visible.
- **Effort:** layout 3 / states 2 / spec 1 → **6 ± 2 h** (range 5–8)
- **Not blocked.** (Consumed by S19–S23 — designed inside track 1 as a frame; track 7 documents the component.)

---

## 4. Tracks and order — SCREEN_BY_SCREEN's grouping, kept

**Track order is the owner's 2026-11-09 order (`SCREEN_BY_SCREEN.md:25-33`) and is not re-ordered here.** Inside each track, artboards are ordered by dependency. What each artboard unblocks is noted. The 2026-11-09 order has gaps (S36, S25–S27, S40, S43) — assigned here by dependency and flagged for owner ratification (§9 C-g); they are not re-ordered across tracks.

| Order | Track | Artboards (dependency order) | Unblocks |
|---|---|---|---|
| **1** | **Match** — the playable core (`:27`) | S12 → S13 → S14 → S15 → S16 → S17 → S18 → **S43 (frame)** → S19 → S20 → S21 → S22 → S23 → S24 → S25 → S26 → S27 | The playable test. S12 unblocks the entire bidding family; S26 unblocks S40/S41 (track 7); S24 unblocks S25. |
| **2** | **Splash + Login** (`:28`) | S01 → S02 | Cold-start + auth for real devices. (Both BLOCKED — Q8, Q4.) |
| **3** | **Lobby** (`:29`) | S05 (C3 slot only) | The closed screen re-opens for one change; unblocks the only Ranked reference in V1. (BLOCKED — Q1.) |
| **4** | **Rooms** (`:30`) | **S36** → S06 → S07 → S08 | Create flow end-to-end; unblocks the first playable test alongside track 1. S36 unblocks S06 (code dialog) and S08's frames. (S36, S08 BLOCKED — Q3, Q2.) |
| **5** | **Basic Profile** (`:31`) | S03 | Identity surface; unblocks Settings' identity copy. (BLOCKED — Q9, Q5.) |
| **6** | **Settings** (`:32`) | S04 | Settings done; identity copy confirmed. |
| **7** | **Empty and error states** (`:33`) | **S26 (component doc)** → S37 (component doc) → S28 → S29 → S30 → S32 → S33 → S34 → S38 → S39 → S40 → S41 | Exit states; unblocks device-parity sign-off for every in-match screen. (S30, S41 BLOCKED — Q7.) |

**The FIRST artboard to produce is S12 — Bidding: Dash Call (Track 1).**
Reasons, in order:
1. **It is the owner-ratified first track** (`SCREEN_BY_SCREEN.md:27` — "The playable core"), and producing anything else first would re-order the programme, which this plan may not do.
2. **It is where the #1 playtest failure is fixed.** The single most important requirement in the rebuild is the visible hand during bidding (`ROADMAP §0.3`, `UI_UX_ROADMAP.md:185-213`; design hard rule 1, `SCREEN_DESIGN_PROMPT.md:73-76`); S12 is the first and simplest bidding variant and proves the hand + controls + ring coexistence on the hardest layout constraint (430 dp height).
3. **Every subsequent artboard inherits its layout.** S13/S14/S15/S16/S17/S18 are variants of S12's canvas; approving S12 first freezes the shared skeleton (hand placement, seat strip, controls column, ring anchor) before five siblings repeat it.
4. **It unblocks the rest of Track 1** and, through S26, Track 7's vote panels — the longest dependency chains in the programme both start here.
5. **It has no upstream artboard dependency** and needs no data that does not exist (the bidding state model is real — `BiddingScreen.kt:59-80` verified).

Alternatives considered and rejected: S01 (blocked — Q8; also reorders the approved track order), S36 (blocked — Q3; and it is track 4), the S37 ring (must exist in-frame inside S12 first — drawing it standalone first would let S12 pass review without proving hand+ring coexistence, which is the failure mode being fixed).

**One screen at a time.** Track 1 produces artboards one at a time, each passing the six steps (`SCREEN_BY_SCREEN.md:22`): Flow → Scope → Artboard → States → Review → Owner approval. No parallel screens; no batch approval (C4's spine-as-one-track exception allows continuous *production*, never parallel *approval* — `SCREEN_BY_SCREEN.md:14`, pending Open Question 1 confirmation).

---

## 5. Shared components — the programme's component set

Owner column: **DS** = design system (spec frozen in `Estimation Design System Foundation.html`) · **Artboard** = owned/finalised by this programme · **Extracted** = drawn first inside a track-1 artboard, documented in track 7.
Design hours for components are included in the consuming screens' ranges; the S37/S43 extraction rows carry their own spec-sheet hours inside track 7 ranges.

| Component | Owner | Consumers (screens) | Exists in Compose today? (file:line, verified at HEAD or per-doc) |
|---|---|---|---|
| **Seat card** | Artboard (DS §04 seats) | S08, S19–S24, S27 | **No.** Table renders ad-hoc seats/gold-ovals (`TableScreen.kt` — no seat-card composable; screenshot `15-table-trick.png` via SCREEN_BY_SCREEN `:54`). |
| **Hand / fan** | DS spec frozen; Artboard owns V1 layout | S12–S22 | **Partial.** Table hand exists and renders (the only screen with one — SCREEN_BY_SCREEN `:19, :54`; `TableScreen.kt`); **no hand in Bidding at all** (SCREEN_BY_SCREEN `:50` — "No hand visible during bidding"); no SANS card face use yet. |
| **Bid control** (stepper + suit chips + confirm) | Artboard (DS §03) | S12–S18 | **Partial — unstyled but real.** `BiddingControls.kt` — `DashControls`, `AuctionControls`, `ConfirmControls`, `EstimatesControls` (per SCREEN_BY_SCREEN `:50`); generic Material sliders/buttons (per SCREEN_BY_SCREEN `:50`); legality gating real. |
| **Timer ring** | DS spec frozen; **Extracted from track 1**, documented track 7 (S37) | S12–S15, S19, S20, S37 | **No.** No ring/vote components anywhere under `ui/` (grep verified 2026-11-14); config only (`CreateGameViewModel.kt:46-49` verified). |
| **Badge (King / Koz)** | DS spec frozen (region 07 decision); **Extracted from track 1**, documented track 7 (S43) | S19–S24 | **No designed badge in Compose.** `FinalStandingsScreen.kt:338` carries a `kozBadge` testTag — behavioural hook only, not a designed component. |
| **Banner (inline)** | DS spec frozen | S29, S30, S38, S39 | **Partial.** Reconnecting banner exists as overlay text (`OnlineMatchFlow.kt:150-186` verified); no system for S30/S38/S39. |
| **Modal / dialog shell** | DS spec frozen | S06, S07, S25, S40, S41 | **Partial.** Real dialogs exist: `CreatedRoomDialog` / `JoinRoomDialog` (`LobbyScreen.kt:237-264, :273-318` verified) — generic Material, landscape re-cut needed; **no Vote Panel, no Match Complete modal** native UI (SCREEN_BY_SCREEN `:59-72`). |
| **Vote Panel** | DS spec frozen (§06); **Artboard** (S26 pattern-setter) | S26, S27, S40, S41 | **No.** Backend complete, web complete, zero native UI (SCREEN_BY_SCREEN `:60, :71, :72`). |
| **Empty state** | DS spec frozen | S03, S28, S33 | **No.** Design system defines it (Foundation §06 `:240-246`); no screen uses it (no native empty states — SCREEN_BY_SCREEN `:33`). |
| **Stat tile** | DS spec frozen | S23, S24 | **Partial.** Standings rows render (animated — `FinalStandingsScreen.kt`); no shared Stat Tile composable. |
| **Avatar (initials)** | DS spec frozen (§04) | S03, S05, S08, S19–S24, S27 | **No.** Ad-hoc `avatarLetters(uid)` in one screen only (`ProfileScreen.kt:65-75` verified); UIDs sliced as "names" elsewhere. |
| **Skeleton / shimmer loading** | DS spec frozen (§01 motion, Foundation `:43-45, :139-141` in S45; Foundation §06) | S01, S03, S28 | **Partial.** `CircularProgressIndicator`/spinner only; no skeleton. |
| **Chip (suit / option / SANS)** | DS spec frozen | S12–S18, S36, S13 | **Partial.** Unstyled chips in bidding controls (per SCREEN_BY_SCREEN `:50`); `ChooseLevelScreen.kt` exists (per Provenance render list) but is a rejected build. |
| **Bottom sheet** | DS spec frozen (§06) | S06? no — future use; none required in V1 | **No** net-new needed; the sheet pattern is frozen but unused. |
| ~~Rank chip / Tier ladder / RP progress / season chip~~ | — | — | **REMOVED from V1** (2026-11-13 ruling). Do not build, do not reintroduce. The one disabled "Ranked / coming soon" slot in S05 (C3) is a **disabled control**, not a rank chip. |

**Component rule of this programme:** no new component is invented outside the design system without owner sign-off; components frozen in the Foundation are consumed, not redrawn. Where an artboard needs something the system lacks (e.g. ghost-hand for S22), the spec panel must say so explicitly and the token/shape rationale must be recorded — as the Foundation did for `koz`/`affirm`/`redSuit`/`backBlue`.

---

## 6. Honesty section

### (a) Screens whose data does not exist yet

| Screen | What is missing | Evidence |
|---|---|---|
| **S03** Basic Profile | Name and avatar are not stored; screen shows raw UID; 2-letter avatar sliced from UID; **no name/avatar editing at all**; nine stats deferred (C6) | `ProfileScreen.kt:30, :51, :57, :65-75` verified; SCREEN_BY_SCREEN `:43`; Roadmap V4/V5 note (`UI_UX_ROADMAP.md:1279-1295` — no stats backend; "the screen is a design surface over data that must be built") |
| **S05 / S08 / S04 / S24 / lobby-wide** | Every identity surface renders UIDs, not names/avatars | SCREEN_BY_SCREEN `:44-49, :96` ("names/avatars everywhere — UIDs shown"); S08 rows show IDs (`:48`); Settings shows short-UID (`SettingsScreen.kt:103-104` verified) |
| **S24** Final Standings | Route is fed `buildStandings(emptyMap())` — **always empty until wired**; 2nd/3rd/Koz derived-not-stored | `AppNav.kt:306-310` verified; SCREEN_BY_SCREEN `:58`; Roadmap S24 row (derived, not stored) |
| **S02** Login | **No sign-up, no Google sign-in** exist; Q5 decided they must be *built*, nothing is built | `AppNav.kt:331-376` verified (email + anonymous only); OPEN_QUESTIONS Q5 `:132`; SCREEN_BY_SCREEN `:42` |
| **S30** Disconnected | **No presence exists** — `lastSeenAt` never refreshed; presence service is a 31-line stub; client ships a staleness heuristic mislabelled nowhere as presence | SCREEN_BY_SCREEN `:63`; `OpponentAwayTracker.kt:11-132` verified ("WHY STALENESS, NOT PRESENCE"); Roadmap S30 row (`UI_UX_ROADMAP.md:1604-1636`) |
| **S37** Timer ring | No ring UI anywhere; server-synchronised decision deadline **existence unverified — ASSUMPTION** | grep `ui/` verified none; `CreateGameViewModel.kt:46-49` verified (config only); Roadmap S37 row — "must be synchronized, not client-cosmetic" (`UI_UX_ROADMAP.md:1829-1861`) |
| **S28** Loading/starting | Match `status: starting` has no distinct UI; only `Connecting` overlay | SCREEN_BY_SCREEN `:61`; `MatchUiState.kt:23` verified |
| **S29** Reconnecting | Overlay exists but fail-open with **no designed state**; backoff invisible = undesigned | SCREEN_BY_SCREEN `:62`; `OnlineMatchFlow.kt:150-186` verified |
| **S06** share affordance | No system share intent wired; code dialog only | ASSUMPTION (screen renders code; share action absence not contradicted by code — but unverified) |
| **S25/S26/S27** Rematch | Backend complete, web complete — **data exists; native UI does not** (not a data gap; listed for completeness) | SCREEN_BY_SCREEN `:59-60` |
| **S38/S39/S40/S41** | Backend resolvers exist; all native UI missing (not a data gap) | SCREEN_BY_SCREEN `:69-72`; S40/S41 verified no components under `ui/` |

### (b) Screens whose design would encode a still-OPEN decision or undecided scope

| Screen | What is open | Where |
|---|---|---|
| **S36** | V1 match-type picker shape: 2 entries (recommended) vs 3 with Ranked disabled — **S71 was ruled before the 2026-11-13 deferral** | Open Question 3 · S71 §6 (`2026-10-28-s71-unranked-owner-rulings.md:212-247`) |
| **S02** | Whether sign-up/Google artboards are in this programme now or after backend unpausing | Open Question 4 · Q5 (`OPEN_QUESTIONS.md:132`) · SCREEN_BY_SCREEN `:28` |
| **S30** | Which signal the design binds to (RD19 self-reported vs client staleness) and which artifact owns the transition | Open Question 7 · SCREEN_BY_SCREEN `:63` · `OpponentAwayTracker.kt:11-132` verified |
| **S41 / S42-successor** | Who draws the 90-second WAIT full-table pause (as S41's terminal frame vs a separate S42-successor) — mechanics are **decided** (A5.2), artifact ownership is not | Open Question 7 · `CANONICAL_RULES.md:559-569`; SCREEN_BY_SCREEN `:73` |
| **S08 (Unranked frame)** | Whether the Unranked waiting room is S08's second frame or its own artboard (S71-held surface) | Open Question 2/3 · S71 §6 |
| **S03** | Whether the S75 edit affordance (2026-10-20 ruling keeps Profile editing its own open story) is drawn in the basic-profile artboard | Open Question 9 · `docs/decisions/2026-10-20-profile-story-s75-and-firebase-free-plan.md` |
| **S01** | Logo/wordmark existence — design cannot encode an identity asset that does not exist | Open Question 8 |
| **S05** | The C3 disabled slot — exception unconfirmed; the design would encode a Ranked affordance the owner has not ratified | Open Question 1 · SCREEN_BY_SCREEN `:13` |

Explicitly **NOT open** (records so they are not re-asked or re-litigated): S41's mechanics (2-of-3 / 90-s WAIT / no-agreement→configured-bot — A5.2); S18 General Pass (A8.7); S16/S17 fast rounds and Super-Call re-declaration (A6.10/A6.11, A7.2, A8.1, 2026-10-26 pointer); S40 UNRANKED scope (2026-10-17); S43 shared-Koz suppression (Q2e); S12–S15 estimation Order (2026-10-29 pointer, With seats first); S24 departure marker form (OPEN-4 CLOSED option (a)); suit display labels (A8.5); Sa'ayda/General Pass numbers (A8.7/A8.8); no-ads/no-IAP (2026-10-28); Ranked absence in V1 (2026-11-13); landscape 932×430 (C1, 2026-11-14).

### (c) Screens that cannot be finished because a sibling is not designed yet

| Screen | Blocked by | Unblock path |
|---|---|---|
| S12–S15, S19/S20 | **S37 timer ring** — the ring is drawn inside these artboards but is only *documented* as a component in track 7; if S37 is designed independently first, S12–S15 would be re-reviewed | Ring is designed as a frame inside S12 (this plan's order); S37's track-7 row becomes a component spec, not a new design. **No schedule slip if followed; if the owner moves S37 to track 1 outright (Open Question 1/Q7 adjacent), track 1 re-sequences accordingly.** |
| S19–S23 | **S43 badges** — crown/Koz appear on seats; badges drawn inside S19's frame, documented in track 7 | Same as above — component-first-inside-track |
| S06 | **S36** — the created-code dialog is the tail of S36's Confirm action; designing S06 first would freeze the wrong code | Track 4 order: S36 → S06 (already dependency-ordered) |
| S24→S25→S26→S27 | Chain — S25 needs S24's layout; S26 needs S25's modal; S27 needs S26's tally/outcomes | Ordered within track 1 |
| S40, S41 | **S26 Vote Panel** — both inherit S26's layout; drawing votes before S26 exists would fork the component | Track 7 runs after track 1 by the owner's order (`SCREEN_BY_SCREEN.md:25-33`) — this is why track order is load-bearing |
| S41 | **S30** — the disconnect vote only makes sense on a designed disconnect state | Track 7 order: S30 → S41 (already ordered) |
| S08 (Unranked frame) | **S36** — the Unranked waiting room is reached from S36's Unranked branch | Track 4 order: S36 → S08 |
| S03 | **S05** (its host surface, approved) — and Open Questions 5/9 | Track 5 runs after Rooms; S05 blocked only by Q1, not by this plan |
| S42-successor (if Q7 assigns it as a separate artboard) | **S41** — verdict frame belongs to the same canvas | Q7 answer determines placement |
| S05 (C3 slot) | Nothing — this is the one screen finished without a sibling | But it needs the owner's confirmation, not sequencing |

No screen above is *unfinishable* — every one is unblocked within the plan's ordering or by an Open Question. **Nothing may be scheduled out of order to clear a blockage without an owner ruling.**

---

## 7. Open questions for the owner (10)

Each: the question · why it blocks · options · recommendation. None repeats an answered decision (`docs/decisions/*`, SCREEN_BY_SCREEN's C1–C6). C1, C2, C5, C6 are closed; C3/C4 are **not answered** — they are asked here.

**Q1 — Confirm the C3 and C4 exceptions as they appear in SCREEN_BY_SCREEN.** — **ANSWERED, owner, 2026-11-14.**
- **Ruling:** C4 confirmed in substance (the spine is one track, screens reviewed one at a time).
  C3 is **closed in the owner's favour and better than C3 as written**: the owner's approved
  Lobby artboard (`docs/design/approved/S05-lobby/S05-lobby-v2-approved-2026-11-14.pdf`) already
  contains the Ranked Match card, and the button on it becomes a disabled `Coming soon`
  (`Find Match` → `Coming soon`). No slot is added to a closed screen; the change is one label
  and one disabled state inside the approved artefact.
- **The recommendation below is overruled** — option (b) (no Ranked affordance at all) was my
  preference and the owner chose the card-with-disabled-button. Recorded, not re-argued.

**Q2 — S08's status conflict: approved artboard or SCREEN_BY_SCREEN "PARTIAL / redesign"?**
- **Why it blocks:** `UI_UX_ROADMAP.md:793` and `NATIVE_SCREEN_PROVENANCE.md:31-34` record an **owner-approved, do-not-redesign** S08 artboard; SCREEN_BY_SCREEN `:48` lists S08 as PARTIAL with "Generic list; player rows show IDs, not names/avatars" and budgets 1.5 days. Both documents bind; the owner has never ruled which governs this screen. Talk-through: is S08 in the redesign programme (artboard re-cut), or approved-as-is with a Compose fix only (rows show real names/avatars once identity exists)?
- **Options:** (a) approved-as-is + Compose fixes (no S08 artboard in this programme); (b) redesign as listed in SCREEN_BY_SCREEN (S08 stays in the 36); (c) keep S08 design, extend it with the Unranked pool frame only.
- **Recommendation: (c).** The approved waiting room stands; the one frame V1 forces is the Unranked pool waiting room (S71-held surface, §1.4), which cannot exist in an approval dated before Unranked pools did. Identity rows (names/avatars) ride along for free in the same frame.

**Q3 — The S36 match-type picker in V1: two entries or three?**
- **Why it blocks:** S36 is the create-flow keystone and is S71-held for artboards. S71's "three-entry match-type picker (Room / Ranked / Unranked)" was ruled 2026-10-28, **before** Ranked left V1 (2026-11-13). If the artboard ships three entries with Ranked "coming soon", it contradicts the 2026-11-13 deferral's spirit (no Ranked affordance outside C3's disabled Lobby slot); if it ships two, the Ranked slot vanishes without trace, which the owner may or may not want at release.
- **Options:** (a) two entries only — Room / Unranked; no Ranked affordance anywhere in S36; (b) three entries with Ranked disabled "coming soon" (mirrors C3's Lobby slot); (c) two entries + tertiary text "Ranked coming later" (copy only, no control).
- **Recommendation: (a).** Ranked left V1; a disabled third entry is a promise the V1 scope ruling explicitly removed. (b) is defensible only as a marketing choice and should then mirror the C3 treatment exactly. (c) is the worst of both — text promises are still promises.

**Q4 — Are sign-up and Google sign-in artboards in scope for S02 now, or deferred with the backend?**
- **Why it blocks:** Q5 is DECIDED ("Build Google sign-in and email sign-up in Android V1 via Firebase Auth, no Play Games", `OPEN_QUESTIONS.md:132`) — but nothing is built (`AppNav.kt:331-376` verified — email + anonymous only), "UI first, backend paused" (2026-11-09) covers backend work, and S02's artboard cannot honestly encode auth surfaces nobody has agreed to design yet.
- **Options:** (a) this programme designs S02's full auth surface now (signed-out/signing-in/signed-in/error × guest/email/Google/sign-up), unblocks build order; (b) S02 designs today's four `AuthUiState`s only (guest + email), sign-up/Google deferred with the backend; (c) S02 is entirely deferred until E6 (auth) unpauses.
- **Recommendation: (a).** The auth surface is already decided (Q5); designing it now costs one artboard and removes a sequencing dead-end later. (b) guarantees a re-review of S02 when E6 lands; (c) leaves the playable test gated on nothing for either path.

**Q5 — What identity represents an anonymous guest on every screen?**
- **Why it blocks:** every screen shows or will show people (S03, S04, S05, S08, S19–S24, S27). The shipped build slices raw UIDs as names and two letters as avatars — rejected by ADR 0003 and the design prompt (UID banned). No `displayName`, no avatar asset, no guest-name generation exists anywhere in the sources; the room/profile docs carry no name field that I could find at HEAD (ASSUMPTION — Firestore schema `docs/architecture/FirestoreSchema.md` not re-verified for a displayName field; nothing in the UI reads one). The sources are silent; inventing a name-generation rule is not permitted.
- **Options:** (a) self = "You", opponents = "Guest" + stable short tag derived from uid (implementation detail, artboard shows both); (b) every guest gets "Guest N" from a client-side counter (no server support — unstable across devices, rejected); (c) owner supplies a guest-naming rule (e.g. generated Arabic/Egyptian names on device, no server) — needs an owner ruling; (d) defer identity everywhere and block S03/S08 on a backend name-field first.
- **Recommendation: (c) — ask the owner to rule the guest identity (or supply a name generator); do not ship (a) without it.** (a)'s tags are stable but meaningless to players; a named table is how this game is actually played among friends. If the owner wants zero invention, (d) is the honest fallback and re-sequences tracks 4–5 behind a backend field.

**Q6 — Are Arabic (RTL) artboards produced in this programme, or is the AR pass a separate gate?**
- **Why it blocks:** Plan V2's stale EN/AR requirement (`:204`) says V1 ships EN/AR; R-07 (localization gate) applies to user-facing text; `SCREEN_DESIGN_PROMPT.md:27-36` fixes the frame but says nothing about RTL; design system tokens are direction-agnostic. Every artboard authored EN-first will need mirroring decisions (kicked: notch left/right, mirrored bottom-right primary action, Marcellus/Saira fallback for Arabic — Saira covers Latin; Arabic needs an approved face, e.g. Noto Naskh Arabic as used in S45's Arabic lines, `Estimation Ranked Home S45.html:22, :55`). Doubling 36 artboards into RTL doubles the programme; skipping it fails the release gate.
- **Options:** (a) EN-only artboards now; AR pass as its own gated programme before release (artboards must declare RTL-mirroring rules per frame so the pass is mechanical); (b) EN + AR artboards for every screen in this programme (×~60 artboards); (c) EN now; AR only for play-critical screens (S12–S24, S36) before release, rest later.
- **Recommendation: (c).** (a) defers too much past the playable test; (b) is not a plan, it is a doubling. (c) gates the release on exactly the screens that will be seen in the first real plays, and declares mirroring rules everywhere so nothing ships direction-locked by accident. Either way the Arabic display labels themselves are settled (A8.5) and are not in question.

**Q7 — Who owns the 90-second WAIT pause, and which signal does S30 design?**
- **Why it blocks:** two narrow, adjacent items share one canvas. (i) **Artifact:** DEC-DISC-01 removed the pause; A5.2 (OPEN-5 CLOSED) reinstated a bounded one — a winning WAIT pauses the match **90 seconds after the verdict**, never during the ballot (`CANONICAL_RULES.md:484, :559-569`). SCREEN_BY_SCREEN `:73` says S42 must not be built; the pause itself has **no designed screen**. Options: draw it as S41's terminal verdict frame, or as a separate S42-successor artboard (or as an addition to the table artboards S19–S23 as a full-table state). (ii) **Mechanism:** S30 must bind to "the player's own app reports activity" (RD19, `CANONICAL_RULES.md:472-478` — self-reported, never an anti-abuse control) or to the client staleness heuristic that actually exists (`OpponentAwayTracker.kt` — verified, "staleness, not presence") — the sources do not say which the first build ships, and S30's whole layout differs by that choice.
- **Options:** (a) WAIT pause = S41's terminal frame (one canvas, ≤ 4 frames); S30 binds to the staleness heuristic with the banner copy stating "this is not a disconnection proof"; (b) WAIT pause = separate artboard in track 7 (after S41); S30 binds to RD19 self-reported only; (c) both: S41 terminal frame + a full-table WAIT artboard; S30 as (a).
- **Recommendation: (a).** The WAIT verdict is three seconds of design inside S41 — a separate artboard re-draws the whole table to say one sentence. S30 binding to the existing staleness heuristic designs against reality (the RD19 self-report path is explicitly *not* an anti-abuse signal and has no UI today either); copy must never claim proof of disconnection. If the owner wants (b) for review clarity, S41 keeps only the ballot and the WAIT artboard ships last in track 7.

**Q8 — Is there an approved logo/wordmark for the splash (S01), or does it ship type-only?**
- **Why it blocks:** S01's job is identity. The shipped build shows a title + spinner and a gold spade in the capture (`SCREEN_BY_SCREEN.md:41`; `android-shots/01-splash.png`); no logo asset exists anywhere in the repo (ASSUMPTION — no logo file found under `docs/design/` or `assets/`); the design system forbids inventing mechanics but says nothing about a missing mark. Blocks S01's single decision.
- **Options:** (a) owner supplies the logo/wordmark (file drop into `docs/design/`); (b) type-only splash — Marcellus "Estemshan" + spinner, no mark; (c) interim: gold spade glyph as placeholder, flagged "not approved" in the spec panel, replaced on delivery.
- **Recommendation: (b) now, (a) when it exists.** A type-only splash is shippable, honest, and unblocks cold-start work; a placeholder mark (c) has a way of becoming permanent. If the owner has an asset in hand, drop it in and (a) is one hour better.

**Q9 — Is the Profile edit affordance (story S75) drawn in the S03 basic-profile artboard?**
- **Why it blocks:** `docs/decisions/2026-10-20-profile-story-s75-and-firebase-free-plan.md` ruled Profile **editing** is its own open story (S75) — open, unbuilt, and undesigned — while C6 (`SCREEN_BY_SCREEN.md:16`) defined Basic Profile as name + avatar only for the first build. The artboards differ materially: S03-with-edit needs affordance, field, validation and an empty/error edit state set; S03-without is a static identity card. Drawing the edit affordance would pre-empt S75's design; omitting it strands "where does editing live?" for the release.
- **Options:** (a) S03 artboards read-only identity only (edit absent entirely; S75 owns editing when it opens); (b) S03 draws the affordance disabled/"coming soon" (one more C3-class exception — owner must allow); (c) S75 is pulled into this programme (re-scopes V1 — not recommended).
- **Recommendation: (a).** Read-only. S75 is an open story with no owner ruling yet; re-opening an approved C6 scope inside its own artboard is the exact silent-expansion this plan exists to prevent. A disabled affordance (b) is a promise V1 did not make.

**Q10 — Confirm the exit gate: does the first playable test (4 friends, one ROOM) require tracks 1–4 only?**
- **Why it blocks:** C4 (`SCREEN_BY_SCREEN.md:14`) already proposes the spine lands as one track with screens reviewed one at a time — but which screens gate the first playable test is never written down. If the owner expects S03/S04/track 7 done before anyone plays, the schedule is weeks longer than the C4 intent; if the owner expects a bare Lobby→Room→Match loop, tracks 5–7 become post-playable hardening.
- **Options:** (a) playable-test gate = tracks 1–4 (Match + Splash/Login + Lobby-slot + Rooms); tracks 5–7 follow behind it; (b) gate = tracks 1–4 + S32 (failure states needed before a real device session) + S28; (c) gate = the whole 36, no intermediate test.
- **Recommendation: (b).** A playable session that cannot end gracefully on a failed match is not a test, it is an incident — S32 is 5 hours. Everything else in tracks 5–7 (Profile, Settings, S37 docs, S40/S41, S30) hardens the loop and can trail the first four-friend session. (c) defeats the point of the test.

---

## 8. Definition of done — the programme, and per-screen review

### 8.1 Programme-level Definition of Done

The V1 artboard programme is **done** when all of the following are true, in order:

1. **Inventory closed.** All 36 artboards in §3 are produced, in the §4 order, one at a time. S05's C3 frame is produced if Q1 confirms C3. No portrait frame exists anywhere. No Ranked surface (S45–S58, rank chip, RP, season, placement, tier ladder, leaderboard) appears in any V1 artboard. No monetization surface (ads, IAP, paywall, restore-purchase, consent) appears anywhere (2026-10-28 ruling).
2. **Six steps per screen** — Flow → Scope → Artboard → States → Review → Owner approval (`SCREEN_BY_SCREEN.md:22`) — recorded per screen in this document's §8.3 log (see below).
3. **Design system compliance.** Every artboard consumes the locked tokens/components (Foundation §01–§07); no ad-hoc token; any new primitive is recorded in the artboard's spec panel with rationale (the Foundation's own precedent).
4. **Hard rules pass** per artboard: hand visible in bidding/play/RESOLVING/round-DONE; no mid-word wrap at 1.3× font scale on 5.5"–6.7"; no UID/`p1`/`Step N of` anywhere; every state differs by more than colour; main column ≤ ~15 % empty; product copy, game's voice; nothing invented (no rule/stat/currency/feature absent from sources).
5. **D10 compliance:** 932×430, 26/16 safe area, notch-left and notch-right variants both legible; 48 dp touch minimum; bottom-right primary action (plus bottom-left secondary where the action is destructive).
6. **Accessibility pass:** body ≥ 4.5:1 on its ground (worst-case pixel, per S45's contrast discipline), gold never on gold, redSuit only where specified, labels carry the word (colour secondary), timers readable with digits hidden.
7. **Device parity.** For each approved artboard, a device capture is compared side-by-side with the artboard and signed off (ADR 0003 item 4, `docs/adr/0003-native-ui-rebuild.md:55-57`). **The programme is not done until the device comparison is recorded — artboard approval alone is not done.**
8. **Owner approval recorded** per screen — name, date, scope notes — and the screen is closed (re-opening only on explicit owner request).
9. **Honesty register closed.** Every §6(a)/(b) item either delivered (data wired — code task, not this programme) or explicitly descoped by owner ruling; no artboard ships against undecided scope silently.
10. **Provenance updated.** `NATIVE_SCREEN_PROVENANCE.md` (or a successor) records each V1 artboard's authorship/date/review, replacing the "No artboard at all" finding for these screens (`NATIVE_SCREEN_PROVENANCE.md:42-44`).
11. **Open Questions 1–10 resolved or explicitly descoped**, and SCREEN_BY_SCREEN (or a dated revision) reflects the final inventory, order and statuses, superseding this plan's provisional assignments (§4, §9 C-g).
12. **No untracked scope.** Every deferred item this programme consciously excludes is listed in §1.3 (S31, S42, S44, S35, the nine statistics, S45–S58, S09/S10/S11) — they are tracked for a later programme or the stats programme, not silently dropped.

### 8.2 Per-screen review checklist (the checklist every artboard passes)

1. 932×430, D10 safe area, notch both sides — frame compliant?
2. Job decidable in 3 seconds; comes-from / goes-to unambiguous?
3. Frame count complete: every state the screen owns (§3 rows) drawn — none missing, none invented?
4. Hand visible and legible (bidding/play/RESOLVING/round-DONE frames)?
5. No UID, no `p1–p4`, no "Step N of M", no engine vocabulary; names per Q5 ruling?
6. No mid-word wrap; 1.3× font scale survives; no clipping anywhere?
7. Touch ≥ 48 dp; primary action bottom-right (+ bottom-left where destructive)?
8. Every state distinct beyond colour alone (stroke weight/pattern/word)?
9. Contrast: worst-case-pixel ratio ≥ 4.5 body / ≥ 3 large text — published in the spec panel (S45 discipline)?
10. Copy table + state table present (S45 format), every string tagged approved-verbatim / agent-written / engine-fact with citation?
11. Nothing invented — each on-screen fact traceable to a source (rules line, decision record, code citation, or flagged ASSUMPTION)?
12. Device capture compared against the artboard, differences listed, owner signed?

### 8.3 Programme bookkeeping

The review log lives in this file (append-only):

| Screen | Track | Step reached (Flow→…→Approval) | Device capture (Y/N + date) | Owner sign-off | Notes |
|---|---|---|---|---|---|

---

## 9. Conflicts found — sources disagree (listed, not resolved)

Format: the conflict · the two sources · status in this plan. **Resolution belongs to the owner; this plan picks nothing.**

**C-a — S05: closed-approved vs C3 slot request.** SCREEN_BY_SCREEN `:13` ("C3 … Needs explicit owner confirmation"), `:22, :45` (CLOSED 2026-11-03, do not redesign) vs the 2026-11-09 owner ask (disabled slot) and the 2026-11-13 ruling `:61-62` (slot remains the only Ranked reference, a disabled control, unconfirmed). → Open Question 1; S05 not scheduled.

**C-b — S08: owner-approved artboard vs PARTIAL/redesign.** `UI_UX_ROADMAP.md:793` + `NATIVE_SCREEN_PROVENANCE.md:31-34` (owner-approved, do not redesign) vs SCREEN_BY_SCREEN `:48` (PARTIAL, 1.5 d re-cut, generic list, ID rows). → Open Question 2; S08 not scheduled.

**C-c — S42 dropped vs the 90-second WAIT pause (A5.2).** SCREEN_BY_SCREEN `:73` ("do not build until OPEN-5 is answered") vs `CANONICAL_RULES.md:484, :559-569` (OPEN-5 **closed** 2026-10-16; the pause exists, bounded at 90 s, post-verdict). The S42 *screen* is superseded; the pause *state* is not designed anywhere and has no owner. → Open Question 7.

**C-d — SCREEN_BY_SCREEN `:77` "matches Plan V2's 27 surfaces … once the deferred screens are separated out".** Not derivable; yields 13 ≠ 40 (§1.2). No source reconciles it. → Recorded as unresolved (§1.5); the spine table is used instead, per the 2026-11-09 source-of-truth ruling (`SCREEN_BY_SCREEN.md:3`).

**C-e — Stale planning docs (all superseded for V1; this programme ignores them; the doc fixes are out of scope here but must not be relied on):**
- Plan V2: `:199, :201, :221-232` (RANKED in V1), `:204` (27 surfaces), `:299` (V1-C11), `:319` (R-12), `:385` (27 decomposition), `:436-437` (core surfaces row), `:1028` (P7 27 surfaces), `:1279-1280` (M7/M8), `:1352`, `:1533-1554` (E7), `:1007`, `:2420`; §5.1.2 monetization row (ads + IAP — superseded by 2026-10-28 `docs/decisions/2026-10-28-v1-ships-without-ads.md`).
- OPEN_QUESTIONS: O-09/O-13 rows (ads/IAP in V1 — superseded by 2026-10-28); O-16 row (its own "superseded by events" note stands — Stage 0 ran, O-06 decided 2026-10-30); Q43 is not repealed for v1.1 but is moot for V1.
- UI_UX_ROADMAP: `:33-34` (RD25 makes Ranked MVP launch-blocking — noted as stale by SCREEN_BY_SCREEN C5, `:15`); §4.5 "≈64 artboards" total (`:3110` — includes Ranked groups I/J which are out); §1.2 S35 voice-as-V1-scope pointer (`:848-857`) vs "not in the first build" (SCREEN_BY_SCREEN `:92`) — both survive; this programme draws no voice artboard.
- `docs/NATIVE_V1_PLAN_AND_ESTIMATE.md` — marked historical by Plan V2 (`:1556-1559` neighbourhood); not cited for any current decision.
- SCREEN_BY_SCREEN `:77` itself (see C-d).

**C-f — File:line drift across the corpus (systemic).** Plan V2 and SCREEN_BY_SCREEN cite `7a7e65c`-era lines; HEAD (2026-11-14) moved: `Bidding.kt` — `auctionBidBeatsTop` at `:301`, `withFloorFor` at `:329-409`, no `biddingOrder` list at cited lines; `Settlement.kt` — `NoOp` **gone**, `StatsOnly` at `:322-325, :560-575` (decide); `RankedStats.kt` — RANKED-only/placement gate **gone** per Q46 (`RankedStats.kt:93-130`); `InactivityClock.kt:143` confirmed (`TAKEOVER_THRESHOLD_MILLIS`, `:142-157`); `TimeoutResolution.kt` now 1,820 lines; `OnlineMatchViewModel.kt` is 1,553 lines; `MatchmakingPort.kt:29-33` — the cited "no production implementation" is superseded in-tree by S71's merged machinery (`MatchmakingSearch.kt`, `UnrankedPool.kt`, …); `MatchModels.kt` seats/uid refs unverified. → This plan re-verifies every load-bearing citation at design time; all pre-2026-11 file:line references are approximate. The *rules and decisions* are unaffected (they are documents, not code).

**C-g — The 2026-11-09 order omits six surfaces.** The order (`SCREEN_BY_SCREEN.md:25-33`) never places **S36** (the S71-held keystone; owed by the create flow), **S25–S27** (post-match), **S40** (UNRANKED Vote Kick), **S43** (King/Koz badges — consumed by track 1). This plan assigns them: S36→track 4 (first), S25–S27→track 1, S40→track 7, S43→track 1 (frame) with track-7 documentation. **The owner must ratify or correct this assignment; nothing here re-orders the tracks themselves.**

**C-h — Create flow opens S36, but SCREEN_BY_SCREEN places only S06.** Code (`AppNav.kt:245-300` verified) + Roadmap both route Lobby → S36 → S06; the 2026-11-09 order's track 4 lists "S06 create/share" without S36 (same gap as C-g). → Assigned track 4, first.

**C-i — S31 vs S42 double supersession.** SCREEN_BY_SCREEN drops both (`:64, :73`); A5.2 re-creates the wait as a bounded 90-second post-verdict pause with a designed artifact missing. → Open Question 7.

**C-j — Plan V2 counts designed artboards (12) vs "7 design-only" (`:385`).** Internal inconsistency; one more reason §1.2's arithmetic cannot close. No action beyond recording.

**C-k — S71's "two held Compose surfaces" vs the deferred-Ranked S36 picker.** S71 held S36 as a three-entry picker (Room/Ranked/Unranked) for artboards; the 2026-11-13 ruling removes the Ranked entry from V1. → Open Question 3; §1.4 assumption (two entries) stated, not applied.

---

## 10. Design effort — basis, and the estimate

### 10.1 Basis (read before quoting any number)

- **These are design hours, not engineering days.** SCREEN_BY_SCREEN `:37-77` measures the rebuild+wiring+tests of one screen in landscape; those numbers are not reused or adjusted here.
- **Reuse assumption:** the locked Foundation (tokens/components, §2.2) and the S45 conventions are reused as-is; no re-cut of the design system is budgeted; artboards are analysed against D10 only.
- **Hours split = layout / states / spec sheet**, where *layout* = the 932×430 canvas, frame variants and layout primitives; *states* = additional state frames (loading/empty/error/turn/etc., only those the screen owns); *spec* = copy table + state table + contrast audit + open-decisions panel (the S45 artefact shape, `Estimation Ranked Home S45.html:64-81`).
- **Excludes:** EN/AR duplication (Q6), owner review latency, Compose implementation, re-review churn, and any redesign forced by Q1–Q10 answers.
- **Cross-check only (not a derivation):** Plan V2's E7 budgeted 168–280 h for 27 surfaces **with** artboard reuse (`NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:1028`); E7.2's core-12 = 48–80 h (`:1538-1542`) ≈ 4–6.7 h/screen with reuse. No reuse exists for the 36 here — hence higher per-screen ranges, honestly stated.

### 10.2 Per-screen ranges (as assigned in §3) and programme total

| Track | Screens | Sum of lows | Sum of highs |
|---|---|---|---|
| 1 — Match | S12–S27 (16) | 95 h | 159 h |
| 2 — Splash+Login | S01, S02 | 11 h | 19 h |
| 3 — Lobby | S05 (excluded; C3-only) | ~0 h | ~0 h |
| 4 — Rooms | S36, S06, S07, S08 | 29 h | 48 h |
| 5 — Basic Profile | S03 | 7 h | 11 h |
| 6 — Settings | S04 | 6 h | 10 h |
| 7 — Empty/error | S28–S41, S43 (12) | 65 h | 108 h |
| **Programme** | **36 artboards** | **~213 h** | **~355 h** |

Plus components-extraction overlap already included in screen ranges (S37/S43); plus S05 C3 frame if Q1 passes (~2–4 h, excluded); plus owner-approved amendments (excluded by definition). **Plan band: roughly 213–355 design hours** (midpoint ≈ 280), excluding implementation, review latency, EN/AR duplication, and any Q1–Q10-driven rescope. The two heaviest lines are S19 and S24 (10–16 and 8–13 h) — tighten them only after S12 freezes the shared skeleton. One screen at a time; the calendar is the owner's review cadence, not this number.

---

## 11. What this plan deliberately does NOT do

- **No Ranked.** No S45–S58, rank chip, tier, division, RP, placement, season, leaderboard, or matchmaking-search artboards are produced, adapted, or "just referenced" (2026-11-13 ruling; `SCREEN_BY_SCREEN.md:79-93`).
- **No modes re-scoped, no track re-ordered, no portrait frame** (`SCREEN_BY_SCREEN.md:18-23`; C1/C2/C5).
- **No code, no Compose, no HTML, no artboards** — this file is the plan.
- **The approved Lobby is untouched** beyond the C3 disabled slot, and that only on Q1's confirmation (`SCREEN_BY_SCREEN.md:13`).
- **No engineering-day figures are used as design effort** (`SCREEN_BY_SCREEN.md:37`).
- **No 20-screens-in-parallel** — one screen, one review, one approval (§4; `SCREEN_BY_SCREEN.md:20`).
- **No invented rules, statistics, currencies, or social features** — anywhere a fact was unavailable, it is marked OPEN/ASSUMPTION (§6, §9) rather than filled in.
- **No fix to stale documents** — stale docs are listed (§9 C-e) and left for a separate, owner-scoped documentation task; this plan cites around them, never relies on them silently.
- **No decision on anything the sources leave open** — those go to §7 (Q1–Q10), never to this plan's text as settled fact.
