# 3D characters are deferred to Version 2

- **Date:** 2026-11-30
- **Status:** DECIDED (owner ruling, 2026-11-30, recorded the same day)
- **Change class:** documentation only — no application, engine, rules, functions, Worker,
  database, build or deployment change accompanies this record.
- **Supersedes (scope only):** `docs/decisions/2026-11-17-shop-3d-character-v1-scope.md`
  (and every statement anywhere in the repository that the 3D character system / 3D characters
  are **V1** scope), to the extent those statements place **3D characters** in Version 1.
  All other decisions in that record (art direction, six base bodies, heights, customization
  scope, 2D-avatar rules, etc.) are **not** repealed — they apply when Version 2 work starts.
  Original text is **retained verbatim** everywhere; this record only changes the **scope /
  timing**, and the 2026-11-17 text is preserved as history.
- **Canonical plan still points here:** `docs/architecture/SHOP_3D_CHARACTERS_PLAN.md` remains
  the single canonical plan for the system; it is now a **Version 2** plan, not a V1 plan.

## What "Version 2" means here

**Product Version 2.** The 3D character system is **not built in Version 1 (native V1)**; it
is deferred to **Version 2**. This matches the request "3D characters are deferred to
version 2", recorded in correct Arabic below.

**Disambiguation (to avoid confusion with this repo's other "V2"):** this is **not** "plan V2"
(the second version of `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md`, referred to inside it as
"V2", "plan V2", "the V2 estimate"), and it is **not** native V1. In this repository, "V1" =
product Version 1; "Version 2" here = product Version 2. No existing "plan V2" wording is
changed.

## Ruling

**3D characters are deferred to Version 2.** They are no longer in Version 1 scope.

Everything recorded on 2026-11-17 about 3D characters — `docs/decisions/2026-11-17-shop-3d-character-v1-scope.md`
and `docs/architecture/SHOP_3D_CHARACTERS_PLAN.md`, plus every reference in
`docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md`, `docs/UI_UX_ROADMAP.md`,
`docs/design/SCREEN_BY_SCREEN.md`, `docs/design/V1_ARTBOARD_PLAN.md`,
`docs/architecture/ServiceArchitecture.md`, `docs/architecture/FirestoreSchema.md`,
`docs/design/2026-11-17-character-lookdev-closeout.md`,
`docs/decisions/2026-11-17-anny-adopted-roster-base.md`,
`docs/research/2026-11-17-open-source-character-toolchain.md` and
`docs/research/2026-11-17-artemis-android-automation.md` — is marked **deferred to Version 2**.

**العربية (Modern Standard Arabic، مكتوبة بشكل صحيح):** «الشخصيات ثلاثية الأبعاد
(3D characters) مؤجَّلة إلى الإصدار الثاني (Version 2)، وليست ضمن نطاق الإصدار الأول.»

## What this does NOT change

- **No code is deleted.** Nothing in `native/`, `design-ui/`, `docs/`, `native/functions/`, or
  `native/app/` is removed; nothing was ever built from the 3D-character plan, so nothing
  becomes dead code by this record.
- **No application, engine, rules, functions, Worker, database, build or deployment change.**
- **No rule is repealed.** Game rules in `docs/rules/CANONICAL_RULES.md` are untouched; the
  3D-character work was planning only.
- **The cosmetic Shop ruling is separate.** The 2026-11-17 record also placed the cosmetic
  Shop in V1. This record defers **3D characters** to Version 2; whether the Shop itself moves
  is a separate scope question and is **not decided here** (any 3D preview/rendering inside
  the Shop inherits this deferral; a 2D-avatar Shop in V1 would need its own confirmation).
- **Arabic correctness.** Arabic wording added by this record is written correctly (proper
  spelling, hamza, diacritics where needed, correct agreement, RTL-safe); existing Arabic in
  the touched files is left unchanged and shows no broken encoding. No Arabic strings in
  `design-ui/shared-i18n.js` or `native/app/src/main/res/values/` are changed.
