# Estemshan — Shop & 3D Characters: V1 Plan

> **DEFERRED TO VERSION 2 (owner ruling 2026-11-30).** The **3D character system** is no longer
> V1 scope; it is **deferred to Version 2**. See
> `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`. This document remains the
> **canonical plan** for that work, but it is a **Version 2 plan**, not a V1 plan. Original
> text is retained verbatim. (Whether the cosmetic Shop, recorded as V1 in the governing
> decision, also moves is a separate question not decided by that note.)
>
> **Status:** canonical plan for the cosmetic Shop and the 3D character system. **Planning
> only** — nothing in this document has been implemented. No dependency, schema, Worker,
> Firebase, Cloudflare or Android configuration is changed by it.
>
> **Created:** 2026-11-17. **Owner:** product owner (Ehab Sayed). **Governing decision:**
> `docs/decisions/2026-11-17-shop-3d-character-v1-scope.md` (D6.1–D6.19). **Baseline:** the
> repository at `936675d` on `feat/o06-do-sqlite`.
>
> **Where this plan conflicts with** `docs/architecture/FirestoreSchema.md` (Shop sections),
> `docs/architecture/ServiceArchitecture.md` (`InventoryService`, `ShopService`),
> `docs/UI_UX_ROADMAP.md:797` (S11), `docs/design/V1_ARTBOARD_PLAN.md:58` (S11) or
> `docs/design/SCREEN_BY_SCREEN.md:16` (C6), **this plan governs for the Shop and character
> system** and those documents carry a pointer here. Nothing else in them is changed.

## How to read this document

| Part | Answers |
|---|---|
| §1 | What is in V1, what is not, and which old statements are replaced |
| §2 | The product model: categories, caps, outfits, resale, currency |
| §3 | Content creation: bodies, heights, faces, hair, clothing, animation |
| §4 | Runtime rendering on Android and the six 3D surfaces |
| §5 | The 2D avatar pipeline |
| §6 | Backend authority: ownership, purchases, resale, caps |
| §7 | Multiplayer appearance synchronisation |
| §8 | Assets: storage, delivery, caching, size, memory, performance |
| §9 | Costs |
| §10 | Delivery phases and exit criteria |
| §11 | Risks |
| §12 | Open owner decisions and technical unknowns |
| §13 | Acceptance criteria |
| App. A–D | Category matrix, resale worked examples, asset QA gate, supersession index |

Labels used throughout:

- **CONFIRMED** — an owner decision (D6.x). Not open for re-litigation inside this plan.
- **RECOMMENDATION** — engineering's proposal. Not approved. Does not authorise work or spend.
- **OPEN** — needs an owner decision (S-x) or a spike (T-x) before it can be built.
- **ASSUMPTION** — stated so it can be attacked; not a decision.

---

## 1. Scope

### 1.1 In V1 (CONFIRMED)

1. Six base bodies — male/female × slim/medium/heavy — each with short/medium/tall.
2. Full customization: face shape and features, skin tone, hairstyles and hair colours,
   shirts, jackets, pants, shoes, hats/headwear, glasses, other accessories, facial
   expressions, dances, emotes and other animations.
3. 3D characters in Main Lobby, Room Waiting Room, Ranked Waiting Room, Final Standing,
   Shop and Player Profile.
4. An interactive 3D Shop: rotate, zoom, try items, see a complete outfit, preview dances
   and emotes.
5. 2D avatars during an active match, in the Friends list and on the Leaderboard, generated
   from the 3D appearance and refreshed on save.
6. Four acquisition routes: free, real money, gameplay/achievements, seasonal/limited.
7. 10 owned items per cosmetic category; 10 saved outfits; the cap applies to every route.
8. Resale at 10% of the item's reference Shop price, in in-game currency, for every route.
9. Semi-realistic art direction with PUBG-comparable presentation quality as a reference.

### 1.2 Out of V1 (unchanged by this plan)

| Item | Status | Source |
|---|---|---|
| Ads, UMP consent, AdMob, Remove Ads | Out | 2026-10-28 ruling |
| Subscriptions | Out | Plan V2 §5.1.2 |
| Loot boxes / paid random items | Out | Plan V2 §5.1.2 |
| Player-to-player trading or a cosmetic marketplace | Out (RECOMMENDATION: resale is system buyback only — S-6) | This plan |
| Ranked mode, ladder, RP, seasons, Auto-Match | Out | 2026-11-13 ruling |
| Nine career statistics | Out | C6 (unchanged) |
| Missions | Out | `UI_UX_ROADMAP.md:797` |
| iOS, web client, desktop | Out | Plan V2 |
| Voice chat changes | Out of this plan | O-12 |
| Web-based Shop / cross-game inventory | Out | This plan |

**Missions stay deferred.** Only the Shop leaves S11's DEFERRED state.

### 1.3 What this plan replaces

| Old statement | Old location | Replaced by |
|---|---|---|
| Cosmetics are out of V1 | `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:206` | §1.1, §2 |
| No approved V1 monetization scope | `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md:29` | D6.12, §6 |
| Shop DEFERRED | `UI_UX_ROADMAP.md:797`, `V1_ARTBOARD_PLAN.md:58` | §10 |
| Profile = name + avatar only | `SCREEN_BY_SCREEN.md:16` | §4.5.6 |
| `purchaseWithRealMoney` not defined | `ServiceArchitecture.md:106` | §6.4 |
| Firestore `inventory`/`shop`/`transactions` are the Shop model | `FirestoreSchema.md:160-188` | §6.2 (design-only; no schema applied) |

### 1.4 Non-negotiables this plan is written against

- **No paid service, no paid tier, no spending** without a separate explicit owner decision.
- **No scope reduction** to make an estimate look better.
- **No invented owner approvals.** Every recommendation is labelled.
- **No source or configuration change** as part of this plan.

---

## 2. Product model

### 2.1 Cosmetic inventory categories (RECOMMENDATION — S-1)

The 10-item cap needs a fixed category list, because the cap is enforced per category.
**Proposed ten categories:**

| # | Category key | Contains | Slot | Counted against the cap |
|---|---|---|---|---|
| 1 | `hair` | Hairstyles (shape). Colour is a parameter, not an item | `hair` | Yes |
| 2 | `headwear` | Hats, caps, headpieces, helmets | `head` | Yes |
| 3 | `eyewear` | Glasses, sunglasses, visors | `face` | Yes |
| 4 | `top` | Shirts, blouses, t-shirts, tank tops | `top` | Yes |
| 5 | `outer` | Jackets, coats, hoodies, abayas, capes | `outer` | Yes |
| 6 | `bottom` | Pants, shorts, skirts | `bottom` | Yes |
| 7 | `footwear` | Shoes, boots, sandals | `feet` | Yes |
| 8 | `accessory` | Necklaces, bracelets, watches, bags, belts, back items | `accessory` | Yes |
| 9 | `dance` | Dance animations | `emote` (shared clip slot) | Yes |
| 10 | `emote` | Emotes and other expressive animations | `emote` (shared clip slot) | Yes |

**Not counted, not capped** (RECOMMENDATION — S-2): body type, height, skin tone, face shape
and facial features, hair colour, facial expressions. These are *appearance parameters*, not
owned objects; capping them would make the character creator unworkable.

**Why `dance` and `emote` are separate categories:** D6.5 lists them separately, and a shared
20-slot pool would contradict "10 per category". If the owner prefers one pool, the cap becomes
10 total for both and S-1 changes.

**Why `top` and `outer` are separate:** a jacket worn over a shirt is the normal case; merging
them would make 10 items cover both layers and halve the visible wardrobe.

**Sex-scoped items (D6.6).** Each item declares `sex: male | female | unisex` and a body-fit
set. A male item cannot be owned or equipped by a female character. The cap is counted
**within the character's sex**; switching sex is not a supported action (OPEN — S-13).

### 2.2 Slots versus categories

A **slot** is where a mesh attaches; a **category** is what the cap counts. They are not 1:1:

- `head` (headwear), `face` (eyewear), `top`, `outer`, `bottom`, `feet`, `hair`,
  `accessory` (with sub-points: neck, wrist, waist, back).
- One active item per slot at a time, except `accessory`, which may allow up to **two**
  simultaneously (neck + wrist, etc.) — RECOMMENDATION, depends on art.
- `emote` is a single "currently selected" clip, not a worn item. Owning ten emotes does not
  mean ten are active.

### 2.3 The six bodies and three heights

| Body | Sex | Silhouette intent |
|---|---|---|
| `m_slim` | Male | Narrow shoulders/waist, low body fat |
| `m_medium` | Male | Reference build |
| `m_heavy` | Male | Broader torso, higher body fat, heavier limbs |
| `f_slim` | Female | Narrow shoulders/waist/hips, low body fat |
| `f_medium` | Female | Reference build |
| `f_heavy` | Female | Broader torso/hips, higher body fat, heavier limbs |

Height: `short`, `medium`, `tall` per body — 18 configurations total (CONFIRMED D6.3).
**How** those 18 are produced is §3.2; D6.3 explicitly forbids assuming whole-character scaling.

**ASSUMPTION to be confirmed with art:** height differences are proportional (leg length,
torso length, arm length) with head, hands and feet at near-constant scale. A taller character
with a proportionally larger head reads as a scaled child, which is the failure mode D6.3 warns
about.

### 2.4 Acquisition routes

| Route | Mechanism | Authority |
|---|---|---|
| **Free** | Owned by everyone at first launch, or claimed once from the Shop at 0 price | Server grants on claim; free items still count against the cap |
| **Real money** | Play Billing purchase → server verification → grant | Server (receipt is the only truth) |
| **Gameplay / achievements** | Server-detected milestone → grant to inventory or to a pending inbox | Server |
| **Seasonal / limited** | Time-boxed catalog entries; same grant paths as above | Server (time window enforced server-side, not by client clock) |

**Every route lands in the same inventory table and passes the same cap check.** There is no
"reward bypass" flag, no "premium bypass" flag, and no client-side grant.

### 2.5 The 10-item cap

**Rule.** A player may own at most **10 items per category** (CONFIRMED D6.13). Attempting to
acquire an 11th is refused, with a message naming the category and asking the player to clear
a slot.

**Where the check happens:**

| Moment | Check | Behaviour on failure |
|---|---|---|
| Shop tap "Buy" (coins) | Pre-flight `POST /shop/capacity` | Block before any spend; show the clear-space sheet |
| Shop tap "Buy" (real money) | Pre-flight **before** `launchBillingFlow` | Block before the Play sheet opens — never charge for an item that cannot be granted |
| Reward / achievement grant | At grant time | Item goes to the **pending inbox**, not silently dropped (§2.5.2) |
| Seasonal grant | At grant time | Same as reward |
| Free claim | At claim time | Refused; same message |
| Resale | Not applicable — resale frees a slot | — |
| Migration / support grant | Same cap; no admin bypass in the player-facing path | — |

**Hard rule:** the cap is enforced **server-side**. The client's copy is a UI convenience.
A stale client that shows "Buy" must still be refused by the Worker.

#### 2.5.1 The clear-space flow

