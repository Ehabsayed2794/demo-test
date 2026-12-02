// The D1 drain — moves match_outbox rows into D1 `ranked_events`.
//
// The ONLY D1 caller in the system. Imported by match-do.js (the DO's
// alarm()) and by the plain-node test suite; deliberately free of
// "cloudflare:workers" so it can be loaded and tested outside workerd.
//
// Guarantees (see docs/implementation/Stage0_O06_D3_D7_Design.md):
//   - D1 never gates settlement. This module runs inside the ALARM, after
//     the response was built; it is never on the settlement path.
//   - At-least-once delivery with event_key dedupe — redelivery is harmless.
//   - One D1 batch == one D1 transaction: identities upserts + ranked_events
//     inserts commit all-or-nothing; a failure leaves BOTH untouched and the
//     outbox rows intact.
//   - Outbox rows are deleted ONLY after a confirmed-good batch.
//   - This module NEVER sets `applied_at` and NEVER touches a balance or a
//     delta. The drain stages audit rows; `/call/ackEvents` (export-leg.js)
//     is the only writer of `applied_at`, and rp-apply.js is the only writer
//     of balances. A drain that applied either would double-count.
//
// The statement list is the shared contract; prod maps it onto the real
// D1 binding (env.DB.prepare/bind/batch), the tests map it onto node:sqlite
// with a BEGIN/COMMIT wrapper. Both execute identical SQL semantics.

export const DRAIN_BATCH_LIMIT = 100;
export const MAX_BACKOFF_MS = 300_000; // 5 minutes

const EMPTY = Object.freeze([]);

/**
 * The backoff the alarm re-arms with after a failed drain: 1s, 2s, 4s, …
 * capped at 5 minutes. attempts == 0 yields 1s; negative/NaN yields 1s.
 */
export function outboxBackoff(attempts) {
  const n = Number.isFinite(attempts) && attempts > 0 ? Math.floor(attempts) : 0;
  const capped = Math.min(n, 9); // 2^9 * 1000 = 512s → capped to 300s anyway
  return Math.min(2 ** capped * 1000, MAX_BACKOFF_MS);
}

/**
 * Validates every drained row and returns the D1 steps. Fail-closed: ANY
 * malformed row throws BEFORE a single D1 statement runs, so the drain stays
 * atomic — partial progress can never leave the outbox half-cleared.
 *
 * player_id is resolved INSIDE the batch by a correlated subquery against
 * `identities`, and every drained uid gets an `INSERT OR IGNORE` first — so
 * the subquery cannot come back null for a validated row (the D1/node:sqlite
 * batch runs statements sequentially in one transaction).
 */
export function buildDrainSteps(rows, uuidFn, nowMillis) {
  if (!Array.isArray(rows) || rows.length === 0) return EMPTY;
  for (const row of rows) {
    if (row === null || typeof row !== "object" || Array.isArray(row)) {
      throw new Error("match_outbox: a drained row is not an object.");
    }
    for (const field of ["event_key", "kind", "match_id", "uid", "payload"]) {
      if (typeof row[field] !== "string" || row[field].trim().length === 0) {
        throw new Error(`match_outbox: a drained row has no usable ${field}.`);
      }
    }
    if (!Number.isFinite(row.occurred_at)) {
      throw new Error("match_outbox: a drained row has no integer occurred_at.");
    }
  }

  const steps = [];
  const seen = new Set();
  for (const row of rows) {
    if (seen.has(row.uid)) continue;
    seen.add(row.uid);
    steps.push({
      sql: "INSERT OR IGNORE INTO identities (provider, provider_uid, player_id, created_at) VALUES ('firebase', ?, ?, ?)",
      binds: [row.uid, uuidFn(), nowMillis],
    });
  }
  for (const row of rows) {
    steps.push({
      sql:
        "INSERT INTO ranked_events (event_key, kind, match_id, player_id, payload, occurred_at) " +
        "SELECT ?, ?, ?, (SELECT player_id FROM identities WHERE provider = 'firebase' AND provider_uid = ?), ?, ? " +
        "ON CONFLICT(event_key) DO NOTHING",
      binds: [
        row.event_key,
        row.kind,
        row.match_id,
        row.uid,
        row.payload,
        row.occurred_at,
      ],
    });
  }
  return steps;
}

/**
 * Reads up to DRAIN_BATCH_LIMIT outbox rows, drains them into D1 with one
 * atomic batch, and deletes exactly the drained rows. Throws on D1 failure;
 * the caller (the alarm) decides backoff and keeps the rows.
 *
 * `sql` is the DO's ctx.storage.sql (or a compatible fake):
 *   - sql.exec(query, ...binds) → { toArray() }
 * `d1` is the D1 surface in minimal shape:
 *   - d1.prepare(sql) → { bind(...args) → statement }
 *   - d1.batch(statements) → Promise
 */
export async function drainOnce({ sql, d1, uuid, now }) {
  const rows = sql
    .exec(
      "SELECT event_key, kind, match_id, uid, payload, occurred_at " +
        "FROM match_outbox ORDER BY occurred_at, event_key LIMIT ?",
      DRAIN_BATCH_LIMIT,
    )
    .toArray();
  if (!Array.isArray(rows) || rows.length === 0) {
    return { drained: 0 };
  }

  const nowMillis = Math.floor(now());
  const steps = buildDrainSteps(rows, uuid, nowMillis);
  const statements = steps.map((step) => d1.prepare(step.sql).bind(...step.binds));
  await d1.batch(statements);

  const keys = rows.map((row) => row.event_key);
  const placeholders = keys.map(() => "?").join(", ");
  sql.exec(`DELETE FROM match_outbox WHERE event_key IN (${placeholders})`, ...keys);
  return { drained: rows.length };
}
