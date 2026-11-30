# Ranked is deferred out of V1

- **Date:** 2026-11-13 (owner ruling; recorded 2026-11-14)
- **Status:** DECIDED (owner ruling, 2026-11-13)
- **Owner ruling:** Ranked is **not in V1**. V1 ships with `ROOM` and `UNRANKED` only.
- **Extends, does not contradict:** the 2026-11-09 UI ruling in
  `docs/design/SCREEN_BY_SCREEN.md` (C5 — "Ranked UI deferred to Later"). That ruling
  deferred Ranked *UI*; this one removes Ranked from **V1 scope** as a product feature.
- **Supersedes, for V1 scope only:** `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` §5.1.2
  (`:199,201` — RANKED listed as in V1), §5.1.3's RANKED column where it describes V1
  behaviour (`:221-232`), §5.4 P7/E7.3 (`:1028,1541` — "Ranked, placement, matchmaking,
  seasons" inside the 27-surface design programme), and the surface arithmetic that
  counts Ranked surfaces inside the 27 (`:204`, `:385`, `:436-437`).
- **Does NOT supersede:** the game rules (`CANONICAL_RULES.md`), D10 (landscape), the
  2026-10-28 no-ads ruling, the 2026-11-09 "UI first, backend paused" ruling, or any RD
  decision. The Ranked *rules* remain decided and written; they are simply not built in V1.

## Question

The plan of record put Ranked inside V1: 19 ranks, the RP engine, placement, Auto-Match
with bot fill, seasons and the mixed-tier band — together with server-authoritative
gameplay for that mode only. The UI work was already deferred on 2026-11-09, but the
product scope still said "Ranked is in V1", which keeps the design programme, the backend
plan and the estimate pointed at a feature nobody is building first.

Is Ranked in V1?

## Ruling

**No.** V1 is `ROOM` + `UNRANKED`. Ranked — including Auto-Match, the pool resolver,
placement, RP, seasons, rank-up/down/reveal, the rank chip and the leaderboard — leaves
V1 and lands with the later Ranked programme, undated.

Reasons, in the order they matter:

1. **Ranked is the most expensive thing in the plan and the least proven.** It carries the
   only server-authoritative gameplay requirement (§5.1.3: "server-authoritative is a
   RANKED-only goal"), which in turn carries Stage 0, the runtime decision (O-06), the
   Blaze/free-tier conflict, the settlement outbox and the whole trust story. All of that
   exists to protect a ladder with no players on it yet.
2. **The game is not playable yet.** The first playable test — four friends in one ROOM —
   needs the Match screen, Splash/Login, Lobby and Rooms. Ranked adds nothing to that test
   and competes for the same hours.
3. **Nothing is lost by waiting.** The rules, the ladder, the RP engine and the artboards
   are already written and stay in the repository. Re-enabling Ranked later is scope, not
   rework — the risk is the reverse one, building a ladder before the base game is fun.
4. **It is consistent with what is already decided.** UI deferral (2026-11-09), basic
   profile with no statistics (C6), and the leaderboard deferral (rulings §K) all pointed
   this way; the only document still saying otherwise was the V1 scope table.

## What this changes

- **V1 modes:** `ROOM` and `UNRANKED`. `RANKED` remains a valid `mode` value in code and
  rules; it is simply unreachable in V1 (no entry, no creation path, no matchmaking).
- **V1 surfaces:** S45–S58 and the Ranked multi-surface work leave the design programme.
  The non-ranked spine in `docs/design/SCREEN_BY_SCREEN.md` (24–31 days) becomes the whole
  of the V1 design work.
- **Design programme:** the "27 surfaces" figure in Plan V2 is superseded for V1. The plan
  of record for UI order and status is `docs/design/SCREEN_BY_SCREEN.md`; it already lists
  the Ranked screens as `DEFERRED-RANKED`.
- **Lobby (S05):** unchanged. The disabled "Ranked / coming soon" slot from C3 remains the
  only Ranked reference in the UI, and it is a disabled control, not a route.
- **Backend:** the server-authority target, pool resolver, placement track, season reset
  and RP settlement are not V1 triggers. The 2026-11-09 "backend paused" ruling stands
  unchanged; this ruling does not restart or cancel any backend work.
- **Acceptance:** this is the "explicitly deferred with owner sign-off" branch of V1-C11
  (`NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:299`).

## What this does not change

- **No code is deleted.** `RankLadder.kt`, `RankedProfile.kt`, `RpEngine.kt`,
  `RankedStats.kt`, `PlacementViewModel.kt`, `MatchmakingPort.kt` /
  `MatchmakingViewModel.kt`, `StandingsRanked.kt` and `RankedReveal.kt` stay in the tree.
  They are unreferenced by V1 navigation, not removed.
- **No rule is repealed.** Ranked remains a decided mode with a decided ladder, RP engine,
  placement and season reset; `CANONICAL_RULES.md` A3.1's three `mode` values stand.
- **Statistics are not re-scoped by this ruling.** The nine career statistics already
  accumulate from ROOM/UNRANKED and are not a Ranked feature; the V1 *build* still shows
  none of them because the owner limited the basic profile to name + avatar (C6).
- **D10 landscape** and the design tokens are untouched by this ruling.

## What this would reopen

- An owner decision to include Ranked in the release, or
- a store/publisher requirement for a competitive ladder at launch, or
- evidence from the first playable test that Ranked is needed to retain players.

None of these holds as of this ruling.

## Evidence

- Owner statement, 2026-11-13: *"أنا قررت أن نأجل الـRanked في v1"*.
- `docs/design/SCREEN_BY_SCREEN.md` — 2026-11-09 ruling, C5, and the `DEFERRED-RANKED`
  table (`:79-93`); non-ranked order and estimates (`:25-33`, `:39-77`).
- `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:199` ("Game modes … RANKED" listed in V1),
  `:201` (Ranked row), `:221-232` (mode matrix), `:299` (V1-C11 deferral clause),
  `:204`, `:385`, `:436-437` (ranked counted inside the 27 surfaces).
- `docs/UI_UX_ROADMAP.md:33-34` (RD25 made Ranked MVP launch-blocking — now deferred).
- Ranked code present and unused-by-V1: `native/engine/.../RankLadder.kt`,
  `RankedProfile.kt`, `RpEngine.kt`, `RankedStats.kt`;
  `native/app/.../ui/matchmaking/`, `ui/placement/`, `ui/standings/RankedReveal.kt`.
