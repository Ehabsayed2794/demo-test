// The D6 export-leg substrate: read the pending `profileUpdate` rows from
// D1 `ranked_events`, and acknowledge the ones the Firebase apply-leg has
// already written to `players/{uid}`.
//
// This is the D1-backed half of Stage0_O06_Export_Leg_Design.md. The DO's
// alarm drains `match_outbox` rows into D1 (`d1-drain.js`); this module is
// the only other reader of that stream. It NEVER touches `match_outbox`,
// the per-match DO, Firestore or the settlement fold.
//
// Hard invariants:
//   - `applied_at` is written by `ackAppliedEvents` ONLY. The drain inserts
//     rows without that column (NULL), and this module never changes a
//     balance, a delta, a payload or an event key.
//   - Only `kind = 'profileUpdate'` rows are exported or acked. A
//     `rankedLedger` row is audit state and must never reach the apply-leg.
//   - The page is bounded by EXPORT_PAGE_LIMIT (100). `hasMore` is derived
//     from fetching one extra row; the extra row is not returned, so a
//     caller can page without guessing.
//   - A corrupt staged payload fails closed with INTERNAL instead of
//     exporting a guessed pre-image. The error names no uid and no value.
//   - Ack is idempotent: the UPDATE requires `applied_at IS NULL`, so a
//     retry (or an at-least-once redelivery) changes zero rows.
//
// D1 bind limits: every UPDATE statement carries the timestamp and the kind
// plus at most ACK_BIND_LIMIT event keys — 100 binds, the documented D1
// ceiling. A full 100-key ack is therefore two statements in one batch.

import { callableError } from "./callable.js";

export const PROFILE_UPDATE_KIND = "profileUpdate";
export const EXPORT_PAGE_LIMIT = 100;
export const ACK_MAX_KEYS = 100;
// 98 keys + applied_at + kind = D1's documented 100-parameter limit.
export const ACK_BIND_LIMIT = 98;

const EXPORT_SQL =
  "SELECT event_key, match_id, payload, occurred_at FROM ranked_events " +
  "WHERE kind = ? AND applied_at IS NULL " +
  "ORDER BY occurred_at ASC, event_key ASC LIMIT ?";

function corrupt(reason) {
  return callableError(
    "INTERNAL",
    `exportEvents: a staged profileUpdate row is corrupt (${reason}).`,
  );
}

/**
 * One exported event, in the same shape the DO-side `exportEvents` seam
 * returns, so the apply-leg has one contract regardless of source.
 */
function toEvent(row) {
  const eventKey = row?.event_key;
  if (typeof eventKey !== "string" || eventKey.length === 0 || eventKey.length > 512) {
    throw corrupt("event key");
  }
  const matchId = row?.match_id;
  if (typeof matchId !== "string" || matchId.length === 0) {
    throw corrupt("match id");
  }
  if (!Number.isInteger(row?.occurred_at)) {
    throw corrupt("occurred_at");
  }

  let payload;
  try {
    payload = JSON.parse(row.payload);
  } catch {
    throw corrupt("payload is not JSON");
  }
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    throw corrupt("payload is not an object");
  }
  if (payload.matchId !== matchId) {
    throw corrupt("payload match id does not match the ledger row");
  }
  const uid = payload.uid;
  if (
    typeof uid !== "string" ||
    uid.trim().length === 0 ||
    uid.length > 128
  ) {
    throw corrupt("uid");
  }
  if (!Number.isInteger(payload.version)) {
    throw corrupt("version");
  }
  const fields = payload.fields;
  if (fields === null || typeof fields !== "object" || Array.isArray(fields)) {
    throw corrupt("fields");
  }
  const settledAt =
    payload.settledAt === null || payload.settledAt === undefined
      ? null
      : payload.settledAt;
  if (settledAt !== null && !Number.isInteger(settledAt)) {
    throw corrupt("settledAt");
  }

  return {
    eventKey,
    kind: PROFILE_UPDATE_KIND,
    matchId,
    uid,
    version: payload.version,
    settledAt,
    fields,
    occurredAt: row.occurred_at,
  };
}

/**
 * Reads one bounded, oldest-first page of unapplied profileUpdate rows.
 *
 * `d1` is the D1 binding (`prepare(sql).bind(...).all()`). A missing/broken
 * binding fails closed; a D1 error becomes UNAVAILABLE so the scheduled
 * caller retries next tick (no rows are acked, nothing is lost).
 */
