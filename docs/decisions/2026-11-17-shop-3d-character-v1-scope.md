# Shop, 3D characters and full customization are V1 scope

> **DEFERRED TO VERSION 2 (owner ruling 2026-11-30).** The **3D characters** decision recorded
> below is **no longer V1 scope**; 3D characters are **deferred to Version 2**. See
> `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`. **Original text below is retained
> verbatim** as the record of the 2026-11-17 V1 ruling, which is superseded for scope by
> 2026-11-30. (The cosmetic-Shop-in-V1 part of this record is separate and not changed by that
> note.)
>
> **أُجِّل إلى الإصدار الثاني (Version 2):** قرار الشخصيات ثلاثية الأبعاد (3D characters) لم يعد
> ضمن نطاق الإصدار الأول؛ التفاصيل في `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`،
> والنص الأصلي محفوظ دون تغيير.

- **Date:** 2026-11-17
- **Status:** DECIDED (owner ruling, 2026-11-17, recorded the same day) — **3D characters
  superseded for scope 2026-11-30: deferred to Version 2**
  (`docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`)
- **Owner:** product owner (Ehab Sayed)
- **Change class:** documentation only — no application, engine, rules, functions, Worker,
  database, build or deployment change accompanies this record.
- **Plan of record created by this ruling:** `docs/architecture/SHOP_3D_CHARACTERS_PLAN.md`

## Question

The plan of record treats cosmetics as an explicitly *excluded* V1 feature. The V1 scope table
in `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` lists **"Subscriptions, cosmetics, loot boxes"**
as out of V1, `docs/UI_UX_ROADMAP.md:797` marks **S11 Shop / Missions** `DEFERRED`, and
`docs/design/SCREEN_BY_SCREEN.md:16` (C6) reduces Profile to **"name and avatar only"**.
The only Shop artifacts in the repository are design-only Firestore-era documents
(`inventory/{uid}`, `shop/{itemId}`, `transactions/{txId}`) and two read-only service stubs.

Is the 3D character system and the cosmetic Shop in V1, and if so at what scope?

## Ruling

> **Scope update 2026-11-30:** the **3D characters** portion of this ruling is **deferred to
> Version 2**; see `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`. The original
> ruling is preserved verbatim below as history.

**Yes — and at the full scope below, not a reduced first slice.** V1 ships:

1. a **semi-realistic** character art direction, with presentation quality comparable to
   **PUBG** as a *reference only*;
2. **exactly six** base bodies — male and female, each slim/medium/heavy — each supporting
   **short / medium / tall** height configurations;
3. **full customization** (face, skin tone, hair, shirts, jackets, pants, shoes, headwear,
   glasses, accessories, facial expressions, dances, emotes);
4. **3D characters in six places**: Main Lobby, Room Waiting Room, Ranked Waiting Room,
   Final Standing, Shop, Player Profile;
5. a **fully interactive 3D Shop** — not static images;
6. **2D avatars only** during an active match, in the Friends list and on the Leaderboard,
   generated automatically from the player's 3D appearance;
7. **four acquisition routes**: free, real money, gameplay/achievements, seasonal/limited;
8. **10 owned items per cosmetic category** and **10 saved outfits**, with no route around
   the cap;
9. **resale at 10% of an item's original reference Shop price**, paid in in-game currency,
   for items of every acquisition route.

### Reasons, in the order they matter

1. **The Shop is the only monetization surface left.** The 2026-10-28 ruling removed ads,
   UMP/consent and RevenueCat from V1 but deliberately did **not** ban in-app purchases
   (`docs/decisions/2026-10-28-v1-ships-without-ads.md`). Q43/Q49 (2026-10-22) already put
   IAP + Play Billing inside V1. Without cosmetics there is nothing to sell.
2. **A character system is a product feature, not decoration.** Lobby, waiting rooms, final
   standing and profile are the screens where a card game shows off identity. The owner
   wants that identity to be a character, not an initials chip.
3. **The scope is a deliberate quality bet.** The owner's standing instruction is: no rush,
   quality and completeness before speed, and no scope reduction to make an estimate look
   better. This record is written to hold that line, including where it makes V1 larger.

