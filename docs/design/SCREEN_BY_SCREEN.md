# Screen-by-screen design work — the sequence

- **Owner decision, 2026-11-03** (original rule, below). **Owner decision, 2026-11-09 (supersedes the track order): UI first, backend paused.** PR #199, RP balance, seed and D1 work are paused — do not touch them. This file is now the **order and status source of truth** for UI work. `docs/UI_UX_ROADMAP.md` §1.2 remains the screen **inventory** reference (S-numbers, flows, artboard list); where this file and the Roadmap disagree on order or status, **this file wins** and the Roadmap is to be updated to match — see Conflicts below. `docs/adr/0003-native-ui-rebuild.md` remains the rebuild decision (render layer disposable at 3,788 lines, state layer kept at 3,782 lines, design-first gate, device-parity = done) except for the frame conflict noted below.
- **Frame (owner, 2026-11-09): landscape-first native Android** on the fixed **932×430** frame (D10, `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:204,384`). Visual direction: **Royal Egyptian Card Club**, dark OLED black + gold, tokens in `docs/UI_UX_ROADMAP.md` §4.1 / `docs/design/prompts/SCREEN_DESIGN_PROMPT.md` §3 (bg `#0D0A07`, gold `#E8A33D`, on-gold text `#2A1D0C`, Marcellus/Saira/Spline Sans Mono). Follow those tokens and the existing shared components. Do not invent game mechanics.
- **Status vocabulary (owner, 2026-11-09):** `DONE` = implemented, wired, and device-signed-off. `PARTIAL` = code exists and works, but visual redesign / wiring / states are missing. `MISSING` = no UI (backend may exist). `DEFERRED-RANKED` = kept in the plan, moved to "Later", not deleted. **Nothing in this file is DONE on visuals** — ADR 0003 marked every current screen non-approved, and no screen has a recorded design approval (`NATIVE_SCREEN_PROVENANCE.md:15`). "PARTIAL" below always means *function real, visuals not approved*.

## Conflicts with the existing plan — stated explicitly, with proposed changes

