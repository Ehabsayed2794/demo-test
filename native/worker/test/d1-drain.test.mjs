// The D1 drain, exercised against a real SQLite on this machine —
// node:sqlite stands in for the shared D1 (and for the DO's own outbox
// SQLite). D1 is SQLite; the SQL the drain emits (INSERT OR IGNORE, INSERT
// … ON CONFLICT DO NOTHING, correlated subqueries, BEGIN/COMMIT atomicity)
// runs identically here. What is NOT exercised locally is workerd itself:
// the alarm() wake-up, env.DB binding and the real batch() network path —
// those wait for the owner-gated D1 provisioning milestone.
//
// Table DDLs below are deliberate MIRRORS:
//   native/authority-core/.../DoSchema.kt      -> OUTBOX_DDL
//   native/authority-core/.../DoStorage.kt     -> CENTRAL_SCHEMA / D1_LEDGER_SCHEMA

import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import {
  buildDrainSteps,
  drainOnce,
  outboxBackoff,
  DRAIN_BATCH_LIMIT,
} from "../src/d1-drain.js";

const OUTBOX_DDL = `CREATE TABLE IF NOT EXISTS match_outbox (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,
  match_id    TEXT NOT NULL,
  uid         TEXT NOT NULL,
  payload     TEXT NOT NULL,
  occurred_at INTEGER NOT NULL
);`;

const CENTRAL_SCHEMA = `CREATE TABLE IF NOT EXISTS identities (
  provider TEXT NOT NULL,
  provider_uid TEXT NOT NULL,
  player_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (provider, provider_uid)
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_identities_player ON identities(player_id);`;