## D6.1 – D6.14: the confirmed decisions

| # | Decision (owner, 2026-11-17) | Status |
|---|---|---|
| D6.1 | Visual direction is **semi-realistic**; the quality reference is PUBG's presentation. **No PUBG character, asset, clothing design or other protected IP may be copied, traced or derived.** | CONFIRMED |
| D6.2 | **Exactly six base bodies**: male slim / male medium / male heavy / female slim / female medium / female heavy. No seventh body, no unisex body. | CONFIRMED |
| D6.3 | Each of the six supports **short / medium / tall**. This is **six models with three height configurations each**, **not necessarily eighteen separately authored models**. The technical approach must be researched and documented, and must not assume whole-character scaling. | CONFIRMED (approach open) |
| D6.4 | Clothing and body fitting must stay visually correct across every supported body **and** height configuration. | CONFIRMED |
| D6.5 | **Full customization is V1**: face shape and facial features, skin tone, hairstyles and hair colours, shirts, jackets, pants, shoes, hats/headwear, glasses, other accessories, facial expressions, dances, emotes and other character animations. | CONFIRMED |
| D6.6 | **Female clothing is distinct from male clothing.** Clothing is not assumed shareable across sexes. | CONFIRMED |
| D6.7 | 3D character rendering is required in **Main Lobby, Room Waiting Room, Ranked Waiting Room, Final Standing, Shop and Player Profile**. | CONFIRMED |
| D6.8 | Animations, dances and emotes are available in **all** those 3D presentation areas, **including both waiting rooms**. | CONFIRMED |
| D6.9 | The Shop must be a **fully interactive 3D preview**: rotate, zoom, try individual hairstyles/clothing/shoes/accessories, preview the resulting complete outfit, and preview dances and emotes. A static 3D image is explicitly **not** sufficient. | CONFIRMED |
| D6.10 | During an **active match**, in the **Friends list** and on the **Leaderboard**, only a **2D avatar** is shown. **Profile is the exception** and shows the 3D character. | CONFIRMED |
| D6.11 | The 2D avatar is **generated automatically** from the player's current customized 3D appearance, and is **refreshed when the player saves** a changed appearance. | CONFIRMED |
| D6.12 | Four acquisition routes: **free**, **real money**, **gameplay/achievements**, **seasonal/limited-time**. | CONFIRMED |
| D6.13 | **10 owned items per cosmetic category**; **10 saved outfits**; **no acquisition route may bypass the cap**; the player must be told to clear space in the relevant category before acquiring. Cosmetic inventory categories must be defined in the plan. | CONFIRMED |
| D6.14 | Resale pays **10% of the item's original reference Shop price**, in **in-game currency** (never a real-money refund), and applies to **paid, free, earned and otherwise acquired** items. **Every resellable item must have a reference Shop value.** No additional exceptions may be invented. | CONFIRMED |

## D6.15 – D6.20: the standing constraints restated

| # | Constraint | Status |
|---|---|---|
| D6.15 | No rush. Quality and completeness take priority over speed. V1 includes the full scope above. The scope must **not** be trimmed to improve the estimate. | CONFIRMED |
| D6.16 | Avoid unnecessary **recurring** costs. No paid service and no spending approval exists. Any paid tier, plan or tool requires a separate explicit owner decision. | CONFIRMED |
| D6.17 | **Tripo AI** may be *evaluated* as a 3D content-production tool. It is **not** the character system, the renderer, the customization runtime or the integration. Generated assets are **not** automatically production-ready. | CONFIRMED |
| D6.18 | No source code, dependency, build, database, Firebase, Cloudflare or Android configuration change is authorised by this record. | CONFIRMED |
| D6.19 | Previously approved architecture decisions stand unless a conflict is named in this record. | CONFIRMED |
| D6.20 | The **free content-creation toolchain** may be installed and used by the programmer/artist without a further decision: **Blender, MPFB, MakeHuman, Mixamo, KTX-Software, gltfpack/meshoptimizer, GIMP/Krita, RenderDoc**. **Filament** is approved for **evaluation** only (adoption still needs the T-2 spike and a build decision). This is permission to **use free tools**, not a spend approval: any **paid** tier, plan, credit pack or asset purchase still needs an explicit owner decision. Asset licence provenance and the Appendix C gate still apply. | CONFIRMED |

