package com.estemshan.functions

/**
 * The Durable Object's SQLite schema — the one definition shared by the DO
 * itself (creates the tables on first construction, via the DO_SCHEMA
 * export side of WorkerApi.kt), the Kotlin adapter (assumes them), and the
 * `node:sqlite` adapter test suite (applies them to a real in-memory
 * database every test).
 *
 * Shape notes:
 * - `match_state.version` is duplicated into a column and is ALWAYS updated
 *   in the same statement as the JSON blob — a separate "update version"
 *   would leave a false diagnostic behind on failure.
 * - `data` columns carry the Firestore-shaped plain maps the core parses,
 *   as JSON text — no relational re-model.
 * - `round_archive` PK(match_id, round) doubles as the read order.
 */
internal const val DO_SCHEMA: String = """
CREATE TABLE IF NOT EXISTS match_state (
  match_id TEXT PRIMARY KEY,
  version INTEGER NOT NULL DEFAULT 0,
  data TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS round_archive (
  match_id TEXT NOT NULL,
  round INTEGER NOT NULL,
  data TEXT NOT NULL,
  PRIMARY KEY (match_id, round)
);
CREATE TABLE IF NOT EXISTS hands (
  match_id TEXT NOT NULL,
  round INTEGER NOT NULL,
  seat_id TEXT NOT NULL,
  data TEXT NOT NULL,
  PRIMARY KEY (match_id, round, seat_id)
);
CREATE TABLE IF NOT EXISTS settlement_claim (
  match_id TEXT PRIMARY KEY,
  data TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS timeout_counts (
  match_id TEXT NOT NULL,
  uid TEXT NOT NULL,
  count INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (match_id, uid)
);
-- O-06 Step 4 (RP_Port_Design D8 / Balance Q5): the private per-player
-- inactivity document `matches/{id}/inactivity/{uid}` — RD19's
-- accumulator + window anchor + streak cursor + takeover count. Reclaim
-- (`reclaimOnce`) reads and replaces it inside its transaction; a
-- separate document from `timeout_counts` on purpose (RD20's separation).
CREATE TABLE IF NOT EXISTS inactivity (
  match_id TEXT NOT NULL,
  uid TEXT NOT NULL,
  data TEXT NOT NULL,
  PRIMARY KEY (match_id, uid)
);
-- O-06 D6 (Step 2): the DO-owned player profile store. `data` carries the
-- Firestore-shaped plain map `players/{uid}` holds — rank/RP/season/placement
-- plus the career counters — as JSON text; the adapter merge-writes only the
-- ranked-progression contract fields and leaves everything else intact.
-- Snapshotted from Firestore at match start (the seed path); never read from
-- Firestore on the DO authority path.
CREATE TABLE IF NOT EXISTS profiles (
  uid TEXT PRIMARY KEY,
  data TEXT NOT NULL,
  updated_at INTEGER NOT NULL
);
-- O-06 D3 (Step 3): the per-match outbox. Written post-commit by
-- DoSettlementDb.appendLedger inside the DO's synchronous, post-claim
-- stretch; drained by the DO's alarm() to D1 ranked_events (at-least-once,
-- event_key-deduped). A staging table: it carries the settler's RAW uid
-- because the DO cannot reach D1 synchronously; ranked_events (the ledger)
-- is player_id-keyed — see Stage0_O06_D3_D7_Design.md §2.2.
CREATE TABLE IF NOT EXISTS match_outbox (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,
  match_id    TEXT NOT NULL,
  uid         TEXT NOT NULL,
  payload     TEXT NOT NULL,
  occurred_at INTEGER NOT NULL
);
-- R25 (owner ruling 2026-12-01): the DO-local corrections window. The
-- Admin path materialises CORRECTED ledger rows into a second Firestore
-- collection (`settlementCorrections`) in the same commit; this table is
-- the DO-path mirror. `appendLedger` writes it in the SAME post-commit
-- stretch as the `match_outbox` ledger row, resolving the record's
-- `appendedAt` once and using it as the recency key, so the bounded
-- newest-first read needs no D1 (and no second query shape). Full record
-- JSON is stored: the detector parses exactly the shape it parses on the
-- Admin path, and a corrupt row fails closed.
CREATE TABLE IF NOT EXISTS corrections_window (
  event_key   TEXT PRIMARY KEY,
  match_id    TEXT NOT NULL,
  payload     TEXT NOT NULL,
  occurred_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_corrections_window_recent
  ON corrections_window(occurred_at DESC, event_key DESC);
-- Seasons/current singleton, snapshotted into this per-match DO at match
-- start (same pattern as `profiles`): the settlement's lazy season reset
-- reads it inside its transaction via DoSettlementTx.currentLazyResetSeason.
-- Per-match snapshot, NOT a global authority — the seed path writes it.
CREATE TABLE IF NOT EXISTS season_state (
  id   TEXT PRIMARY KEY,
  data TEXT NOT NULL
);
-- NOTE (O-06 identity): the `identities` mapping deliberately does NOT live
-- inside this per-match DO. Per-match storage cannot be the source of truth
-- for account identity across matches. The canonical `identities` table lives
-- in the shared D1 database (see Stage0_O06_Internal_Player_ID_Design.md);
-- each DO snapshots the rows it needs at match start.
"""