1. Player taps Buy / Claim.
2. Server returns `409 CATEGORY_FULL` with `{category, owned, limit}`.
3. Client opens the "Clear space" sheet: the category's owned items, sorted by acquisition
   date, with resale value and (if equipped/saved) a warning.
4. The player resells one item (§2.7) or cancels.
5. The purchase intent is resumed **only** by an explicit tap; it is never auto-retried.
   This avoids charging the player after they walked away.

#### 2.5.2 Pending inbox (rewards, not purchases)

A reward that cannot be granted because the category is full must not vanish and must not
force a purchase failure. It goes to `grant_inbox`:

- The player sees a notification: "You earned *X*, but your **Hats** are full (10/10)."
- The item waits, claimable, until a slot frees.
- Inbox entries expire only by an owner-set policy (OPEN — S-14). Default RECOMMENDATION:
  no expiry for earned items; seasonal items expire with their season.
- **Real-money items never go to the inbox.** The capacity check happens before the Play
  sheet, so a paid item is either grantable or not sold.

### 2.6 Saved outfits

- **10 slots** (CONFIRMED D6.13), numbered 1–10, each with an optional name.
- An outfit stores item IDs per slot (`hair`, `head`, `face`, `top`, `outer`, `bottom`,
  `feet`, `accessory[]`) plus body/height/skin/face parameters — the full look, not just clothes.
- **Switching** an outfit applies it locally and writes the new equipped state; it does not
  consume a slot.
- **Saving over** an existing slot overwrites it. No version history (RECOMMENDATION).
- **Invalid outfits.** If an item referenced by a saved outfit is resold, gifted away or
  retired, the outfit is **not** deleted. It is marked `incomplete`, the missing slots are
  shown as empty, and the player is prompted to pick a replacement. Resale warns first when
  the item is used by any saved outfit or is currently equipped.
- Outfits are cosmetic only; they never affect gameplay.

### 2.7 Resale

#### 2.7.1 The rule (CONFIRMED D6.14)

Resale value = **floor(reference Shop value × 10%)**, paid in **in-game currency**. It is a
**system buyback**, not a refund to a payment method and not a sale to another player
(RECOMMENDATION — S-6).

#### 2.7.2 The reference value problem

"10% of the item's original reference Shop price" is unambiguous for a coin-priced item and
**ambiguous for a real-money item**, because 10% of $4.99 cannot be paid in coins without an
exchange rate. Two workable models:

| Model | How it works | Consequence |
|---|---|---|
| **A — one coin reference per item** (RECOMMENDATION) | Every catalog row carries `reference_value_coins` (integer), set at authoring time. Coin price = reference value for coin items. Real-money items get an owner-set coin reference alongside their SKU price. Resale = 10% of that integer. | One number, no FX, deterministic, auditable. **Requires the owner to set a coin reference for every real-money item** — a pricing decision (S-3). |
| B — conversion table | Define "1 unit of local currency = N coins", derive the reference from the SKU price. | Creates an implicit FX and a real-money-to-currency exchange rate — a much bigger financial and legal commitment. Not recommended. |

Under Model A, **every item without exception has a `reference_value_coins`**, including free
and earned items. A null reference value is a catalog validation error, not a valid state.

#### 2.7.3 Worked shape (illustrative numbers, not pricing)

| Item | Route | Reference (coins) | Resale (10%) |
|---|---|---|---|
| Basic tee | Free | 100 | 10 |
| Street jacket | Coins | 900 | 90 |
| Seasonal coat | Season | 1,500 | 150 |
| Premium suit | Real money | 2,000 | 200 |

The numbers are placeholders to show the arithmetic. Setting them is S-3/S-7.

#### 2.7.4 Risks the requirement creates (documented, not silently resolved)

1. **Free-item farming.** If a free item can be resold and then re-acquired for free, the
   player mints coins indefinitely. Every free item is a coin faucet unless one of these holds:
   (a) free items cannot be re-acquired after resale; (b) each item instance is resellable
   once and re-acquisition costs its reference price; (c) free items have a reference value of
   zero — which contradicts D6.14's "every resellable item". **OPEN — S-4.** Until decided,
   free-item resale must not ship.
2. **Refund after resale.** A Play refund or voided purchase revokes the item; if it was
   already resold, the coins are gone. Options: negative balance, clawback from future grants,
   or absorb the loss. **OPEN — S-5.**
3. **Wash trading.** With no P2P market the risk is low; if a market is ever added, resale
   becomes a laundering surface. Recorded so the door stays closed deliberately.
4. **Price changes.** If the Shop price later changes, the reference value must **not** be
   retroactively rewritten for items already owned. Resale uses the reference **snapshotted at
   acquisition**, and the catalog keeps `reference_value_coins` as the current value for new
   acquisitions. This is a RECOMMENDATION; it prevents "buy low, resell after a price rise".

#### 2.7.5 Resale flow

1. Player selects an owned, resellable item.
2. Client shows: item, reference value, 10% payout, and a warning if equipped or used by an outfit.
3. `POST /me/resale {itemId, idempotencyKey}`.
4. Server checks ownership, resellability, computes payout from the **snapshotted** reference,
   writes a ledger entry, removes the item, returns the new balance.
5. Client updates; if the item was equipped, the slot falls back to the default for that slot
   (or empty), and any outfit containing it is marked incomplete.
6. Retry with the same idempotency key returns the same result; a new key on an unowned item
   returns `409 NOT_OWNED`.

**Retired/limited items:** resale remains available (D6.14 says "other acquired items").
A limited item's reference value does not inflate after retirement — no speculation mechanic.

### 2.8 Currency

The Shop needs an in-game currency for resale and coin purchases, and possibly a second
premium currency. **This plan does not design the currency** (OPEN — S-7). What it fixes:

- Resale pays the **soft** currency only. Never a premium currency, never real money.
- Coin balances are server-authoritative and append-only in a ledger.
- The symbol, name, earn rate, starting balance and sinks are owner decisions.
- The S05 approval record notes that the approved Lobby artboard already draws coins/gems that
  V1 cannot back. Reviving the Shop revives **coins**; it does **not** revive gems, rank,
  season or missions furniture by itself.

---

## 3. Content creation

This section is about **making the assets**. §4 is about **rendering them**.

### 3.1 Base bodies

**Source direction (previously approved by the owner):** MakeHuman (CC0) as the legal base-body
source, not extraction from another game. MakeHuman output is a *starting topology*, not a
shipping asset: it needs sculpting, retopology, UV work, texture authoring and rigging to reach
a semi-realistic bar.

**Per body, the deliverable is:**

- One watertight body mesh, A-pose (or T-pose), with clean edge flow at shoulders, elbows,
  hips, knees and neck.
- A shared humanoid skeleton (see §3.2) with consistent bone names across all six bodies.
- Skinning weights tested at extreme poses; no candy-wrapper twisting.
- A skin shader with a shared detail normal/roughness texture and per-tone tint (§3.4).
- LODs (§8.5).
- A reference sheet: silhouette, proportion landmarks, measurement table.

**ASSUMPTION:** a single skeleton definition is used by all six bodies and both sexes, with
per-body bind poses. Different skeletons per body would multiply every animation and every
garment's skinning work.

### 3.2 Height: the research question (D6.3)

D6.3 says the approach must be researched, and explicitly warns against assuming whole-character
scaling. Five options, honestly compared:

| Option | How | Pros | Cons | Verdict |
|---|---|---|---|---|
| **A. Uniform scale** | Multiply the whole character by 0.94 / 1.0 / 1.06 | Trivial; one asset | Head, hands and feet scale too; a "tall" character reads as a larger person, not a taller one. Breaks eye-line, seat heights, camera framing, hand-held props, and animation contacts. Exactly the failure D6.3 names. | **Rejected** |
| **B. Bone-length / proportion profiles** | Keep head/hand/foot scale; change leg, torso and arm bone lengths via a proportion profile at authoring time | Anatomically plausible; garments skinned to the same skeleton follow; one mesh per body | Joint deformation degrades at the ends of the range; needs weight clean-up and per-garment validation; IK/contact points shift | **Part of the recommendation** |
| **C. Runtime morph targets** | Whole-body blendshapes for height | Smooth, artist-controllable | Every garment needs matching morphs; morph memory = vertices × targets; mobile cost; glTF morph influence limits | **Rejected for body height**; kept for face (§3.4) |
| **D. Eighteen authored bodies** | Model each body × height separately | Maximum control | 18 bodies × 6 garment fits = an enormous, duplicated art programme; animation retarget still needed | **Fallback only** for a body that fails B |
| **E. Baked height variants from one sculpt** | Author medium, derive short/tall offline with proportion deformation, bake and clean | Best quality/effort ratio; 18 configurations, 6 sculpts | Each variant is a separate mesh (memory/download); garment must be validated per variant | **Recommended** |

**RECOMMENDATION (T-1):** **E over B** — six sculpts, each baked into three proportion
profiles (short/medium/tall) with fixed head/hand/foot scale, giving 18 body configurations.
Garments are authored **per body archetype** (six fits) and skinned to the **shared skeleton**;
the three height variants share the skeleton and the same proportion-profile deltas, so a
garment authored once per body deforms across the three heights. Where a garment fails the
height check (long coats, wide-leg trousers, rigid accessories), author a height-specific
variant **for that garment only**.

**Why not just B at runtime:** runtime bone scaling is cheap but pushes the quality problem to
every device and every garment at once, with no way to art-direct the result. Baking gives the
artist control and makes the result testable.

**Spike required (T-1):** prove the pipeline on **one** body: sculpt → three height bakes →
one shirt and one jacket → render side by side → measure clipping at shoulders, waist and hem
across 3 heights × 3 bodies. Exit criteria in Appendix C.

**Height range:** an art decision, not an engineering one. RECOMMENDATION: short/tall are
**proportional** deviations in the range of ±5–7% of standing height, expressed as bone-length
deltas (legs, torso, arms), with head height held constant. The exact numbers need art and
owner sign-off (OPEN — S-15) because they define the silhouette of the whole game.

### 3.3 Clothing: fitting across bodies and heights (D6.4)

**The core problem.** A shirt authored for `m_medium` does not fit `m_heavy` by scaling —
the shoulder width, chest depth and arm root differ. Semi-realistic clothing shows every
mistake.

**Options:**

| Option | Cost | Quality | Verdict |
|---|---|---|---|
| One mesh, uniform scale per body | Lowest | Fails immediately at shoulders/collar | Rejected |
| One mesh + 2 body-shape morph targets (slim↔heavy) | Medium | Good for simple tops; struggles on structured jackets | **Primary recommendation** |
| Separate mesh per body (6 per item) | 6× mesh cost | Best | **Fallback for structured garments** |
| Cloth simulation | Very high (CPU/GPU, mobile) | Best drape | Out of scope for V1 |

**RECOMMENDATION:** a **fit-profile system**:

1. Each garment declares a `fit_family` (e.g. `tee_relaxed`, `jacket_structured`,
   `trousers_straight`).
2. Simple garments ship **one mesh + up to 3 shape morphs** covering slim/medium/heavy,
   plus the shared height proportion deltas.
3. Structured garments (blazers, coats, armour-like pieces) ship **per-body meshes**, because
   a morph cannot create a lapel that sits correctly on a heavier chest.
