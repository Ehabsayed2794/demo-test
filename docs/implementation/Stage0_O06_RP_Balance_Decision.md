# O-06 — Where the Ranked balance (RP) should live: independent decision report

**Date:** 2026-11-09
**Author:** independent senior technical consultant (analysis only)
**Mode:** ANALYSIS ONLY. Nothing was committed, pushed, merged, deployed, provisioned, installed,
or changed in any Firebase / Cloudflare / billing setting. The only write is this one new
untracked file. Repo read read-only on branch `feat/o06-do-sqlite` (PR #199 open, unmerged).
**Method:** every external number below was read from the official page on **2026-11-09** and is
quoted byte-exact where quoted. Code claims cite a file path. Guarantees name the test that proves
them, or say "no test exists." FACTS / ASSUMPTIONS / RECOMMENDATIONS / UNVERIFIED are labelled.

> **Naming-collision warning (read first).** The repo and the task brief use the letter "A" for
> **opposite** things.
> - **Brief Option A** = D1 is the balance authority. = **Repo "Topology C"** (rejected in
>   `Stage0_O06_Profile_Authority_Gap.md:70-77`).
> - **Brief Option B** = Firestore stays the balance source + seed/export bridge. = **Repo
>   "Topology A"** (recommended, owner-approved 2026-11-07, `Stage0_O06_Profile_Authority_Gap.md:36-59`).
> - **Brief Option C** = a central Durable Object owns balances. = **Repo "Topology B"** (rejected,
>   `Stage0_O06_Profile_Authority_Gap.md:61-68`).
>
> This report uses the **brief's** letters (A = D1, B = Firestore, C = central DO) throughout.

---

## 1. Owner summary (plain English, ≤15 lines)

1. **Recommendation: store the Ranked balance (RP) in D1 (Option A)**, keyed by `player_id`, updated by one atomic, repeat-safe SQL batch.
2. It is the only option with **one** balance store, plain SQL (least lock-in), and **free at launch**.
3. The repo's approved direction (Firestore + export bridge = **Option B**) has a **real bug**: two matches finishing at once for one player can **silently erase an RP award**.
4. Its design doc calls that bug "pre-existing in Firebase." **That is false** — today's Firebase path does not have it (proof in §3/Q2).
5. **Gain with A:** one source of truth, no silent award loss, no Blaze, **$0 at launch**.
6. **Cost of A:** about **8** Firestore RP readers must move to D1 (§3/Q4), and D1 must be proven on the real service before launch (today only a local stand-in).
7. **Honest limit of A:** in that rare two-matches-at-once case, shield/placement may use a slightly old snapshot — but the **RP award is never lost or doubled** (strictly better than B).
8. The first real ceiling is **Cloudflare Durable Objects (~117 matches/day)**, not D1 and not Auth; paid Cloudflare is **$5/month** when you cross it (your OK needed).
9. **Firebase Auth (guest + email) is unlimited free** — verified; your 50k-cap worry was unfounded.
10. Firestore's daily limit is driven by **gameplay, not balances** — your other worry was unfounded.
11. **Next 3 steps (each needs your OK before any cloud action):** approve A + the §4 schema; build Phase 1 locally (no deploy); then approve one real D1 database + the launch gate.
12. **Smallest-change alternative:** Option B works **only if its export bug is fixed first**; as approved today, **B is not safe to launch.**

---

## 2. Option comparison (A / B / C)

Effort is in **engineer-days**, ASSUMPTION: one senior engineer familiar with this repo, tests
included, no provisioning wait. Ranges are honest, not commitments.

| Dimension | **A — D1 authority** (brief A / repo Topology C) | **B — Firestore authority + bridge** (brief B / repo Topology A, approved) | **C — central balance DO** (brief C / repo Topology B) |
|---|---|---|---|
| Balance source of truth | **One: D1** `balances` table | One: Firestore `players/{uid}`; D1 is an audit replica; DO holds a transient per-match copy | One: the balance DO's SQLite |
| Effort (eng-days) | **~11–18** (schema+apply 2–3; seed 1–2; migrate 8 readers 4–6; season sweep 2–3; real-D1 gate 2–3) | **~12–18 fixed** (seed 3–4; export/apply 3–4; **fix lost-update 3–5**; idempotence+tests 2–3; verify 1–2). As-designed-unfixed ~8–12 but **not launch-safe** | **~12–18**, highest redesign risk (move fold into balance DO 4–6; orchestration 3–5; readers 3–4; hotspot+verify 2–3) |
| Correctness under concurrent same-player settle | **No award lost/doubled** (delta commutes + `event_key` dedupe). Bounded shield/placement staleness | **Lost update as designed** (absolute value written outside a transaction → one award shadowed). Fixable, but the fix is the risky part | **Fully sequential** (synchronous fold in one DO critical stretch) |
| Free-tier cost at launch | $0 | $0 | $0 |
| First real ceiling | **DO writes ~117 matches/day** (compute, shared by all options) | DO writes **and** Firestore gameplay reads/writes | DO writes + single-DO ~1000 req/s soft cap |
| Lock-in | **Lowest** — plain SQLite SQL, portable | Google (Firestore transactions/Admin SDK) | **Highest** — Cloudflare-proprietary DO API + a hotspot |
| V1 complexity | Medium — migrate readers, split ranked-vs-profile data | **Highest** — seed + outbox + apply-leg + idempotence + two stores | Medium-high — redesign settlement shape, one hot object |
| Failure: balance store down | Outbox retains, backoff retry; balance lags, never corrupts; seed fails closed | Apply-leg retains, retry; Firestore lags; lost-update bug independent of outage | DO down = balance unavailable; SQLite persists across eviction |
| Failure: DO evicted mid-settle | SQLite persists; critical stretch is synchronous (no await) so it completes before idle eviction; outbox drains later | Same | Same |
| Rollback | Keep Firestore readers behind a flag until D1 proven; revert = read Firestore again (Phase 1 is additive) | Revert apply-leg; Firestore unchanged | Hard — settlement shape was redesigned |
| Launch-safe **today as designed**? | Needs build + real-D1 gate | **No** (lost-update bug) | Needs redesign |

**RECOMMENDATION:** **Option A.** It is the only option that satisfies the owner's hard "one source
of truth, no drift, no lock-in, free-first" constraints together, and it avoids B's silent-award-loss
bug. **B-fixed** is the fallback if minimizing V1 change outweighs lock-in — but the current B design
must not ship. **C** is correct but a proprietary hotspot and a settlement redesign; not worth it at
V1 volume.

---

## 3. Questions 1–7

### Q1 — Effort, risk, rollback, failure behavior; where RP double-counts or is lost

**Effort:** see §2 table (ASSUMPTION: senior engineer, tests included).

**Failure behavior (FACTS + named tests):**

- **D1 down (Option A):** the settle commits in the match DO's own SQLite and appends an outbox row;
  the alarm drain leaves the row on failure and backs off 1s→2s→…→300s cap
  (`native/worker/src/d1-drain.js`, `MAX_BACKOFF_MS=300000`; `native/worker/src/match-do.js` `alarm()`
  logs `S62_D1_DRAIN_FAILED attempts=N` only). The balance lags; it never corrupts. **Test:**
  `native/worker/test/d1-drain.test.mjs` — "a failed D1 batch is atomic: nothing lands, and the retry
  converges without duplicates" and "two failed alarm ticks then one success." **Caveat:** these run
  on `node:sqlite`, **not real D1** (UNVERIFIED on the platform for the current drain; E8 proved the
  *engine* atomic on real D1 — see Q2).
- **Firestore down (Option B):** apply-leg retains un-acked rows; re-applies on return
  (`Stage0_O06_Export_Leg_Design.md:148-155`). Same lag class.
- **DO evicted mid-settlement (all options):** eviction is **memory-only after 70–140 s idle; SQLite
  persists** (FACT, Cloudflare DO lifecycle, modified 2026-10-30, accessed 2026-11-09). The settlement
  critical stretch is synchronous with **no `await` between first read and last write**
  (`Stage0_O06_Authority_Storage_Design.md` §1/D1 rules 1–3), so it completes before any idle eviction;
  eviction cannot interrupt it. A crash *after* commit but *before* drain leaves the outbox row in
  SQLite → next alarm re-delivers. **Test:** `DoStorageTest.kt` —
  `aMatchSettledThenReReadByAFreshAdapterNeverDoubleCounts`.

**Where RP double-counts:** only if `event_key` idempotency fails.
- A: conditional `UPDATE … WHERE NOT EXISTS(event_key)` + `INSERT … ON CONFLICT DO NOTHING` in one
  batch → redelivery is a no-op. **Test (local):** `d1-drain.test.mjs` "re-delivery after a successful
  drain is absorbed by the event_key dedupe." **Real-D1 engine proof:** E8 replay = 0 writes
  (`Stage0_E8_D1_Atomicity_Report.md` §4, 53/53 on real D1, 2026-11-01).
- B: apply-leg dedupe key `profile:{matchId}:{uid}` (`Export_Leg_Design.md`). **No test exists** for
  the concurrent-settle lost update (the bug below) — the design doc asserts it away falsely.
- Legacy Firebase: claim dedupe → replay re-awards nothing. **Test:** `SettlementRpEmulatorTest.kt`
  `aRedeliveredCallReAwardsNothing` (emulator-gated).

**Where RP is lost — the decisive finding (FACT):**
`Stage0_O06_Export_Leg_Design.md:159-165` states, verbatim:
> "Two matches of the same player settled concurrently before either seeds or exports can each carry
> a pre-image that doesn't include the other's fold. The second write wins in Firestore; RP is not
> double-counted (each match writes an absolute value), but one fold's award could be shadowed. Real,
> bounded, and **pre-existing in the Firebase path too (the Firestore transaction does not serialise**
> **across matches either).**"

The parenthetical is **false**. The legacy Firebase settlement reads and writes the profile **inside
one Firestore transaction**:
- `native/functions/src/jsMain/kotlin/com/estemshan/functions/AdminSettlementDb.kt:114-122` —
  `readProfile` = `tx.get(playerRef(uid))` (inside the transaction).
- `AdminSettlementDb.kt:161-167` — `writeProfile` = `tx.update(playerRef(uid), …)` (same transaction).

Official Firestore transaction semantics (FACT, firebase.google.com/docs/firestore/manage-data/transactions,
accessed 2026-11-09), verbatim:
> "In the case of a concurrent edit, Cloud Firestore runs the entire transaction again. For example,
> if a transaction reads documents and another client modifies any of those documents, Cloud
> Firestore retries the transaction. This feature ensures that the transaction runs on up-to-date and
> consistent data. Transactions never partially apply writes."

So two concurrent settles of the **same** player both read `players/{uid}`; the second commit detects
the first's edit and **retries, re-reading the fresh balance and re-folding** → **both awards land.**
The Firebase path **does** serialize same-player settles. The export leg **breaks** this by
pre-computing an **absolute** RP in the DO (`SettlementDb.kt:846` writes `"rp" to finalResolution.rp`)
and applying it **outside any transaction** → last-writer-wins → **one award is silently dropped.**
This is a **regression introduced by Option B's export design, not a pre-existing condition.**

**Is the concurrent case reachable?** The matchmaking queue is keyed by uid (one search doc per uid,
`MatchmakingSearch.kt:265-315`, `tx.putSearch(uid, …)`), and I found **no server-side hard guard** that
refuses a second enqueue while a match is active. The client normally prevents it, but a bug or a
manipulated client can reach it. **ASSUMPTION/UNVERIFIED:** whether product intends to forbid two
concurrent ranked matches per player. Either way, B's silent loss is worse than A's bounded staleness.

**Rollback:** A's Phase 1 is additive (new D1 table + apply path; Firestore readers untouched behind a
read-source flag) → revert by flipping reads back to Firestore. B revert = disable apply-leg. C revert
is hard (settlement shape changed).