| # | Conflict | Existing text | Proposed change (needs owner OK) |
|---|---|---|---|
| C1 | **Frame: portrait vs landscape** | ADR 0003 companion prompt `SCREEN_DESIGN_PROMPT.md:27` says *"Portrait only. 360 × 800 dp"*; `SCREEN_BY_SCREEN.md` step 3 said *"360 × 800 dp"*. Plan V2 + Roadmap say **932×430 landscape** (D10). | **RESOLVED — owner, 2026-11-14: landscape.** `SCREEN_DESIGN_PROMPT.md` re-cut to 932×430; step 3 above already reads landscape. Any portrait artboard is non-compliant. |
| C2 | **Track order: Ranked first vs non-ranked first** | Previous version of this file: *"The current track is **Ranked**, and it runs until its last screen is approved"*; everything else queued behind it. | Superseded by owner 2026-11-09: **non-ranked first** (order below). The Ranked track moves to "Later" intact — no screen is deleted. |
| C3 | **Lobby closed vs disabled Ranked slot** | This file: *"S05 Lobby — **CLOSED — approved by owner, 2026-11-03.** Do not redesign."* | **CLOSED — owner, 2026-11-14.** The approved Lobby artboard (`docs/design/approved/S05-lobby/S05-lobby-v2-approved-2026-11-14.pdf`) **already contains** the Ranked card; the ruling disables its button to `Coming soon` instead of adding a slot. S05 is therefore **not re-opened** — one label and one disabled state inside an approved screen. See `docs/design/approved/S05_LOBBY_APPROVAL.md`. |
| C4 | **"One screen at a time" vs a playable test** | This file: *"One screen at a time. No parallel screens."* | For the first playable ROOM test (4 friends), the Match screen, Splash/Login, Lobby, Rooms and error states must land together or nothing is playable. Proposed exception: build the **non-ranked spine as one track** (order below), still one screen *reviewed* at a time for approval, but not idle-waiting between screens. |
| C5 | **Roadmap says Ranked is MVP launch-blocking (RD25); owner now defers it** | `UI_UX_ROADMAP.md:33-34` — *"Ranked is now MVP scope and launch-blocking (RD25)"*. | **CLOSED — owner ruling recorded 2026-11-13 in `docs/decisions/2026-11-13-ranked-deferred-from-v1.md`:** Ranked is out of V1 scope (not only its UI). V1 modes are `ROOM` + `UNRANKED`. The Roadmap pointer is still owed. |
| C6 | **Profile scope: nine stats vs name+avatar only** | Roadmap S03: Profile carries *"the nine career stat values"*; stats accumulate from ROOM+RANKED+UNRANKED (Q46). | Owner 2026-11-09: **Basic Profile = name and avatar only** for the first build. Propose: stats move to "Later" with Ranked. The nine-stat design stays in the Roadmap, unbuilt. **Superseded 2026-11-17 for the avatar clause only:** Profile now shows the **3D character** (`docs/decisions/2026-11-17-shop-3d-character-v1-scope.md`, D6.10; `docs/architecture/SHOP_3D_CHARACTERS_PLAN.md` §4.5.6). **3D-character update 2026-11-30:** the **3D character** is **deferred to product Version 2** per `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; original retained. The **nine career statistics stay deferred** — this does not revive them. |

## The rule (kept from 2026-11-03, frame amended per C1)

1. **One screen at a time** for design review and owner approval (exception C4 for the spine track).
2. **A track is finished before another starts.** Active track: **Non-ranked spine** (below). Ranked track: **Later**.
3. **Each screen passes six steps, in order:** Flow → Scope → Artboard (932×430 landscape) → States → Review → Owner approval.
4. **Approved screens are closed** — reopen only on explicit owner request (C3 is such a request, narrowly).

## New order — non-ranked first (owner, 2026-11-09)

1. **Match screen** — bidding (S12–S18) + table (S19–S23) + final standings (S24). The playable core.
2. **Splash + Login** — S01 + S02 (guest/anonymous + email). No sign-up and no Google sign-in exist today (`AppNav.kt:331-376` LoginScreen: email + anonymous only) — both are owner decisions (`OPEN_QUESTIONS` D, Q5), not gaps to fill silently.
3. **Lobby** — S05. **Design approved 2026-11-14** (`docs/design/approved/S05_LOBBY_APPROVAL.md`).
   No redesign. The only work is two label changes inside the artboard: `Find Match` → `Coming soon`
   (disabled) and `Create Room` → `Play with Friends` (C3, closed).
4. **Rooms** — S06 create/share, S07 join by code, S08 waiting room with ready state.
5. **Basic Profile** — S03 reduced to name + avatar only (C6).
6. **Settings** — S04.
7. **Empty and error states** — S28–S34 (loading, reconnecting, disconnected, match failed, not-in-match, invalid action), plus player-left/timeout feedback on the Match screen (S37–S39 overlays, S41 disconnect vote).

## Status table — every screen, with estimates and real-vs-placeholder

Estimates are rough engineer-days for the *visual rebuild + wiring + states* of one screen in landscape, tests included, one senior engineer. They assume the ViewModel/state layer is kept (ADR 0003). "Real" = works today against Firestore/engine. "Placeholder" = fake, empty, dead route, or visual-only.

| ID | Screen | Status | Days | Real today | Placeholder / missing |
|---|---|---|---|---|---|
| S01 | Splash | PARTIAL | 0.5 | `SplashScreen.kt` routes SignedIn→Lobby else Login; cold-start resume works (`AppNav.kt:88-112`) | Title + spinner only, no logo asset; gold spade in screenshot |
| S02 | Login (guest + email) | PARTIAL | 1 | `AppNav.kt:331-376` real email + anonymous, all 4 auth states render | Unstyled; **no sign-up, no Google** (owner decisions, not bugs); no error design |
| S03 | Basic Profile (name + avatar only) | PARTIAL | 1 | `ProfileScreen.kt` (78 lines) renders identity card | Shows raw **UID** as the name; avatar is 2 letters sliced from the UID; **no name/avatar editing at all**; nine stats deferred (C6) |
| S04 | Settings | PARTIAL | 1 | `SettingsScreen.kt` — sound switch, version, logout all live; short-UID helper (`:103-104`) | Generic Material look; UID shown instead of account name |
| S05 | Lobby — **DESIGN APPROVED 2026-11-14** | APPROVED | 1.5 | `LobbyScreen.kt` — create/join/resume/quick/AI/profile/settings/sign-out all wired; join errors real (empty/not-found/full/closed) | Artboard: `docs/design/approved/S05-lobby/S05-lobby-v2-approved-2026-11-14.pdf`. Two label changes only (`Find Match`→`Coming soon` disabled, `Create Room`→`Play with Friends`). Implementation still shows UID + **gold-on-gold buttons** (screenshot `05-lobby.png`), and the artboard carries non-V1 furniture (currency, rank, season, missions) still to be ruled |
| S06 | Create Room (share sheet) | PARTIAL | 0.5 | `CreatedRoomDialog` (`LobbyScreen.kt:237-264`) shows the real code | Generic dialog; landscape re-cut needed |
| S07 | Join Room (code dialog) | PARTIAL | 0.5 | `JoinRoomDialog` (`:273-318`) real, uppercase-forced, error keeps dialog open | Generic dialog; landscape re-cut needed |
| S08 | Waiting Room / Room | PARTIAL | 1.5 | `RoomScreen.kt` — roster, code card, ready toggle, leave, 4 s poll; host-first order real | Generic list; player rows show IDs, not names/avatars |
| S36 | Create Game (ROOM config) | PARTIAL | 1.5 | `CreateGameScreen.kt` + `AppNav.kt:246-300` — game type, scoring, bot tier/personality, timer all wire to room creation | **ROOM only** — comment at `AppNav.kt:285-288`: *"no Ranked creation UI exists yet"*; ranked state is DEFERRED-RANKED |
| S12–S15 | Bidding (Dash/Auction/Confirm/Estimates) | PARTIAL | 3 | `BiddingScreen.kt` + controls — all 4 phases real, legality gating real | **No hand visible during bidding** (Roadmap §0.3, the original playtest failure); generic controls; no timer ring |
| S16 | Bidding — fast round | PARTIAL | 0.5 | Same composables via `initFastRound` | No dedicated fast-round design |
| S17 | Bidding — Super Call | MISSING | 1 | Engine handles it; **no dedicated UI** (Roadmap §1.2) | Whole variant |
| S18 | Bidding — General Pass / redeal | MISSING | 1 | `EmitResult.GeneralPass` handled in ViewModel; **no UI** | Whole state |
| S19–S20 | Table — PLAY (your turn / opponent) | PARTIAL | 3 | `TableScreen.kt` — **the only screen that renders a hand**; animations real | Cards render as gold ovals (screenshot `15-table-trick.png`); seats labelled `p1`–`p4`; 60–75% of screen empty; no King/Koz badges (S43 missing) |
| S21 | Table — RESOLVING | PARTIAL | 0.5 | Auto-advances after 900 ms highlight | Hand vanishes during resolving (Roadmap §1.2) |
| S22 | Table — trick 13 / round DONE | PARTIAL | 0.5 | `phase == DONE` → round standings | Transition only |
| S23 | Round Result / Round Standings | PARTIAL | 1 | `OnlineRoundStandings` exists | Confirm-and-explain view not designed |
| S24 | Final Standings | PARTIAL | 1.5 | `FinalStandingsScreen.kt` real, animated | **Dead route:** `AppNav.kt:307-310` feeds it `buildStandings(emptyMap())` — always empty until wired; Ranked half is opt-in/deferred |
| S25 | Match Complete modal | MISSING | 0.5 | Web only | No native UI |
| S26–S27 | Rematch vote + outcomes | MISSING | 2 | Backend complete (`MatchService`); web complete | **No native UI at all** |
| S28 | Loading / match starting | PARTIAL | 0.5 | `Connecting` overlay real | No distinct "starting" UI |
| S29 | Reconnecting | PARTIAL | 0.5 | `reconnecting` StateFlow + overlay real, backoff 250 ms→4 s | Fail-open; no designed state |
| S30 | Disconnected (presence lost) | MISSING | 1.5 | **No presence exists** (`lastSeenAt` never refreshed; presence stub) | Whole state — owner wants this in the first build |
| S31 | Waiting for disconnected player | MISSING | — | Not implemented | Superseded by S42/OPEN-5 — do not build as drawn |
| S32 | Match Failed | PARTIAL | 0.5 | `Failed` state + screen real | Generic |
| S33 | Not In Match | PARTIAL | 0.5 | Auto-leave real | Generic |
| S34 | Invalid action / rejection | PARTIAL | 0.5 | `rejection` StateFlow on Bidding + Table real | Needs design-system treatment |
| S37 | Decision Timer ring (overlay) | MISSING | 1.5 | Config exists (`CreateGameViewModel.kt:48` timer seconds); **no ring UI** | Whole overlay |
| S38 | Timeout — bot decided | MISSING | 1 | Backend resolver exists (`OnlineMatchViewModel.kt:1337-1419`) | No feedback UI |
| S39 | Inactive — bot takeover (50 s) | MISSING | 1.5 | Backend exists; borrowed-seat marking partial in Bidding | No banner/chip UI |
| S40 | Vote Kick panel (RANKED + UNRANKED) | MISSING | 2 | Backend only | No native UI — and RANKED is deferred; UNRANKED half only |
| S41 | Disconnect Vote (Rooms + Unranked) | MISSING | 2 | Backend only (callables) | No native UI — **wanted in the first build** (player-left state) |
| S42 | Paused — waiting for reconnect | MISSING | — | — | Superseded (DEC-DISC-01) — do not build until OPEN-5 is answered |
| S43 | King / Koz badges (overlay) | MISSING | 1 | Scores exist; badges derived | No overlay UI |
| S44 | Quick Stats popover | MISSING | 1 | Data read path exists server-side | No native UI — defer with stats (C6) |

**Non-ranked spine total: roughly 24–31 days** (sum of the table, Match screen heaviest at ~9 days across S12–S24). This matches Plan V2's surface count (27 surfaces: 4 wired, 7 partial, 7 design-only, 9 missing — `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:385`) once the deferred screens are separated out.

## Later — DEFERRED-RANKED (kept, not deleted)

| ID | Screen | Status | Notes |
|---|---|---|---|
| S45 | Ranked Home | DEFERRED-RANKED | Artboard exists (`docs/design/Estimation Ranked Home S45.html`, 932×430); no native screen |
| S46 | Tier & Division presentation | DEFERRED-RANKED | Ladder data real (`RankLadder.kt`); no UI |
| S47–S50 | Placement intro / progress / calculating / reveal | DEFERRED-RANKED | `PlacementViewModel.kt` JVM-only; artboards exist (S47–S50 html) |
| S51–S53 | Rank progress / up / down | DEFERRED-RANKED | Design only |
| S54 | Season overview | DEFERRED-RANKED | Design only |
| S55–S56 | Matchmaking search / failure | DEFERRED-RANKED | `MatchmakingViewModel.kt` exists; **server pool resolver is not built**; public manifest exposure deferred |
| S57 | Ranked Match Result | DEFERRED-RANKED | `StandingsRanked.kt` + `RankedReveal.kt` exist as opt-in; no S45 destination |
| S58 | Seasonal Leaderboard | DEFERRED-RANKED | No native screen; owner deferred leaderboard from V1 (rulings §K) |
| S03-stats | Profile nine statistics | DEFERRED-RANKED | Deferred with Ranked per C6; accumulator is server-side |
| S35 | Push-to-Talk voice | DEFERRED-RANKED | V1 scope for Rooms only (Q42) but provider open (O-12) — not in the first build |

## What is real vs placeholder — one-line summary

Real today: auth (guest + email), lobby create/join, room roster/ready, the full bidding + table engine flow, round/final standings computation, settings rows, error/rejection plumbing. Placeholder or absent: every visual (ADR 0003 — non-approved), the hand **during bidding**, names/avatars everywhere (UIDs shown), the Final Standings route (fed empty), all overlays (timer, timeout, takeover, votes, badges), presence/disconnect states, and the entire Ranked surface.

## Next step (needs owner approval — no building yet)

Approve this updated plan (including C1–C6), then build the spine in the order above, one screen's artboard at a time per the six-step rule. Backend stays paused until you say otherwise.