4. Every garment is validated on **all 18 configurations** (Appendix C) before it enters the
   catalog. A garment that passes only some configurations is either fixed or restricted to
   the bodies it fits — and a restricted item must say so in the Shop, because the player
   cannot see the failure coming.

**Layer order and clipping.** Fixed draw order: body → underwear → bottom → top → outer →
feet → head → face → accessory. Under opaque garments, hide body regions with a mask rather
than alpha-sorting the body (cheaper and avoids z-fighting). Long hair vs high collars, hats vs
hairstyles, and glasses vs face shape are the three highest-risk intersections; each gets an
explicit compatibility rule and a test case.

**Hair vs hats.** Either (a) the hat hides the hair mesh above a line, (b) the hairstyle
provides a "hat" variant, or (c) the hat is authored to fit over the hair volume. RECOMMENDATION:
(a) by default, (b) for long/bulky styles. This must be a per-item flag, not a guess at runtime.

### 3.4 Face, skin and hair

**Face shape and features.** One head mesh per body/sex, with:

- A small morph set for face shape (jaw width, cheek, chin, nose bridge, nose width, eye
  spacing, lip fullness) — **8–12 morphs**, not 52. Mobile memory is vertex-count × targets.
- Facial expressions as **morph targets** on the same head (smile, frown, surprise, anger,
  blink, wink, laugh, sad) — **8–12 expressions**, additive to the shape morphs.
- Eyes as separate meshes with a shared shader; eyebrows as geometry or texture (RECOMMENDATION:
  geometry, for semi-realistic close-ups).
- A beard/facial-hair option is **not** in the confirmed list. Adding it would be a new
  category and a new owner decision (S-16).

**Skin tone.** Do **not** ship one texture per tone. One shared skin albedo detail + a tint
ramp: a small set of tone values (RECOMMENDATION: 12–16) applied as a colour multiplier with a
melanin/redness map. This keeps memory flat and lets the tone apply to face, ears, hands and
any exposed skin consistently. Semi-realistic skin also needs a specular/roughness break-up
map; a flat tint reads as plastic.

**Hair.** Cards or shell strips, not strand simulation. Budget 3–6k triangles per style,
alpha-tested, with a tint mask so colour is a parameter (§2.1). Ten hairstyles at launch is
the cap's working set, not a hard catalog limit — the catalog may exceed 10, the player may own 10.

**Hair colour.** RECOMMENDATION (S-2): a free palette of 12–16 colours, not inventory items.
If hair colour were items, the 10-item cap would be spent on colours instead of hairstyles.

### 3.5 Animation, dances and emotes

**Rig.** One humanoid skeleton, shared across all bodies and sexes:
root, pelvis, 3 spine, neck, head, 2 clavicles, 2 upper arms, 2 forearms, 2 hands (+ fingers
optional), 2 thighs, 2 shins, 2 feet, 2 toes. Target **65–90 bones**; finger bones only if the
semi-realistic bar needs them (RECOMMENDATION: 3 bones per finger on LOD0 only, or no fingers
and baked hand poses — memory and animation cost decide).

**Clip set (minimum):**

| Group | Clips |
|---|---|
| Locomotion | idle, idle variation, walk, run, turn left/right |
| Waiting room | sit idle, sit variation, stand up, enter, leave |
| Social | wave, bow, clap, laugh, point, shrug, salute, think |
| Dance | at least 6 distinct dances at launch (content decision) |
| Final standing | victory, defeat, podium idle, rank reveal reaction |
| Shop | turn-around idle, pose loop, emote preview |
| Face | blink, smile, frown, surprise, anger, laugh (also usable as expressions) |

**Retargeting.** Author or source on the shared skeleton; Mixamo clips must be retargeted and
baked, then **visually corrected** — retargeted fingers, shoulders and feet are usually wrong
on the first pass.

**IP caution.** Do not reproduce a recognisable protected dance or a celebrity's signature
routine. Generic social/celebration motion only. This is a legal guardrail, not a style note.

**Emote playback rules:**

- One active emote per character; a new emote interrupts the previous one.
- Emotes are cosmetic and must not delay turns, ready state or match start.
- In waiting rooms, emotes play on the character in place; they do not move the character.
- Final Standing allows only the standing/podium set, not locomotion.

### 3.6 Content production pipeline

```
concept sheet ─► blockout ─► high-poly sculpt ─► retopo ─► UV ─► bake ─► textures
      │                                                            │
      └─► proportion profiles (short/medium/tall) ─► skinning ─► LODs ─► glTF export
                                                                      │
                                          validate (App. C) ◄─────────┘
                                                                      │
                                                    catalog row + asset bundle
```

**Every asset passes the same gate**, whether hand-made, MakeHuman-derived or AI-generated.
There is no "generated, therefore trusted" path.

### 3.7 Tripo AI: evaluation terms (CONFIRMED D6.17)

Tripo may be **evaluated** as a content-production tool. What that means concretely:

- **Scope of evaluation:** concept blockouts, base meshes, prop/accessory blockouts, texture
  starting points. **Not** the character runtime, not rigging, not animation, not integration.
- **Rights.** The free tier's output rights are **not** suitable for a commercial release.
  Commercial use needs a paid plan or an explicit licence review. **Any paid plan is a new
  recurring cost and requires owner approval (S-11).** Until then, Tripo output stays
  evaluation-only and must not ship.
- **Not production-ready by default.** AI meshes typically have non-manifold geometry, bad
  edge flow, no UVs, arbitrary scale, baked-in lighting, no rig, and no LODs. Each of those is
  a rejection reason at the gate (Appendix C), not a cleanup detail.
- **Topology.** Must be quad-dominant and animation-ready at deforming joints. A triangle soup
  that renders in a viewer will fail when skinned.
- **Materials.** Must be PBR metallic-roughness, no baked lighting, no unknown texture channels,
  no unbounded texture sizes.
- **Rigging.** Must skin to the shared skeleton and pass extreme-pose tests. AI output has no
  rig; rigging is manual work regardless of how the mesh was made.
- **Compatibility.** Must fit the six bodies and three height profiles (§3.2–3.3). A generated
  jacket for one body is not a garment system.
- **Optimisation.** Decimate to budget, generate LODs, compress textures, verify triangle and
  bone counts.
- **Provenance.** Every asset records its source and licence in the catalog metadata, so a
  rights question can be answered later.

**Evaluation exit criteria:** one accessory and one garment, produced with Tripo and taken
through the full gate, compared against the same items made by hand on hours, quality and
rights. If it does not clearly win, it is not adopted. No production dependency is created by
the evaluation.

### 3.8 What "semi-realistic, PUBG-comparable" means operationally

A style target is not a specification until it is measurable. Proposed measurable bars
(RECOMMENDATION — to be confirmed with art):

- **Silhouette:** readable at 25% screen height; the outfit is identifiable from the silhouette
  alone.
- **Materials:** at least three distinct material responses visible (skin, cloth, metal/leather);
  no flat unlit surfaces.
- **Fabric:** normal detail and seams at 1K–2K; no painted-on wrinkles as the only detail.
- **Faces:** eyes with catchlights and a defined lid; no decal eyes on a flat plane.
- **Hands:** at least separated fingers on LOD0, or a clearly authored glove/mitt shape.
- **Motion:** no foot sliding in idle; contact poses hold; cloth does not pass through the body
  in the idle/emote set.
- **Reference comparison:** a side-by-side sheet against the reference (not a copy) reviewed by
  the owner at the art-direction gate.

**Honesty note.** This is the largest art programme in the project. Six bodies × three heights,
two sexes of distinct clothing, faces, hair and a full animation set is a multi-hundred-asset
programme. It is not a two-week character pass, and the plan does not pretend otherwise.

### 3.9 Approved toolchain (owner permission, 2026-11-17)

The owner has approved **using the free tools below** for this feature. "Approved for use"
means the programmer/artist may install and use them without a further decision. It does
**not** approve any paid tier, subscription, credit pack or paid asset purchase — those remain
**S-11 / D6.16** decisions.

| Tool | Licence | Used for | Status |
|---|---|---|---|
| **Blender 5.3+** | GPL-2.0-or-later (applies to the tool, **not** to the assets it produces) | Modelling, sculpt, retopo, UV, rigging, animation, glTF export | **Approved** |
| **MPFB 2.x** (MakeHuman for Blender) | CC0 | Base-human generation, gender/weight/muscle/height macros, standard rigs | **Approved** |
| **MakeHuman** (standalone) | CC0 | Alternative base-human source | **Approved** |
| **Mixamo** | Adobe free licence — royalty-free in-project use; **no standalone redistribution** of the clips | Animation source, retargeted and corrected | **Approved**, verify terms per clip |
| **KTX-Software** | Apache-2.0 | Texture compression (KTX2 / ASTC) | **Approved** |
| **gltfpack / meshoptimizer** | MIT | Mesh compression and optimisation | **Approved** |
| **GIMP / Krita** | GPL | Texture painting and cleanup | **Approved** |
| **RenderDoc** | Apache-2.0 | GPU profiling on device | **Approved** |
| **Filament** | Apache-2.0 | Android renderer at runtime (not a content tool) | **Approved for evaluation**; adoption still needs T-2 |
| **Tripo AI** | Free-tier output rights unsuitable for commercial release | Content-production evaluation only | **Evaluation only** (S-11); not production |
| Any paid tool, plan, credit pack or asset marketplace | — | — | **Not approved** — needs an explicit owner decision |

**Rules that come with this permission:**

1. **Free only.** No paid tier may be activated, and no card may be entered, without a separate
   owner decision. The $0 posture (D6.16) is unchanged.
2. **GPL tools do not contaminate the assets.** Using Blender, GIMP or Krita to produce a model
   or texture does not make that output GPL. The assets' own licence is recorded separately.
3. **Licence provenance is mandatory.** Every asset records its tool and licence in the catalog
   metadata (gate C13). "I forgot where it came from" is a rejection.
4. **Mixamo limits.** Clips may be used inside the game; they may not be redistributed as
   standalone animation files, and no recognisable protected routine may be reproduced (§3.5).
5. **No binaries in the repo.** Tool installers, asset packs, `.blend` working files and
   generated caches live outside version control. The repository keeps plans, manifests and
   small reference sheets only.
6. **This does not add an app dependency.** Blender/MakeHuman are offline authoring tools.
   Filament remains a **proposed** runtime dependency pending T-2 and a build decision; nothing
   in this section authorises a Gradle change.
7. **Generated is not approved.** Output from any of these tools, including Tripo, still has to
   pass Appendix C before it enters the catalog.

**Workstation state, 2026-11-17 (not repository content):** Blender 5.3.0 and the MPFB extension
are installed on the owner's workstation, and a local art workspace outside the repository holds
a first rigged reference body. That is a pipeline smoke test, not a shipping asset and not a code
change.

**T-1 spike, first measured results (male archetype only, 2026-11-17):**

