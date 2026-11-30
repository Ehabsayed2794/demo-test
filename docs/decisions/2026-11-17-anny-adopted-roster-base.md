# Owner ruling — Anny adopted as the roster base family (2026-11-17)

**Status:** Owner ruling (explicit "اعتمد" from the owner on 2026-11-17, in chat) following the A-1
memo in `docs/research/2026-11-17-anny-spike-a1.md`.

## Decision

**Anny (`github.com/naver/anny`) is the adopted base body family for the six base models × three
heights roster of the V1 character pipeline.**

> **3D-character update 2026-11-30:** the **3D character system** is **deferred to product
> Version 2** per `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; "V1 character
> pipeline" reads as the Version 2 character pipeline; the Anny adoption itself is unchanged.
> Original retained.

Covers:

- The `anny` topology (MakeHuman-derived, triangulated) — one topology, phenotype-driven generation of
  all builds; identical 13,718-vertex / 27,420-triangle mesh for every body, verified.
- The default 104-bone `anny` rig; skinning from shipped `weights.default.json` (cleaned upstream),
  transferred to glTF with top-4 influences renormalized — GLB verified (104 joints, 1 skin, 0 morph
  targets).
- The phenotype system (`gender, age, muscle, weight, height, proportions`) as the mechanism for the
  six base models and their three heights — **the three heights are generated, not separately sculpted**.
- The 52 ARKit-compatible facial actions (`facial_actions="all"`, CC0 face units) as the V1
  facial-expressions base.
- Rest-eyes-near-closed known issue — fix via facial action names (`eyeWideLeft/Right`), not via
  editing topology.

## Explicit boundaries

1. **Scope unchanged.** This ruling adds no items and removes none from the 2026-11-17 V1 scope
   ruling; it only replaces the base-body generation route and its shared rig/weights.
   **Update 2026-11-30:** the 2026-11-17 **3D-character V1** scope is itself **deferred to
   product Version 2** per `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; this
   Anny ruling neither restores V1 scope nor changes the Version 2 roster.
2. **smplx topology rejected permanently** (SMPL-X non-commercial) — never downloaded, never enabled.
3. **Licence unchanged**: code Apache-2.0, body/face data CC0 — verified line by line 2026-11-17;
   any future change to those terms surfaces to the owner before shipping.
4. **Fallback stays registered**: the MPFB path (`m_medium_game_bake.blend`, v9 look-dev) is retained
   as the reversible baseline. Reverting to MPFB — or any step toward it — is an owner ruling.
5. **Android performance and clothing fitting are open gates** (see below). Adoption is a base-body
   decision, not a claim that the programme is done or device-proven.

## Evidence

`docs/research/2026-11-17-anny-spike-a1.md` — licence audit, topology/weight measurements, GLB
verification, v1/v2 renders.

## Follow-up milestones (order of work)

1. Eyelid fix + first complete world-class **male medium** (skin/materials polish, rest pose, GLB size
   through `gltfpack`/`gltf-transform`).
2. **Android gate**: GLB rendered on a real device (or an explicit emulator substitute if no device is
   available — performance numbers from an emulator are explicitly *not* mid-range proof).
3. Clothing fitting experiment on one body (MakeClothes, MIT) before committing roster content.
4. Roster generation (all six × heights) as phenotype presets + verification suite (identical topology,
   budget, mobile render check).
5. Female medium world-class pass; then full default roster.
