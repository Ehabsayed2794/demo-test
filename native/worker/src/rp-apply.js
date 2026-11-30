// RP balance apply — Option A Phase 1 (local only, node:sqlite stand-in).
//
// One D1 batch per settle: delta UPDATE balances + INSERT ranked_events,
// atomic and idempotent on event_key. Synchronous at match end — this module
// is awaited in the settle path, NEVER called from the alarm drain
// (match-do.js alarm() is the audit-ledger path only; see
// docs/implementation/Stage0_O06_NonCommutative_Fields_Design.md §4).
//
// Phase 1 scope (owner-approved 2026-11-09):
//   - balances + ranked_events schema, delta-apply batch, seed fails closed,
//     on node:sqlite, behind a read-source flag. Firestore readers untouched.
//   - RP + the five counters + highest_rank (MAX) only. Demotion shield,
//     placement and season columns exist in the schema but are NOT written
//     here — coding them is gated on the non-commutative design note.
//   - Counter increments are supplied by the caller as explicit deltas
//     (gamesInc/kingInc/secondInc/thirdInc/kozInc). Phase 1 tests supply
//     them directly; production extraction from the Kotlin claim is a
//     later phase (the claim's movements carry rp delta only —
//     SettlementDb.kt:194-197 — the counter deltas need profileWrites).
//   - Seed: a balances row must already exist (created by seedBalance,
//     which is the ONLY writer of a row's opening rp). applyOnce reads
//     every target row FIRST and throws SeedError if any is missing or
//     corrupt — before a single D1 statement runs — so an event can never
//     be recorded in ranked_events without its delta landing (F7 in the
//     design note).
//
// Read-source flag: RP_READ_SOURCE env, default "firestore". Only "d1"
// reads balances via readBalance(); every other value keeps the Firestore
// path (default, unchanged behaviour). No Firestore code is touched here.

export const READ_SOURCE_FIRESTORE = "firestore";
export const READ_SOURCE_D1 = "d1";

export function readSource(env = process.env) {
  return env && env.RP_READ_SOURCE === READ_SOURCE_D1
    ? READ_SOURCE_D1
    : READ_SOURCE_FIRESTORE;
}

export const BALANCES_SCHEMA = `CREATE TABLE IF NOT EXISTS balances (
  player_id            TEXT PRIMARY KEY,
  rp                   INTEGER NOT NULL DEFAULT 0,
  demotion_shield      TEXT,
  highest_rank_tier    INTEGER NOT NULL DEFAULT 0,
  highest_rank_div     INTEGER NOT NULL DEFAULT 0,
  placement_state      TEXT,
  season_id            TEXT,
  ranked_games_played  INTEGER NOT NULL DEFAULT 0,
  ranked_king_count    INTEGER NOT NULL DEFAULT 0,
  ranked_second_count  INTEGER NOT NULL DEFAULT 0,
  ranked_third_count   INTEGER NOT NULL DEFAULT 0,
  ranked_koz_count     INTEGER NOT NULL DEFAULT 0,
  shield_seq           INTEGER NOT NULL DEFAULT 0,
  updated_at           INTEGER NOT NULL
);`;

// Keep byte-compatible with authority-core DoStorage.D1_LEDGER_SCHEMA and the
// mirror in test/d1-drain.test.mjs: the drain stages rows WITHOUT a delta and
// the apply-leg fills applied_at later, so both columns are nullable.
export const RANKED_EVENTS_SCHEMA = `CREATE TABLE IF NOT EXISTS ranked_events (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,
  match_id    TEXT NOT NULL,
  player_id   TEXT NOT NULL,
  delta       INTEGER,
  payload     TEXT,
  occurred_at INTEGER NOT NULL,
  applied_at  INTEGER
);
CREATE INDEX IF NOT EXISTS idx_ranked_events_player ON ranked_events(player_id);`;