| Check | Result | Reading |
|---|---|---|
| Height macro range | 1.392 m → 2.449 m across the macro's full 0–1 range | Usable; the three targets sit in a narrow band (v ≈ 0.35 / 0.50 / 0.59) |
| Does height change proportions? | Leg ratio `crotch/height` 0.506 → 0.534 → 0.559; `knee/height` 0.325 → 0.290 → 0.272 | **No.** The macro is a proportion morph, not a uniform scale — which is what D6.3 requires |
| Head size across heights | Head bone 0.139 → 0.154 → 0.192 m over the full range | Head **does** grow, but far less than body height. Across the 1.645–1.867 m test band the head still grows **~8 %**; a corrective head/hand/foot scale is still needed (option B/E) |
| Topology across heights | 13,380 verts at all three targets | Identical topology and vertex order → one skeleton, shared skinning |
| Rig fit | Rig top 1.652 / 1.754 / 1.873 vs mesh top 1.645 / 1.747 / 1.867 | Fits at all three heights |
| Skinning | Every vertex's deform weights sum to 1.0; max **8** influences | Sum is correct; 8 influences exceeds the 4 that a mobile shader reads, so the exporter must trim and renormalise |
| Skeleton size | **137 bones**, 113 of them carrying weights | Above the classic 128-joint mobile limit — **must be pruned before production** |
| Uncompressed export | 1.9 MB GLB, 21,833 positions, no material, no compression | Too heavy for a naked body; needs helper removal, bone pruning and gltfpack/KTX |

**Known pipeline defect found and fixed:** MPFB strips the `joint-*` vertex groups that its own
rig-fitting reads when a human is created with `detailed_helpers=False`. The body must be created
with the **default helper groups**, rigged, and only **then** stripped for export. This is recorded
because it silently produces a rig placed at default positions — it looks like a rig, and it
deforms, but every joint is in the wrong place.

**Game-ready cleanup, measured after the spike (male archetype only, 2026-11-17):**

| Step | Before | After |
|---|---|---|
| Helper geometry | 19,158 verts / 36,972 tris | **13,380 verts / 26,756 tris** (5,778 helper verts deleted) |
| Skeleton | 137 bones, 113 weighted | **59 bones** |
| Influences per vertex | up to 8 | **4**, every vertex sums to exactly 1.0 |
| Vertex groups | 265 (many non-deform) | **59**, all bone-matching |
| Raw GLB | 1.9 MB, 21,833 positions | **1.27 MB**, 14,517 positions |
| gltfpack `-cc` GLB | — | **0.21 MB** (13,380 positions) |

**Bone budget used (59):** root, pelvis L/R, spine01–spine05, neck01–neck03, head, jaw,
clavicle L/R, shoulder01 L/R, upperarm01–02 L/R, lowerarm01–02 L/R, wrist L/R,
upperleg01–02 L/R, lowerleg01–02 L/R, foot L/R, toe1-1 L/R = **39 core bones**, plus **two bones
per finger** (`finger1-5-1/2`) = **20**, giving 59. Everything else was removed and its weights
**transferred to the nearest kept ancestor** — not deleted, which would have collapsed those
vertices to the origin.
Removed: 24 weightless face bones, the full tongue chain (9), the remaining face-muscle bones, both
breast bones, and finger segments 3 + metacarpals.

**Renderer compatibility checked:** the compressed file *requires* `KHR_mesh_quantization` and
`EXT_meshopt_compression`. Filament's own published extension list names **both**, so the compressed
form is valid for the proposed renderer. Dropping quantization (`-noq`) raises the file from
0.21 MB to 0.61 MB — a 3× cost, so quantization stays on unless a device test fails.

**Honest limits of this result:** the reference body is still naked (no material, no texture, no
eyes, no hair), the triangles are all LOD0, and all of it is **one** archetype at **three** heights.
It proves the pipeline, not the art programme.

**Look-dev pass, measured findings (male/medium, 2026-11-17):** these are pipeline facts, not a
quality verdict.

| Finding | Evidence | Consequence |
|---|---|---|
| MPFB ships no skin, eye, or hair assets | `data/skins`, `data/eyes`, `data/hair` do not exist and the extension has no asset downloader | Look-dev cannot lean on ready-made assets; the v2 skin is the only free skin path |
| The v2 skin is fully procedural | `mpfb.create_v2_skin` builds `MpfbSkinMasterColor` → `MpfbBody` / `Face` / `Ears` / `Lips` / `Nails` groups | No texture files; colour is driven by group inputs — controllable, but it is a stylised skin, not a scanned one |
| Colour needs the override, not just the colour input | Setting `SkinColor` alone left the body at the default diffuse colour; `SkinOverride=1.0` (and the matching `*Override` inputs) is required | Recorded so the next artist does not repeat it |
| MPFB has no eye geometry and no eye shader | No eyeball operator; `MpfbEyeConstants` is not instantiated in the v2 skin | Eyes must be a separate mesh (sphere + procedural iris) or an external asset |
| A leftover pose silently breaks look-dev | `m_medium_game.blend` carried a non-identity pose on 5 bones, including a ~10° `spine02` twist; static eye meshes did not follow it | Clear the pose before any look-dev or comparison render. The exported rest-pose skin was not affected |
| Blender particle hair is not directly usable at this scale | `hair_length=0.026` produced **0.40 m** strands because `normal_factor` acts as an initial velocity; a fresh system still measured **0.05–0.11 m** | Particle hair rejected for V1; hair must be mesh cards or hair curves with explicit point positions |
| Brows, lashes, and hair are not in the body or the skin | No brow geometry and no brow mask in the procedural skin | These are separate assets. They are the main gap between "mannequin" and "character", and they are not covered by the free body toolchain |

**Look-dev hair iterations v6→v9 (2026-11-17, male/medium):** pipeline facts, measured.

| Finding | Evidence | Consequence |
|---|---|---|
| Normalized-random root sampling clumps at face centroids | v7: 6,068 curves but bald patches near the hairline | Sample triangle fans with uniform barycentric coords; v9 covers the same scalp with 11,179 curves and no bare patches |
| A flat global "comb-back" flow vector sends forehead strands into the scalp | v8: roots sank below the surface; front scalp rendered bald with root dots only | Do not comb with one global vector; either normal-dominant short crops, or a real flow map / guide curves authored per style |
| Normal-dominant short crop reads best for this pipeline | v9: 2.0–3.3 cm strands, slight back tilt, 0.00018 m root radius | Crew-cut style is the safest free-pipeline baseline; anything longer/flowed needs guide-curve grooming |
| Skin is "stylized mannequin with pores", not semi-realistic final | v2 procedural skin under Cycles; light-beige diffuse, pore speckle from procedural noise, forehead oily highlight | Semi-realistic quality needs authored shader work (SSS tuning, pore/normal maps, melanin gradient) — not reachable by parameter nudging alone |
| Eyes read acceptably at portrait range | Separate sphere + procedural iris (amber) + painted upper lid from mesh | A true eye shader (refraction, tear line, caruncle) is still missing; iris texture would out-class the procedural one |
| Brows remain painted arcs | `Brow.L/R` beveled curves, not hair | Brows/lashes need hair-card or strand authoring like the hairline, not arcs |
| Look-dev curves are not game-ready | Curves unrigged, unskinned, ~10k count | Game hair must be mesh cards or rigged/guide curves baked for mobile; count is for renders only |

**Look-dev closeout directive:** `docs/design/2026-11-17-character-lookdev-closeout.md` — design-lead
working directive (freeze the parameter-nudge loop; A-1 Anny gate before material authoring; clean-GLB
re-export done 2026-11-17). Not an owner ruling; **OWNER-GATE** items need the owner's explicit sign-off.



### 3.10 Open-source evaluation shortlist (2026-11-17)

A GitHub review of free/open-source projects that could raise quality is recorded in
`docs/research/2026-11-17-open-source-character-toolchain.md`. **Nothing in this table is adopted
yet**; each row is a **RECOMMENDATION** that needs its own spike (A-1…A-5) and, where the licence
is not already covered by D6.20, an owner confirmation.

| Candidate | Layer | Licence (from repo) | Why it is interesting | Status |
|---|---|---|---|---|
| **Anny** (`naver/anny`) | Body generation | Apache-2.0 code; CC0 data; **SMPL-X topology is non-commercial** | Generates 18 bodies with identical topology/vertex order — exactly what height + morph fitting needs | **ADOPTED 2026-11-17** as the roster base family — see `docs/decisions/2026-11-17-anny-adopted-roster-base.md`; Android perf + clothing fitting are open gates before shipping |
| **MakeClothes** | Garment authoring | MIT | Clothes authored and weighted against the MakeHuman-derived topology | **Evaluate (A-2)** |
| **GameRig** | Rigging | GPL-2.0 | Game-shaped rigs/metarigs on top of Rigify | **Evaluate (A-2)** |
| **FreeMoCap / BlendArMocap** | Animation | AGPL-3.0 / GPL-3.0 | Free mocap for dances/emotes instead of a paid stage | **Evaluate (A-3)**; AGPL is a tool obligation, not an asset obligation |
| **glTF-Blender-IO / glTF-Validator / gltf-transform / gltfpack / KTX-Software** | Asset QA | Apache-2.0 / Apache-2.0 / MIT / MIT / Apache-2.0 | Automated gate: validate, optimise, compress, texture | **Recommend adoption** in the offline pipeline (no app dependency) |
| **SceneView** | Runtime | Apache-2.0 | Compose wrapper over Filament; may cut integration cost | **Fallback for T-2**, not the default |
| **SMPL / SMPL-X / Meshcapade** | Body | Non-commercial | — | **Rejected**: licence incompatible with a commercial game |
| **AI virtual try-on repos** | Garment | Mixed / research | — | **Rejected**: research grade, no production rig, licence traps |
| **HumGen3D** | Body | GPL-3.0 code, **paid assets** | — | **Rejected**: not a free path |

**Rules for this shortlist:**

1. A spike decides; a star count decides nothing.
2. No candidate may introduce a paid asset pack, a paid tier or a non-commercial asset into the
   shipping chain.
3. Every output still passes Appendix C. A parametric generator does not author the six
   semi-realistic sculpts — it only makes the 18 configurations consistent.
4. The licence of each **asset** is recorded (C13), separately from the licence of the tool.
5. Anny's trained-weights licence is **not** separately stated in its repository; treat it as an
   open legal question until confirmed in writing.

---

## 4. Runtime rendering on Android

### 4.1 Renderer (RECOMMENDATION — S-8)

| Candidate | Licence | Fit | Notes |
|---|---|---|---|
| **Filament** | Apache-2.0 | **Recommended** | glTF 2.0, PBR, skeletal animation, morph targets, Android native, Vulkan/GLES backends. Mature, used in production. Adds native `.so` per ABI. |
| SceneView | Apache-2.0 | Viable wrapper | Kotlin/Compose wrapper over Filament; less control, another layer to debug. |
| Custom OpenGL ES | — | Rejected | Would re-implement skinning, PBR, morphs and glTF parsing. Not a sane V1. |
| Unity as a library | Proprietary + runtime fee risk | Rejected | Contradicts the native Compose architecture, adds a second engine and a licensing/cost surface. |
| Godot embedded | MIT | Rejected | Not a supported embedding path for this app; duplicates the engine. |