### Q2 — Atomicity + idempotency pattern; seed failure; D1 consistency; two simultaneous matches; safest update

**The pattern (RECOMMENDATION, sketch in §4):** one D1 `batch()` containing
(1) a conditional **delta** `UPDATE balances SET rp = rp + :delta … WHERE player_id = :pid AND NOT
EXISTS (SELECT 1 FROM ranked_events WHERE event_key = :key)` and (2) `INSERT INTO ranked_events …
ON CONFLICT(event_key) DO NOTHING`. Redelivery: the `UPDATE` matches 0 rows (event exists) and the
`INSERT` is a no-op → exactly-once effect.

**Atomicity (FACT, two independent sources):**
- Official D1 Database API (developers.cloudflare.com/d1/worker-api/d1-database/, accessed 2026-11-09),
  verbatim:
  > "Each statement in the list will execute and commit, sequentially, non-concurrently. Batched
  > statements are SQL transactions. If a statement in the sequence fails, then an error is returned
  > for that specific statement, and it aborts or rolls back the entire sequence."
- **Real-D1 measurement:** `Stage0_E8_D1_Atomicity_Report.md` §4 — on a deployed module on real D1
  (account B, 2026-11-01), a failure at **every** statement position rolled back the whole batch with
  **0 partial rows**; replay = **0 writes**; **53/53 checks**. (Account since torn down; exports at
  `D:/cache/stage0/e8-step4-export/`.) This is platform proof of the *engine*, not of the current
  drain code (which is `node:sqlite`-only — UNVERIFIED on real D1).

