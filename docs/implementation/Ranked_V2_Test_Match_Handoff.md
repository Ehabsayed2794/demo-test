# Ranked V2 — Test-match verification handoff

- **Date recorded:** 2026-12-07
- **Status:** READY WHEN RANKED IS ENABLED (V2). No test match has been run. No deployment or rules change is pending from this record.
- **Context:** PR #210 (`feat(ranked): prepare Worker settlement and match ingestion`) merged to `main` as merge commit `5a1876f6a22b993fbc4af09ce0f3063648eab414`. Owner decisions are in `docs/implementation/Ranked_V1_Settlement_Cutover.md`.

## 1. State at the time of recording (verified, not assumed)

| Item | Evidence |
|---|---|
| Worker deployed with match-ingestion code | `wrangler deploy` → `Current Version ID df1dc44c-2d58-483a-a80e-34cdeb67a56a`, bindings `MATCH_DO` + `DB` (D1 `estemshan-ranked-events`), `schedule: * * * * *` |
| Worker health | `GET https://estemshan-ranked.ehabselbarbary.workers.dev/health` → `200`, callables `engineSmoke, settleMatch, resolveDecisionTimeout` |
| Firestore composite index | Deployed via Firebase CLI from a temp config on `D:\tmp\d6-firebase-index\` (NOT in the repo). `firebase firestore:indexes` lists `matches` / `COLLECTION` / `status ASC, createdAt ASC`. The exact query used by `queryCompletedMatchesCreatedAfter` returned `HTTP 200` after index build. A 3-field suggestion (`__name__`) appeared while the index was still building; it is not required once the 2-field index is ACTIVE. |
| Cron chain healthy after deploy | `wrangler tail` over two ticks: `seed_poll → match_poll → apply_tick`, `exceptions: []`, no `MATCH_POLL_FAILED` |
| CI | PR #210 all checks green; local Worker suite 18 files / 190 tests / 0 fail / 0 skipped; Kotlin `MatchIngestTest` 9/9, `WorkerSettlementTest` 15/15 |
| Kotlin/Worker bundle | `authority-core.js` contains `ingestMatch`; built offline from source, not hand-edited |
| Firebase plan / rules | Spark (no Blaze); `firestore.rules` and `firestore.rules.sha256` untouched |

## 2. Why there is no test match yet

Ranked is **deferred from V1** (owner ruling 2026-11-13). The Worker settlement path is prepared as V2 work only:
- `SettlementCutover.ACTIVE = WORKER` is set in code, but RANKED has no V1 entry/creation/matchmaking path, so the path is dormant in production.
- A real test match must wait until the owner enables RANKED and explicitly approves running the end-to-end proof.
- Do **not** invent match/player documents in the production Firebase project before that approval. At the time of recording the project contained 18 `players` and 14 `matches` documents of uncertain provenance; the owner stated no human has played yet, but test identities must still be agreed before any write.

## 3. Test-match procedure (run in order, only after owner go-ahead)

1. **Preconditions**
   - Exactly one settlement path active (`SettlementCutover` = `WORKER`). Never enable both paths.
   - `/health` on `WORKER_BASE_URL` returns `200`; `WORKER_BASE_URL = https://estemshan-ranked.ehabselbarbary.workers.dev` (verified at recording time).
   - Composite index ACTIVE: re-run the completed-match query and require `HTTP 200` (the probe script used at recording time was `D:\tmp\d6-index-probe.mjs`, outside the repo).
   - Worker Secrets present: `FIREBASE_SERVICE_ACCOUNT_JSON`, `FIREBASE_PROJECT_ID`, `SERVICE_IDENTITY_SUBJECTS`.
   - D1 `estemshan-ranked-events` has `identities`, `balances`, `ranked_events` tables; `firestore.rules` byte-identical to its pinned SHA (verify only — no re-pin).

2. **Create the test match** (owner must approve the identities)
   - Use **agreed throwaway UIDs only**; never overwrite an existing `players/{uid}`.
   - Match document in `matches/{matchId}` must be converged: `status == "complete"`, `players[]` (human UIDs), `seats` (p1..p4), `dealer`, `mode == "RANKED"`, `gameType`, `scoringMode`, `maxRounds`, `completedRound`, `finalScores`, `winnerIds`, `version`.
   - `matches/{matchId}/roundArchive/{round}` documents with `round`, `cardLog`, `biddingLog`, optional `estimates`; doc id must equal the integer round.
   - `seasons/current` document with a valid `seasonId`/status (the ingest seam gates on it).
   - No client-supplied snapshot is authoritative: the DO re-runs the engine from the archive at settlement.

3. **Watch the cron ingest it**
   - `wrangler tail estemshan-ranked --format json` for at least one minute: expect `match_poll` with non-zero `matches`, no `MATCH_POLL_FAILED`, `exceptions: []`.
   - The DO seam refuses to overwrite a settled match (`settlement_claim` present) and re-validates every field before SQL.

4. **Settle once**
   - `POST WORKER_BASE_URL/call/settleMatch` with `Authorization: Bearer <Firebase ID token for one player UID>` and body `{"data":{"matchId":"..."}}`.
   - Expect `{"result": ...}` with `settled`/`replayed`/`you` fields unchanged (`SettlementResponse.forData`).
   - Verify: exactly **one** `settlement_claim`, one `ranked_events` `profileUpdate` row per human seat, no `applied_at` yet.

5. **Apply and reconcile**
   - Next cron tick: `apply_tick` → `players/{uid}` carries exactly the 13 folded fields (`rp`, `tier`, `division`, `demotionShield`, `highestRankTier`, `highestRankDivision`, `seasonId`, `placementState`, `rankedGamesPlayed`, `rankedKingCount`, `rankedSecondCount`, `rankedThirdCount`, `rankedKozCount`), and `applied_at` is stamped only after successful writes.
   - Replay the same settle request: `replayed: true`, no second claim, no second delta, no second profile write.
   - Logs must contain counts/status only — no uid, email, token, event key or payload value.

6. **Cleanup** (explicit owner approval required)
   - Delete only the agreed throwaway `matches/{id}` (incl. `roundArchive`) and `players/{uid}` documents.
   - D1 rows are append-only by design (`applied_at` is a timestamp, not a delete); record their event keys for audit rather than deleting them.

## 4. Open gates / caveats to revisit then

- Ranked V1 deferral must be reversed by an owner decision before the app can create a RANKED match.
- `SettlementCutover` flag stays a **single** value; never run worker and legacy callable together.
- If Worker is unavailable: fail safe with "try again later", never fall back to the Firebase callable.
- Composite index is a Firebase project setting, not in the repo (deployed once from a temporary config on `D:`). If the project is recreated, redeploy it.
- Cross-match R25 repeat detection remains a documented limitation; the corrections window is per-match DO-local.