export async function exportPendingEvents({
  d1,
  limit = EXPORT_PAGE_LIMIT,
} = {}) {
  if (
    !d1 ||
    typeof d1.prepare !== "function"
  ) {
    throw callableError(
      "UNIMPLEMENTED",
      "The ranked ledger (D1) is not bound in this deployment.",
    );
  }
  const requested = Number.isInteger(limit) ? limit : EXPORT_PAGE_LIMIT;
  const pageSize = Math.min(Math.max(requested, 1), EXPORT_PAGE_LIMIT);

  let response;
  try {
    response = await d1
      .prepare(EXPORT_SQL)
      .bind(PROFILE_UPDATE_KIND, pageSize + 1)
      .all();
  } catch {
    throw callableError(
      "UNAVAILABLE",
      "The ranked ledger is unavailable. Try again later.",
    );
  }

  const rows = response?.results;
  if (!Array.isArray(rows)) {
    throw callableError(
      "INTERNAL",
      "The ranked ledger returned an unreadable export page.",
    );
  }

  const hasMore = rows.length > pageSize;
  return {
    ok: true,
    events: rows.slice(0, pageSize).map(toEvent),
    hasMore,
  };
}

function normalizeKeys(value) {
  if (!Array.isArray(value)) {
    throw callableError(
      "INVALID_ARGUMENT",
      "ackEvents: eventKeys must be an array.",
    );
  }
  if (value.length > ACK_MAX_KEYS) {
    throw callableError(
      "INVALID_ARGUMENT",
      `ackEvents: eventKeys is limited to ${ACK_MAX_KEYS} keys per call.`,
    );
  }
  const seen = new Set();
  const keys = [];
  for (const key of value) {
    if (typeof key !== "string" || key.length === 0 || key.length > 512) {
      throw callableError(
        "INVALID_ARGUMENT",
        "ackEvents: every event key must be a non-empty string.",
      );
    }
    if (!seen.has(key)) {
      seen.add(key);
      keys.push(key);
    }
  }
  return keys;
}

/**
 * Marks the applied profileUpdate rows. Idempotent by construction; unknown,
 * already-applied and non-profile keys change zero rows and are not an
 * error (the apply-leg may have been interrupted at any point).
 *
 * Returns `{ ok: true, acked }` where `acked` is the number of rows this
 * call actually stamped, read from each statement's `meta.changes`.
 */
export async function ackAppliedEvents({
  d1,
  eventKeys,
  now = () => Date.now(),
} = {}) {
  if (!d1 || typeof d1.prepare !== "function" || typeof d1.batch !== "function") {
    throw callableError(
      "UNIMPLEMENTED",
      "The ranked ledger (D1) is not bound in this deployment.",
    );
  }
  const keys = normalizeKeys(eventKeys);
  if (keys.length === 0) {
    return { ok: true, acked: 0 };
  }

  const appliedAt = Math.floor(now());
  if (!Number.isSafeInteger(appliedAt) || appliedAt < 0) {
    throw callableError("INTERNAL", "ackEvents: the apply clock is invalid.");
  }

  const statements = [];
  for (let offset = 0; offset < keys.length; offset += ACK_BIND_LIMIT) {
    const chunk = keys.slice(offset, offset + ACK_BIND_LIMIT);
    const placeholders = chunk.map(() => "?").join(", ");
    statements.push(
      d1
        .prepare(
          `UPDATE ranked_events SET applied_at = ? ` +
            `WHERE kind = ? AND applied_at IS NULL ` +
            `AND event_key IN (${placeholders})`,
        )
        .bind(appliedAt, PROFILE_UPDATE_KIND, ...chunk),
    );
  }

  let results;
  try {
    results = await d1.batch(statements);
  } catch {
    throw callableError(
      "UNAVAILABLE",
      "The ranked ledger is unavailable. Try again later.",
    );
  }

  let acked = 0;
  if (Array.isArray(results)) {
    for (const result of results) {
      const changes = Number(result?.meta?.changes);
      if (Number.isSafeInteger(changes) && changes > 0) {
        acked += changes;
      }
    }
  }
  return { ok: true, acked };
}