**Idempotency (FACT + test):** `event_key` unique + `ON CONFLICT DO NOTHING`. **Test (local):**
`d1-drain.test.mjs` dedupe test; `DoStorageTest.kt`
`aConvergedMatchStagesOneLedgerEventAndAReplayStagesNone`. Real-D1 engine: E8 replay 0 writes.

**Seed read failure (RECOMMENDATION + existing test):** fail **closed** — never fold from a guessed or
zero base. This matches the existing invariant: `SettlementDb.kt:693-717` `readSeatInputs` fails closed
on a missing profile; **test** `DoStorageTest.kt` `aMissingProfileFailsClosedAndWritesNothing` and
`aCorruptProfileFailsClosedAndWritesNothing`. If the D1 seed read fails → refuse the settle
(`failed-precondition`), retry; no write.

**D1 consistency / concurrency (FACT):**
- Default reads hit the **primary only**; replica lag exists **only** if you opt into the Sessions API.
  Official read-replication (developers.cloudflare.com/d1/best-practices/read-replication/, updated
  Aug 10 2026, accessed 2026-11-09), verbatim:
  > "To use read replication, you must use the D1 Sessions API, otherwise all queries will continue to
  > be executed only by the primary database."
  > "All write queries are still forwarded to the primary database instance."
  → with no Sessions API, a seed read is **strongly consistent** with the latest committed write.
