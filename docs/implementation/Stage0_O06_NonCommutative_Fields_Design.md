# O-06 Option A — design note: the non-commutative fields (demotion shield, placement, season)

**Date:** 2026-11-09 · **Status: PROPOSED, NOT APPROVED — DESIGN ONLY.** Owner OK required before any code for these fields. Do not implement shield/placement/season merge until the owner approves this note.
**Decision:** Option A (RP balance in D1, keyed by `player_id`, delta-based atomic apply), owner-approved 2026-11-09.
**Scope of this note:** ONLY `demotionShield`, `placementState`, `seasonId` in D1 `balances`.
RP and the five counters are commutative deltas — Phase 1 handles them, this note does not.
**Mode:** local writing only. Nothing committed, pushed, merged, deployed, or provisioned.

> **Plain-English conclusion up front:** these three fields **cannot be made strictly
> sequentially correct with a plain delta apply.** Two matches settling at once for the
> same player can each read the same shield/placement/season and both write back from
> that stale pre-image. The RP award is never lost or doubled (deltas commute), but the
> shield can be spent twice, and placement/season can regress. Making it *strictly* safe
> needs **CAS + retry** (or forbidding concurrent ranked matches per player server-side).
> This note gives the exact merge rule for the bounded-staleness option, the failure
> cases, the tests, and the CAS option, so the owner can choose. **Recommendation (§5):
> bounded-staleness merge + forward-only guards, plus a server-side "one ranked match
> per player" guard if the owner wants the window closed — NOT plain delta alone for
> these fields.**

---

## 1. Facts (file:line — what the code does today)

### 1.1 Demotion shield — a one-match Boolean, consumed whatever happens

- Shape: `RankedProfile.demotionShield: Boolean = false` — "consumed by the next
  resolved match whatever its outcome", "a countdown of one"
  (`native/engine/.../RankedProfile.kt:63-70`).
- `applyDemotionShield(profile, resolution)` is the only settlement-path writer
  (`native/engine/.../DemotionProtection.kt:111-150`):
  - unarmed → pass-through, shield stays `false`;
  - armed + `movement >= 0` → consumed, re-armed only if `movement > 0` (`:121-128`);
  - armed + `movement < 0` → **BLOCKED**: RP clamps to the previous rung's lower bound,
    rank holds, shield consumed (`:130-149`).
- Settlement persists exactly that result: `"demotionShield" to shieldedProfile.demotionShield`
  (`native/authority-core/.../SettlementDb.kt:849-852`), and a no-award (tier-gap) table
  never consumes it (`:814-831`).
- Arming: `armShieldOnPromotion` exists (`DemotionProtection.kt:85-86`) but its **only**
  production caller is the re-arm inside `applyDemotionShield` itself. A grep of
  `native/` finds no settlement call to `armShieldOnPromotion` — an **unarmed promotion
  does not arm** in settlement today (the fold comment says so explicitly,
  `SettlementDb.kt:786-790`). So today the shield enters a match only from the stored
  profile, and settlement can only consume / re-arm it.
- Consequence: the shield's post-match value is a function of **(pre-match shield,
  movement sign)** — not a delta. Two concurrent folds from one pre-image both compute
  the same function from the same inputs.

### 1.2 Placement state — preserved by settlement, advanced elsewhere, terminal states exist

- Shape: `PlacementState { NOT_STARTED, IN_PROGRESS, SKIPPED, COMPLETE }`
  (`RankedProfile.kt:30-47`). `SKIPPED` is irreversible and `COMPLETE` is terminal;
  `canStartPlacement` is true only from `NOT_STARTED` (`RankedProfile.kt:129-143`).
- Settlement **preserves** it: `"placementState" to held.placementState.name`
  (`SettlementDb.kt:861-863`). It never advances placement. Placement advance
  (`beginPlacement` / `skipPlacement`, `RankedProfile.kt:151-172`) is called from the
  client (`native/app/.../PlacementViewModel.kt:112`), not from settlement.
- Placement gates statistics: `IN_PROGRESS` counts toward **no** statistic
  (`accumulateRankedStat` reads the parsed placement state,
  `SettlementDb.kt:792-795`; `RankedProfile.kt:125-127`).
- Consequence: a settlement apply that blindly writes its pre-image `placementState`
  can **regress** a newer state (e.g. write `NOT_STARTED` over `SKIPPED`, or
  `IN_PROGRESS` over `COMPLETE`) if the seed was old. That regression is not a delta
  problem — it is a last-writer-wins problem.

### 1.3 Season id — aligned forward before the fold, never backwards

