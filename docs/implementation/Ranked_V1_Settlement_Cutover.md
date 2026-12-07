# Ranked V1 settlement cutover record

- **Date:** 2026-12-07
- **Status:** RECORD of owner decisions already taken. Documentation and contract pins only — this record does not deploy, commit, migrate or reconfigure anything.
- **Context:** `feature/v1-auth-identity`, HEAD `8308346` (Agent 3 contract-pinning pass).
- **Does not change:** any decision record, `firestore.rules` or `firestore.rules.sha256`, routing logic, or any `src/**` file.

## 1. Owner decisions (governing)

These five are owner decisions of record. They are restated here for the settlement
work; where an older document disagrees, the owner decision wins.

1. **Ranked is deferred from V1.** V1 ships `ROOM` and `UNRANKED` only
   (`docs/decisions/2026-11-13-ranked-deferred-from-v1.md`). The Ranked routing
   code is prepared as **future/V2 work**; it is **not activated in V1**. `RANKED`
   stays a valid `mode` value in code and rules, but V1 has no entry, creation or
   matchmaking path for it. Preparing the code is not a V1 feature.
2. **Worker-down fails safe.** If the Worker is unavailable, or ingestion races a
   document that is not yet converged (`NOT_FOUND` / `FAILED_PRECONDITION`), the
   client shows **"try again later"**. There is **NO fallback to the Firebase
   callable** for that attempt. A retry is a new attempt, not a silent second path.
3. **A single-path cutover flag is approved.** Exactly **one** settlement path may
   be active at a time, **never both**. The flag is one value
   (`SettlementPath.WORKER` or `SettlementPath.LEGACY_CALLABLE`, built through
   `SettlementCutover`), not two independent switches.
4. **Match ingestion runs only on `status == "complete"`,** and the **Worker's
   privileged Firestore read via the provisioned service account is approved**.
   The poll queries completed matches with a bounded overlap window and re-checks
   the status locally before ingesting; the credential comes from Worker Secrets,
   never the repository. The ingestion seam re-validates the whole payload and
   carries no user uid.
5. **Firebase stays on Spark (no Blaze), and `firestore.rules` is frozen** — no
   edit and **no SHA re-pin**. The rules file and `firestore.rules.sha256` are
   read-only for this work. Any future rules change needs its own owner approval
   plus a lockstep re-pin, which this record does not grant.

## 2. Dual-path double-claim risk

The exactly-once guarantee is a property of **one** settlement authority: the DO's
settle-once claim on the Worker path, or the Firestore transaction on the legacy
path. If both paths were live for the same match, each could independently decide
it owns the settlement:

- both could claim and both could award RP → **double credit**;
- or one could partially write before the other claims → divergent claim,
  ledger and profile state, with no single source of truth to reconcile from.

The cutover flag removes the risk by construction (**one** enum value, one
factory). Two consequences follow:

- **Never enable both to "compare" or to hedge.** A comparison runs in a test or
  a separate environment, not as two production paths.
- **No automatic fallback on Worker failure** (decision 2). A fallback *is* a
  second path for that request; the correct behaviour is to fail safe and retry
  later, after the single active path is healthy.

## 3. Cutover checklist

Pre-cutover (owner gates; all must be true):

- [ ] `WORKER_BASE_URL/health` answers **200** (see §4).
- [ ] **Firestore composite index on `(createdAt, status)`** for the `matches`
      collection is created in the project. This is an **owner pre-deploy gate**:
      the completed-match query filters on `status` and the `createdAt` window;
      without the index the query fails and ingestion cannot run. The index is
      not created by this record.
- [ ] Service account provisioned as a Worker Secret
      (`FIREBASE_SERVICE_ACCOUNT_JSON`) and `FIREBASE_PROJECT_ID` set; privileged
      read approved (decision 4).
- [ ] D1 binding (`DB`) and the `ranked_events` / `identities` schema present.
- [ ] `firestore.rules` byte-identical to the pinned `firestore.rules.sha256`
      (verify only — **no re-pin**), and Firebase remains on **Spark**.
- [ ] Worker suite green: **18 files, 190 tests, 0 fail, 0 skipped**.
- [ ] Exactly one settlement path selected in the flag.

Cutover (owner-approved deploy only):

- [ ] Set `SettlementCutover` to exactly one path (`WORKER` for the Worker path,
      `LEGACY_CALLABLE` to stay on the legacy path).
- [ ] Deploy only after the owner says go. This record performs no deploy.
- [ ] Settle one real match end-to-end; confirm exactly **one** claim, **one**
      ledger row per seat and **one** profile write.
- [ ] Replay the same match: no second delta, no second profile write.

Verification after cutover:

- [ ] `you.previousRp + delta` equals the single profile write.
- [ ] `ranked_events` has one row per match/seat; `applied_at` is stamped only
      after the apply leg, and the outbox row is gone after a confirmed drain.
- [ ] Logs contain counts/status only: no uid, email, token, event key or value.

## 4. Rollback checklist

Triggers: Worker settlement erroring, wrong RP, a suspected double write, or the
Worker being unavailable for longer than the owner accepts.

- [ ] **Do not auto-fallback** (decision 2). Fail safe with "try again later".
- [ ] Stop new Worker settlements and let in-flight settlement calls finish (or
      enumerate them) **before** changing the flag.
- [ ] Compare the DO claim, `ranked_events` and the profile RP to find any match
      that may have settled on the Worker path.
- [ ] Flip the **single** flag back to `LEGACY_CALLABLE` — never run both.
- [ ] Retry only matches whose claim shows they did not settle; the claim is the
      idempotency anchor, so do not manually add RP.
- [ ] Record the rollback, the reason and the affected matches; a re-cutover
      needs the owner's approval.
- [ ] Never delete or rewrite a ledger row to "fix" a balance; reconcile against
      the claim.

## 5. Environment and deployment facts

- **`WORKER_BASE_URL` = `https://estemshan-ranked.ehabselbarbary.workers.dev`**
- **Verified 2026-12-07 (read-only, no deploy):**
  `curl.exe -s -w "%{http_code}" https://estemshan-ranked.ehabselbarbary.workers.dev/health`
  → **200**, body
  `{"ok":true,"service":"estemshan-ranked","runtime":"cloudflare-worker","callables":["engineSmoke","settleMatch","resolveDecisionTimeout"]}`.
- The health response is the public manifest: `settleMatch` is a public
  callable; `ingestMatch` is not listed and must never appear there.

## 6. Contract pins in the test suite

The 18-file Worker suite (`native/worker/package.json` → `scripts.test`) now
pins:

- `ingestMatch` is a `requiresUid: false` DO seam at `/rpc/ingestMatch`
  (`src/do-rpc.js`): it is **never** in `CALLABLES`, has no callable handler, and
  has no outer HTTP route. Only the scheduled match poll reaches it through the
  `MATCH_DO` namespace, with no uid.
- `/call/settleMatch` stays a public callable with the unchanged envelope:
  `{ data: { matchId } }` → `{ result }`, forwarded to the DO at `/rpc/settle`
  with `{ uid, data }`.
- The outbox → `ranked_events` → apply → ack chain stays exactly once across
  redelivery and paging, with no uid or value in any log line.

## 7. What this record does not do

- No code, routing, rules, decision-record or deployment change beyond the
  contract-pinning tests and this document.
- No new Firestore index is created here; `(createdAt, status)` is recorded as an
  owner pre-deploy gate.
- No commit, push, deploy, install or migration.