**RECOMMENDATION:** **Filament**, with a thin in-house composition layer for customization.
The dependency is **not** added by this plan. Adoption requires a spike (§10, P0) that proves
on a real mid-tier device: GLES backend, glTF with morph targets and skinning, texture
compression, and a stable frame time with four characters in one scene.

**Flag:** Filament is a native library. It changes the APK size, the ABI split story and the
build. That is a build-system decision, not just a rendering decision, and it must be taken
with the dependency policy in view.

**Fallback if Filament is rejected:** SceneView (smaller integration surface) or a 2D
fallback for the lowest device tier — but a 2D fallback contradicts D6.7 on those devices and
would need an owner decision. Do not ship a silent downgrade.

### 4.2 Scene composition

The character is **one composable surface**, reused by six screens:

```
CharacterSurface(
  appearance,        // body, height, skin, face params, hair, equipped items
  animation,         // clip id + loop/once + speed
  camera,            // orbit/zoom/framing preset
  lighting,          // preset (lobby / room / shop / podium)
  interactive,       // rotate/zoom enabled
  overlayState       // loading / error / fallback
)
```

**Rules:**

- One renderer instance per visible surface; do not create a second Filament engine per screen.
- Rendering pauses when the surface is not visible (`onPause`/lifecycle-aware). A hidden Lobby
  must not burn GPU behind a match.
- The active match **never** hosts a 3D surface (D6.10). That is the single biggest performance
  guarantee in this plan.
- A shared asset cache (mesh + texture + animation) is owned by the renderer layer, not by each
  screen. Two screens showing the same outfit must share GPU resources.

### 4.3 The appearance document

The single source of truth for "what the character looks like". It is small, versioned and
diffable:

```jsonc
{
  "v": 1,
  "body": "f_medium",          // one of 6
  "height": "tall",            // short | medium | tall
  "skin": 7,                   // tone index
  "face": {                    // shape morph weights, 0..1
    "jawWidth": 0.4, "cheek": 0.6, "chin": 0.3,
    "noseBridge": 0.5, "noseWidth": 0.5,
    "eyeSpacing": 0.5, "lipFullness": 0.5
  },
  "hair": { "itemId": "hair-...", "color": 3 },
  "equipped": {
    "head": "hat-...", "face": "glasses-...",
    "top": "top-...", "outer": null, "bottom": "bottom-...",
    "feet": "shoe-...", "accessory": ["acc-..."]
  },
  "expression": "neutral",
  "emote": "emote-..."
}
```

**Rules:**

- The server validates every `itemId` against the player's inventory and the item's sex/body fit.
  A client that sends an unowned item is refused, not "corrected".
- Appearance is a **composition**, not a baked model. Nothing is generated per player except the
  2D avatar (§5).
- The document is the input to the 2D avatar renderer, so the avatar and the 3D character cannot
  disagree by construction.

### 4.4 The interactive Shop preview (D6.9)

**Required interactions:**

| Interaction | Behaviour |
|---|---|
| Rotate | Horizontal drag orbits the character; vertical drag is clamped (no upside-down view) |
| Zoom | Pinch or slider; clamped between a bust framing and a full-body framing |
| Try a hairstyle | Swap the hair mesh and colour live; the rest of the outfit stays |
| Try clothing | Swap the item in its slot live; outer layers re-evaluate (a jacket over the current top) |
| Try shoes/accessories | Swap in place; camera may auto-frame the feet for shoes |
| Complete outfit | The preview always renders the **current combination**, not the item in isolation |
| Preview a dance/emote | Play the clip on the preview character, with a stop control |
| Compare | Optional (RECOMMENDATION): hold to show the currently equipped item |
| Reset | Return to the saved appearance |

**Rules that prevent the obvious bugs:**

- **Try-on is not ownership.** Preview state is local and ephemeral; leaving the Shop discards it.
  "Save" writes the appearance only for owned items.
- **Unowned assets are present.** The catalog ships install-time (§8.2), so trying an unowned
  item needs no download and works offline.
- **Buy from preview.** The purchase sheet shows the item, the price, and the resulting outfit.
  The capacity check runs before the payment sheet.
- **One renderer, one scene.** The preview swaps meshes on the same skeleton; it does not rebuild
  the character from scratch on every tap.
- **Performance guard.** Swapping a mesh is a GPU upload; rapid tapping must be debounced and
  the previous mesh released. A leak here is a crash on a 3 GB device.

### 4.5 The six 3D surfaces

#### 4.5.1 Main Lobby (S05)

- One character, idle or a selected emote, in a stage area of the lobby.
- **CONFLICT:** S05 is approved and closed, and the approved artboard has no character. This
  plan does not reopen it. **X-3** in the decision record must be answered before implementation.
- **Frame constraint:** the approved canvas is 932×430 landscape. A full-body character at
  that height is roughly 380 dp tall — viable, but it competes with the lobby cards. The
  likely answer is a **three-quarter framing** in the Lobby and a **full-body framing** in the
  Shop, Room and Profile. This is a design decision for the reopened artboard, not something
  engineering can settle.

#### 4.5.2 Room Waiting Room (S08)

- Up to four characters, one per seat, each with its own appearance and emote.
- The seat is a scene anchor; the character must not float or clip the furniture at any of the
  three heights.
- Emotes play in place; the ready state is a UI overlay, not an animation dependency.
- **Performance:** four skinned characters is the heaviest non-Shop scene. Budget §8.5.

#### 4.5.3 Ranked Waiting Room

- **CONFLICT:** Ranked is deferred out of V1 (2026-11-13). See **X-1**.
- **RECOMMENDATION:** build the waiting-room surface as **one component** parameterised by mode.
  The Room Waiting Room exercises it in V1; the Ranked Waiting Room inherits it when Ranked
  returns. This satisfies the architecture requirement without reversing the Ranked ruling.
- If the owner instead reverses the deferral, the Ranked Waiting Room becomes a V1 screen with
  its own artboard, and the Ranked programme returns to scope — a much larger decision than
  a surface reuse.

#### 4.5.4 Final Standing (S24)

- Four characters on a podium or ranked row, with victory/defeat/podium clips.
- Players who left still appear (their appearance was captured at match start) — an
  **ASSUMPTION** that must be validated against the settlement data available at that point.
- Ranking order comes from the server result, not from the client's animation.
- Final Standing is a 3D surface, not a 2D avatar surface, even though it follows a match.

#### 4.5.5 Shop

- One preview character plus the catalog UI. See §4.4.
- The Shop is the only surface where the player can see unowned items on their own body.

#### 4.5.6 Player Profile (S03)

- One character, full body or three-quarter, with the name and the character's identity.
- **Supersedes C6's "name + avatar only" avatar clause.** The nine career stats remain
  deferred; Profile does not silently gain them.
- Profile editing (S75) is a separate open story. This plan does not design the editing flow;
  it requires that a saved appearance is reflected in Profile.

#### 4.5.7 Explicitly not 3D

| Surface | Shows | Reason |
|---|---|---|
| Active match (bidding, table, trick) | 2D avatar | D6.10; performance and readability during play |
| Friends list | 2D avatar | D6.10; list density |
| Leaderboard | 2D avatar | D6.10; list density and server cost |

The 2D avatar is not an initials chip. It is a rendered portrait of the 3D character (§5).

### 4.6 Rendering budgets (RECOMMENDATION — must be measured)

| Item | Budget | Notes |
|---|---|---|
| Hero character LOD0 | 25–45k triangles | One visible character (Lobby, Profile, Shop) |
| LOD1 | 10–15k | Waiting rooms at distance |
| LOD2 | 3–5k | Four-up scenes on low tier |
| Bones | 65–90 | Fingers only if the bar requires them |
| Morph targets per mesh | ≤ 12 (head), ≤ 4 (garment) | Every target costs vertex memory |
| Materials per outfit | ≤ 6 | Fewer draw calls on low tier |
| Texture size | 1K body/garment, 2K face/hero | ASTC compressed |
| Frame time (4 characters) | ≤ 16.6 ms on the reference device | 60 fps target; 30 fps floor |
| APK/asset growth | See §8.2 | Install-time packs |

**Device tiers.** Define at least two: a **reference device** (the one the owner tests on) and a
**minimum device** (a real low-end API 26 phone with 2–3 GB RAM). "Runs on the emulator" is not
evidence. Every budget above is verified on both, or it is not verified.

### 4.7 Loading and caching

- Character assets load **once per session** into the shared cache; screens reuse them.
- First launch after an update may pay a one-time shader compile cost. Filament supports
  material variants; pre-warm the character materials at app start, not on first Lobby entry.
- A loading state is required on every 3D surface: skeleton/silhouette → assets ready.
- A failure state is required: "Character unavailable" with a retry, never a blank rectangle
  and never a crash.

---

## 5. The 2D avatar pipeline (D6.10, D6.11)

### 5.1 What it is

A head-and-shoulders portrait rendered **from the same appearance document** as the 3D
character, so the two cannot drift. It is shown in the active match, the Friends list and the
Leaderboard.

### 5.2 Generation options

| Option | How | Cost | Verdict |
|---|---|---|---|
| A. Client render + upload at save | Offscreen render on the device, upload WebP to R2 via the Worker | $0 marginal (R2 free tier) | **Recommended** |
| B. Server-side render | A Worker/container renders and stores | Needs a GPU/container service → recurring cost | Rejected under the $0 rule |
| C. Render on demand from the appearance doc | Every viewer renders every avatar locally | No storage, but a Leaderboard of 50 players = 50 renders | Rejected for lists |
| D. Reuse the initials chip | Cheapest | Contradicts D6.11 ("generated from the 3D appearance") | Rejected |

**RECOMMENDATION: A.** The client already has the character loaded when the player saves; a
single offscreen 512×512 render is cheap and produces a stable image. R2's free tier covers
storage and egress for a very large player count at ~40–60 KB per avatar.

### 5.3 Process

```
save appearance
   │
   ├─► write appearance (version N) ──────────────► server validates + stores
   │
   └─► offscreen render 512×512 (fixed camera, fixed key/fill, neutral expression)
          │
          ├─► encode WebP q80 (~40–60 KB)
          └─► PUT /me/avatar?v=N (image/webp, ≤ 256 KB)
                 │
                 ├─ ok ─► R2: avatars/{uid}.webp ; DB: avatar_version = N
                 └─ fail ─► retry with backoff (app foreground only);
                            appearance still saved; avatar marked stale
```

**Rules:**

- **Monotonic version.** An upload with `v < avatar_version` is rejected (`409 STALE`). This
  prevents a slow upload from overwriting a newer look.
- **At most one object per player.** `avatars/{uid}.webp` is overwritten; the version query
  string busts caches. No unbounded storage growth.
- **Deterministic framing.** The avatar camera and lighting are fixed constants, versioned with
  the avatar format. If they change, bump `avatarVersion` and re-render lazily.
- **Fallback.** If no avatar exists (new player, failed upload), the client renders a neutral
  placeholder from `body` + `skin` + a default outfit. **Never** fall back to initials; a
  silhouette is better than a UID fragment.
- **Stale tolerance.** The Leaderboard may show an avatar one version behind. That is acceptable
  and is not a correctness bug.
- **Offline.** Saving offline updates the local appearance and queues the upload. The local
  avatar updates immediately; the server catches up.