- Settlement writes `"seasonId" to held.seasonId` (`SettlementDb.kt:858-861`).
- Before the fold, `alignSeatedProfilesToSeason` (`SettlementDb.kt:566-616`) adopts the
  effective season when missing, resets stale seats via `planSeasonReset`, and **fails
  closed** when a recorded season is beyond the bootstrap with no singleton
  (`:578-592`). The bulk sweep has the same forward-only guard (R27:
  `SeasonResetJob.kt:210-213` — refuse a foreign profile).
- Consequence: `seasonId` is **forward-only**. A concurrent apply carrying an old
  season must never move a balance backwards, and a season reset (which also demotes RP
  and touches `highestRank`) is a one-way transition that a stale settle must not undo.

### 1.4 What Phase 1 (delta apply) does and does not do

- Phase 1 SQL (decision report §4): `UPDATE balances SET rp = rp + :delta, counters + …,
  highest_rank = MAX(…) WHERE player_id = :pid AND NOT EXISTS(event)`, then
  `INSERT INTO ranked_events … ON CONFLICT DO NOTHING`, in one `batch()`.
- `highest_rank` as `MAX` and counters as `+` are commutative — safe.
  `tier`/`division` are derived from `rp` via `rankAt(rp)` — not stored independently.
- The three fields in this note are **not** in that UPDATE. Phase 1 leaves them
  `NULL`/preserved. Coding them is gated on this note.

---

## 2. Exact merge rule (proposed — bounded staleness, NOT strict sequential)

For each apply, the batch carries the fold's post-match values plus the **pre-image**
the fold read (`pre_shield`, `pre_placement`, `pre_season`, `pre_rp`). The merge is:

**Shield (Boolean, one-match):**
```
IF current row already consumed this shield for a later match  -> keep current (no-op for shield)
ELSE IF event.pre_shield = false                              -> shield = event.post_shield  (false, or re-armed only if armed)
ELSE (pre_shield = true)                                      -> shield = event.post_shield  (consumed, or re-armed on promotion)
```
Guarded by a per-player **shield epoch**: a monotonically increasing `shield_seq`
incremented once per consumed shield. An apply whose `pre_shield_seq` is older than the
row's current `shield_seq` must **not** write the shield at all (it is stale) — but its
RP delta still applies (deltas commute). In SQL this is a conditional UPDATE:
`… SET demotion_shield = :post WHERE player_id = :pid AND shield_seq = :pre_seq`,
applied only when the UPDATE's `NOT EXISTS(event)` guard passed. If the guard fails
(stale pre-image), the shield column is untouched and the staleness is logged/counted.

**Placement (forward-only, terminal-wins):**
```
rank: NOT_STARTED(0) < IN_PROGRESS(1) < SKIPPED(2) = COMPLETE(2, terminal)
new = max(current, event.post)  by that rank, NEVER a decrease.
SKIPPED/COMPLETE, once present, are never overwritten by any event.
```
SQL: `placement_state = CASE WHEN rank(current) >= rank(:post) THEN current ELSE :post END`.
Terminal check is the same CASE (terminal rank 2 is the max, so it wins automatically;
`SKIPPED` vs `COMPLETE` at rank 2 need a tie-break: keep current — first terminal wins,
because both are irreversible and a concurrent second terminal write is a client bug).

**Season (forward-only, reset-wins):**
```
IF event.pre_season != current.season_id  -> season apply is STALE: do not write season,
   do not write shield/placement either (the whole progression pre-image is old);
   RP delta still applies ONLY if the owner accepts cross-season RP accrual (see §3, F3).
IF event.pre_season = current.season_id   -> write post values as above.
A season reset is a separate D1 sweep with its own guard (season_id = :fromSeason);
it never accepts a settle event carrying the outgoing season.
```
SQL guard: `… WHERE player_id = :pid AND season_id = :pre_season` for the
shield/placement/season columns; RP delta is in the same batch but **not** guarded by
season (see decision needed in §3/F3 — RP into a new season from an old-seed match is
the one case where "re-read at apply" matters, §4).

**Why this is the best plain-delta rule:** it never regresses placement/season, never
re-arms a spent shield from a stale pre-image, and never loses an RP award. What it
does **not** give: strict sequential equivalence. Two concurrent shielded losses both
block (see F1). That error is bounded to **one extra blocked demotion** per concurrent
window — the player keeps a rank they should have lost, and their RP is higher than
sequential by exactly (shielded delta − unshielded delta) for the second match.

---

## 3. Failure cases under concurrency (each is a test in §4)

**F1 — Double shield.** Shield armed, two losses settle concurrently from one seed.
Both fold with `pre_shield=true`, both block, both deltas are the shielded (smaller)
loss. Sequential truth: first blocks, second demotes. Delta-apply result: rank kept,
RP over-awarded by one shielded-vs-unshielded difference. **Bounded, player-favourable,
never a lost award.** This is the price of plain delta; CAS (§5, option B) fixes it.