// Deliberate MIRROR of authority-core DoStorage.D1_LEDGER_SCHEMA and
// src/rp-apply.js RANKED_EVENTS_SCHEMA — keep all three byte-compatible.
const D1_LEDGER_SCHEMA = `CREATE TABLE IF NOT EXISTS ranked_events (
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

function freshDoDb() {
  const db = new DatabaseSync(":memory:");
  db.exec(OUTBOX_DDL);
  return db;
}

function freshD1() {
  const db = new DatabaseSync(":memory:");
  db.exec(CENTRAL_SCHEMA);
  db.exec(D1_LEDGER_SCHEMA);
  return db;
}

/** A ctx.storage.sql-compatible surface over node:sqlite. */
function doSql(db) {
  return {
    exec(query, ...binds) {
      if (/^\s*(SELECT|WITH)/i.test(query)) {
        return { toArray: () => db.prepare(query).all(...binds) };
      }
      db.prepare(query).run(...binds);
      return { toArray: () => [] };
    },
  };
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
  };
}

function seedOutbox(db, rows) {
  const stmt = db.prepare(
    "INSERT INTO match_outbox(event_key, kind, match_id, uid, payload, occurred_at) VALUES (?,?,?,?,?,?)",
  );
  for (const row of rows) {
    stmt.run(
      row.event_key,
      row.kind ?? "rankedLedger",
      row.match_id,
      row.uid,
      row.payload ?? "{}",
      row.occurred_at ?? 1730000000000,
    );
  }
}

function uuidGen() {
  let n = 0;
  return () => `00000000-0000-4000-8000-${String(++n).padStart(12, "0")}`;
}

function d1Rows(db, table) {
  return db.prepare(`SELECT * FROM ${table}`).all();
}

test("buildDrainSteps emits one identity step per unique uid and one event step per row", () => {
  const steps = buildDrainSteps(
    [
      { event_key: "m1", kind: "rankedLedger", match_id: "m1", uid: "u1", payload: "{}", occurred_at: 1 },
      { event_key: "m1-fail-HISTORY_CORRUPT", kind: "rankedLedger", match_id: "m1", uid: "u1", payload: "{}", occurred_at: 2 },
      { event_key: "m2", kind: "rankedLedger", match_id: "m2", uid: "u2", payload: "{}", occurred_at: 3 },
    ],
    uuidGen(),
    999,
  );
  const identitySteps = steps.filter((step) => step.sql.startsWith("INSERT OR IGNORE INTO identities"));
  const eventSteps = steps.filter((step) => step.sql.includes("ranked_events"));
  assert.equal(identitySteps.length, 2); // u1 deduped, u2
  assert.equal(eventSteps.length, 3);
  assert.equal(steps[0].sql.startsWith("INSERT OR IGNORE"), true);
  assert.equal(steps.at(-1).sql.includes("ON CONFLICT(event_key) DO NOTHING"), true);
});

test("a malformed outbox row fails the drain before any D1 statement runs", async () => {
  const outbox = freshDoDb();
  seedOutbox(outbox, [{ event_key: "", kind: "rankedLedger", match_id: "m1", uid: "u1", payload: "{}" }]);
  const d1Db = freshD1();
  let batchCalled = false;
  const d1 = {
    prepare(sql) {
      return { bind: (...binds) => ({ sql, binds }) };
    },
    async batch() {
      batchCalled = true;
      return [];
    },
  };

  await assert.rejects(
    () => drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 1730000000000 }),
    /event_key/,
  );
  assert.equal(batchCalled, false, "no D1 statement may run when any row is malformed");
  assert.equal(d1Rows(d1Db, "identities").length, 0);
  assert.equal(d1Rows(d1Db, "ranked_events").length, 0);
  assert.equal(d1Rows(outbox, "match_outbox").length, 1, "the outbox is left untouched for ops");
});

test("drainOnce drains, resolves player_id, and deletes exactly the drained rows", async () => {
  const outbox = freshDoDb();
  seedOutbox(outbox, [
    { event_key: "m1", match_id: "m1", uid: "u1", payload: '{"outcomeKind":"APPLIED"}', occurred_at: 100 },
    { event_key: "m1-fail-HISTORY_CORRUPT", match_id: "m1", uid: "u2", payload: '{"outcomeKind":"FAILED"}', occurred_at: 200 },
  ]);
  const d1Db = freshD1();
  const d1 = makeD1(d1Db);

  const result = await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 1730000000000 });
  assert.deepEqual(result, { drained: 2 });

  const events = d1Rows(d1Db, "ranked_events");
  assert.equal(events.length, 2);
  for (const event of events) {
    assert.equal(typeof event.player_id, "string");
    assert.match(event.player_id, /^00000000-0000-4000-8000-/);
  }
  const identities = d1Rows(d1Db, "identities");
  assert.equal(identities.length, 2);
  assert.equal(d1Rows(outbox, "match_outbox").length, 0, "outbox rows are deleted only after success");

  // Re-draining is a no-op — nothing is re-inserted, nothing is duplicated.
  const again = await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 1730000001000 });
  assert.deepEqual(again, { drained: 0 });
  assert.equal(d1Rows(d1Db, "ranked_events").length, 2);
});

test("the same uid resolves to one player_id across two independent matches", async () => {
  const matchA = freshDoDb();
  const matchB = freshDoDb();
  seedOutbox(matchA, [{ event_key: "a1", match_id: "a1", uid: "u1" }]);
  seedOutbox(matchB, [{ event_key: "b1", match_id: "b1", uid: "u1" }]);
  const d1Db = freshD1();
  const d1 = makeD1(d1Db);

  await drainOnce({ sql: doSql(matchA), d1, uuid: uuidGen(), now: () => 1 });
  await drainOnce({ sql: doSql(matchB), d1, uuid: uuidGen(), now: () => 2 });

  const events = d1Rows(d1Db, "ranked_events");
  assert.equal(events.length, 2);
  assert.equal(events[0].player_id, events[1].player_id);
  assert.equal(d1Rows(d1Db, "identities").length, 1, "one identities row for one uid, no matter how many matches");
});

test("a failed D1 batch is atomic: nothing lands, and the retry converges without duplicates", async () => {
  const outbox = freshDoDb();
  seedOutbox(outbox, [
    { event_key: "m1", match_id: "m1", uid: "u1" },
    { event_key: "m2", match_id: "m2", uid: "u2" },
  ]);
  const d1Db = freshD1();
  const flaky = makeD1(d1Db, { failFirstBatch: true });

  await assert.rejects(
    () => drainOnce({ sql: doSql(outbox), d1: flaky, uuid: uuidGen(), now: () => 1 }),
    /simulated D1 outage/,
  );
  assert.equal(d1Rows(d1Db, "identities").length, 0, "rollback leaves no half-batch identities");
  assert.equal(d1Rows(d1Db, "ranked_events").length, 0);
  assert.equal(d1Rows(outbox, "match_outbox").length, 2, "rows persist for the retry");

  const healed = makeD1(d1Db);
  const result = await drainOnce({ sql: doSql(outbox), d1: healed, uuid: uuidGen(), now: () => 2 });
  assert.deepEqual(result, { drained: 2 });
  assert.equal(d1Rows(d1Db, "ranked_events").length, 2);
});

test("re-delivery after a successful drain is absorbed by the event_key dedupe", async () => {
  const outbox = freshDoDb();
  seedOutbox(outbox, [{ event_key: "m1", match_id: "m1", uid: "u1" }]);
  const d1Db = freshD1();
  const d1 = makeD1(d1Db);
  await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 1 });

  // Simulate a replay re-writing the outbox row (e.g., crash after D1 commit,
  // before the DO-side delete) — the drain re-sends it to D1.
  seedOutbox(outbox, [{ event_key: "m1", match_id: "m1", uid: "u1" }]);
  const result = await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 2 });

  assert.deepEqual(result, { drained: 1 });
  assert.equal(d1Rows(d1Db, "ranked_events").length, 1, "ON CONFLICT(event_key) DO NOTHING absorbs the redelivery");
  assert.equal(d1Rows(outbox, "match_outbox").length, 0);
});

test("two failed alarm ticks then one success: the ledger counts the match exactly once", async () => {
  const outbox = freshDoDb();
  seedOutbox(outbox, [{ event_key: "m1", match_id: "m1", uid: "u1" }]);
  const d1Db = freshD1();

  // Tick 1 — D1 down; nothing lands, the row persists.
  const down1 = makeD1(d1Db, { failFirstBatch: true });
  await assert.rejects(
    () => drainOnce({ sql: doSql(outbox), d1: down1, uuid: uuidGen(), now: () => 1 }),
    /simulated D1 outage/,
  );
  // Tick 2 — D1 still down; nothing lands, the row persists.
  const down2 = makeD1(d1Db, { failFirstBatch: true });
  await assert.rejects(
    () => drainOnce({ sql: doSql(outbox), d1: down2, uuid: uuidGen(), now: () => 2 }),
    /simulated D1 outage/,
  );
  assert.equal(d1Rows(d1Db, "ranked_events").length, 0);
  assert.equal(d1Rows(outbox, "match_outbox").length, 1);

  // Tick 3 — D1 recovers; exactly one event is recorded.
  const healed = makeD1(d1Db);
  const result = await drainOnce({ sql: doSql(outbox), d1: healed, uuid: uuidGen(), now: () => 3 });
  assert.deepEqual(result, { drained: 1 });
  assert.equal(d1Rows(d1Db, "ranked_events").length, 1);
  assert.equal(d1Rows(d1Db, "identities").length, 1);

  // Tick 4 — the alarm fires again on an empty outbox: a pure no-op.
  const again = await drainOnce({ sql: doSql(outbox), d1: makeD1(d1Db), uuid: uuidGen(), now: () => 4 });
  assert.deepEqual(again, { drained: 0 });
  assert.equal(d1Rows(d1Db, "ranked_events").length, 1, "no tick can ever count the match twice");
});

test("outboxBackoff ramps and caps at five minutes", () => {
  assert.equal(outboxBackoff(0), 1000);
  assert.equal(outboxBackoff(1), 2000);
  assert.equal(outboxBackoff(2), 4000);
  assert.equal(outboxBackoff(9), 300000);
  assert.equal(outboxBackoff(99), 300000);
});

test("the drain page size is pinned", () => {
  assert.equal(DRAIN_BATCH_LIMIT, 100);
});

// ── exactly-once across redelivery and paging ────────────────────────────

test("a re-delivered event_key after the D1 commit is absorbed: one ledger row, first payload wins", async () => {
  const outbox = freshDoDb();
  seedOutbox(outbox, [
    { event_key: "m1", match_id: "m1", uid: "u1", payload: '{"v":1}', occurred_at: 1 },
  ]);
  const d1Db = freshD1();
  const d1 = makeD1(d1Db);

  await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 1 });

  // Crash after the D1 batch committed, before the DO-side DELETE: the same
  // event is re-delivered, with a different payload.
  seedOutbox(outbox, [
    { event_key: "m1", match_id: "m1", uid: "u1", payload: '{"v":2}', occurred_at: 2 },
  ]);
  const result = await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 2 });

  assert.deepEqual(result, { drained: 1 });
  const events = d1Rows(d1Db, "ranked_events");
  assert.equal(events.length, 1, "one event_key can never become two ledger rows");
  assert.equal(events[0].payload, '{"v":1}', "a redelivery must not rewrite the committed event");
  assert.equal(d1Rows(d1Db, "identities").length, 1);
  assert.equal(d1Rows(outbox, "match_outbox").length, 0);
});

test("a backlog over the page limit drains in bounded pages, each row exactly once", async () => {
  const outbox = freshDoDb();
  const total = DRAIN_BATCH_LIMIT + 1;
  seedOutbox(
    outbox,
    Array.from({ length: total }, (_, index) => ({
      event_key: `m${index}`,
      match_id: `m${index}`,
      uid: `u${index % 2}`,
      occurred_at: index,
    })),
  );
  const d1Db = freshD1();
  const d1 = makeD1(d1Db);

  assert.deepEqual(await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 1 }), {
    drained: DRAIN_BATCH_LIMIT,
  });
  assert.deepEqual(await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 2 }), {
    drained: 1,
  });
  assert.deepEqual(await drainOnce({ sql: doSql(outbox), d1, uuid: uuidGen(), now: () => 3 }), {
    drained: 0,
  });

  const events = d1Rows(d1Db, "ranked_events");
  assert.equal(events.length, total);
  assert.equal(new Set(events.map((event) => event.event_key)).size, total);
  assert.equal(d1Rows(d1Db, "identities").length, 2, "one identity per unique uid");
  assert.equal(d1Rows(outbox, "match_outbox").length, 0);
});

test("the drain result carries counts only — never a uid or a payload value", async () => {
  const outbox = freshDoDb();
  seedOutbox(outbox, [
    {
      event_key: "m1",
      match_id: "m1",
      uid: "uid-secret-123",
      payload: '{"rp":732}',
      occurred_at: 1,
    },
  ]);

  const result = await drainOnce({
    sql: doSql(outbox),
    d1: makeD1(freshD1()),
    uuid: uuidGen(),
    now: () => 1,
  });

  assert.deepEqual(result, { drained: 1 });
  const serialized = JSON.stringify(result);
  assert.equal(serialized.includes("uid-secret-123"), false);
  assert.equal(serialized.includes("732"), false);
});