export class SeedError extends Error {
  constructor(message) {
    super(message);
    this.name = "SeedError";
    this.code = "failed-precondition";
  }
}

const COUNTER_FIELDS = [
  "gamesInc",
  "kingInc",
  "secondInc",
  "thirdInc",
  "kozInc",
];

function requireInt(name, value, { allowNegative = false } = {}) {
  if (!Number.isInteger(value) || (!allowNegative && value < 0)) {
    throw new SeedError(
      `rp-apply: ${name} must be a ${allowNegative ? "signed" : "non-negative"} integer, got ${JSON.stringify(value)}.`,
    );
  }
  return value;
}

function validateEvent(event) {
  if (event === null || typeof event !== "object" || Array.isArray(event)) {
    throw new SeedError("rp-apply: an event is not an object.");
  }
  for (const field of ["event_key", "kind", "player_id", "match_id"]) {
    if (typeof event[field] !== "string" || event[field].trim().length === 0) {
      throw new SeedError(`rp-apply: an event has no usable ${field}.`);
    }
  }
  requireInt("delta", event.delta, { allowNegative: true });
  for (const field of COUNTER_FIELDS) {
    if (event[field] !== undefined) requireInt(field, event[field]);
  }
  for (const field of ["peakTier", "peakDiv"]) {
    if (event[field] !== undefined) requireInt(field, event[field]);
  }
  if (!Number.isInteger(event.occurred_at)) {
    throw new SeedError("rp-apply: an event has no integer occurred_at.");
  }
  return {
    event_key: event.event_key,
    kind: event.kind,
    player_id: event.player_id,
    match_id: event.match_id,
    delta: event.delta,
    gamesInc: event.gamesInc ?? 0,
    kingInc: event.kingInc ?? 0,
    secondInc: event.secondInc ?? 0,
    thirdInc: event.thirdInc ?? 0,
    kozInc: event.kozInc ?? 0,
    peakTier: event.peakTier ?? 0,
    peakDiv: event.peakDiv ?? 0,
    payload: event.payload ?? null,
    occurred_at: event.occurred_at,
  };
}

/**
 * Seed check: read one balances row and validate it. Fail closed — a
 * missing row or a corrupt value throws SeedError. Never defaults to 0:
 * folding from a guessed base is the bug this exists to prevent
 * (mirrors SettlementDb.kt readSeatInputs, DoStorageTest
 * aMissingProfileFailsClosedAndWritesNothing).
 *
 * `d1` is the D1 surface in minimal shape:
 *   - d1.prepare(sql) -> { bind(...args) -> statement }
 *   - d1.batch(statements) -> Promise
 *   - d1.first(sql, ...binds) -> row | null   (test/local surface)
 */
export async function readSeed(d1, playerId) {
  if (typeof playerId !== "string" || playerId.trim().length === 0) {
    throw new SeedError("rp-apply: player_id is required to read a seed.");
  }
  if (!d1 || typeof d1.first !== "function") {
    throw new SeedError("rp-apply: D1 binding is required to read a seed.");
  }
  const row = await d1.first(
    "SELECT player_id, rp, ranked_games_played, ranked_king_count, " +
      "ranked_second_count, ranked_third_count, ranked_koz_count, " +
      "highest_rank_tier, highest_rank_div, updated_at " +
      "FROM balances WHERE player_id = ?",
    playerId,
  );
  if (row === null || row === undefined) {
    throw new SeedError(
      `rp-apply: no balances row for player '${playerId}' — refusing to fold from a guessed base.`,
    );
  }
  requireInt("rp", row.rp);
  for (const field of [
    "ranked_games_played",
    "ranked_king_count",
    "ranked_second_count",
    "ranked_third_count",
    "ranked_koz_count",
    "highest_rank_tier",
    "highest_rank_div",
  ]) {
    requireInt(field, row[field]);
  }
  if (!Number.isInteger(row.updated_at)) {
    throw new SeedError(`rp-apply: balances row for '${playerId}' has no integer updated_at.`);
  }
  return row;
}