**F2 — Shield re-arm race.** Shield armed, two promotions settle concurrently. Both
re-arm. Sequential truth: first consumes+re-arms, second consumes+re-arms — same end
state (armed). No error. (Re-arm is idempotent because it is a Boolean, not a count.)

**F3 — Season rollover mid-flight.** Match seeded in `s1`, season resets to `s2`
(sweep demotes RP, sets `season_id=s2`), then the old match settles. Its pre-image is
`s1`. Options: (a) RP delta lands in `s2` (cross-season accrual — wrong, the old
season's leaderboard can't see it, and the reset already demoted); (b) whole event
refused, match stays settleable for a re-fold against `s2`. **This note recommends
(b): season mismatch fails closed for progression, exactly as
`alignSeatedProfilesToSeason` fails closed today** (`SettlementDb.kt:578-592`) — but
that needs the apply to *re-read* the current season at apply time (§4), not trust the
seed. If the owner prefers (a), say so — it is a product decision, not an engineering one.

**F4 — Placement regression.** Player skips placement (client writes `SKIPPED`) while
a match seeded as `NOT_STARTED` is in flight. Blind apply writes `NOT_STARTED` back —
the account can "un-skip" and start placement again, violating RD30 irreversibility.
The forward-only CASE in §2 prevents this. Without it, this is a **correctness bug, not
bounded staleness** — the merge rule is mandatory, not optional.

**F5 — Placement completion race.** Two `IN_PROGRESS` matches settle concurrently.
Both preserve `IN_PROGRESS` (settlement never advances placement, §1.2), so no
regression. The third placement match completing placement is a client/profile write,
not a settlement — it must use the same forward-only rule or CAS. Settlement apply
alone cannot complete placement, so F5 is out of settlement scope; noted so the
profile-write path does not reintroduce it.

**F6 — Lost shield via stale write.** Shield consumed by match A (now `false`), then a
stale apply from a concurrent match B (pre-image `true`, post `false` after its own
consume) writes `false` — harmless. The dangerous direction is B writing `true`
(re-arm) over A's `false` when B's promotion was computed from the old RP. The
`shield_seq` guard in §2 prevents re-arm from a stale pre-image. Without the guard,
a stale re-arm resurrects a spent shield — bounded to one extra shield, same class as F1.

**F7 — Ranked-events recorded, balance not updated (the seed bug).** If the
`balances` row does not exist, the Phase 1 UPDATE matches 0 rows but the
`INSERT INTO ranked_events` still succeeds → the event is durably recorded as applied,
the delta is gone forever, and redelivery is a no-op. **This is why seed must fail
closed *before* the batch** (read the row first; missing/corrupt → throw, no batch).
Phase 1 implements this; §4 pins it. Any future shield/placement/season column added
to the same batch inherits the same requirement: validate the pre-image row first.

---

## 4. Synchronous apply (owner point 3 — confirmed explicitly)

**Confirmed: the balance apply is synchronous at match end. It is NOT a delayed
per-minute drain, and it must not use the alarm drain.**

- The existing alarm drain (`native/worker/src/match-do.js` `alarm()`, armed at
  `setAlarm(now+1000)`, backoff to 5 min) exists for the **audit ledger**
  (`match_outbox` → `ranked_events`). It is at-least-once and delayed by design. It
  must **never** be the balance path: a player starting their next match inside the
  lag window would seed from a stale balance, and shield/placement staleness would
  grow with the backoff.
- The balance path is: settle RPC → **await** the D1 `batch()` (delta UPDATE +
  event INSERT, one transaction) → **then** return the response. If D1 is unbound or
  the batch fails, the settle **fails closed** (no response claiming RP moved; the
  claim in the DO is the once-only record, so a retry re-applies safely via
  `event_key` dedupe). There is no "apply later" state for RP.
- "Or re-read at apply" is satisfied structurally: the UPDATE reads the **current**
  `balances` row at apply time (`rp = rp + :delta`), not the match-start seed. The
  fold's *delta* was computed from the seed, but the *base* is re-read. For
  shield/placement/season, §2's guards re-read `current` in the same statement
  (`WHERE season_id = :pre_season`, `shield_seq = :pre_seq`) — a stale pre-image
  fails the guard instead of overwriting.
- What synchronous apply does **not** fix: two applies in flight at the same instant
  still both read the same pre-image before either commits. That is F1/F6, and only
  CAS (§5) or a one-match-per-player guard closes it.

---

## 5. Options for the owner (choose one — do not code until chosen)

**Option 1 — Bounded-staleness merge (RECOMMENDED for V1).**
Ship §2 exactly: forward-only placement/season, `shield_seq`-guarded shield, RP delta
always applies, season mismatch fails closed (F3b). Errors: at most one extra shield
block per concurrent window (F1/F6), player-favourable, never a lost/doubled award.
Cost: the §4 tests only. No CAS, no retry loop, no new failure mode.

