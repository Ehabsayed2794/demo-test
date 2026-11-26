# ADR 0003 — The native Compose UI layer is not approved and is rebuilt from scratch

- **Status:** Accepted
- **Date:** 2026-11-02
- **Decides:** the status of every screen currently implemented under
  `native/app/src/main/java/com/estemshan/game/ui/` and the rule for any UI work
  that follows.
- **Evidence:** `docs/design/NATIVE_SCREEN_PROVENANCE.md` (authorship, dates, commits),
  `docs/design/ANDROID_SHOTS.html` (16 device captures), `docs/design/CURRENT_SCREENS.html`
  (the same 16, numbered).

## Context

A device run of the QA build (Pixel 6, API 36) captured every screen that exists
today. All of them were written between 2026-09-17 and 2026-10-11 as engineering
scaffolding — bidding and table by `sara-mohiy` in a single day (2026-09-19), the
rest by the owner-account — with no design review at any point, and no artboard for
most of them.

The repo already said so in `docs/UI_UX_ROADMAP.md`:

- §0.3 — the missing hand during Bidding is "a design gap, not a bug … the capability
  was never built".
- §4 (Phase 4) — "Nothing here claims visual consistency with the two finished designs
  until they have been seen."
- §1.2 — only S05 (Lobby) and S08 (Waiting Room) carry `DONE (owner)`, and that status
  belongs to the **Figma artboards**, not to the Compose implementations.

The captures confirmed the gap in public: gold-on-gold primary buttons on every
screen, cards rendered as gold ovals, suit labels broken mid-word, 60–75 % of every
screen empty, Firebase UIDs shown as player names, and a Final Standings screen where
all four players read `1 · p1 · Sa'ayda · +0 · 0`.

## Decision

1. **Every screen in the current inventory is non-approved.** All 16 captures — splash,
   login, lobby, create game, choose level (×2), bidding (×3), table (×3), final
   standings, settings, profile, create-room error — are marked **to be redesigned
   from scratch**. No screen keeps its current visuals.

2. **The render layer is disposable; the state layer is not.** The split is clean and
   measured:

   | Layer | Files | Lines | Disposition |
   |---|---|---|---|
   | Composables + theme (`ui/**/*Screen.kt`, `BiddingControls`, `Standings*`, `theme/`) | 18 | 3,788 | Replace |
   | ViewModels, ports, bot driver, sound, quick-match/online flows | 26 | 3,782 | Keep |
   | `native/engine`, `native/services` | — | — | Keep |

3. **Design-first gate.** No composable merges without a linked artboard approved by the
   owner, or an explicit owner sign-off labelling it an engineering shell rather than
   product UI. Screens with no artboard (S12–S23, S36) do not enter a shipped build
   until they are designed.

4. **"Done" means device parity.** A screen is done when a capture from a device is
   compared side by side with its artboard and signed off — not when it compiles and
   its ViewModel tests pass.

5. **Work is screen by screen, in tracks.** Added 2026-11-03 by the owner: one screen at a
   time, one track at a time, six steps per screen (flow → scope → artboard → states →
   review → owner approval), and approved screens are closed rather than revisited.
   The sequence, the per-screen steps and the current track live in
   **`docs/design/SCREEN_BY_SCREEN.md`**. The Lobby (S05) is the first closed screen; the
   active track is Ranked.

> **Pointer, 2026-11-26 (text above left verbatim).** (1) Decision 5's "the active track is
> Ranked" is **superseded**: the owner ruled non-ranked first (2026-11-09) and removed Ranked
> from V1 (2026-11-13); the active track is the non-ranked spine in
> `docs/design/SCREEN_BY_SCREEN.md`. (2) **Numbering collision:** `docs/adr/` holds two files
> numbered `0003` — this one (native UI rebuild) and `0003-runtime-choice.md` (the O-06 runtime
> ADR, ACCEPTED 2026-10-30). Other documents saying "ADR 0003" mean the **runtime** ADR unless they
> name the UI rebuild. Files are not renamed here because existing links point at both names.

## Consequences

- The existing screens remain in the tree until the replacement lands, but they carry
  no approval and no visual authority; they are reference material for behaviour only.
- Screen IDs in `docs/UI_UX_ROADMAP.md` stay valid — the inventory, flows and states
  are unaffected. Only the visual implementation resets.
- Artboards that don't exist yet (S12–S23, S36, S37, S43, S44) must be produced before
  their screens are rebuilt.
