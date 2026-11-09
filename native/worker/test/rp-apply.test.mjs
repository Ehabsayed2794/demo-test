// RP balance apply (Option A Phase 1), exercised against a real SQLite on
// this machine — node:sqlite stands in for D1. The SQL (delta UPDATE with
// NOT EXISTS guard, INSERT ... ON CONFLICT DO NOTHING, BEGIN/COMMIT atomic
// batch) runs identically here. What is NOT exercised locally is real D1's
// concurrent-batch isolation — that is a pre-launch gate, not a local proof
// (see docs/implementation/Stage0_O06_PreLaunch_Checklist.md).
//
// DDLs below are deliberate MIRRORS of native/worker/src/rp-apply.js
// (BALANCES_SCHEMA / RANKED_EVENTS_SCHEMA). Keep them byte-identical in
// shape; the test asserts the schema exports exist so the mirror cannot
// silently drift in file count, but the SQL text is mirrored by hand.

import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import {
  BALANCES_SCHEMA,
  RANKED_EVENTS_SCHEMA,
  applyOnce,
  buildApplySteps,
  getBalance,
  readSeed,
  readSource,
  seedBalance,
  SeedError,
} from "../src/rp-apply.js";

function freshD1() {
  const db = new DatabaseSync(":memory:");
  db.exec(BALANCES_SCHEMA);
  db.exec(RANKED_EVENTS_SCHEMA);
  return db;
}

/** A D1-compatible surface over node:sqlite: atomic batch, rollback on error. */
function makeD1(db, { failFirstBatch = false } = {}) {
  let batches = 0;
  return {
    prepare(sql) {
      return { bind: (...binds) => ({ sql, binds }) };
    },
    async batch(statements) {
      batches += 1;
      if (failFirstBatch && batches === 1) {
        throw new Error("simulated D1 outage");
      }
      db.exec("BEGIN");
      try {
        const out = [];
        for (const { sql, binds } of statements) {
          if (/^\s*SELECT/i.test(sql)) {
            out.push({ results: db.prepare(sql).all(...binds), success: true });
          } else {
            db.prepare(sql).run(...binds);
            out.push({ results: [], success: true });
          }
        }
        db.exec("COMMIT");
        return out;
      } catch (error) {
        db.exec("ROLLBACK");
        throw error;
      }
    },
    async first(sql, ...binds) {
      return db.prepare(sql).get(...binds) ?? null;
    },
  };
}

function balanceRow(db, playerId) {
  return db.prepare("SELECT * FROM balances WHERE player_id = ?").get(playerId);
}

function eventCount(db) {
  return db.prepare("SELECT COUNT(*) AS n FROM ranked_events").get().n;
}

function event(key, playerId, patch = {}) {
  return {
    event_key: key,
    kind: "settle",
    player_id: playerId,
    match_id: key.split(":")[1] ?? "m1",
    delta: 30,
    gamesInc: 1,
    kingInc: 1,
    occurred_at: 1730000000000,
    ...patch,
  };
}

test("schema exports exist and create both tables", () => {
  assert.match(BALANCES_SCHEMA, /CREATE TABLE IF NOT EXISTS balances/);
  assert.match(RANKED_EVENTS_SCHEMA, /CREATE TABLE IF NOT EXISTS ranked_events/);
  const db = freshD1();
  assert.equal(balanceRow(db, "nobody"), undefined);
  assert.equal(eventCount(db), 0);
});

test("delta apply lands rp and counters once, highest_rank only rises", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  await seedBalance(d1, "p1", 100, 1);

  const result = await applyOnce(d1, [
    event("settle:m1:p1", "p1", { delta: 30, peakTier: 2, peakDiv: 1 }),
  ]);
  assert.deepEqual(result, { applied: 1 });

  const row = balanceRow(db, "p1");
  assert.equal(row.rp, 130);
  assert.equal(row.ranked_games_played, 1);
  assert.equal(row.ranked_king_count, 1);
  assert.equal(row.highest_rank_tier, 2);
  assert.equal(row.highest_rank_div, 1);
  assert.equal(eventCount(db), 1);

  // A lower peak never lowers highest_rank.
  await applyOnce(d1, [
    event("settle:m2:p1", "p1", { delta: -8, kingInc: 0, peakTier: 1, peakDiv: 0 }),
  ]);
  const after = balanceRow(db, "p1");
  assert.equal(after.rp, 122);
  assert.equal(after.highest_rank_tier, 2, "highest_rank is MAX, never a step down");
  assert.equal(eventCount(db), 2);
});

test("redelivery is a no-op: the UPDATE guard and the insert dedupe both hold", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  await seedBalance(d1, "p1", 100, 1);
  const ev = event("settle:m1:p1", "p1", { delta: 30 });

  await applyOnce(d1, [ev]);
  await applyOnce(d1, [ev]); // same event_key again

  assert.equal(balanceRow(db, "p1").rp, 130, "the delta must land exactly once");
  assert.equal(balanceRow(db, "p1").ranked_games_played, 1);
  assert.equal(eventCount(db), 1, "ON CONFLICT(event_key) DO NOTHING absorbs the redelivery");
});