## What this ruling supersedes

| Superseded statement | Where | New position |
|---|---|---|
| "Monetization … **Subscriptions, cosmetics, loot boxes**" are out of V1 | `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:206` | Cosmetics and cosmetic IAP are **in** V1 (D6.5, D6.12). Subscriptions and loot boxes remain out. |
| "No billing, ads or IAP in the current baseline and no approved V1 monetization scope (O-09)" | `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:29` | O-09 was already closed by Q43/Q49 (2026-10-22). V1 now has an **approved cosmetic monetization scope**; ads stay out per 2026-10-28. |
| "S11 Shop / Missions — **DEFERRED**" | `UI_UX_ROADMAP.md:797`, `docs/design/V1_ARTBOARD_PLAN.md:58` | The **Shop** leaves DEFERRED and enters V1. **Missions stay deferred.** |
| Profile = **"name and avatar only"** | `docs/design/SCREEN_BY_SCREEN.md:16` (C6) | Profile now carries a **3D character**. The **nine career stats stay deferred**; only the avatar clause is superseded. |
| `purchaseWithRealMoney` is "intentionally **not** defined yet" | `docs/architecture/ServiceArchitecture.md:106` | A real-money purchase path is now **required**. The implementation shape is a design proposal, not approved code. |
| `inventory/{uid}`, `shop/{itemId}`, `transactions/{txId}` are the Shop data model | `docs/architecture/FirestoreSchema.md:160-188` | Retained as **design history only**. The Shop must not be built on a client-writable collection; the schema of record is proposed in the new plan. |
| "No purchase SDK is planned" (store listing copy) | `docs/decisions/2026-10-28-v1-ships-without-ads.md` (consequences), quoting `docs/release/play-listing.md` | The listing must be **reconciled before submission**: it currently states *"No in-app purchases currently implemented"* and *"No third-party advertising or purchase SDK sharing planned"*. Both become false. It is a copy/release defect now, not a scope statement. |

## What this ruling does **not** supersede

- **2026-10-28 — V1 ships without ads.** Ads, UMP consent, the AdMob SDK and Remove Ads stay out.
  "V1 has IAP" must never be read as "V1 may carry ads".
- **2026-11-13 — Ranked is deferred out of V1.** V1 is `ROOM` + `UNRANKED`. See the Ranked
  Waiting Room conflict below — this record does **not** reverse that ruling.
- **2026-11-09 — UI first, backend paused.** See the backend conflict below; this record does
  not un-pause PR #199, RP balance, seeding or D1 work.
- **2026-11-09 / C6 — nine career statistics deferred.**
- **Q6 — account deletion deferred**, with its store-policy risk accepted.
- **D5 / O-06 — free tier, no Blaze, no paid runtime.** No paid service is approved here.
- **D10 — 932×430 landscape**, the 932×430 frame and the "Royal Egyptian Card Club" tokens.
- **S05 approval** (`2026-11-14`). This record does not reopen the approved Lobby artboard.
- **ADR 0003** (native UI rebuild) and every RD decision.

## Conflicts this ruling creates — each needs a separate owner decision

These are recorded, not resolved. None of them authorises work.

### X-1 — Ranked Waiting Room vs Ranked deferred from V1

D6.7 requires 3D characters in the **Ranked Waiting Room**. The 2026-11-13 ruling removes
**Ranked** — mode, ladder, Auto-Match, RP, seasons and its surfaces — from V1.

**Recommended reading (not approved):** build the waiting-room 3D character system as **one
shared component** used by both waiting rooms. The Ranked Waiting Room then inherits the
capability for free when Ranked returns, without putting Ranked back into V1. This satisfies
D6.7 as an architecture requirement and does not reverse 2026-11-13.

**Needs:** owner confirmation of that reading, or an explicit reversal of the Ranked deferral.

### X-2 — "Backend paused" vs purchases, ownership and resale

The 2026-11-09 ruling pauses backend work and says **do not touch** PR #199, RP balance,
seed and D1. D6.12 and D6.14 cannot be honoured client-side: real-money grants, the 10-item
cap and resale must be server-authoritative.

