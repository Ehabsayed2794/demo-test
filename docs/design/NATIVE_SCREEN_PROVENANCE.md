# Provenance of the native screens

Audited: **2026-11-02** · branch `docs/open4-open5-closure-2026-10-16` · HEAD `cd02a71`
Scope: every Compose screen under `native/app/src/main/java/com/estemshan/game/ui/`.

## Decision taken

Recorded in **`docs/adr/0003-native-ui-rebuild.md`**: every screen in the inventory
below is **non-approved** and is **redesigned from scratch**. The 3,788-line render
layer is disposable; the 3,782-line state layer, `native/engine` and `native/services`
are kept. No screen retains its current visuals.

## Verdict

**None of the 11 native screens has a recorded design approval.**
They are code-first engineering artefacts, written between **2026-09-17 and 2026-10-11**,
and reviewed only by tests, never against a design. Two of them (Lobby, Room) have an
owner-approved *Figma design* — but the Compose implementations were written separately
and, by the repo's own admission, were never checked against those designs.

The repo states this itself, twice:

> `docs/UI_UX_ROADMAP.md` §0.3 — the missing player hand during Bidding is
> **"a design gap, not a bug … the capability was never built."**

> `docs/UI_UX_ROADMAP.md` §4 (Phase 4) — **"Nothing here claims visual consistency with
> the two finished designs until they have been seen."**

## 1. Per-screen provenance

| # | Screen | File | Created | Author | Last touched | Approved design exists? | Implemented under review? |
|---|---|---|---|---|---|---|---|
| 1 | Splash / Login | `ui/AppNav.kt` (`LoginScreen`) | 2026-09-17 `ea7681d` | Ehab Sayed | 2026-10-09 `9fb47f3`* | No (S02 never designed) | No |
| 2 | Lobby | `ui/lobby/LobbyScreen.kt` | 2026-09-27 `2bfe8d5` | Ehab Sayed | 2026-09-28 `10a15b8` | **Yes — S05 (owner)** | No |
| 3 | Create Game | `ui/creategame/CreateGameScreen.kt` | 2026-10-07 `be2cc75` | Ehab Sayed | same commit (1 commit only) | No (S36 was `NEW`) | No |
| 4 | Choose Level | `ui/chooselevel/ChooseLevelScreen.kt` | 2026-09-26 `e231f55` | Ehab Sayed | 2026-09-26 `7f056c8` | No | No |
| 5 | Bidding (Dash/Auction/Confirm/Estimates) | `ui/bidding/BiddingScreen.kt` + `BiddingControls.kt` | 2026-09-19 `e16db84` | **sara-mohiy** | same commit | No (S12–S15 were `NEW`) | No |
| 6 | Table | `ui/table/TableScreen.kt` | 2026-09-19 `cf02303` | **sara-mohiy** | 2026-10-07 `7ec9843` | No (S19–S22 were `NEW`) | No |
| 7 | Final Standings | `ui/standings/*` (4 files) | 2026-09-19 `aa266dc` | **sara-mohiy** | 2026-10-09 `c982b27` | No (S23 `NEW`) | No |
| 8 | Settings | `ui/settings/SettingsScreen.kt` | 2026-09-19 `25c693d` | **sara-mohiy** | same commit | No | No |
| 9 | Profile | `ui/profile/ProfileScreen.kt` | 2026-09-19 `25c693d` | **sara-mohiy** | same commit | Web reference only (S03) | No |
| 10 | Room / Waiting | `ui/room/RoomScreen.kt` | 2026-09-28 `ad6eb3a` | Ehab Sayed | same commit | **Yes — S08 (owner)** | No |
| 11 | Splash gate | `ui/splash/SplashScreen.kt` | 2026-09-19 `aa266dc` | **sara-mohiy** | same commit | No | No |

\* `AppNav.kt` was later touched only for routing/timer wiring, not for the login visuals.

## 2. Who wrote them