test("two applies for the same player sum — deltas commute, no award is lost", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  await seedBalance(d1, "p1", 100, 1);

  // Two matches that folded from the same seed (100), applied in either order.
  await applyOnce(d1, [event("settle:mA:p1", "p1", { delta: 30, kingInc: 1 })]);
  await applyOnce(d1, [event("settle:mB:p1", "p1", { delta: -20, kingInc: 0, kozInc: 1 })]);

  const row = balanceRow(db, "p1");
  assert.equal(row.rp, 110, "100 + 30 - 20, in any order — never 130 or 80");
  assert.equal(row.ranked_games_played, 2);
  assert.equal(row.ranked_king_count, 1);
  assert.equal(row.ranked_koz_count, 1);
  assert.equal(eventCount(db), 2);
});

test("a missing seed fails closed: throw, zero writes, no event recorded", async () => {
  const db = freshD1();
  const d1 = makeD1(db);

  await assert.rejects(
    () => applyOnce(d1, [event("settle:m1:ghost", "ghost")]),
    (error) => error instanceof SeedError && error.code === "failed-precondition",
  );
  assert.equal(eventCount(db), 0, "the event must not be recorded when its delta cannot land");
  assert.equal(balanceRow(db, "ghost"), undefined);
});

test("a corrupt seed fails closed: throw, zero writes", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  db.prepare(
    "INSERT INTO balances (player_id, rp, updated_at) VALUES (?, ?, ?)",
  ).run("p1", "not-a-number", 1);

  await assert.rejects(
    () => applyOnce(d1, [event("settle:m1:p1", "p1")]),
    SeedError,
  );
  assert.equal(eventCount(db), 0);
  assert.equal(balanceRow(db, "p1").rp, "not-a-number", "the corrupt row is left untouched for ops");
});

test("one missing seed in a multi-seat batch fails the whole batch closed", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  await seedBalance(d1, "p1", 100, 1);
  // p2 was never seeded — the batch must apply to nobody.
  await assert.rejects(
    () =>
      applyOnce(d1, [
        event("settle:m1:p1", "p1"),
        event("settle:m1:p2", "p2"),
      ]),
    SeedError,
  );
  assert.equal(balanceRow(db, "p1").rp, 100, "no seat settles ahead of a seat that could not be seeded");
  assert.equal(eventCount(db), 0);
});

test("a failed D1 batch is atomic: nothing lands, retry converges once", async () => {
  const db = freshD1();
  await seedBalance(makeD1(db), "p1", 100, 1);
  const flaky = makeD1(db, { failFirstBatch: true });

  await assert.rejects(
    () => applyOnce(flaky, [event("settle:m1:p1", "p1", { delta: 30 })]),
    /simulated D1 outage/,
  );
  assert.equal(balanceRow(db, "p1").rp, 100);
  assert.equal(eventCount(db), 0);

  await applyOnce(makeD1(db), [event("settle:m1:p1", "p1", { delta: 30 })]);
  assert.equal(balanceRow(db, "p1").rp, 130);
  assert.equal(eventCount(db), 1);
});

test("malformed events fail before any D1 statement runs", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  await seedBalance(d1, "p1", 100, 1);

  await assert.rejects(() => applyOnce(d1, [{ event_key: "" }]), SeedError);
  await assert.rejects(
    () => applyOnce(d1, [event("settle:m1:p1", "p1", { delta: 1.5 })]),
    SeedError,
  );
  assert.equal(balanceRow(db, "p1").rp, 100);
  assert.equal(eventCount(db), 0);
});

test("buildApplySteps emits one guarded UPDATE + one deduped INSERT per event", () => {
  const steps = buildApplySteps([
    event("settle:m1:p1", "p1"),
    event("settle:m1:p2", "p2"),
  ]);
  assert.equal(steps.length, 4);
  assert.match(steps[0].sql, /NOT EXISTS \(SELECT 1 FROM ranked_events WHERE event_key = \?\)/);
  assert.match(steps[1].sql, /ON CONFLICT\(event_key\) DO NOTHING/);
  // Phase 1 must not write the non-commutative columns.
  for (const step of steps) {
    assert.doesNotMatch(step.sql, /demotion_shield\s*=/);
    assert.doesNotMatch(step.sql, /placement_state\s*=/);
    assert.doesNotMatch(step.sql, /season_id\s*=/);
  }
});

test("readSeed returns the row; getBalance is flag-gated and fails closed", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  await seedBalance(d1, "p1", 100, 1);

  assert.equal((await readSeed(d1, "p1")).rp, 100);
  await assert.rejects(() => readSeed(d1, "ghost"), SeedError);

  // Default flag: firestore — getBalance returns null (caller keeps its path).
  assert.equal(readSource({}), "firestore");
  assert.equal(await getBalance(d1, "p1", {}), null);
  assert.equal((await getBalance(d1, "p1", { RP_READ_SOURCE: "d1" })).rp, 100);
  await assert.rejects(
    () => getBalance(d1, "ghost", { RP_READ_SOURCE: "d1" }),
    SeedError,
  );
});

test("seedBalance is idempotent: an existing row is never overwritten", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  await seedBalance(d1, "p1", 100, 1);
  await seedBalance(d1, "p1", 999, 2);
  assert.equal(balanceRow(db, "p1").rp, 100);
});