**Options (not approved):**

- (a) a **narrow exception** for the Shop backend only — catalog, ownership, purchase
  verification, resale, cap enforcement — leaving the rest of the pause intact;
- (b) defer real-money and resale until the backend pause lifts on its own terms, which
  contradicts V1 scope as ruled.

**Recommendation (not approved): (a).** Without it, the money path is not implementable and
the cap is advisory only.

### X-3 — S05 Lobby is approved and closed

The approved Lobby artboard has no 3D character and no Shop entry. Adding either is a change
to a **closed** screen. `SCREEN_BY_SCREEN.md:23` allows reopening **only on explicit owner
request**.

**Needs:** an explicit, narrow reopening of S05 for the character stage and the Shop entry
point (and a statement of whether the existing layout is re-cut or extended).

### X-4 — Store listing copy says no purchase SDK

`2026-10-28-v1-ships-without-ads.md` records the store listing text — `docs/release/play-listing.md`
currently says **"No in-app purchases currently implemented"** and **"No third-party advertising
or purchase SDK sharing planned"**. Both become false the moment cosmetic IAP ships. The Play
listing, the Data safety form and the "contains in-app purchases" declaration must be updated.

**Needs:** no product decision — it is a release task. Recorded so it is not missed. Note that
the 2026-10-28 ruling also forbids promising "no ads, forever"; do not replace one false promise
with another.

### X-5 — Egypt merchant / payout eligibility is unverified

Real-money items require a Play merchant account able to receive payouts. **This has not been
verified for Egypt.** If it fails, D6.12's real-money route cannot ship and the Shop must
launch with the other three routes only — which would be a scope change requiring the owner.

**Needs:** owner/business verification before any billing work is estimated as shippable.

## Open decisions this record deliberately does not take

| # | Question | Why it is not decided here |
|---|---|---|
| S-1 | The **exact category list** used for the 10-item cap (the plan proposes ten) | It is a product/pricing decision; the plan's proposal is a recommendation. |
| S-2 | Whether **hair colour** and **skin tone** are free parameters or owned items | Changes what the cap counts; affects the economy. |
| S-3 | How a **real-money item gets a coin reference value** for the 10% resale | Needs an explicit coin value per item; an FX rate would be an invented financial rule. |
| S-4 | Whether a **free item can be re-acquired after resale** | Without a rule, resale of free items is a coin faucet. |
| S-5 | Handling of **refund / chargeback after resale** (negative coin balance?) | Consumer-law and economy decision. |
| S-6 | Whether resale is **system buyback only** (no player-to-player market) | The requirement reads as buyback; P2P would be a different product with different law. |
| S-7 | **In-game currency name, earn rate and sinks** | Currency design is not in this record. |
| S-8 | Which **renderer** ships (Filament, SceneView, other) | Technical recommendation only; a spike must decide. |
| S-9 | The **height technique** (proportion profiles vs baked variants vs morphs) | Research + spike; the plan compares options and recommends. |
| S-10 | Whether the **Ranked Waiting Room** is built now or inherited (X-1) | Owner. |
| S-11 | Whether **Tripo AI** is used commercially, and on which plan | Free-tier output rights are unsuitable for a commercial release; any paid plan needs approval. |
| S-12 | **Nine career statistics** | Still deferred; not revived by this record. |

## Consequences for the plan of record

1. `docs/architecture/SHOP_3D_CHARACTERS_PLAN.md` is created as the single canonical plan for
   this system. Where it disagrees with `FirestoreSchema.md`, `ServiceArchitecture.md`,
   `UI_UX_ROADMAP.md` S11 or `V1_ARTBOARD_PLAN.md` S11, **the new plan governs** for the Shop
   and character system, and those documents carry a pointer to it.
2. The V2 estimate (`1,626–2,812 h`) explicitly **excluded** cosmetics and monetization
   (§5.5.5). That total is no longer a V1 total. **No replacement total is asserted here**
   — re-baselining is a separate estimating task, and the owner has ruled that the estimate
   must not drive scope.
3. Nothing in this record changes the running application, its dependencies, its
   configuration or its deployment.
