# Character Look-dev Closeout & Next Gate (2026-11-17)

**Status:** Design-lead working directive — **not an owner ruling**, not a scope change. Items tagged
**OWNER-GATE** require the owner's explicit sign-off. Nothing marked OWNER-GATE is approved, budgeted,
or adopted by this document.

**Owner decision this does NOT touch:** the 2026-11-17 V1 scope ruling
(`docs/decisions/2026-11-17-shop-3d-character-v1-scope.md`) — six base models, three heights each,
full customization including facial expressions, dances and emotes in V1, semi-realistic art direction.
This document only sequences the work. **Nothing here reduces or removes V1 scope.**
**3D-character update 2026-11-30:** the **3D character system** is **deferred to product
Version 2** per `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; that ruling
supersedes the 2026-11-17 **scope** (not the art direction or the rest of the 2026-11-17
decisions); this document still only sequences the work. Original retained.

**Owner constraint (2026-11-17, stated by the owner explicitly — permanent, not a phase):** zero paid
tools. No paid tools, assets, packs, plugins, subscriptions, or services of any kind, in any phase.
The character programme executes entirely with free and open-source tools (Blender, MPFB, Blender for
rigging/rendering turntables, free glTF tooling, and Anny via the A-1 gate if its licence clears).
The price of the semi-realistic target is **time and iteration labour**, not money. If any part of the
target proves unreachable free, that must be reported honestly to the owner as a trade-off decision
(time vs scope vs quality for the V1 gate) — never silently softened, never paid.

## What this closes

The v6→v9 look-dev loop on the male/medium archetype (free MPFB pipeline):

| Ver | Curves / note | Verdict |
|---|---|---|
| v6 | 180 strands | Bald |
| v7 | 6,068 — normalized-random point sampling | Centroid clumping → bald patches + radial "dandelion" spikes |
| v8 | 9,477 — uniform barycentric sampling, global comb-back flow | Coverage fixed; flow vector buried forehead strands in the scalp → front bald |
| v9 | 11,179 — uniform barycentric sampling, 2.0–3.3 cm normal-dominant crop | **Full coverage, no bare patches — accepted as pipeline milestone, not art-final** |

Supporting facts recorded in `docs/architecture/SHOP_3D_CHARACTERS_PLAN.md` §3.9.

## The decisions (design lead)

1. **Freeze the look-dev loop.** No more parameter-nudging renders. Any further visual quality jump
   comes from authored assets or from the A-1 gate below — not from script tweaks of the same recipe.
2. **A-1 spike is the only path to a body upgrade** (plan §3.10): license audit of `naver/anny` first
   (code Apache-2.0, CC0 data, SMPL-X topology rejected/non-commercial), then a quality spike on ONE
   archetype (male medium) benchmarked against today's MPFB result. Spike fails ⇒ stay on MPFB + a
   manual sculpt plan; V1 is unchanged either way. Disk: run against D: (826 GB free); never C: (2.9 GB).
3. **Query the body route before materials.** Authoring the skin/eye materials before the body route
   is decided polish on possibly-replaced geometry. Order: A-1 decision → materials pass → hair cards →
   avatar turntable.
4. **Game hair baseline = mesh cards / authored short crop of the v9 class.** Curves stay render-only,
   never shipped. ~11k curves is a look-dev count, not a mobile budget.
5. **2D Avatar = orthographic turntable renders from the same blend**, consistent lighting, wired into
   the Avatar-generation step already in the plan. No separate "avatar character" is built or maintained.
6. **Done today (2026-11-17):** clean game GLB re-exported — `m_medium_game_clean.glb` (0.892 MB): the 2
   build-residue shape keys (both at 0.99) are baked into the mesh, the leftover pose on 5 bones
   (`upperleg01.L`, `lowerleg01.L`, `spine02`, `upperarm01.L`, `lowerarm01.L`) is cleared, topology
   identical to the previous export (collective glTF vertex-split 14,517 positions), 118 vertex groups
   copied 1:1, no morph targets, skin preserved (59 joints). `m_medium_game_bake.blend` saved as the new
   source of truth. **Original `m_medium_game*` files are untouched.**
   ⚠️ `m_medium_game_opt.glb` (0.21 MB, the file cited for the size budget) still carries the 2 morphs +
   the old pose — regenerate it through the same bake + optimize chain before any mobile budget test.

## "Semi-realistic — done means" (gate for the next milestone)

Each item must be shown, not asserted:

- **Skin:** authored SSS with melanin gradient (not a single beige); pore normal/detail map; forehead
  sheen brought under control.
- **Eyes:** wet line / tear duct or an approved stand-in; refraction or a reviewed justification for none;
  uniform look from game camera distance.
- **Brows/lashes:** hair cards or strands — not beveled arcs.
- **Hair:** ≥3 authored styles with real flow (crew cut baseline proven); each style exports mobile-ready.
- **Face:** proportions sculpted per gender × build — not raw MPFB defaults read as "semi-realistic".
- **Avatar:** turntable renders identical to the in-game preview; update flow documented.
- **Performance:** per device-tier budget from the plan; GLB enters the `_opt` chain; Android mid-range
  measured, not estimated.

## OWNER-GATE (do not proceed without the owner's explicit OK)

- ~~Adopting Anny~~ — **APPROVED 2026-11-17** (owner: "اعتمد"). Recorded in
  `docs/decisions/2026-11-17-anny-adopted-roster-base.md`. Follow-up gates: Android performance and
  clothing fitting must still pass before the roster ships.
- ~~Any paid asset, pack, tool or subscription~~ — **closed**: the owner's 2026-11-17 constraint rules
  paid tools out entirely (see top). Human-artist hours remain the owner's call alone; nothing here may
  commit to them.
- Changing the semi-realistic reference, the six-model roster, or any V1 ruling (see the scope doc).
- Publishing any character as "final", or committing any of these art artifacts or docs to the repo.
- Reordering of the owner-visible Android/game roadmap (this directive is character-track only).

## Explicit non-goals of this directive

No source code changes, no commits, no plan scope edits, no new tools adopted, no V1 requirement
removed. The current MPFB body remains the free base until the owner decides otherwise at the A-1 gate.

## Cross-references

- `docs/decisions/2026-11-17-anny-adopted-roster-base.md` (owner ruling — Anny adopted 2026-11-17)
- `docs/decisions/2026-11-17-world-class-quality-no-time-constraint.md` (owner ruling — no time constraint, world-class bar)
- `docs/research/2026-11-17-anny-spike-a1.md` (A-1 spike → adoption memo)
- `docs/architecture/SHOP_3D_CHARACTERS_PLAN.md` §3.9 (measured findings), §3.10 (shortlist + rules).
- `docs/decisions/2026-11-17-shop-3d-character-v1-scope.md` (owner ruling; **3D-character scope
  superseded 2026-11-30 → deferred to product Version 2** per
  `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; rest unchanged; original retained).
- `docs/research/2026-11-17-open-source-character-toolchain.md` (A-1…A-5 spikes).