| Identity | Commits in repo | Commits touching `ui/` |
|---|---|---|
| `Ehab Sayed` | 535 | 35 |
| `Ehabsayed2794` (same person, merge/earlier identity) | 228 | 4 |
| `Claude` (AI agent) | 99 | 0 in `ui/` |
| `sara-mohiy` | 19 (17 of them on **one day: 2026-09-19**) | 7 |
| `OpenCode Agent` | 1 | 0 |

`sara-mohiy` produced, in a single day (2026-09-19), the app shell, theme, splash,
standings, bidding, table, profile and settings — commit messages are engineering-style
(`Android(Phase 7): bidding screen - engine-driven controls, legality gating, VM tests`),
with JUnit tests and **no design input of any kind**.

## 3. Timeline

| Date | What happened |
|---|---|
| 2026-09-17 | Kotlin skeleton, Firebase, login (`ea7681d`). |
| **2026-09-19** | `sara-mohiy`: shell + theme + splash + standings + bidding + table + profile + settings, all in one day. |
| 2026-09-26 → 09-28 | Ehab: Choose Level, real Lobby, Room (roster/ready). |
| 2026-10-03 | Owner amendment defines S36–S44 (Create Game, timers, votes, badges) — design still to come. |
| 2026-10-04 | Owner approves **Batch 1 = design artboards** (not code). |
| 2026-10-07 → 10-09 | Create Game screen, ranked result, SFX, timer alarm. |
| 2026-10-11 | **Last UI commit** (`9fb47f3`, timeout alarm). Nothing since. |

## 4. What was never approved

- No commit message, PR description or doc records a **design review** of any Compose screen.
- `docs/UI_UX_ROADMAP.md` §1.2 marks only **S05 (Lobby)** and **S08 (Waiting Room)** as
  `DONE (owner)` — and that status refers to the **Figma artboards**, with the note
  *"Do not redesign"* for the design, not for the code.
- Every other native screen has **no artboard at all**: S12–S23, S36 are listed as `NEW`
  in the design queue. They were implemented *before* being designed — which is exactly
  the "no visual reference" set the emulator run exposed.

## 5. Consequence: redesign from scratch

The render layer and the state layer are cleanly separable, which makes a from-scratch
UI rebuild cheap:

| Layer | Files | Lines | Decision |
|---|---|---|---|
| **Render** — composables + theme | 18 | **3,788** | **Discard and rebuild** behind the approved designs |
| **State** — ViewModels, ports, bot driver, sound, quick-match/online flows | 26 | **3,782** | **Keep** (tested; independent of visuals) |
| Engine (`native/engine`) + services (`native/services`) | — | — | **Keep** |

Render layer to be replaced:

```
ui/AppNav.kt                    ui/table/TableScreen.kt
ui/Routes.kt                    ui/bidding/BiddingScreen.kt
ui/splash/SplashScreen.kt       ui/bidding/BiddingControls.kt
ui/lobby/LobbyScreen.kt         ui/standings/FinalStandingsScreen.kt
ui/creategame/CreateGameScreen.kt   ui/standings/StandingsRanked.kt
ui/chooselevel/ChooseLevelScreen.kt ui/standings/StandingsUi.kt
ui/settings/SettingsScreen.kt       ui/standings/RankedReveal.kt
ui/profile/ProfileScreen.kt     ui/room/RoomScreen.kt
ui/theme/EstemshanTheme.kt      ui/theme/EstemshanMotion.kt
```

## 6. Gate so this cannot repeat

1. No composable merges without a linked artboard (or explicit "engineering shell, not
   product UI" label + owner sign-off).
2. A screen's story is not "done" until a device capture is compared side-by-side with
   its artboard and signed off by the owner.
3. Screens with no artboard (S12–S23, S36) stay out of the shipped build until designed.

---

*Evidence commands: `git log --diff-filter=A -- ui/**/*Screen.kt`, `git log --format="%ad|%an|%s" -- ui/`,
`git shortlog -sn`, plus `docs/UI_UX_ROADMAP.md` §0.1–§0.3, §1.2, §4.*
