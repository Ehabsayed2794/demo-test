# O-06 D3/D7 — implementation design: the outbox, the alarm drain, and the Ranked ledger

**Date:** 2026-11-09 · **Status:** **Design + implementation-on-branch (2026-11-09), uncommitted. NOT deployed; NO real D1 exists; PR #199 stays unmerged.**
**Branch:** `feat/o06-do-sqlite` · **Answers:** owner's Q4 (what happens if a D1 call fails during settlement), and records the `player_id` decision for the D3/D7 tables.
**Builds on:** `Stage0_O06_RP_Port_Design.md` D7, `Stage0_O06_Authority_Storage_Design.md` D3, `Stage0_O06_Internal_Player_ID_Design.md` (2026-11-09 corrected).

**Implementation status (2026-11-09, all UNCOMMITTED in the working tree):**
- `DoSchema.kt`: `match_outbox` table.
- `DoStorage.kt`: `D1_LEDGER_SCHEMA` (`ranked_events`) added alongside `CENTRAL_SCHEMA`; `appendLedger` implemented (posts the S62 record to `match_outbox`, sentinel-resolved, `INSERT OR IGNORE` on the event_key); `readCorrectionWindow` — since implemented over the DO-local `corrections_window` table (bounded newest-first; a corrupt row fails the read closed; see the §3.2 update).
- `native/worker/src/d1-drain.js` (new): `buildDrainSteps` / `drainOnce` / `outboxBackoff` — drains rows to D1, resolves `player_id` inside the batch.
- `native/worker/src/match-do.js`: `alarm()` + `armOutboxAlarm()` (armed after each successful RPC; envelope unchanged).
- Evidence: `:authority-core:jsNodeTest` 161/161, `:functions:jsNodeTest` 631/631, worker `node --test` 63/63 — 0 skipped.
- **Not exercised locally:** the workerd alarm wake-up, the real `env.DB` binding, `D1.batch()` — these need the owner-gated §6-approved milestone. Tests use `node:sqlite` as the local stand-in for both the DO store and D1.

---

## 1. The one rule that shapes everything

> **D1 never gates, blocks or corrupts settlement — not before, not during, not after the RP decision.**
> The DO commits the settlement in its own SQLite (source of truth). D1 is an at-least-once replica drained asynchronously. `ranked_events` in D1 is never (and can never be) read on the settlement path — the authority's decisions read only the DO's own store.

Identity follows the same law: the DO **never** needs `player_id` synchronously. `player_id` is resolved **in D1 at drain time**, inside the drain's one batch, by joining the shared `identities` table. The DO keeps no identity knowledge.

---

## 2. What happens if a D1 call fails — the answer in one paragraph, then the matrix