### 5.4 Serving

- `GET /avatars/{uid}.webp?v=N` → Worker → R2, with `Cache-Control: public, max-age=31536000,
  immutable`. The immutable cache is safe because `v` changes with the image.
- The game requests a small size (128–256 px) rather than the 512 px source, or the client
  downsamples once and caches it.
- **Privacy:** an avatar is player-generated and public to other players. It must not contain
  real photos unless the player uploads one — and upload of arbitrary images is **not** in
  scope. RECOMMENDATION: the endpoint accepts only an image produced by the client's own
  renderer (enforced by size/format and rate limits, not by cryptographic proof). That is a
  **moderation risk**, recorded as **OPEN — S-17**: either accept the risk with a report path,
  or restrict avatars to server-side-composited parts.
- **Rate limit:** N uploads per hour per uid (RECOMMENDATION: 10) to stop storage abuse.

### 5.5 Where the avatar appears

| Surface | Size | Source |
|---|---|---|
| Active match (seat/avatar chip) | 40–64 dp | Cached avatar |
| Friends list | 40–48 dp | Cached avatar |
| Leaderboard | 32–48 dp | Cached avatar, may be one version stale |
| Lobby / Profile / Shop | not used | 3D character |

---

## 6. Backend authority

### 6.1 Why the client cannot own this

The Shop moves real money, a capped inventory and a currency payout. A client-writable
inventory (the Firestore design) cannot enforce the cap, cannot prevent a fabricated purchase
and cannot survive a refund. The authority must be server-side.

**Constraint:** the approved runtime is **Cloudflare Workers + Durable Objects + D1 on the
Free plan** (O-06, 2026-10-30). **There is no Blaze, no Firebase Functions, no paid service.**
The design below stays inside that envelope.

**Conflict:** the 2026-11-09 ruling pauses backend work ("do not touch PR #199, RP balance,
seed and D1"). This plan does not un-pause it. **X-2** must be answered before any of §6 is built.

### 6.2 Data model (PROPOSAL — no schema applied)

Design sketch only. Names may change; nothing here is migrated, and `FirestoreSchema.md`
remains the description of the existing Firestore data, not of this.

```sql
-- Catalog: authored and published by the owner/admin, read by clients.
CREATE TABLE cosmetic_catalog (
  item_id              TEXT PRIMARY KEY,
  category             TEXT NOT NULL,        -- hair|headwear|eyewear|top|outer|bottom|footwear|accessory|dance|emote
  sex                  TEXT NOT NULL,        -- male|female|unisex
  fit_bodies           TEXT NOT NULL,        -- csv: m_slim,... (or 'all_male'/'all_female')
  fit_heights          TEXT NOT NULL,
  name_key             TEXT NOT NULL,        -- i18n key (ar/en)
  description_key      TEXT,
  rarity               TEXT,
  acquisition          TEXT NOT NULL,        -- free|coins|real_money|achievement|season
  price_coins          INTEGER,
  price_sku            TEXT,                 -- Play product id, null unless real_money
  reference_value_coins INTEGER NOT NULL,    -- never null; resale basis
  asset_bundle         TEXT NOT NULL,
  active               INTEGER NOT NULL DEFAULT 1,
  available_from       INTEGER,
  available_until      INTEGER,
  retired_at           INTEGER
);

-- Ownership. One row per owned item.
CREATE TABLE player_inventory (
  uid                  TEXT NOT NULL,
  item_id              TEXT NOT NULL,
  acquired_at          INTEGER NOT NULL,
  source               TEXT NOT NULL,        -- free|coins|real_money|achievement|season
  reference_snapshot   INTEGER NOT NULL,     -- value at acquisition; resale uses this
  resale_state         TEXT NOT NULL DEFAULT 'held',  -- held|resold|revoked
  purchase_token       TEXT,
  PRIMARY KEY (uid, item_id)
);

-- Appearance: one row per player.
CREATE TABLE player_appearance (
  uid                  TEXT PRIMARY KEY,
  appearance_json      TEXT NOT NULL,
  version              INTEGER NOT NULL,
  avatar_version       INTEGER NOT NULL DEFAULT 0,
  updated_at           INTEGER NOT NULL
);

CREATE TABLE player_outfits (
  uid                  TEXT NOT NULL,
  slot                 INTEGER NOT NULL CHECK (slot BETWEEN 1 AND 10),
  name                 TEXT,
  outfit_json          TEXT NOT NULL,
  updated_at           INTEGER NOT NULL,
  PRIMARY KEY (uid, slot)
);

-- Play receipts: the only proof a real-money grant is legitimate.
CREATE TABLE purchase_receipts (
  purchase_token       TEXT PRIMARY KEY,
  uid                  TEXT NOT NULL,
  sku                  TEXT NOT NULL,
  state                TEXT NOT NULL,        -- pending|granted|voided|refunded
  verified_at          INTEGER,
  acknowledged_at      INTEGER,
  raw_json             TEXT
);

-- Append-only currency ledger. Balance is derived; never trusted from the client.
CREATE TABLE wallet_ledger (
  entry_id             TEXT PRIMARY KEY,
  uid                  TEXT NOT NULL,
  delta_coins          INTEGER NOT NULL,
  reason               TEXT NOT NULL,        -- purchase|resale|reward|admin
  ref_id               TEXT,
  created_at           INTEGER NOT NULL
);

CREATE TABLE resale_ledger (
  resale_id            TEXT PRIMARY KEY,
  uid                  TEXT NOT NULL,
  item_id              TEXT NOT NULL,
  paid_coins           INTEGER NOT NULL,
  created_at           INTEGER NOT NULL,
  idempotency_key      TEXT NOT NULL UNIQUE
);

-- Rewards that cannot be granted because the category is full.
CREATE TABLE grant_inbox (
  inbox_id             TEXT PRIMARY KEY,
  uid                  TEXT NOT NULL,
  item_id              TEXT NOT NULL,
  source               TEXT NOT NULL,
  reason               TEXT,
  created_at           INTEGER NOT NULL,
  claimed_at           INTEGER,
  expires_at           INTEGER
);
```

**Notes on the sketch:**

- `reference_value_coins` is `NOT NULL` — that is how "every resellable item has a reference
  value" is enforced structurally.
- `reference_snapshot` is on the inventory row, not read from the catalog at resale time, so a
  later price change cannot be exploited (§2.7.4).
- No `count` column on inventory; the cap is `COUNT(*) WHERE uid=? AND category=?`, evaluated
  in the same transaction as the grant.
- **Storage estimate:** a player with 10×10 items = 100 rows. 100k players = 10M rows. The D1
  free tier's row limits and the 80-match/day capacity model are unaffected (this is not
  per-match data), but the **read/write** budget must be checked in a spike (T-4) before
  claiming $0 at scale.

### 6.3 Authority split

| Concern | Authority | Why |
|---|---|---|
| Catalog content | Worker/D1 (admin-published) | Must be identical for every client and enforce retirement |
| Ownership | Worker/D1 | Client-writable inventory is not enforceable |
| Coin balance | Worker/D1 (append-only ledger) | Client balance is a display value |
| Purchase verification | Worker → Google Play Developer API | The only truth for a real-money grant |
| Cap enforcement | Worker, inside the grant transaction | A pre-check alone races |
| Resale | Worker, idempotent | Money-adjacent, must be replay-safe |
| Appearance | Worker validates item ownership; client renders | Validation is authority, rendering is presentation |
| Outfits | Worker validates item ownership; client composes | Same |
| 2D avatar | Client renders; Worker stores + versions | Rendering is presentation; versioning is authority |
| Match/gameplay | Already server-authoritative per existing plan | Not changed here |

### 6.4 Real-money purchase flow

```
[client]  capacity pre-check  ──► 409 CATEGORY_FULL (stop, show clear-space)
    │ 200
    ▼
[client]  launchBillingFlow(sku)  ──► Play purchase sheet
    │ purchaseToken
    ▼
[client]  POST /shop/purchase/verify {purchaseToken, sku}
    │
    ▼
[Worker]  1. idempotency: token already granted? return the same result
          2. Google Play Developer API: purchases.products.get(package, sku, token)
          3. state must be PURCHASED (or PENDING for deferred payment)
          4. sku must match the catalog row and be active
          5. capacity check inside the grant transaction
          6. insert receipt (state=granted), insert inventory row, ledger entry
          7. acknowledge the purchase (must happen within 3 days)
    │
    ▼
[client]  200 {inventory, balance}  ──► UI updates; Play sheet closes
```

**Non-negotiable rules:**

- **Never grant before verification.** The client's word is not evidence.
- **Never charge without a capacity check.** The check runs before the Play sheet; a second
  check runs inside the grant transaction. If the second fails (rare race), the purchase is
  refunded/voided through Play support and the player is told — not silently kept.
- **Acknowledge or refund.** An unacknowledged purchase is automatically refunded by Play
  after 3 days. The Worker must acknowledge after a successful grant.
- **Pending purchases.** Deferred payment methods report `PENDING`. Do not grant on `PENDING`;
  grant on the later verification, and show "pending" in the UI.
- **Replay.** The same `purchaseToken` twice returns the original result, never a second item.
- **Refunds and voids.** `Voided Purchases` polling (30-day window) revokes the item and writes
  a ledger adjustment. See S-5 for the "already resold" case.
- **Server time only.** Seasonal windows and receipt times use server time, never the device clock.

**Library note (does not change the plan):** Play Billing 9.x is the current major line. The
project's Kotlin is 1.9.25; the `billing-ktx` artifact's metadata may be too new. The Java
artifact (`com.android.billingclient:billing`) is the safer first attempt. **No dependency is
added by this plan** — this is a note for the implementation spike.

### 6.5 Grant paths other than real money

| Path | Endpoint | Notes |
|---|---|---|
| Free claim | `POST /shop/claim {itemId}` | 0 price; cap applies; one claim per item per uid |
| Achievement / gameplay | Server-side milestone evaluation → `grant_inbox` or direct grant | The client never asserts "I earned it" |
| Seasonal | Same as achievement, with `available_from/until` enforced | Window from server time |
| Support / migration | Admin tool only, audited | Still cap-checked |

**Free items at first launch:** if the game grants a starter set, it is a one-time migration
with a `grant_id` so it cannot be replayed on reinstall. Starter items count against the cap.