- **Two simultaneous matches, same player (Option A):** each apply is a single-statement delta `UPDATE`
  inside an atomic batch. Deltas **commute** (`rp+20+30 == rp+30+20`), so even if both folded from the
  same stale seed, **no award is lost or doubled**. **UNVERIFIED:** Cloudflare's exact isolation of two
  *concurrent batches* touching the same row (SQLite is single-writer, implying serialization, but the
  D1 proxy's concurrent-batch behavior is not explicitly documented). **Test needed (does not exist):**
  a real-D1 concurrent-settle test firing two batches at the same `player_id` and asserting the sum.
  This is a **launch gate** (§5 Phase 3).

**Safest update pattern (RECOMMENDATION):** **single SQL `UPDATE` delta**, not read-modify-write.
- The fold is **pre-image-dependent** (FACT, `SettlementDb.kt:798-874`): `tierGap` (no-award if >1),
  opponent `ladderOrdinal(rp)`, `resolveRanked(seat.profile.rp, …)`, `applyDemotionShield`,
  `updateHighestRank`, `accumulateRankedStat` all read the pre-match profile. So a blind delta is
  **not** strictly sequentially equivalent when two matches fold from one stale seed.
- **Delta apply** eliminates the **lost update** (the award is never dropped) at the cost of a
  **bounded** shield/placement/counter staleness in that rare concurrent case. For the RP scalar and
  the additive counters (`rankedGamesPlayed`, `rankedKingCount`, …) delta is exact and commutative;
  `highestRank` is a `MAX`; `tier`/`division` are **derived** from `rp` (`rankAt(rp)`) so they need not
  be stored independently. The **demotion shield / placement state machine** is the only field that
  cannot be made cleanly commutative → it carries the bounded staleness.
- **Read-modify-write** would give strict sequential correctness but needs an **interactive
  transaction D1 does not have** (this is exactly why repo Topology C was rejected,
  `Profile_Authority_Gap.md:70-77`). The portable substitute is a **CAS + retry** (`UPDATE … WHERE rp =
  :readRp`, retry on 0 rows) — more complex; defer unless strict sequential fold is required (Q7).
- **Conclusion:** delta apply is the safest *simple* V1 pattern; it strictly dominates B's absolute
  apply (which loses the whole award). The repo's rejection of D1 was correct about read-modify-write
  difficulty but did not consider the delta pattern, and it then approved a topology (B) with a
  **worse** concurrency bug.

### Q3 — Official free-tier limits (links + dates), over-limit behavior, per-player arithmetic

All pages **accessed 2026-11-09**. Quotes byte-exact.

**Firebase Auth (Spark) — the 50k question, RESOLVED (FACT):**
firebase.google.com/docs/auth, accessed 2026-11-09, verbatim:
> "When upgraded, no-cost (Spark) plan projects will be limited to 3,000 daily active users, and
> pay-as-you-go (Blaze) plan projects will be charged for usage beyond the free tier of 50,000 monthly
> active users."

The page's provider table row reads: **"Email, Social, Anonymous, Custom | 3,000 DAUs (new) |
Unlimited (old)."** The 3,000-DAU / 50,000-MAU figures apply **only after upgrading to Identity
Platform**. **Base Authentication (guest + email) on Spark is Unlimited.** The engineer is right; the
Logto "50k MAU on both plans" claim conflates base Auth with Identity Platform and is **wrong for this
project** (which stays on base Auth, no Identity Platform, no Blaze).
Corroborating: firebase.google.com/docs/projects/billing/firebase-pricing-plans, accessed 2026-11-09:
> "No matter which Firebase pricing plan your project uses, you get full usage of the following
> Firebase products at no charge — even in your production apps and even if you have several million
> users!" (list includes "Authentication (most options)").

**Firestore (Spark) daily quotas (FACT):**
firebase.google.com/docs/firestore/quotas, accessed 2026-11-09:
> "Quotas are applied daily and reset around midnight Pacific time."

Free tier: **1 GiB storage, 50,000 document reads/day, 20,000 document writes/day, 20,000 document
deletes/day** (+10 GiB egress/month). Pricing page (accessed 2026-11-09):
> "you get 20,000 Cloud Firestore document writes and 50,000 document reads every day — at no cost."

**Over-limit behavior (FACT, monthly clause; daily wording UNVERIFIED):**
firebase.google.com/docs/projects/billing/firebase-pricing-plans, accessed 2026-11-09, verbatim:
> "If you exceed the no-cost quota limit in a calendar month for any product, your project's usage of
> that specific product will be shut off for the remainder of that month. This applies to all apps
> registered with that Firebase project. To use that specific product again, you'll need to wait until
> the next billing cycle or upgrade to the Blaze pricing plan."

The **exact daily-over-limit enforcement sentence** for Firestore Spark is **not** on the quotas page
→ **UNVERIFIED** (the daily reset is documented; the precise fail-vs-throttle behavior at the daily
cap is not quoted there). Operationally, expect operations to fail until the midnight-Pacific reset.

**Cloudflare D1 (FACT):**
developers.cloudflare.com/d1/platform/pricing/ (updated **Oct 30 2026**, accessed 2026-11-09):
Free **5,000,000 rows read/day, 100,000 rows written/day, 5 GB storage, 10 databases**. Over-limit,
verbatim:
> "When your account hits the daily read and/or write limits, you will not be able to run queries
> against D1. D1 API will return errors to your client indicating that your daily limits have been
> exceeded."

Paid: 25 B reads + $0.001/M, 50 M writes + $1.00/M, 5 GB + $0.75/GB-month.
developers.cloudflare.com/d1/platform/limits/ (accessed 2026-11-09): **Free 500 MB per database**
(Paid 10 GB), 100 KB SQL statement, 30 s query, **time travel 7 days Free / 30 days Paid**, 100 bound
parameters/query, and **a `batch()` counts as one query** against the per-invocation cap (**50 Free** /
1000 Paid).
> **Correction to repo docs:** some O-06 notes cite "5 GB / 30 days" for D1. **5 GB is the account
> total; the Free per-database cap is 500 MB; Free time travel is 7 days, not 30.** (FACT, limits page.)

**Cloudflare Durable Objects (FACT):**
developers.cloudflare.com/durable-objects/platform/pricing/ (updated **Oct 18 2026**, accessed
2026-11-09): Free **100,000 requests/day (alarm invocations count), 13,000 GB-s/day, 5,000,000 rows
read/day, 100,000 rows written/day, 5 GB**, SQLite-only. Over-limit, verbatim:
> "If you exceed any one of the free tier limits, further operations of that type will fail with an
> error. Daily free limits reset at 00:00 UTC."

WebSocket billing, verbatim:
> "a 20:1 ratio is applied to incoming WebSocket messages... 100 WebSocket incoming messages would be
> charged as 5 requests" (compute-requests billing only).

Paid: 1 M req + $0.15/M, 400 k GB-s + $12.50/M, 25 B reads + $0.001/M, 50 M writes + $1.00/M, 5 GB +
$0.20/GB-month. Limits/lifecycle (modified **2026-10-30**, accessed 2026-11-09): 100 classes Free;
alarm max wall 15 min; **~1000 req/s per object soft**; **eviction after 70–140 s idle is memory-only,
SQLite persists.**

**Cloudflare Workers (FACT):**
developers.cloudflare.com/workers/platform/pricing/ (updated **Oct 2 2026**, accessed 2026-11-09):
Free **100,000 req/day, 10 ms CPU/invocation**; Paid **$5/month**, 10 M req + $0.30/M, 30 M CPU-ms +
$0.02/M; over-limit → errors.

**Per-player-per-day arithmetic (ASSUMPTIONS stated; FACT inputs):**
ASSUMPTION: a ranked match = 4 players, settles once; **DO rows written ≈ 854/match** (FACT, repo E10
note cited in `Stage0_E8_D1_Atomicity_Report.md` and `Stage0_O06_PreLaunch_Checklist.md` item 13).
- **DO writes ceiling:** 100,000 / 854 ≈ **117 matches/day** ≈ 468 player-matches/day. At ~3
  matches/player/day → **~156 daily active players** before DO writes exhaust Free. (Checklist item 13
  says ~80 matches/day ≈ 68 % of Free: 80×854 = 68,320 ≈ 68 % — consistent.) **This is the first
  ceiling, and it is the compute layer shared by A, B and C.**
- **D1 writes (Option A):** per settle ≈ 4 balance UPDATEs + 4 event INSERTs (+ identity upserts) ≈
  8–12 table rows; metered ≈ 2× (row + index, FACT E8 §4) ≈ 16–24/match. 100,000 / 24 ≈ **4,166
  matches/day** — far above the DO ceiling. **D1 is not the bottleneck.**
- **Firestore (Option B):** balance writes ≈ 4 profiles/match = 4 writes; 20,000 / 4 = 5,000
  matches/day from balance alone. **Gameplay (rounds/bids/cards) dominates Firestore volume, not
  balance** (ASSUMPTION; exact gameplay writes/match **UNVERIFIED** — not measured this session).
- **Auth:** unlimited free (FACT above) → no per-player ceiling.

**Cost in dollars:** **$0 at launch** on Free tiers for all options. First paid step is **Cloudflare
Workers Paid $5/month** when DO/Workers volume crosses Free (owner approval). **No Blaze needed.**

### Q4 — Is the Firebase Ranked path working today; what breaks moving balance to D1; every RP touchpoint

**Working today (FACT + UNVERIFIED split):** the Firebase callable Ranked path is **code-complete and
test-covered**: `settleMatch` → `AdminSettlementDb` (transactional fold), 631 `:functions` tests green
(`Stage0_O06_D3_D7_Design.md`, 2026-11-09), plus emulator-gated `SettlementRpEmulatorTest.kt`
(`fourProfileWritesCommitWithTheClaim…`, `aRedeliveredCallReAwardsNothing…`,
`aMissingProfileAbortsEverySeat`, `aNonNumericRpAbortsEverySeat`,
`anUnplacedProfileIsPlacedByItsFirstSettlement`). The `index.js` enumerable-manifest / UMD-ESM trap is
fixed (`native/functions/index.js` load-time guard; `Stage0_O06_DO_D1.md` §7). **UNVERIFIED:** whether
this is **deployed to production Firebase** — pre-launch, 0 users; deploy status not confirmed this
session. "Working" here means code+tests, not a live production observation.

**Every code path that reads or writes `players/{uid}` RP fields (FACT, cited):**

*Writers (server-only):*
- `AdminSettlementDb.kt:161-167` — `writeProfile` `tx.update(players/{uid})` (settlement fold: rp, tier,
  division, demotionShield, highestRankTier/Division, seasonId, placementState, 5 counters).
- `RankedProfileDb.kt:504-508` — `AdminRankedProfileDb.merge` `tx.update` (lazy-init / lazy-season-reset).
- `SeasonResetDb.kt:202-219` — `writeProfiles` batch `update(players/{id})`;
  `SeasonResetRun.kt:694` writes `progressionFields` including `rp`.

*Readers:*
- `SettlementDb.kt:798-874` — `foldRankedProgression` reads `seat.profile.rp` (the fold itself).
- `RankedProfileDb.kt` — `getMyRankedProfile` `loadOnce` (tx read + normalize + lazy reset).
- `LeaderboardDb.kt:481-490` — `readSeasonProfiles` query `players where seasonId == X`;
  `LeaderboardDb.kt:105` `MAX_SEASON_PROFILES = 10_000` (refuse over cap).
- `SeasonResetDb.kt:152-158` — `readAllProfiles` full scan.
- `MatchmakingSearch.kt:282` — `tx.readProfile(uid)` for ranked tier; `:681` `tierOf` reads `rp`.
- `PartyJoinDb.kt:100-101` — `readProfile` `tx.get`; `PartyJoin.kt:297-370` parses `rp`.
- `PlayUnranked.kt:151` and `MatchmakingRequest.kt:104` — field lists include `rp`.
- `DisconnectVoteDb.kt:428` — `playerRef` touches **lastSeenAt only** (not RP; listed to bound the map).

*Client surface (FACT):*
- `firestore.rules:62-76` — `players/{uid}`: `get` owner-only, `list: if false`, `update` whitelist
  `['displayName','avatarInitial','lastSeenAt','currentRoomId','currentMatchId']` → **the client can
  never write `rp`.**
- `native/services/.../PlayerPort.kt` — client writes only displayName/avatarInitial/lastSeenAt/
  currentRoomId/currentMatchId; RP reaches the client via the **settle response** (`StandingsRanked`)
  and the **leaderboard callable** (`LeaderboardPort.kt` → `getRankedLeaderboard`).
  **UNVERIFIED:** `getMyRankedProfile` has **no native client caller** found — confirm whether any
  client uses it before migrating it.

**What breaks moving balance to D1 (RECOMMENDATION impact):** every reader above must read D1 instead
of Firestore (or join Firestore profile name/avatar with D1 ranked fields). That is the **~8-path
migration** priced in §2. The demotion-shield/placement state and the season-reset sweep need a D1
equivalent. `firestore.rules` and Auth are **unchanged** (security not traded). The split means
`getMyRankedProfile`/leaderboard read **two stores** (Firestore for name/avatar, D1 for rp/tier) unless
the whole ranked profile moves to D1 — a data-model cost the owner should accept explicitly (§6).

### Q5 — Are PR #199 Steps 4 and 5 independent of the balance decision?

**YES (FACT, cited).**
- **Step 4 (`reclaimOnce` on `TimeoutDb`):** `TimeoutResolutionDb.kt:710-772` reads the **match document
  and the inactivity marker only** — it touches **no profile and no RP**. It is a seat-reclaim path,
  not a settlement path. Independent of where the balance lives.
- **Step 5 (port goldens):** the goldens test `foldRankedProgression` over **seeded profiles** — they
  assert the fold *logic*, not the storage location. They stay valid under A, B or C.
- Corroborating: `Stage0_O06_RP_Port_Design.md` D8 — "reclaimOnce is not a settlement dependency."

**RECOMMENDATION:** Steps 4 and 5 can proceed and merge on their own merits regardless of the A/B/C
choice. Do **not** block them on this decision.

### Q6 — Security: client influence on RP; risk of uid in `match_outbox`

**Client influence on RP (FACT):** **none directly.** `firestore.rules:62-76` excludes `rp` from the
client write whitelist; RP is computed **server-side only** by `foldRankedProgression`
(`SettlementDb.kt:798-874`) inside a trusted callable that receives a **verified uid**. The phone
influences RP only through gameplay outcomes (scores/winners), which are server-authoritative. This
holds under A, B and C — **security is not traded for cost** (owner hard constraint satisfied).

**uid in `match_outbox` (FACT + ASSUMPTION):** the outbox carries the **raw uid**
(`DoSchema.kt` `match_outbox(event_key, kind, match_id, uid, payload, occurred_at)`), owner-accepted in
`Stage0_O06_D3_D7_Design.md` (2026-11-09): deleted at drain, **no uid/payload in logs**. The D1 audit
table `ranked_events` uses **`player_id NOT NULL`** (Internal Player ID, `DoStorage.kt:357-368`), not
uid. **Residual risk (ASSUMPTION):** a Firebase uid is a pseudonymous identifier (not email/PII), but
if the drain fails, outbox rows **persist in DO SQLite during backoff** → uid sits there until drained;
a breach of that storage exposes uids. **Mitigations:** (1) keep logs free of uid/payload (checklist
item 10); (2) **RECOMMENDATION** — replace the outbox `uid` with `player_id` too in a later slice, so no
raw uid leaves the DO. **Test for log hygiene:** no dedicated test exists → UNVERIFIED; add a log-scan
assertion in Phase 3.

**Fail-closed (FACT + test):** a missing/corrupt seed profile aborts the whole settlement
(`SettlementDb.kt:693-717`; `DoStorageTest.kt` `aMissingProfileFailsClosedAndWritesNothing`,
`aCorruptProfileFailsClosedAndWritesNothing`). Option A's D1 seed read must inherit this — **never**
fold from a zero/guessed base on a read failure.

### Q7 — What would change the recommendation

1. **Real-D1 concurrent-batch isolation fails the gate** (Q2 UNVERIFIED): if two concurrent batches on
   the same `player_id` do **not** serialize the deltas → move to CAS+retry or Option C.
2. **Owner refuses the ~8-reader migration** (effort/risk): fall back to **B-fixed** — but the
   export-leg lost update **must** be fixed first (transactional re-fold or delta apply). B-as-approved
   is not launch-safe.
3. **Strict sequential fold correctness is mandatory** (no bounded shield/placement staleness
   acceptable): Option C, or A with a CAS+retry apply step (more complex), not plain delta A.
4. **Volume crosses the DO Free ceiling (~117 matches/day):** Workers Paid **$5/month** (owner
   approval) — affects all options equally (DO is the shared compute layer).
5. **The whole profile must stay in Firestore for app/data-model unity:** B-fixed keeps readers
   unchanged; A splits ranked fields (D1) from name/avatar (Firestore).
6. **Blaze ever approved:** Firestore interactive transactions give full sequential correctness with
   less migration — but the owner forbids Blaze without explicit approval, so this is out of scope now.

---

## 4. Proposed D1 schema + atomic/idempotent SQL sketch (NO deployment)

**RECOMMENDATION. Nothing here is provisioned.** `player_id` is the Internal Player ID
(`Stage0_O06_Internal_Player_ID_Design.md`, random v4 UUID, no PII). `tier`/`division` are **derived**
from `rp` via `rankAt(rp)` and need not be authoritative columns.

```sql
-- One balance row per player. rp is the authority; counters are additive;
-- highest_rank is a MAX; shield/placement carry the bounded-staleness merge.
CREATE TABLE IF NOT EXISTS balances (
  player_id            TEXT PRIMARY KEY,
  rp                   INTEGER NOT NULL DEFAULT 0,
  demotion_shield      TEXT,                 -- state-machine JSON; bounded-staleness field
  highest_rank_tier    INTEGER NOT NULL DEFAULT 0,
  highest_rank_div     INTEGER NOT NULL DEFAULT 0,
  placement_state      TEXT,                 -- bounded-staleness field
  season_id            TEXT,
  ranked_games_played  INTEGER NOT NULL DEFAULT 0,
  ranked_king_count    INTEGER NOT NULL DEFAULT 0,
  ranked_second_count  INTEGER NOT NULL DEFAULT 0,
  ranked_third_count   INTEGER NOT NULL DEFAULT 0,
  ranked_koz_count     INTEGER NOT NULL DEFAULT 0,
  updated_at           INTEGER NOT NULL
);

-- Audit + idempotency ledger. event_key unique => redelivery is a no-op.
CREATE TABLE IF NOT EXISTS ranked_events (
  event_key   TEXT PRIMARY KEY,              -- e.g. 'settle:{matchId}:{playerId}'
  kind        TEXT NOT NULL,
  player_id   TEXT NOT NULL,
  match_id    TEXT NOT NULL,
  delta       INTEGER NOT NULL,
  payload     TEXT,                          -- no raw uid; player_id only
  occurred_at INTEGER NOT NULL
);
```

**The atomic, repeat-safe apply — one `batch()` (two statements):**

```sql
-- Statement 1: apply the delta ONLY if this event has not already landed.
UPDATE balances
   SET rp                  = rp + :delta,
       ranked_games_played = ranked_games_played + :gamesInc,
       ranked_king_count   = ranked_king_count   + :kingInc,
       ranked_second_count = ranked_second_count + :secondInc,
       ranked_third_count  = ranked_third_count  + :thirdInc,
       ranked_koz_count    = ranked_koz_count    + :kozInc,
       highest_rank_tier   = MAX(highest_rank_tier, :peakTier),
       highest_rank_div    = MAX(highest_rank_div,  :peakDiv),
       updated_at          = :now
 WHERE player_id = :pid
   AND NOT EXISTS (SELECT 1 FROM ranked_events WHERE event_key = :key);

-- Statement 2: record the event; unique key absorbs redelivery.
INSERT INTO ranked_events (event_key, kind, player_id, match_id, delta, payload, occurred_at)
VALUES (:key, 'settle', :pid, :matchId, :delta, :payload, :now)
ON CONFLICT(event_key) DO NOTHING;
```

**Why this is safe:** the batch is one transaction (Q2 FACT). On redelivery, statement 1 matches **0
rows** (the event exists) and statement 2 is a no-op → **exactly-once effect**. `rp` and the counters
are **commutative deltas** → concurrent same-player applies sum correctly with **no lost award**.
`tier`/`division` are read back as `rankAt(rp)`. **Bounded-staleness fields** (`demotion_shield`,
`placement_state`) are merged from the fold's pre-image; in the rare concurrent case they may reflect
a slightly old base — documented, and strictly better than B's whole-award loss. **Shield/placement
merge is the one piece that needs a careful, tested rule** (Phase 1 test below); if strict sequential
correctness is later required, swap statement 1 for a CAS (`… AND rp = :readRp`) + retry (Q7).

**Seed read (strongly consistent, primary-only by default — Q2 FACT):**
```sql
SELECT rp, demotion_shield, highest_rank_tier, highest_rank_div, placement_state,
       season_id, ranked_games_played, ranked_king_count, ranked_second_count,
       ranked_third_count, ranked_koz_count
  FROM balances WHERE player_id = :pid;
```
Missing row → **fail closed** (inherit `SettlementDb.kt:693-717`); never fold from zero.

---

## 5. Phased implementation plan (tests + rollback per phase; Phase 1 minimal)

**RECOMMENDATION. Every cloud action is owner-gated (§6). No deploy in Phases 1–2.**

### Phase 1 — minimal, local only (no provisioning, no deploy)
- Add `balances` + `ranked_events` schema and the delta-apply batch to the local stand-in
  (`node:sqlite`), behind a read-source flag; Firestore readers untouched.
- Implement the seed-read-fails-closed path.
- **Tests (must pass before Phase 2):**
  - delta apply lands rp + counters once; **redelivery is a no-op** (extend `d1-drain.test.mjs`).
  - **two concurrent applies, same player, sum correctly** (new test; local proof of commutativity).
  - **shield/placement merge rule** golden (new test; the bounded-staleness field).
  - missing/corrupt seed → fail closed, 0 writes (mirror `DoStorageTest.kt`).
  - existing suites stay green: authority-core, `:functions`, worker (counts in
    `Stage0_O06_PreLaunch_Checklist.md`: 162 / 631 / 64).
- **Rollback:** delete the flag/table; nothing else changed. Additive → trivial revert.

### Phase 2 — migrate readers, local only
- Move the ~8 RP readers (Q4 map) to D1 behind the flag; season-reset sweep on D1; leaderboard query
  on D1 (keep the 10,000 cap, `LeaderboardDb.kt:105`).
- **Tests:** each migrated path golden vs the Firestore baseline; leaderboard ordering; season reset
  idempotence; `getMyRankedProfile` (confirm a caller exists first — Q4 UNVERIFIED).
- **Rollback:** flip the read-source flag back to Firestore (data still mirrored during transition).

### Phase 3 — real-D1 launch gate (OWNER APPROVAL to provision; still no public deploy)
- Provision **one** D1 database (Free), bind it, run the **same** Phase 1–2 assertions on **real D1**.
- **Mandatory new tests (do not exist today):**
  - **real-D1 concurrent-batch isolation** (Q2 UNVERIFIED) — two batches, same `player_id`, assert sum.
  - real-D1 batch atomicity at every failure position (re-confirm E8 §4 on the *current* code).
  - real-D1 replay = 0 writes.
  - **log-hygiene scan**: no uid/payload in logs (Q6; no test exists today).
- **Rollback:** unbind D1; flag back to Firestore; delete the database (owner-gated).

### Phase 4 — cutover + decommission Firestore RP (OWNER APPROVAL to deploy)
- Pre-launch (0 users) → migration of existing balances is trivial/none. Flip reads to D1, stop writing
  Firestore RP, keep Firestore for name/avatar/currentMatchId.
- **Tests:** end-to-end real match → settle → D1 balance → leaderboard; replay; concurrent settle.
- **Rollback:** re-enable Firestore RP writes from the D1 snapshot; readers flag back.

**Steps 4 & 5 of PR #199 run independently of all phases (Q5).**

---

## 6. Open decisions needing owner approval

1. **Confirm Option A** (D1 authority) vs the repo-approved Option B — and acknowledge the
   **naming collision** (§ header) so "Topology A" in older docs is not mistaken for brief Option A.
2. **Accept the bounded concurrent-fold limit** (shield/placement staleness; RP award never lost) — or
   demand strict sequential correctness (→ CAS+retry or Option C, more effort).
3. **Accept the data-model split** (ranked fields in D1, name/avatar in Firestore) — or move the whole
   ranked profile to D1.
4. **Approve provisioning ONE real D1 database** (Free) for the Phase 3 gate. No account/token/billing
   change happens until this is given.
5. **Approve any deploy** (Phase 4) explicitly; staging stays untouched until then.
6. **Approve Workers Paid $5/month** only when volume crosses the DO Free ceiling (~117 matches/day).
   **No Blaze** is requested or needed.
7. **Merge gate:** PR #199 Steps 4/5 may merge on their own merits (Q5); the balance phases merge only
   when their phase tests are green with **0 skipped**.
8. **Decide whether to forbid two concurrent ranked matches per player** server-side (Q1) — this
   shrinks the concurrency window for any option.

---

## 7. UNVERIFIED list (honest gaps)

1. **Production Firebase deploy status** of the Ranked callable path — code+tests verified, live
   production observation not made (pre-launch, 0 users).
2. **Exact Firestore Spark daily-over-limit enforcement wording** — the daily reset is documented; the
   precise fail-vs-throttle sentence at the daily cap is not on the quotas page (the monthly shut-off
   clause IS verified, §3/Q3).
3. **Real-D1 concurrent-batch isolation** for two batches on the same `player_id` — SQLite single-writer
   implies serialization, but Cloudflare's D1 proxy concurrent-batch behavior is not explicitly
   documented; **no test exists** → Phase 3 gate.
4. **Current drain code on real D1** — `d1-drain.js`/`match-do.js` are tested on `node:sqlite` only; E8
   proved the *engine* atomic on real D1 (53/53, 2026-11-01), not this exact drain. Phase 3 re-verifies.
5. **Read-your-writes inside a single D1 batch** (statement 2 seeing statement 1's effect) — not spelled
   out in the docs; pinned by `node:sqlite` tests + E8; re-verify at the Phase 3 gate.
6. **Whether a player can be seated in two concurrent ranked matches** — no server-side hard guard found
   (`MatchmakingSearch.kt:265-315`); client normally prevents it; product intent unconfirmed.
7. **`getMyRankedProfile` native client caller** — none found; confirm before migrating it.
8. **Exact gameplay Firestore writes/match** — not measured; the "gameplay dominates Firestore volume"
   claim is an ASSUMPTION.
9. **Tests not re-run this session** — green counts (162/631/64) are cited from
   `Stage0_O06_PreLaunch_Checklist.md` / `Stage0_O06_D3_D7_Design.md` (2026-11-09), not re-executed here
   (analysis-only mode).
10. **Log-hygiene (no uid/payload in logs)** — asserted by design (`D3_D7_Design.md`), **no dedicated
    test exists** → add in Phase 3.

---

### Source register (all accessed 2026-11-09; page "updated/modified" dates noted)

| Source | URL | Page date |
|---|---|---|
| Firebase pricing plans | firebase.google.com/docs/projects/billing/firebase-pricing-plans | accessed 2026-11-09 |
| Firebase Auth overview | firebase.google.com/docs/auth | accessed 2026-11-09 |
| Firestore quotas | firebase.google.com/docs/firestore/quotas | accessed 2026-11-09 |
| Firestore transactions | firebase.google.com/docs/firestore/manage-data/transactions | accessed 2026-11-09 |
| D1 pricing | developers.cloudflare.com/d1/platform/pricing/ | updated 2026-10-30 |
| D1 limits | developers.cloudflare.com/d1/platform/limits/ | accessed 2026-11-09 |
| D1 Database API (`batch`) | developers.cloudflare.com/d1/worker-api/d1-database/ | accessed 2026-11-09 |
| D1 read replication | developers.cloudflare.com/d1/best-practices/read-replication/ | updated 2026-08-10 |
| DO pricing | developers.cloudflare.com/durable-objects/platform/pricing/ | updated 2026-10-18 |
| DO limits / lifecycle | developers.cloudflare.com/durable-objects/platform/limits/ | modified 2026-10-30 |
| Workers pricing | developers.cloudflare.com/workers/platform/pricing/ | updated 2026-10-02 |

*Repo evidence: `Stage0_E8_D1_Atomicity_Report.md` (real-D1 53/53, 2026-11-01); code paths cited inline.*