/** The only writer of a row's opening rp. Idempotent: existing row wins. */
export async function seedBalance(d1, playerId, openingRp, nowMillis) {
  if (!d1 || typeof d1.batch !== "function") {
    throw new SeedError("rp-apply: D1 binding is required to seed a balance.");
  }
  requireInt("openingRp", openingRp);
  if (!Number.isInteger(nowMillis)) {
    throw new SeedError("rp-apply: seed requires an integer nowMillis.");
  }
  await d1.batch([
    d1
      .prepare(
        "INSERT OR IGNORE INTO balances (player_id, rp, updated_at) VALUES (?, ?, ?)",
      )
      .bind(playerId, openingRp, nowMillis),
  ]);
  return readSeed(d1, playerId);
}

/**
 * Build the atomic apply steps for validated events. One UPDATE + one
 * INSERT per event, in order. The UPDATE's NOT EXISTS(event_key) guard
 * makes redelivery a no-op; ON CONFLICT absorbs the duplicate insert.
 * Shield/placement/season are deliberately NOT in this statement (Phase 1).
 */
export function buildApplySteps(events) {
  if (!Array.isArray(events) || events.length === 0) return [];
  const validated = events.map(validateEvent);
  const steps = [];
  for (const event of validated) {
    steps.push({
      sql:
        "UPDATE balances SET rp = rp + ?, " +
        "ranked_games_played = ranked_games_played + ?, " +
        "ranked_king_count = ranked_king_count + ?, " +
        "ranked_second_count = ranked_second_count + ?, " +
        "ranked_third_count = ranked_third_count + ?, " +
        "ranked_koz_count = ranked_koz_count + ?, " +
        "highest_rank_tier = MAX(highest_rank_tier, ?), " +
        "highest_rank_div = MAX(highest_rank_div, ?), " +
        "updated_at = ? " +
        "WHERE player_id = ? " +
        "AND NOT EXISTS (SELECT 1 FROM ranked_events WHERE event_key = ?)",
      binds: [
        event.delta,
        event.gamesInc,
        event.kingInc,
        event.secondInc,
        event.thirdInc,
        event.kozInc,
        event.peakTier,
        event.peakDiv,
        event.occurred_at,
        event.player_id,
        event.event_key,
      ],
    });
    steps.push({
      sql:
        "INSERT INTO ranked_events (event_key, kind, player_id, match_id, delta, payload, occurred_at) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(event_key) DO NOTHING",
      binds: [
        event.event_key,
        event.kind,
        event.player_id,
        event.match_id,
        event.delta,
        event.payload,
        event.occurred_at,
      ],
    });
  }
  return steps;
}

/**
 * Synchronous apply: seed-check every target FIRST (fail closed, 0 writes
 * on any missing/corrupt row), then ONE atomic batch. Awaited by the
 * caller at match end — never deferred to the alarm drain.
 */
export async function applyOnce(d1, events) {
  if (!Array.isArray(events) || events.length === 0) return { applied: 0 };
  const validated = events.map(validateEvent);
  for (const event of validated) {
    // Throws SeedError on missing/corrupt — before any D1 write.
    await readSeed(d1, event.player_id);
  }
  const steps = buildApplySteps(validated);
  const statements = steps.map((step) => d1.prepare(step.sql).bind(...step.binds));
  await d1.batch(statements);
  return { applied: validated.length };
}

/**
 * Flag-gated balance read. Default (firestore) returns null — the caller
 * keeps its existing Firestore path, untouched. Only RP_READ_SOURCE=d1
 * reads D1, and readSeed fails closed on a missing/corrupt row.
 */
export async function getBalance(d1, playerId, env = process.env) {
  if (readSource(env) !== READ_SOURCE_D1) return null;
  return readSeed(d1, playerId);
}