### 6.6 API surface (PROPOSAL)

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/shop/catalog` | any authenticated | Active catalog, ETag-cached |
| GET | `/shop/capacity` | player | Per-category owned/limit |
| POST | `/shop/claim` | player | Free claim |
| POST | `/shop/purchase/verify` | player | Verify + grant a Play purchase |
| POST | `/me/resale` | player | Sell an item back |
| GET | `/me/inventory` | player | Owned items + equipped + outfits |
| PUT | `/me/appearance` | player | Save appearance (validated) |
| PUT | `/me/outfits/{slot}` | player | Save one outfit |
| GET | `/me/inbox` | player | Pending grants |
| POST | `/me/inbox/{id}/claim` | player | Claim after clearing space |
| PUT | `/me/avatar?v=N` | player | Upload 2D avatar |
| GET | `/avatars/{uid}.webp?v=N` | public | Serve avatar |
| GET | `/players/{uid}/appearance` | player | Waiting-room sync, leaderboard identity |

**Validation rules on every write:**

- `uid` comes from the verified Firebase token (existing auth), never from the body.
- `itemId` must exist, be active, and be sex/body-compatible.
- Uniqueness: one inventory row per `(uid, itemId)`.
- Cap: counted in the same transaction; `409` with the category.
- Idempotency key required on resale and purchase.
- Rate limits per uid on avatar upload and on writes.

### 6.7 Security notes

- **Token verification.** The Worker must verify the Firebase ID token. The current Worker is
  local-only and undeployed; a live verifier is a prerequisite (existing O-06/Stage 0 work, not
  new scope).
- **No service-account key in the client.** Play verification credentials live in Worker secrets.
- **Receipt storage.** `raw_json` may contain purchase metadata; keep it server-side.
- **PII.** The Shop stores no address, phone or payment data. Play handles payment.
- **Abuse.** The largest residual risks are avatar uploads (S-17) and refund-after-resale (S-5).

---

## 7. Multiplayer appearance synchronisation

**Where appearance must cross the network:** Room Waiting Room (4 players), Ranked Waiting Room
(when Ranked returns), Final Standing (4 players), and any future social surface. **Not** during
the active match — the match shows 2D avatars, which come from the avatar endpoint.

**Payload.** Do not send the full appearance JSON per frame or per tick. Send:

- `appearanceVersion` (integer)
- a compact binary/JSON blob (~48–96 bytes): body enum (3 bits), height (2), skin (4), hair id
  (16), hair colour (4), 8 slot ids (16 each), 8 tint/material variants if needed, expression (4).
- The blob is sent when a player joins a room, when they save an appearance, and on reconnect.

**Server role.** The Durable Object stores each seat's `appearanceVersion` + blob and includes it
in the room state. A player cannot forge another player's appearance: the blob is written only
by that player's own authenticated session.

**Client role.** On receiving a blob it does not have, the client resolves item IDs from the
**local install-time catalog** (no network fetch) and composes the character. If an item ID is
unknown (older client, newer item), render a neutral placeholder for that slot and log — never
crash, never block the room.

**Version skew.** A client that does not know a new item must still be able to play. This is
why the catalog is server-described and the meshes are install-time: the ID resolves, or it
falls back gracefully. **Do not** require a client update to join a room.

**Emotes in waiting rooms.** Emote events are transient messages (who, which clip, start time),
not persisted state. Late joiners do not replay old emotes.

**Bandwidth.** Optionally compress the blob with the existing WebSocket framing; at ~100 bytes
per join/change, bandwidth is negligible against the existing match traffic.

---

## 8. Assets, delivery and performance

### 8.1 The two size limits that bind

1. **Every player must render every other player's cosmetics.** That makes all wearable meshes
   and textures **mandatory on every device**. On-demand delivery cannot be used for anything
   another player can wear.
2. **Play's size rules.** 500 MB base module, 1.5 GB per asset pack, 4 GB total install-time,
   200 MB "large download" warning. These are the ceilings the catalog must fit under.

### 8.2 Delivery recommendation

| Content | Delivery | Reason |
|---|---|---|
| Base bodies + default outfits | Base module or install-time pack | Needed by every player immediately |
| All purchasable wearables | **Install-time asset pack** | Must be present to render other players |
| Animation clips | Install-time pack | Same |
| Shop-only environment/lighting | Base module | Small, no multiplayer dependency |
| Future catalog additions | New install-time pack version with an app update | Keeps "everyone can render everyone" true |
| 2D avatars | R2 + CDN | Per-player, small, not a mesh |

**Explicitly rejected:** fast-follow/on-demand packs for wearables. They create a window where
player A owns an item that player B cannot see. That is a correctness bug, not a loading delay.

**Consequence:** the catalog is bounded by download size. The 10-item **ownership** cap does not
bound the **catalog**. If the Shop offers 200 items, every player downloads 200 items' assets.
This is the single most important content-cost trade-off in the plan.

### 8.3 Size model (RECOMMENDATION — to be measured)

| Component | Per item | Launch assumption | Subtotal |
|---|---|---|---|
| Body mesh (LOD0–2) | 8–15 MB per body config | 18 configs | 150–270 MB |
| Garment (mesh + 1K/2K ASTC) | 3–6 MB | 80 garments | 240–480 MB |
| Hair | 2–4 MB | 20 styles | 40–80 MB |
| Accessories | 1–3 MB | 20 items | 20–60 MB |
| Animations | 1–3 MB total (compressed) | ~40 clips | 1–3 MB |
| **Total** | | | **≈ 450–900 MB** |

This is why install-time packs are required: the base module's 500 MB limit would be exceeded
by the bodies alone in the worst case. A 450–900 MB download is large for the target market;
it must be a deliberate owner decision, not a surprise at submission (OPEN — S-18: launch
catalog size and acceptable download size).

**Reduction levers:** shared texture atlases per garment family, 1K instead of 2K on non-hero
items, LOD-only meshes in the pack (LOD0 only for Shop/Profile), ASTC 4×4/6×6, mesh
quantisation, and reusing a base body with garment morphs instead of per-body meshes (§3.3).

### 8.4 Download and install experience

- Install-time packs download with the app; the Play listing shows the total size.
- The first launch must not additionally download a character pack.
- A "downloading character assets" state is still required for expansion packs after an update.
- Wi-Fi-only is not assumed; a large install is a store-listing decision.

### 8.5 Memory

| Scene | Characters | Target graphics memory |
|---|---|---|
| Lobby / Profile / Shop | 1 | ≤ 120 MB |
| Room / Ranked waiting room | 4 | ≤ 250 MB |
| Final Standing | 4 | ≤ 250 MB |
| Active match | 0 (2D) | ≤ 40 MB |

**Rules:** share textures between characters wearing the same item; release meshes when a
screen is destroyed; never keep four full character sets resident after leaving a room; use
LODs based on screen coverage, not on a fixed distance.

### 8.6 Shader and material cost

- One PBR material family; per-item variation through parameters and masks, not new shaders.
  Every new shader is a compile cost and a variant explosion.
- Alpha-tested hair and glasses are overdraw risks; cap the number of alpha-tested layers and
  test on the minimum device.
- No real-time shadows from four characters on low tier; use a blob shadow or a baked shadow.

---

## 9. Costs

### 9.1 What stays at $0

| Item | Notes |
|---|---|
| Cloudflare Workers / DO / D1 | Free plan, per O-06. Shop traffic is small next to match traffic. |
| R2 (avatars) | Free tier: 10 GB storage, free egress. ~50 KB/avatar covers a large player base. |
| Firebase Auth | Existing free-tier usage; no change. |
| Filament, MakeHuman, Blender, KTX-Software, gltfpack | Free/open licences. |
| Play Asset Delivery | No charge for delivery. |
| Mixamo | Free with an Adobe account; licence review required for each clip. |

### 9.2 What is not $0

| Item | Nature | Status |
|---|---|---|
| Play service fee | Per transaction, not infrastructure | Applies; the Egyptian schedule must be re-verified before pricing. Do not treat any rate as final here. |
| Play developer account | One-time | Already part of the release plan. |
| Tripo commercial plan (if adopted) | Recurring | **Not approved.** S-11. |
| Art production | Labour, the dominant cost | Not a service fee; must be estimated honestly. |
| Music/SFX for emotes | Licence-dependent | Not in this plan. |
| Legal review (virtual currency, resale, refunds, consumer terms) | One-time/professional | **Not approved.** Required before real-money launch in most jurisdictions. |

### 9.3 The honest cost statement

The infrastructure can plausibly stay on free tiers. **The cost of this feature is art and
engineering labour**, and it is the largest single addition to V1. No total is asserted here:
the V2 estimate explicitly excluded cosmetics (§5.5.5), so it cannot be reused. Re-baselining
is a separate task, and the owner's instruction is that the estimate must not drive scope.

---

## 10. Delivery phases

No dates. Each phase has an exit criterion; a phase does not start until the previous one's
criterion is met. This is a quality gate, not a schedule.

| Phase | Work | Exit criterion |
|---|---|---|
| **P0 — Decisions and spikes** | Answer X-1..X-3, S-1..S-7; renderer spike; height spike; size model; billing sandbox account check | A real device renders a glTF character with skinning + morphs at 60 fps; one body exists in three heights; the download model is measured, not guessed |
| **P1 — Body and fit pipeline** | Six bodies, 18 height configs, shared skeleton, skinning, LODs, garment fit system | All six bodies pass the extreme-pose and 18-configuration fit check with two test garments |
| **P2 — Character runtime** | Renderer integration, appearance document, composition, Lobby + Profile surfaces | The same saved appearance renders identically in two screens; changing an item is live; no leak over 50 swaps |
| **P3 — Social surfaces** | Room Waiting Room (4-up), Final Standing, shared waiting-room component | Four characters at 60 fps on the reference device, 30 fps on the minimum device, emotes working |
| **P4 — Shop** | Catalog UI, 3D preview, try-on, outfit preview, emote preview, complete-outfit view | A player can build and preview a full outfit, rotate/zoom, preview a dance, and buy without leaving the 3D preview |
| **P5 — Backend and billing** | Catalog/inventory/wallet/resale/cap APIs, Play verification, refunds/voids, admin publish tool | Sandbox purchase grants exactly once; capacity refusal happens before the Play sheet; resale is idempotent; replay is impossible |
| **P6 — 2D avatars** | Offscreen render, upload, versioning, serving, fallbacks | Save → avatar changes everywhere within one refresh; stale upload rejected; offline save reconciles |
| **P7 — Content and polish** | Catalog volume, animation set, faces/hair, localisation (ar/en, RTL), QA | Appendix C passes for every shipping item; no untranslated strings; RTL layout verified |
| **P8 — Release compliance** | Store listing, Data safety, IAP declaration, pricing, refund policy, merchant verification | Listing no longer says "No in-app purchases currently implemented" or "no purchase SDK sharing"; the IAP declaration and Data safety form are accurate; merchant/payout verified |

**Dependency note:** P5 cannot start before X-2 is answered. P4 can be built against a fake
catalog while P5 is blocked, but it cannot ship.

---

## 11. Risks

| # | Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|---|
| R1 | Art scope is far larger than expected | High | High | Phase gates; measure one body + one garment end-to-end before committing to the full set; do not promise dates |
| R2 | Height system breaks garment fit | High | High | Spike T-1 before any garment volume work; per-garment height variants as fallback |
| R3 | Download size exceeds what the market tolerates | Medium | High | Size model per item; atlas/reuse strategy; owner decides catalog size (S-18) |
| R4 | Billing verification is blocked or Egypt payout fails | Medium | High | Verify merchant eligibility before P5; keep the three non-real-money routes shippable independently |
| R5 | Free-item resale becomes a coin faucet | High if unaddressed | High | S-4 must be decided before free-item resale ships |
| R6 | Backend pause blocks the money path | High | High | X-2 narrow exception, or accept a later launch |
| R7 | Ranked Waiting Room requirement pulled into a deferred mode | High | Medium | X-1: shared component, or reverse the deferral deliberately |
| R8 | Renderer integration destabilises the app | Medium | High | P0 spike; native-lib build impact assessed before adoption |
| R9 | Low-end devices cannot hold 4 characters | Medium | Medium | Two device tiers; LODs; texture sharing; measure early |
| R10 | S05 reopening stalls on design | Medium | Medium | Decide the framing (three-quarter vs full body) before cutting the artboard |
| R11 | Avatar upload abuse / moderation | Medium | Medium | S-17; rate limits; report path |
| R12 | AI-generated assets enter the catalog without rights | Medium | High | Provenance field; gate rejects unlicensed sources; Tripo evaluation-only until S-11 |
| R13 | Currency/resale creates consumer-law exposure | Medium | High | Legal review before real-money launch; no cash-out; clear terms |
| R14 | Scope is trimmed quietly to hit a date | Medium | High | D6.15; this plan lists the full scope and marks every reduction as a decision |

---

## 12. Open decisions and unknowns

### 12.1 Owner decisions required

| # | Decision | Blocks |
|---|---|---|
| S-1 | Confirm the ten inventory categories (§2.1) | Cap implementation, catalog authoring |
| S-2 | Hair colour / skin tone / face: free parameters or items? | Cap semantics |
| S-3 | Coin reference value for every real-money item (resale basis) | Resale, pricing |
| S-4 | Free-item re-acquisition after resale | Free-item resale |
| S-5 | Refund/void after resale (negative balance policy) | Billing launch |
| S-6 | Confirm resale is system buyback, not P2P | Resale design |
| S-7 | Currency name, earn rate, starting balance, sinks | Shop economy |
| S-8 | Renderer (Filament recommended) | P0, build |
| S-9 | Height technique (baked proportion profiles recommended — T-1) | P0/P1 |
| S-10 | Ranked Waiting Room: shared component now, or reverse the deferral | P3 |
| S-11 | Tripo AI commercial use and plan | Content tooling |
| S-12 | Nine career statistics — still deferred; not revived by this scope | Profile |
| S-13 | Is sex/body switching supported after creation? | Appearance model, cap accounting |
| S-14 | Pending-inbox expiry policy | Rewards |
| S-15 | Height range and whether head size stays constant | Art production |
| S-16 | Is facial hair a category? | Catalog, cap |
| S-17 | Avatar moderation policy | P6 |
| S-18 | Launch catalog size and acceptable download size | Content plan, store listing |
| X-2 | Narrow backend exception for the Shop | P5 |
| X-3 | Reopen S05 for the character stage and Shop entry | P2 |
| X-5 | Egypt merchant/payout verification | Real-money route |

### 12.2 Technical unknowns (spikes)

| # | Unknown | How to resolve | Fallback |
|---|---|---|---|
| T-1 | Height baking across garments | One body, 3 heights, 2 garments, measured clipping | Per-height garment variants; worst case 18 bodies |
| T-2 | Filament on the project's minSdk/devices | Render a glTF with skinning + morphs on the minimum device | SceneView, or a reduced feature set |
| T-3 | Four-character frame time | Waiting-room scene on both device tiers | LOD2, fewer bones, baked lighting |
| T-4 | D1 read/write quota for Shop traffic | Load model + a staging test | Move hot reads to KV/cache, keep writes in D1 |
| T-5 | Play Billing library vs Kotlin 1.9.25 | Compile spike with the Java artifact | Upgrade Kotlin (a build decision, needs approval) |
| T-6 | Worker-side Play verification within free tier | Sandbox purchase + verification report | Client-verify + reconciliation poll, with a documented trust gap |
| T-7 | Avatar upload authenticity | Threat model + rate limits | Server-composited avatars from parts |
| T-8 | glTF morph target limits on target devices | Render the max morph set on the minimum device | Fewer face morphs; texture-based expressions |

### 12.3 Assumptions to attack

- A single shared skeleton works for all six bodies and both sexes.
- All wearables fit the install-time delivery model within the size ceiling.
- The existing Firebase auth token can be verified by the Worker (existing Stage 0 prerequisite).
- Final Standing has each player's appearance available at settlement time.
- The 932×430 frame can host a readable character without a layout redesign (needs an artboard).

---

## 13. Acceptance criteria

The feature is done when all of the following are evidenced, not asserted.

**Character system**

1. Exactly six bodies exist; each renders in short/medium/tall; no seventh body.
2. Height is not uniform scaling: head/hand/foot scale and joint proportions are verified
   against the art reference sheet.
3. Every shipping garment renders on its declared body/height set with no visible clipping at
   shoulders, waist, hem, collar or seat.
4. Female and male clothing sets are distinct; no item is silently shared.
5. Face shape/features, skin tone, hairstyle and hair colour, expressions are all editable and
   persist across app restart.
6. Glasses, hats and long hair resolve their compatibility rule without intersecting.

**Presentation**

7. 3D characters render in Lobby, Room Waiting Room, Final Standing, Shop and Profile.
8. Emotes and dances play in both waiting rooms and in Final Standing.
9. The active match, Friends list and Leaderboard show a 2D avatar and no 3D character.
10. Profile shows the 3D character; the nine stats remain absent.

**Shop**

11. The preview rotates, zooms, and swaps hair, top, outer, bottom, shoes and accessories live.
12. The preview shows the complete combination, not the item in isolation.
13. A dance and an emote can be previewed before purchase.
14. Trying an item never grants ownership; leaving the Shop restores the saved look.
15. Buying from the preview grants exactly once and updates the character.

**2D avatar**

16. Saving an appearance regenerates the avatar; the Friends list, Leaderboard and match avatar
    all show the new look after a refresh.
17. A stale upload is rejected; the newest appearance wins.
18. No avatar is ever an initials chip or a raw UID.

**Inventory and cap**

19. The cap is 10 per category, enforced server-side on every route.
20. At 10/10, every route refuses with a message naming the category and offering clear-space.
21. A paid purchase cannot start when the category is full.
22. An earned reward at cap lands in the inbox and is claimable after a slot frees.
23. 10 outfits save and switch; an outfit with a resold item is marked incomplete, not deleted.

**Resale**

24. Every item has a non-null reference value; a null is a publish error.
25. Resale pays exactly floor(10% of the snapshotted reference), in soft currency.
26. Resale is idempotent; replaying a key does not double-pay.
27. Resale of an equipped item clears the slot; resale of an outfit item flags the outfit.
28. A price change after acquisition does not change the resale value of owned items.

**Backend and compliance**

29. Purchase verification happens server-side; an unverified token grants nothing.
30. A purchase is acknowledged within the Play window; an unacknowledged one is refunded.
31. Voided/refunded purchases revoke the item; the chosen S-5 policy is applied.
32. The store listing declares in-app purchases and no longer states "No in-app purchases
    currently implemented" or "no purchase SDK sharing"; the Data safety form is updated.
33. No paid service, tier or subscription exists in the shipped build.

**Performance**

34. Four characters hold 60 fps on the reference device and 30 fps on the minimum device.
35. The active match allocates no 3D character memory.
36. The download size is measured and within the owner-approved limit (S-18).

---

## Appendix A — Category and slot matrix

| Category | Slot | Max owned | Sex-scoped | Stackable in one outfit |
|---|---|---|---|---|
| `hair` | hair | 10 | No (styles are shared; fit is per head) | 1 |
| `headwear` | head | 10 | Unisex/male/female per item | 1 |
| `eyewear` | face | 10 | Unisex | 1 |
| `top` | top | 10 | **Yes** | 1 |
| `outer` | outer | 10 | **Yes** | 1 (over top) |
| `bottom` | bottom | 10 | **Yes** | 1 |
| `footwear` | feet | 10 | Unisex/male/female per item | 1 pair |
| `accessory` | neck/wrist/waist/back | 10 | Unisex/male/female per item | up to 2 (RECOMMENDATION) |
| `dance` | emote | 10 | Unisex | 1 active |
| `emote` | emote | 10 | Unisex | 1 active |

Outfits: 10 slots, each a full look.

## Appendix B — Resale arithmetic

`payout = floor(reference_value_coins × 10 / 100)`

| Reference | Payout |
|---|---|
| 100 | 10 |
| 250 | 25 |
| 900 | 90 |
| 1,500 | 150 |
| 2,000 | 200 |
| 4,999 | 499 |

**Rounding:** always down, integer coins, no fractional currency. The rounding rule is part of
the contract, not an implementation detail — it must be identical on client display and server
payout.

## Appendix C — Asset quality gate

An asset is **rejected** if any of these fail. "It looks fine in Blender" is not a pass.

| # | Check | Pass condition |
|---|---|---|
| C1 | Topology | Quad-dominant; no non-manifold edges; edge flow at deforming joints |
| C2 | Scale/orientation | 1 unit = 1 m; Y-up or the project's convention; origin at the feet; facing +Z (or the documented axis) |
| C3 | UVs | Non-overlapping, within 0–1, adequate texel density |
| C4 | Materials | PBR metallic-roughness; no baked lighting; no unknown channels |
| C5 | Textures | ≤ budget; ASTC-compressible; no 8K; correct colour space (albedo sRGB, normal linear) |
| C6 | Rig | Shared skeleton; identical bone names; valid bind pose |
| C7 | Skinning | ≤ 4 influences per vertex (or documented); no candy-wrapper at elbows/knees |
| C8 | Morphs | Within the target count; no double-transform with the skeleton |
| C9 | Fit | Passes all declared body/height configurations; no clipping at the five checkpoints |
| C10 | LODs | LOD0/1/2 within budget; silhouette preserved; no LOD popping at the intended distance |
| C11 | Animation | No foot sliding in idle/walk; no interpenetration in the emote set; loop seam invisible |
| C12 | Naming | Follows the catalog ID convention; every asset traceable to a catalog row |
| C13 | Provenance | Source and licence recorded; no unlicensed or reference-copied asset |
| C14 | Performance | Draw calls and material count within budget on the minimum device |
| C15 | Localisation | Name/description keys exist in Arabic and English; no hard-coded string |

## Appendix D — Supersession index

| Document | Line/section | Old statement | New authority |
|---|---|---|---|
| `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` | 29 | no approved V1 monetization scope | D6 record + §1.1 |
| `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` | 206 | cosmetics out of V1 | D6.5, D6.12 |
| `NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` | 1657 (§5.5.5) | monetization unestimated | still unestimated; total no longer valid |
| `UI_UX_ROADMAP.md` | 797 | S11 Shop DEFERRED | §10 (Missions stay deferred) |
| `V1_ARTBOARD_PLAN.md` | 58 | S11 deferred | §10 |
| `SCREEN_BY_SCREEN.md` | 16 (C6) | Profile = name + avatar only | §4.5.6 (stats stay deferred) |
| `ServiceArchitecture.md` | 101–122 | `purchaseWithRealMoney` undefined; read-only Shop | §6 |
| `FirestoreSchema.md` | 160–188 | Shop/inventory/transactions model | §6.2 (design-only; no schema applied) |
| `2026-10-28-v1-ships-without-ads.md` | consequences | listing: "No in-app purchases currently implemented", "no purchase SDK sharing" | §10 P8, X-4 |