**Option 2 — CAS + retry (strict sequential).**
Every apply becomes: read row → compute fold against the *current* row → conditional
`UPDATE … WHERE rp = :readRp AND shield_seq = :readSeq AND season_id = :readSeason` →
on 0 rows, re-read and re-fold, retry (bounded, e.g. 3 attempts, then fail closed).
This is strictly sequential but: D1 has no interactive transaction, so the retry loop
is new code with new failure modes (livelock under contention, re-fold needs the
original match result re-derivable from `ranked_events` payload — it is, but that
path must be built and tested). Cost: materially more than Option 1 (see estimate).
Needed only if the owner requires "no double shield, ever" as a launch rule.

**Option 3 — Forbid concurrent ranked matches per player (server-side).**
A matchmaking/settle guard: one active ranked match per `player_id` (the queue is
already uid-keyed, `MatchmakingSearch.kt:265-315`, but the decision report found no
hard server guard — Q1 UNVERIFIED). With this guard the concurrent window that
produces F1/F3/F4/F6 is unreachable in normal play; §2's merge is then belt-and-braces
for bugs/manipulated clients. Cost: a small guard + tests; does not by itself make
delta safe against a manipulated client, so it complements, not replaces, §2.

**Recommendation:** Option 1 + Option 3 (guard is cheap, shrinks the window; merge
makes the residual safe). Option 2 only if the owner makes strict shield sequentiality
a launch gate. **Plain delta with no merge rule (shield/placement/season written
blindly from the pre-image) is not recommended under any option — F4 is a real bug.**

---

## 6. Tests that will prove it (none written yet — gated on owner OK)

All on `node:sqlite` first (Phase 1 harness), then re-run on real D1 at the launch
gate. Each test names the failure case it pins:

1. **F1 double-shield bound:** seed shield armed, apply two concurrent loss events
   (deltas computed from one pre-image) → RP = seed + both shielded deltas, shield
   ends `false`, rank held. Assert the *bound* explicitly (documents the known error,
   does not pretend it away).
2. **F2 re-arm idempotent:** two concurrent promotions, shield armed → ends armed, RP sums.
3. **F4 placement never regresses:** current `SKIPPED`, apply event carrying
   `NOT_STARTED` → stays `SKIPPED`. Current `COMPLETE`, apply `IN_PROGRESS` → stays `COMPLETE`.
4. **F3 season mismatch fails closed:** current `season_id=s2`, apply event with
   `pre_season=s1` → throw, **0 rows changed** (RP, shield, placement all untouched),
   no `ranked_events` row. (Pins the F3b choice; if owner picks F3a, this test flips.)
5. **F6 stale re-arm blocked:** consume shield (seq 1→2, now `false`), then apply stale
   event with `pre_seq=1`, post `true` → shield stays `false`, RP delta still applies.
6. **F7 seed fails closed:** no `balances` row → throw before batch, `ranked_events`
   empty. Corrupt row (non-integer `rp`, negative counters) → throw, 0 rows changed.
7. **Redelivery no-op with new columns:** apply same event twice → second apply changes
   nothing (including shield/placement/season), `ranked_events` count stays 1.
8. **Synchronous, not drain:** apply is awaited in the settle path — test asserts the
   balance is visible to a read issued immediately after the settle response, with no
   alarm tick in between. (Proves §4; the alarm drain is never called for balances.)
9. **Real-D1 concurrent isolation (launch gate, not local):** two concurrent `batch()`
   calls, same `player_id`, assert sum. Local `node:sqlite` cannot prove D1's
   concurrent-batch isolation — this test is meaningless locally and is listed in the
   pre-launch checklist as a launch gate.

**Merge gate for this work:** tests 1–8 green with 0 skipped, plus existing suites
(authority-core, `:functions`, worker) still green. No merge without owner OK on this note.

---

## 7. Assumptions / Unverified

- **Assumption:** `armShieldOnPromotion` staying uncalled in settlement is intended
  (shield only consumed/re-armed). If the owner intends unarmed promotions to arm,
  F2/F6 change and the merge rule needs a delta for "arming" — flag for owner.
- **Assumption:** season mismatch = fail closed (F3b). Owner may choose F3a (accrue
  cross-season) — product decision, flips test 4.
- **Unverified:** whether a player can be seated in two concurrent ranked matches
  today (decision report Q1) — Option 3's guard depends on the answer.
- **Unverified:** D1 concurrent-batch isolation on the same row (decision report Q2)
  — test 9 is a launch gate, not a local proof.
- **Unverified:** whether placement completion (3 matches) is a client-only flow with
  no server write — if a server placement writer exists, F5 moves into scope.