**The match never hangs and its result is never lost. There is no D1 call in the settlement path at all — not in the RP fold, not in the claim write, not in the profile writes, not even in the post-commit phase (the only local write there goes to the DO's own SQLite). D1 is only consulted by the Alarm, after the response has been built. If D1 is down, settlement outcome is identical to a world with D1: RP is committed, the claim exists, profiles are folded. What can suffer is the AUDIT row (`ranked_events`), never the player's progression.**

| Moment | What exists | What D1 failing means | Match consequence |
|---|---|---|---|
| Before settlement | DO SQLite only | irrelevant | none |
| Inside `transact` (reads → profiles → claim) | DO SQLite only — **zero network, zero D1** | irrelevant — there is no D1 here | atomic commit or nothing |
| Post-commit, `appendLedger` (one `INSERT`) | DO-local `match_outbox` row | INSERT is DO-local; failing here ⇒ logged `S62_LEDGER_APPEND_FAILED`, the audit event is lost (accepted gap, **identical to the Admin SDK path today** — see `SettlementLedger` KDoc: "making the append atomic with settlement is forbidden by the never-fail-settlement contract") | **progression intact; audit row lost** (best-effort by contract) |
| Alarm/drain vs D1 | `env.DB` | `env.DB` absent → backoff forever, rows stay | none |
| D1 down at drain | D1 API errors | atomic batch → nothing half-applies; rows stay; re-arm (1s → … → 5 min cap); settle already happened | none — only the audit copy lags |
| Crash mid-drain | D1 atomic batch | either the whole batch landed or none did; outbox deleted only after confirmed success | none — retry re-delivers |
| Re-delivery | D1 `ranked_events` | `ON CONFLICT(event_key) DO NOTHING` absorbs it | none |
| Permanent DO loss before drain | outbox gone with DO | audit gap undetectable by players; visible ops-side (claim exists, no event) | progression intact; audit gap (documented) |

**Timeout path:** identical — the timeout resolution also commits locally; `timeout:{matchId}` events would ride the same outbox when/if a timeout audit is required (not wired today; noted, not built).

### 2.1 The settle→drain→D1 data flow (this milestone)

```
settleOnce (DO, post-commit, best-effort)
   └─ appendLedger(record)                         ← S62 contract, never fails the settle
        └─ INSERT INTO match_outbox(event_key, kind, match_id, uid, payload, occurred_at)
             event_key = "<matchId>"                     (APPLIED/CORRECTED)
                       | "<matchId>-fail-<reason>"       (FAILED)
   └─ the RPC handler then arms setAlarm(now + 1s) — ONLY if outbox rows exist

alarm() (no request in flight)
   ├─ read up to N rows from match_outbox (N = 100)
   ├─ env.DB absent → NOOP + log S62_D1_UNBOUND, re-arm at cap
   └─ env.DB present → ONE D1 batch:
        [1..k] INSERT OR IGNORE INTO identities (provider, provider_uid, player_id, created_at)
                 VALUES ('firebase', <uid>, <uuid v4>, <now>)   -- one per UNIQUE drained uid
        [k+1..] INSERT INTO ranked_events (event_key, kind, match_id, player_id, payload, occurred_at)
                 SELECT ?, ?, ?,
                        (SELECT player_id FROM identities
                          WHERE provider='firebase' AND provider_uid = ?),
                        ?, ?
                 ON CONFLICT(event_key) DO NOTHING
      ── success ⇒ DELETE the drained outbox rows, attempts := 0, done
      ── failure ⇒ keep rows, attempts += 1, setAlarm(now + min(2^attempts, 300s)), log S62_D1_DRAIN_FAILED
```

The identity resolution happens **inside the same D1 batch that writes the events** — one transaction, reads see earlier writes, so the `player_id` subquery can never come back null (the `INSERT OR IGNORE` rows precede it). A drained event therefore always carries `player_id`.

### 2.2 Why drain-time resolution instead of DO-time resolution

- The DO's critical stretch is **synchronous**; workerd D1 access is **asynchronous** — a D1 read cannot happen there *by construction*.
- A `player_id` **reserved** value minted per-uid races between two DOs draining the same uid concurrently; `INSERT OR IGNORE` + re-read converges on the winner either way.
- No snapshot choreography is needed at match start; seeding stays uid-shaped (it targets Firestore `players/{uid}`, a uid-keyed store, by design).
- The cost: `ranked_events` depends on `identities` being present in D1 — which this drain creates on demand.

---

## 3. The D3/D7 tables (unchanged from design D3/D7, extended for `player_id`)

### 3.1 `match_outbox` — per-match DO SQLite (**new table in this milestone**)

```sql
CREATE TABLE IF NOT EXISTS match_outbox (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,       -- 'rankedLedger' today
  match_id    TEXT NOT NULL,
  uid         TEXT NOT NULL,       -- settler — the DO cannot resolve player_id; see §2.2
  payload     TEXT NOT NULL,       -- the S62 ledger record, JSON
  occurred_at INTEGER NOT NULL
);
```

**Deliberate exception, stated plainly:** `match_outbox` is a *staging* table inside the DO — the one new D3/D7 table that carries raw `uid`. It is not a Ranked table, it contains no account/PII data, and its rows are deleted at drain. Everything in **D1** is `player_id`-keyed.

### 3.2 `ranked_events` — D1 (**schema lands now; the database itself is owner-gated**)

```sql
CREATE TABLE IF NOT EXISTS ranked_events (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,       -- 'rankedLedger'
  match_id    TEXT NOT NULL,
  player_id   TEXT NOT NULL,       -- settled S62 record's player (settler); resolved by §2.1
  payload     TEXT NOT NULL,       -- the full S62 JSON record (roster, movements, …)
  occurred_at INTEGER NOT NULL,
  applied_at  INTEGER              -- reserved: the apply-leg ack (post-D1 milestone)
);
CREATE INDEX IF NOT EXISTS idx_ranked_events_player ON ranked_events(player_id);
```

And the shared `identities` table (Phase 1, `CENTRAL_SCHEMA`) stays the one joint: provider-scoped `uid → player_id`, no PII.

**Semantics vs the Firestore ledger:** the Firebase path writes one document into *two* collections (`settlementLedger` +, for corrections, `settlementCorrections`) inside one transaction. The DO path writes **one** `match_outbox` row per record and, for a `CORRECTED` record only, mirrors the same full record into the per-match DO's own `corrections_window` table in the **same post-commit stretch** (`appendLedger`, `INSERT OR IGNORE` on the event_key, the one resolved `appendedAt` reused as the recency key — the DO-local counterpart of `settlementCorrections`); the D1 `ranked_events` keeps the FULL record, including `outcomeKind = CORRECTED`. `readCorrectionWindow()` on the DO path therefore reads **that DO-local table**, newest-first (`occurred_at DESC, event_key DESC`), bounded to `SettlementLedger.DETECT_WINDOW` (50) — **no D1 read in the settlement stretch** (§1; PreLaunch Checklist item 16). A row whose JSON is corrupt or not an object fails the read closed; the best-effort detector then logs `S62_LEDGER_READ_FAILED` and that diagnostic is silent, but the settlement has already committed, so the outcome never changes. Pinned by `DoCorrectionWindowTest` and `DoStorageTest`'s R25 block (empty window, 60-row bound, corrupt-row fail-closed, no uid/payload in log lines).

**Per-match boundary / known risk (not implemented):** the window lives in one match's DO (one DO per match), so it can only ever sample that match's corrections. The same player or table corrected again in *other* matches (other DOs) is invisible to this read, and cross-match repeat detection cannot fire from it — the E9 platform evidence explicitly does not prove cross-match repeat detection (`Stage0_E9_Recovery_Report.md` pointer, 2026-12-02). Closing that limit would need a shared detector over the drained D1 records **outside** the settlement stretch; it must not be wired as a D1 read into the DO authority path.

### 3.3 Exactly-once story (unchanged, verified at every layer)

- S50 claim = settle-once. → replay writes no outbox rows. (Pinned by a Kotlin test: settle twice, outbox == 1 row.)
- `event_key` dedupe at the DO (PRIMARY KEY, INSERT OR IGNORE) and at D1 (`ON CONFLICT DO NOTHING`).
- Outbox rows deleted ONLY after a confirmed-good `batch()` — redelivery is a no-op.
- Batch atomic — no partial `ranked_events`.

---

## 4. What this milestone does NOT do (explicit, for the owner)

- No real D1 is created, no `wrangler.toml` `[[d1_databases]]` binding is added, nothing is deployed. `env.DB` in production remains **absent** until you approve §6.
- No D1-backed or cross-match corrections window: `readCorrectionWindow()` on the DO path is implemented over the per-match DO-local `corrections_window` only (bounded newest-first; a corrupt row fails the read closed and only silences that detector diagnostic) — §3.2. Cross-match repeat detection remains unimplemented.
- No migration of pre-DO matches; the Firebase path is untouched.
- No merge of PR #199; no commit until you say so.

## 5. Free plan briefing before any D1 decision (owner asked: "علي أنه خطة، وهل بيفعّل billing، وازاي نمسح")

Official D1 pricing page (developers.cloudflare.com/d1/platform/pricing/ — last updated **Oct 30, 2026**; checked **2026-11-09**):

- **Plan:** Workers **Free** (same account as the Worker/DO). D1 on Free includes **5M rows read/day**, **100k rows written/day**, **5 GB storage total**, **10 databases**. No payment method required; nothing is billed, ever, on Free.
- **Does it enable billing?** **No.** Creating a D1 database on a Free account attaches no billing — there is no payment method and Cloudflare's stated policy: exceeding Free limits makes D1 **refuse queries with errors**, never auto-charges. ("When your account hits the daily read and/or write limits, you will not be able to run queries against D1.")
- **At our volumes** (one settle ≈ 1 outbox row + ≤ ~10 drained rows/day today): far below every limit.
- **Delete if we change our mind:** `wrangler d1 delete <database-name>` removes the database and its data (document-CLI operation); until it exists there is nothing to delete. Any binding can also be removed by deleting the `[[d1_databases]]` stanza. No charge can appear because no billing instrument exists on the account.
- **What you would approve first if you say "go":** one `wrangler d1 create estemshan-ranked` (name TBD with you) → binding in `wrangler.toml` → one deploy of the Worker → the already-green tests re-run against the real binding → merge decision for PR #199.

## 6. Owner decisions required (blocking, in order)

1. **Local D1 simulation verdict:** no workerd/Miniflare on this machine and no network-fetch is authorized by `NODEJS_SAFE_USAGE.md` — so the D1 surface is tested here against **`node:sqlite`** (the same SQLite engine D1 runs, including `INSERT OR IGNORE`, `ON CONFLICT … DO NOTHING`, transactions). The genuinely-unverifiable parts are the workerd `alarm()` wake-up and the real `env.DB.batch()` call, which need the §6-approved milestone. Accept this split?
2. **Provisioning gate** (§5): yes / no / later.
3. **`match_outbox` keeps `uid`** (staging table, §3.1) — accept?
4. **R25 (superseded question):** the DO-path corrections read is implemented DO-locally (§3.2; owner ruling 2026-12-01 #4) — the remaining decision is whether to accept the cross-match repeat-detection limit recorded in §3.2 as a known risk.
5. **PR #199 merge** remains your explicit call; nothing merges from this milestone alone.

## 7. Owner rulings (2026-11-09)

1. `node:sqlite` accepted as the local D1 stand-in **temporarily**; real D1/workerd verification is a **launch gate** (see `Stage0_O06_PreLaunch_Checklist.md` item 1).
2. Real D1: **later, not now**; the owner will call when needed.
3. `uid` in `match_outbox`: accepted — conditions: rows deleted at drain (pinned by test); no uid/payload in logs (the drain logs counts only — `S62_D1_DRAIN_FAILED` now prints `attempts=` only; `S62_D1_UNBOUND` / `S62_D1_DRAIN` print row counts only).
4. R25 deferred to the pre-launch list.
5. **PR #199 not merged; Steps 4 (reclaimOnce) and 5 (Golden port) happen first.**
6. Nothing is committed, pushed, merged, deployed or re-configured without explicit owner approval.
