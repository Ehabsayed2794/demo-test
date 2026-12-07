# O-06 — Pre-launch checklist (everything deferred, one place)

**Date:** 2026-11-09 · **Status:** Living checklist — every item here is deferred or gated. Nothing below is done; nothing below is authorized to deploy.
**Owner:** the owner is the only approver for every gate. **Branch:** `feat/o06-do-sqlite` (PR #199 open, unmerged).

> Owner rulings applied 2026-11-09:
> 1. `node:sqlite` accepted as the local D1 stand-in **temporarily** — real D1/workerd verification is a launch gate (item 1).
> 2. Real D1: **later, not now** — decide when needed (item 2).
> 3. `uid` in `match_outbox`: accepted **on condition** rows are deleted at drain (pinned by test) and uid never appears in logs (drain now logs counts only; audit grep is item 10).
> 4. R25 stays fail-closed on the DO path until before launch (item 3).
> 5. **PR #199 must not merge yet.** Steps 4 and 5 happen first (items 8–9).
> 6. No commit / merge / deploy / settings change without explicit owner approval.

---

## Launch-gating (nothing launches until these are closed)

1. **Real D1 + workerd verification before launch.** The whole D3/D7 path was verified locally only with `node:sqlite`. Before launch: run on workerd (Miniflare or a throwaway Free account) with a real `env.DB` binding — the `alarm()` wake-up, `D1.batch()` atomicity, DO eviction-before-drain recovery (kill between commit and drain, confirm rows persist and re-drain exactly once), and the re-armed-backoff path. This is the honest price of the provisional ruling (owner decision 1).
2. **Real D1 provisioning (owner-gated, later).** `wrangler d1 create` (Free plan; check which account) + `[[d1_databases]]` in `wrangler.toml` + one deploy. Verify the exact Free quotas (5M rows read/day, 100k written/day, 5 GB, 10 DBs; exceed ⇒ errors, never charges) at target volume (80 matches/day). Delete path: `wrangler d1 delete <name>` + remove binding. **Do nothing to D1 or Cloudflare until the owner says go.**
3. **R25 repeat detector on the DO path — implemented DO-locally; cross-match limit remains.** Owner ruling 2026-12-01 #4 supersedes the fail-closed / owner-waiver option: the authority path must read corrections before launch, and it does — without any D1/Firestore read in the settlement stretch (item 16). `appendLedger` mirrors each `CORRECTED` record into the per-match DO's own `corrections_window` table in the same post-commit stretch (same resolved `appendedAt` as recency key); `readCorrectionWindow()` reads that table newest-first, bounded to `SettlementLedger.DETECT_WINDOW` (50). A corrupt row fails the read closed (the detector logs `S62_LEDGER_READ_FAILED`; the already-committed settlement stands). Pinned by `DoCorrectionWindowTest` and `DoStorageTest`'s R25 block (empty window, 60-row bound, corrupt-row fail-closed, no uid/payload in log lines). **Known limit — not implemented:** the window is per-match (one DO per match), so the same player/table corrected in *other* matches is invisible to this read and cross-match repeat detection cannot fire from it (cf. the `Stage0_E9_Recovery_Report.md` pointer: platform evidence does not prove cross-match repeat detection). Do not add a D1 read to the DO authority path or settlement stretch to close this (item 16); any future cross-match detector must run outside that stretch.

## Required for the DO path to settle ANY match end-to-end

4. **Seed milestone (Profile Snapshot).** DO-path settlement fails closed without seeded profiles ("no players/ profile"). Needs owner decisions: topology A (Firebase `onDocumentCreated` → Worker `/rpc/seedProfiles` → DO), service-to-service auth (option 2 recommended), settle-before-seed policy, deploy of the trigger + route, and the sweeper question — then implementation + tests.
5. **Export leg milestone (D6 completion).** RP progression committed by DO is invisible to the app until it reaches Firestore `players/{uid}`: Firebase `onSchedule` apply-leg (poll → `update()` absolute folded values → `/call/ackEvents`), the `/rpc/exportEvents` route, `applied_at` plumbing on `ranked_events`, Firestore rules untouched. Requires items 1–2 first.
6. **DO end-to-end acceptance.** create → seed → settle → export → apply → re-seed converged — the milestone gate from `Stage0_O06_Export_Leg_Design.md`. Only then is the DO path a shippable settlement authority.

## PR #199 readiness

7. **Merge gate (owner decision, not before).** RP Port Design's gate: `:authority-core` compiles firebase-free ✔ and has **268** `@Test` sources in `src/jsTest` (not the stale "161/161"), `:functions` has **662** `@Test` sources (not the stale "631/631"), worker `npm test` is green at 18 files / 190 tests — 0 skipped ✔ — plus owner review. Items 8–9 below are now CLOSED (evidence there). **Do not merge until the owner says.**
8. **Step 4 — `reclaimOnce` on `TimeoutDb` — IMPLEMENTED (not "Not started").** Core orchestration at `TimeoutResolutionDb.kt:710-772`; DO adapter at `DoStorage.kt:620-714` (inactivity read/write at :695-712); WorkerApi export `reclaimInactiveSeat` at `WorkerApi.kt:128-148`, DO route `/rpc/reclaim` at `do-rpc.js:28` (`requiresUid: true`), deliberately NOT a public callable. D8 (`RP_Port_Design.md:53-57`) allows implementation or fail-closed; the implemented branch was taken. Introduced in `127ae3e` (2026-11-09) and wired in `072c60f`. Real-SQLite coverage: `DoStorageTest.kt:735-876` (reclaim success, carried count, missing doc, corrupt-row fail-closed). This checklist line was stale on both counts.
9. **Step 5 — RP goldens ported to real SQLite — IMPLEMENTED (not "Not started").** `RpGoldenPortTest.kt` (authority-core jsTest) is a 63-test, ~2,066-line port of the RP/ledger goldens onto `node:sqlite`; introduced in `f79248b` (2026-11-09, "43 tests") and extended in `57a45b7`, `6a8a935`, `72c117e`, `ae732b5`. The `DoStorageTest.kt` RP/outbox sections (:348-423, :476-587) and `DoCorrectionWindowTest.kt` (:36-298) add real-SQLite evidence. Original `:functions` goldens remain unchanged as Admin-path evidence. Deliberately NOT ported (documented at `RpGoldenPortTest.kt:56-63`): fake-observable write-order/read-count goldens and live-emulator goldens. This checklist line was stale.

> **Pointer, 2026-12-02 (owner; the text above is history).** The owner accepted the E9 platform
> evidence recorded in `docs/implementation/Stage0_E9_Recovery_Report.md`: a real DO on account B
> was naturally evicted after >3 minutes idle and the DO→D1 outbox survived with two
> `profileUpdate` events, one per seeded human seat. The acceptance is explicitly of **natural**
> eviction — no dashboard-forced eviction or timestamp exists, and the settlement was staged by a
> temporary fixture, not the app. The merge-gate condition that depended on E9 is therefore
> **closed**; items 8–9 and the owner's final merge decision remain as written above. This pointer
> does not deploy anything and does not merge PR #199 by itself.

## Internal Player ID — remaining phases

10. **UID hygiene audit (owner ruling 3).** Verify **no** log line anywhere logs a uid or a payload: drain logs counts only (fixed 2026-11-09); `S62_*` lines print matchId/counts/kinds only. Grep the Worker/DO/core for anything else before launch.
11. **Player ID migration (Phase 2+).** Re-key `profiles`, `timeout_counts`, `settlement_claim`, D1 `ranked_events` consumption, and eventually the Firebase `:functions` path onto `player_id`; keep one D1 ledger; zero-user backfill is trivial today. Design: `Stage0_O06_Internal_Player_ID_Design.md`.
12. **Anonymous → registered linking — UNSUPPORTED in V1 (owner ruling 2026-12-06, T7 CLOSED).** A guest who registers (email sign-up or Google sign-in) is signed in as a **new uid**; guest progress is not carried over. Do not call `linkWithCredential` and do not fork the guest uid. No `identities` change is needed because V1 never links; the new registration is a separate account. Pointer: `docs/decisions/OPEN_QUESTIONS.md` §C T7.

## Operations / cost ceiling

13. **Cost verification at launch volumes.** D1 meters measured via `meta.rows_read/written`; DO rows written ~854/match (68% of Free at 80/day) — re-check against real counters on the Free plan; Workers Paid ($5/mo) only with explicit owner approval when real players exist; never auto-enable.
14. **Firebase stays Spark + base Auth.** No Identity Platform upgrade on Spark (3,000 DAU/day trap), no Blaze, no phone auth. Firebase Console → Auth → Usage reviewed monthly (no MAU alerts exist — manual watch).
15. **Two-account Cloudflare is rejected.** One account, one ledger.

## Rejected / never

16. No Firestore read on the DO authority path (D6). No D1 read inside the settlement stretch (D3). No PII (email/phone) in `identities`/`players`/`ranked_events`. No `match_outbox` row survives a successful drain. No merge/deploy/billing without owner approval.

## RP balance in D1 (Option A, owner-approved 2026-11-09)

17. **Real D1 concurrent-write isolation test (launch gate).** Two concurrent `batch()` calls against the same `player_id` on a **real** D1 database (not `node:sqlite`), asserting both deltas land and sum exactly once. `node:sqlite` is single-writer and cannot prove D1's concurrent-batch behaviour — this test is meaningless locally and must run on the provisioned database before launch. Design: `Stage0_O06_NonCommutative_Fields_Design.md` §6 test 9.
18. **Drain on real D1 (launch gate).** The current drain (`native/worker/src/d1-drain.js` → `match-do.js` `alarm()`) is verified on `node:sqlite` only. Before launch: run it against a real `env.DB` binding — the `alarm()` wake-up, `batch()` atomicity at every failure position, and re-delivery absorbed by `event_key` dedupe. Note: the **balance** apply (`native/worker/src/rp-apply.js`) is synchronous at match end and must never use this drain (design note §4); this item covers the audit-ledger drain only.
19. **`getMyRankedProfile` native caller check (before migrating it).** The callable is exported (`native/functions/.../RankedProfileExports.kt:26-27`, `native/functions/index.js:31`) and tested (`S63AbuseCoverageTest.kt:508`), but no caller was found in `native/services`, `native/app`, or `src/` (checked 2026-11-09). Confirm whether any client uses it before migrating it to D1 in Phase 2 — if no caller exists, do not migrate dead surface.

---

## What already exists (evidence, not aspiration)

- `:authority-core` **268** `@Test` sources in `src/jsTest` (includes `RpGoldenPortTest`, `MatchIngestTest`, `DoCorrectionWindowTest`) · `:functions` **662** `@Test` sources · worker `npm test` **18 files / 190 tests** (0 skipped). These are source counts, not a single-run tally; run offline before relying on them.
- Exactly-once pinned at both layers: claim-replay/restart re-read (`aMatchSettledThenReReadByAFreshAdapterNeverDoubleCounts`, `aConvergedMatchSettlesCorrectsClaimsAndReplays`), ledger-dedupe at the drain (`aConvergedMatchStagesOneLedgerEventAndAReplayStagesNone`, node: two-failed-ticks-then-success, re-delivery absorbed, rollback-atomic).
- `identities` in central D1 stand-in (`node:sqlite`); cross-match `player_id` stability pinned at both layers (`theSameUidResolvesToOnePlayerIdAcrossIndependentMatches`, node: two-matches-one-player_id).
- Design + failure matrix: `Stage0_O06_D3_D7_Design.md` (§2), `Stage0_O06_Internal_Player_ID_Design.md`.
- **Known deliberate gaps (all listed above):** real D1/workerd (1–2), R25 cross-match limit (3 — DO-local window implemented, cross-match repeat detection not implemented), seed (4), export leg (5), apply-leg (5), PR #199 merge (7). Steps 4–5 are CLOSED (items 8–9), not gaps.

## Owner rulings (2026-11-09)

1. `node:sqlite` accepted as the local D1 stand-in **temporarily**; a real D1/workerd verification is a **launch gate** (item 1 above).
2. Real D1: **later, not now**; owner will call when needed.
3. `uid` in `match_outbox`: accepted — **conditions:** rows deleted at drain (pinned by test) and no uid/payload in logs (drain logs counts only; pre-launch grep is item 10).
4. R25 deferred to the pre-launch list (item 3).
5. **PR #199 not merged; Steps 4 and 5 happen first** (items 8–9).
6. No commit / merge / deploy / settings change without explicit owner approval.
