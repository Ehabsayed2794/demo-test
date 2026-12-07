// D6 export leg — /call/exportEvents + /call/ackEvents.
//
// Exercised against a real SQLite on this machine (node:sqlite stands in for
// the shared D1), plus the Worker's service-auth surface with a fake binding.
// The DDL below deliberately mirrors native/authority-core DoStorage.kt
// (D1_LEDGER_SCHEMA / CENTRAL_SCHEMA) and src/rp-apply.js; keep them
// byte-compatible.
//
// Pinned here:
//   - export reads ONLY unapplied profileUpdate rows, oldest-first, bounded;
//   - a corrupt payload fails closed instead of exporting a guessed pre-image;
//   - ack stamps applied_at and is idempotent, and NEVER touches a
//     rankedLedger row, a delta or a balance;
//   - the drain leaves applied_at NULL and never applies balances;
//   - neither route is a public callable, and a user id token cannot reach it;
//   - no uid/PII/token ever reaches a log line.

import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";

import { createWorker } from "../src/app.js";
import { CALLABLES } from "../src/manifest.js";
import { HANDLERS } from "../src/handlers.js";
import { runApplyTick } from "../src/apply-tick.js";
import {
  ACK_BIND_LIMIT,
  ACK_MAX_KEYS,
  EXPORT_PAGE_LIMIT,
  PROFILE_UPDATE_KIND,
  ackAppliedEvents,
  exportPendingEvents,
} from "../src/export-leg.js";
import {
  DRAIN_BATCH_LIMIT,
  buildDrainSteps,
  drainOnce,
} from "../src/d1-drain.js";

const SERVICE_TOKEN = "service-token";
const SERVICE_SUBJECT = "serviceAccounts/e9-test";
const USER_AUTH = Object.freeze({ uid: "user-uid" });

async function verifyToken(token) {
  if (token === "user-token") return USER_AUTH;
  if (token === SERVICE_TOKEN) return Object.freeze({ uid: SERVICE_SUBJECT });
  return null;
}

const OUTBOX_DDL = `CREATE TABLE IF NOT EXISTS match_outbox (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,
  match_id    TEXT NOT NULL,
  uid         TEXT NOT NULL,
  payload     TEXT NOT NULL,
  occurred_at INTEGER NOT NULL
);`;

const IDENTITIES_DDL = `CREATE TABLE IF NOT EXISTS identities (
  provider TEXT NOT NULL,
  provider_uid TEXT NOT NULL,
  player_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (provider, provider_uid)
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_identities_player ON identities(player_id);`;

const LEDGER_DDL = `CREATE TABLE IF NOT EXISTS ranked_events (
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

const BALANCES_DDL = `CREATE TABLE IF NOT EXISTS balances (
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

function freshD1() {
  const db = new DatabaseSync(":memory:");
  db.exec(IDENTITIES_DDL);
  db.exec(LEDGER_DDL);
  db.exec(BALANCES_DDL);
  return db;
}

/** A D1-compatible surface over node:sqlite: atomic batch, rollback on error. */
function makeD1(db, { failBatch = false } = {}) {
  const calls = { batches: 0, statements: [] };
  return {
    calls,
    prepare(sql) {
      const statement = (binds) => ({
        sql,
        binds,
        all: async () => ({
          results: db.prepare(sql).all(...binds),
          success: true,
        }),
      });
      return {
        bind: (...binds) => statement(binds),
        all: async () => statement([]).all(),
      };
    },
    async batch(statements) {
      calls.batches += 1;
      calls.statements.push(
        ...statements.map(({ sql, binds }) => ({ sql, binds: [...binds] })),
      );
      if (failBatch) {
        throw new Error("simulated D1 outage");
      }
      db.exec("BEGIN");
      try {
        const out = statements.map(({ sql, binds }) => {
          const info = db.prepare(sql).run(...binds);
          return { success: true, meta: { changes: Number(info.changes) } };
        });
        db.exec("COMMIT");
        return out;
      } catch (error) {
        db.exec("ROLLBACK");
        throw error;
      }
    },
  };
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

function profilePayload(
  matchId,
  uid,
  { version = 1, settledAt = 1730000000000, fields = { rp: 732 } } = {},
) {
  return JSON.stringify({ matchId, uid, version, settledAt, fields });
}

function insertEvent(
  db,
  {
    key,
    kind = PROFILE_UPDATE_KIND,
    matchId = "m1",
    playerId = "player-1",
    payload,
    occurredAt = 100,
    appliedAt = null,
    delta = null,
  },
) {
  db.prepare(
    "INSERT INTO ranked_events " +
      "(event_key, kind, match_id, player_id, delta, payload, occurred_at, applied_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
  ).run(
    key,
    kind,
    matchId,
    playerId,
    delta,
    payload ?? profilePayload(matchId, `uid-${key}`),
    occurredAt,
    appliedAt,
  );
}

function rows(db, table) {
  return db.prepare(`SELECT * FROM ${table}`).all();
}

// ── the page ─────────────────────────────────────────────────────────────

test("export returns only unapplied profileUpdate rows, oldest-first, in the seam's shape", async () => {
  const db = freshD1();
  insertEvent(db, {
    key: "profile:m1:u2",
    payload: profilePayload("m1", "u2", {
      version: 3,
      settledAt: 1730000000100,
      fields: { rp: 40, tier: "Silver" },
    }),
    occurredAt: 200,
  });
  insertEvent(db, {
    key: "profile:m1:u1",
    payload: profilePayload("m1", "u1", {
      version: 2,
      settledAt: 1730000000000,
      fields: { rp: 732, tier: "Gold" },
    }),
    occurredAt: 100,
  });
  // Already applied — must never be re-exported.
  insertEvent(db, {
    key: "profile:m1:u3",
    payload: profilePayload("m1", "u3"),
    occurredAt: 50,
    appliedAt: 999,
  });
  // Audit ledger row — must never reach the apply-leg.
  insertEvent(db, {
    key: "settle:m1",
    kind: "rankedLedger",
    payload: JSON.stringify({ outcomeKind: "APPLIED" }),
    occurredAt: 10,
  });

  const page = await exportPendingEvents({ d1: makeD1(db) });

  assert.deepEqual(page, {
    ok: true,
    events: [
      {
        eventKey: "profile:m1:u1",
        kind: "profileUpdate",
        matchId: "m1",
        uid: "u1",
        version: 2,
        settledAt: 1730000000000,
        fields: { rp: 732, tier: "Gold" },
        occurredAt: 100,
      },
      {
        eventKey: "profile:m1:u2",
        kind: "profileUpdate",
        matchId: "m1",
        uid: "u2",
        version: 3,
        settledAt: 1730000000100,
        fields: { rp: 40, tier: "Silver" },
        occurredAt: 200,
      },
    ],
    hasMore: false,
  });
});

test("the page is capped at 100 and hasMore is derived from the 101st row", async () => {
  const big = freshD1();
  for (let index = 0; index < 101; index += 1) {
    insertEvent(big, {
      key: `profile:m1:u${index}`,
      payload: profilePayload("m1", `u${index}`),
      occurredAt: index,
    });
  }
  const firstPage = await exportPendingEvents({ d1: makeD1(big) });
  assert.equal(firstPage.events.length, EXPORT_PAGE_LIMIT);
  assert.equal(EXPORT_PAGE_LIMIT, 100);
  assert.equal(firstPage.hasMore, true);
  assert.equal(firstPage.events[0].eventKey, "profile:m1:u0");
  assert.equal(firstPage.events.at(-1).eventKey, "profile:m1:u99");

  const exact = freshD1();
  for (let index = 0; index < 100; index += 1) {
    insertEvent(exact, {
      key: `profile:m1:u${index}`,
      payload: profilePayload("m1", `u${index}`),
      occurredAt: index,
    });
  }
  const exactPage = await exportPendingEvents({ d1: makeD1(exact) });
  assert.equal(exactPage.events.length, 100);
  assert.equal(exactPage.hasMore, false);
});

test("a corrupt or cross-match payload fails closed and names no uid", async () => {
  const cases = [
    ["not json", "payload is not JSON"],
    [
      JSON.stringify({ matchId: "m2", uid: "uid-secret", version: 1, fields: {} }),
      "match id does not match",
    ],
    [JSON.stringify({ matchId: "m1", version: 1, fields: {} }), "uid"],
    [
      JSON.stringify({ matchId: "m1", uid: "uid-secret", version: "1", fields: {} }),
      "version",
    ],
    [
      JSON.stringify({ matchId: "m1", uid: "uid-secret", version: 1, fields: [] }),
      "fields",
    ],
  ];

  for (const [payload, reason] of cases) {
    const db = freshD1();
    insertEvent(db, { key: "profile:m1:uid-secret", payload });
    await assert.rejects(
      () => exportPendingEvents({ d1: makeD1(db) }),
      (error) => {
        assert.equal(error.code, "INTERNAL");
        assert.match(error.message, /profileUpdate/);
        assert.ok(error.message.includes(reason), reason);
        assert.equal(error.message.includes("uid-secret"), false, "no uid leak");
        return true;
      },
    );
  }
});

test("a D1 failure is UNAVAILABLE and a missing binding is UNIMPLEMENTED", async () => {
  const broken = {
    prepare() {
      return {
        bind() {
          return {
            all: async () => {
              throw new Error("d1 down");
            },
          };
        },
      };
    },
  };
  await assert.rejects(
    () => exportPendingEvents({ d1: broken }),
    (error) => error.code === "UNAVAILABLE",
  );
  await assert.rejects(
    () => exportPendingEvents({ d1: null }),
    (error) => error.code === "UNIMPLEMENTED",
  );
});

// ── ack ──────────────────────────────────────────────────────────────────

test("ack stamps applied_at on profileUpdate rows only, and a replay changes nothing", async () => {
  const db = freshD1();
  insertEvent(db, { key: "profile:m1:u1", occurredAt: 1 });
  insertEvent(db, { key: "profile:m1:u2", occurredAt: 2 });
  insertEvent(db, {
    key: "settle:m1",
    kind: "rankedLedger",
    payload: "{}",
    occurredAt: 3,
  });

  const d1 = makeD1(db);
  const first = await ackAppliedEvents({
    d1,
    eventKeys: ["profile:m1:u1", "settle:m1"],
    now: () => 5000,
  });
  assert.deepEqual(first, { ok: true, acked: 1 });

  const applied = db
    .prepare("SELECT event_key, applied_at FROM ranked_events ORDER BY event_key")
    .all()
    .map((row) => ({ ...row }));
  assert.deepEqual(applied, [
    { event_key: "profile:m1:u1", applied_at: 5000 },
    { event_key: "profile:m1:u2", applied_at: null },
    { event_key: "settle:m1", applied_at: null },
  ]);

  const replay = await ackAppliedEvents({
    d1,
    eventKeys: ["profile:m1:u1"],
    now: () => 9000,
  });
  assert.deepEqual(replay, { ok: true, acked: 0 });
  assert.equal(
    db
      .prepare("SELECT applied_at FROM ranked_events WHERE event_key = ?")
      .get("profile:m1:u1").applied_at,
    5000,
    "an idempotent replay must not move the original applied_at",
  );

  const page = await exportPendingEvents({ d1 });
  assert.deepEqual(
    page.events.map((event) => event.eventKey),
    ["profile:m1:u2"],
    "the acked row is no longer exported; the ledger row never was",
  );
});

test("ack dedupes keys and chunks under D1's 100-bind ceiling", async () => {
  const db = freshD1();
  for (let index = 0; index < 100; index += 1) {
    insertEvent(db, {
      key: `profile:m1:u${index}`,
      payload: profilePayload("m1", `u${index}`),
      occurredAt: index,
    });
  }
  const d1 = makeD1(db);
  const keys = Array.from({ length: 100 }, (_, index) => `profile:m1:u${index}`);

  const result = await ackAppliedEvents({ d1, eventKeys: keys, now: () => 7 });
  assert.deepEqual(result, { ok: true, acked: 100 });
  assert.equal(d1.calls.batches, 1, "one atomic batch");
  assert.equal(d1.calls.statements.length, 2);
  for (const statement of d1.calls.statements) {
    assert.ok(statement.binds.length <= 100, `binds=${statement.binds.length}`);
  }
  assert.equal(d1.calls.statements[0].binds.length, 2 + ACK_BIND_LIMIT);
  assert.equal(ACK_BIND_LIMIT, 98);
  assert.equal(
    db.prepare("SELECT COUNT(*) AS n FROM ranked_events WHERE applied_at = 7").get().n,
    100,
  );

  // Dedupe is per request: two identical keys stamp one row.
  const single = freshD1();
  insertEvent(single, { key: "profile:m1:u1" });
  const dedupe = makeD1(single);
  assert.deepEqual(
    await ackAppliedEvents({
      d1: dedupe,
      eventKeys: ["profile:m1:u1", "profile:m1:u1"],
      now: () => 8,
    }),
    { ok: true, acked: 1 },
  );
  assert.equal(dedupe.calls.statements.length, 1);
  assert.equal(dedupe.calls.statements[0].binds.length, 3);
});

test("ack rejects malformed or oversized key lists; an empty list is a no-op", async () => {
  const db = freshD1();
  const d1 = makeD1(db);

  for (const eventKeys of [
    undefined,
    null,
    "profile:m1:u1",
    {},
    [""],
    [42],
    ["x".repeat(513)],
    Array.from({ length: ACK_MAX_KEYS + 1 }, (_, index) => `k${index}`),
  ]) {
    await assert.rejects(
      () => ackAppliedEvents({ d1, eventKeys, now: () => 1 }),
      (error) => error.code === "INVALID_ARGUMENT",
      JSON.stringify(eventKeys)?.slice(0, 40),
    );
  }
  assert.equal(d1.calls.batches, 0, "a rejected ack must not touch D1");

  assert.deepEqual(
    await ackAppliedEvents({ d1, eventKeys: [], now: () => 1 }),
    { ok: true, acked: 0 },
  );
  assert.equal(d1.calls.batches, 0);
});

test("an ack D1 failure is UNAVAILABLE and leaves applied_at untouched", async () => {
  const db = freshD1();
  insertEvent(db, { key: "profile:m1:u1" });
  await assert.rejects(
    () =>
      ackAppliedEvents({
        d1: makeD1(db, { failBatch: true }),
        eventKeys: ["profile:m1:u1"],
        now: () => 1,
      }),
    (error) => error.code === "UNAVAILABLE",
  );
  assert.equal(
    db.prepare("SELECT applied_at FROM ranked_events").get().applied_at,
    null,
  );
});

// ── the drain's half of the invariant ────────────────────────────────────

test("the drain never writes applied_at, a delta, a balance, or an UPDATE", () => {
  const steps = buildDrainSteps(
    [
      {
        event_key: "profile:m1:u1",
        kind: PROFILE_UPDATE_KIND,
        match_id: "m1",
        uid: "u1",
        payload: profilePayload("m1", "u1"),
        occurred_at: 1,
      },
    ],
    () => "00000000-0000-4000-8000-000000000001",
    999,
  );
  const sql = steps.map((step) => step.sql).join("\n");
  assert.equal(/\bapplied_at\b/i.test(sql), false, "only the apply-leg stamps applied_at");
  assert.equal(/\bdelta\b/i.test(sql), false, "the drain stages no delta");
  assert.equal(/\bbalances?\b/i.test(sql), false, "the drain never touches balances");
  assert.equal(/^\s*UPDATE\b/im.test(sql), false, "the drain is insert-only");
  assert.equal(
    sql.includes("ON CONFLICT(event_key) DO NOTHING"),
    true,
    "re-delivery stays a no-op",
  );
});

test("drain -> export -> ack: applied_at starts NULL, only ack stamps it, and redelivery does not reset it", async () => {
  const outbox = new DatabaseSync(":memory:");
  outbox.exec(OUTBOX_DDL);
  outbox
    .prepare(
      "INSERT INTO match_outbox(event_key, kind, match_id, uid, payload, occurred_at) VALUES (?,?,?,?,?,?)",
    )
    .run(
      "profile:m1:u1",
      PROFILE_UPDATE_KIND,
      "m1",
      "u1",
      profilePayload("m1", "u1", { fields: { rp: 77 } }),
      111,
    );

  const db = freshD1();
  db.prepare(
    "INSERT INTO balances (player_id, rp, updated_at) VALUES ('player-1', 500, 1)",
  ).run();
  const d1 = makeD1(db);

  const drained = await drainOnce({
    sql: doSql(outbox),
    d1,
    uuid: () => "00000000-0000-4000-8000-000000000001",
    now: () => 1000,
  });
  assert.deepEqual(drained, { drained: 1 });

  const staged = db.prepare("SELECT * FROM ranked_events").get();
  assert.equal(staged.kind, PROFILE_UPDATE_KIND);
  assert.equal(staged.delta, null);
  assert.equal(staged.applied_at, null, "the drain must leave applied_at NULL");
  assert.deepEqual(
    { ...db.prepare("SELECT rp, ranked_games_played FROM balances").get() },
    { rp: 500, ranked_games_played: 0 },
    "the drain must never apply a balance",
  );

  const page = await exportPendingEvents({ d1 });
  assert.equal(page.events.length, 1);
  assert.equal(page.events[0].uid, "u1");
  assert.deepEqual(page.events[0].fields, { rp: 77 });

  await ackAppliedEvents({ d1, eventKeys: [page.events[0].eventKey], now: () => 2000 });
  assert.equal(
    db.prepare("SELECT applied_at FROM ranked_events").get().applied_at,
    2000,
  );

  // Simulate the crash-after-D1-commit, before the DO-side DELETE: the row
  // is re-delivered and absorbed by ON CONFLICT — applied_at stays stamped.
  outbox
    .prepare(
      "INSERT INTO match_outbox(event_key, kind, match_id, uid, payload, occurred_at) VALUES (?,?,?,?,?,?)",
    )
    .run(
      "profile:m1:u1",
      PROFILE_UPDATE_KIND,
      "m1",
      "u1",
      profilePayload("m1", "u1", { fields: { rp: 77 } }),
      111,
    );
  await drainOnce({
    sql: doSql(outbox),
    d1,
    uuid: () => "00000000-0000-4000-8000-000000000002",
    now: () => 3000,
  });
  assert.equal(
    db.prepare("SELECT applied_at FROM ranked_events").get().applied_at,
    2000,
    "a redelivery must not un-apply an acked event",
  );
  assert.equal(db.prepare("SELECT COUNT(*) AS n FROM ranked_events").get().n, 1);
  assert.equal(DRAIN_BATCH_LIMIT, 100);
});

// ── the routes ───────────────────────────────────────────────────────────

function serviceRequest(path, body, { token = SERVICE_TOKEN } = {}) {
  const headers = { "content-type": "application/json" };
  if (token !== null) {
    headers.authorization = `Bearer ${token}`;
  }
  return new Request(`https://worker.test${path}`, {
    method: "POST",
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

function envWith(d1) {
  return {
    SERVICE_IDENTITY_SUBJECTS: SERVICE_SUBJECT,
    ...(d1 ? { DB: d1 } : {}),
  };
}

test("export/ack refuse a missing, wrong or user token before touching D1", async () => {
  const db = freshD1();
  const d1 = makeD1(db);
  const w = createWorker({ verifyToken });

  for (const token of [null, "wrong", "user-token"]) {
    for (const path of ["/call/exportEvents", "/call/ackEvents"]) {
      const response = await w.fetch(
        serviceRequest(path, { eventKeys: [] }, { token }),
        envWith(d1),
      );
      assert.equal(response.status, 401, `${path} token=${token}`);
      assert.equal((await response.json()).error.status, "UNAUTHENTICATED");
    }
  }
  assert.equal(d1.calls.batches, 0);
  assert.equal(d1.calls.statements.length, 0);
});

test("the service routes return the export page and the ack count", async () => {
  const db = freshD1();
  insertEvent(db, {
    key: "profile:m1:u1",
    payload: profilePayload("m1", "u1"),
    occurredAt: 1,
  });
  const d1 = makeD1(db);
  const w = createWorker({ verifyToken });

  const exported = await w.fetch(
    serviceRequest("/call/exportEvents", {}),
    envWith(d1),
  );
  assert.equal(exported.status, 200);
  const exportBody = await exported.json();
  assert.equal(exportBody.result.ok, true);
  assert.equal(exportBody.result.events.length, 1);
  assert.equal(exportBody.result.hasMore, false);
  assert.equal(exportBody.result.events[0].uid, "u1");

  const acked = await w.fetch(
    serviceRequest("/call/ackEvents", {
      eventKeys: [exportBody.result.events[0].eventKey],
    }),
    envWith(d1),
  );
  assert.equal(acked.status, 200);
  assert.deepEqual(await acked.json(), { result: { ok: true, acked: 1 } });

  const empty = await w.fetch(
    serviceRequest("/call/exportEvents", {}),
    envWith(d1),
  );
  assert.deepEqual((await empty.json()).result.events, []);
});

test("a malformed ack body is 400 and a missing D1 binding is 501", async () => {
  const db = freshD1();
  const w = createWorker({ verifyToken });

  const bad = await w.fetch(
    serviceRequest("/call/ackEvents", { eventKeys: "profile:m1:u1" }),
    envWith(makeD1(db)),
  );
  assert.equal(bad.status, 400);
  assert.equal((await bad.json()).error.status, "INVALID_ARGUMENT");

  for (const path of ["/call/exportEvents", "/call/ackEvents"]) {
    const response = await w.fetch(
      serviceRequest(path, path === "/call/ackEvents" ? { eventKeys: [] } : {}),
      envWith(null),
    );
    assert.equal(response.status, 501, path);
    assert.equal((await response.json()).error.status, "UNIMPLEMENTED");
  }
});

test("the export/ack routes are not public callables and cannot be reached as ones", async () => {
  assert.deepEqual(CALLABLES, [
    "engineSmoke",
    "settleMatch",
    "resolveDecisionTimeout",
  ]);
  for (const name of ["exportEvents", "ackEvents", "seedProfiles"]) {
    assert.equal(CALLABLES.includes(name), false, name);
    assert.equal(HANDLERS[name], undefined, name);
  }

  const w = createWorker({ verifyToken });
  const response = await w.fetch(
    serviceRequest("/call/exportEvents", {}, { token: "user-token" }),
    envWith(makeD1(freshD1())),
  );
  assert.equal(response.status, 401, "a user id token is not a service principal");
});

test("export/ack logs carry no uid, email, token, payload or event key", async () => {
  const db = freshD1();
  insertEvent(db, {
    key: "profile:m1:uid-secret-123",
    payload: JSON.stringify({
      matchId: "m1",
      uid: "uid-secret-123",
      version: 1,
      settledAt: 1,
      fields: { email: "player@example.com", rp: 732 },
    }),
    occurredAt: 1,
  });
  const d1 = makeD1(db);
  const w = createWorker({ verifyToken });

  const lines = [];
  const original = console.log;
  console.log = (message) => lines.push(String(message));
  try {
    const exported = await w.fetch(
      serviceRequest("/call/exportEvents", {}),
      envWith(d1),
    );
    const body = await exported.json();
    const acked = await w.fetch(
      serviceRequest("/call/ackEvents", {
        eventKeys: [body.result.events[0].eventKey],
      }),
      envWith(d1),
    );
    assert.equal(acked.status, 200);
  } finally {
    console.log = original;
  }

  assert.equal(lines.length, 2, "one line per service call");
  assert.deepEqual(
    lines.map((line) => JSON.parse(line).kind),
    ["exportEvents", "ackEvents"],
  );
  for (const line of lines) {
    const record = JSON.parse(line);
    assert.deepEqual(Object.keys(record).sort(), [
      "event",
      "kind",
      "ms",
      "status",
    ]);
    for (const needle of [
      "uid-secret-123",
      "player@example.com",
      "profile:m1",
      SERVICE_TOKEN,
      "732",
    ]) {
      assert.equal(line.includes(needle), false, `leaked: ${needle}`);
    }
  }
});

// ── the whole chain: outbox -> ranked_events -> apply -> ack ─────────────

function insertOutbox(
  db,
  {
    key = "profile:m1:u1",
    kind = PROFILE_UPDATE_KIND,
    matchId = "m1",
    uid = "u1",
    payload = profilePayload(matchId, uid),
    occurredAt = 111,
  } = {},
) {
  db.prepare(
    "INSERT INTO match_outbox(event_key, kind, match_id, uid, payload, occurred_at) VALUES (?,?,?,?,?,?)",
  ).run(key, kind, matchId, uid, payload, occurredAt);
}

function fakeApplyFirestore() {
  const patches = [];
  return {
    patches,
    async patchFields(path, fields, mask) {
      patches.push({ path, fields: { ...fields }, mask: [...mask] });
    },
  };
}

test("drain -> export -> apply -> ack runs the chain exactly once", async () => {
  const outbox = new DatabaseSync(":memory:");
  outbox.exec(OUTBOX_DDL);
  insertOutbox(outbox, {
    payload: profilePayload("m1", "u1", {
      fields: { rp: 77, rankedGamesPlayed: 3 },
    }),
  });

  const db = freshD1();
  const d1 = makeD1(db);
  const firestore = fakeApplyFirestore();
  let uuidSeq = 0;
  const tick = () =>
    runApplyTick({
      firestore,
      exportPendingEvents: () => exportPendingEvents({ d1 }),
      ackAppliedEvents: ({ eventKeys }) =>
        ackAppliedEvents({ d1, eventKeys, now: () => 2000 }),
    });

  await drainOnce({
    sql: doSql(outbox),
    d1,
    uuid: () => `00000000-0000-4000-8000-00000000000${++uuidSeq}`,
    now: () => 1000,
  });

  assert.deepEqual(await tick(), {
    ok: true,
    events: 1,
    players: 1,
    acked: 1,
    hasMore: false,
  });
  assert.equal(firestore.patches.length, 1);
  assert.equal(firestore.patches[0].path, "players/u1");
  assert.deepEqual(firestore.patches[0].fields, {
    rp: 77,
    rankedGamesPlayed: 3,
  });
  assert.deepEqual(firestore.patches[0].mask, ["rp", "rankedGamesPlayed"]);

  // Second tick: the row is acked, so nothing is patched and nothing re-acked.
  assert.deepEqual(await tick(), {
    ok: true,
    events: 0,
    players: 0,
    acked: 0,
    hasMore: false,
  });
  assert.equal(firestore.patches.length, 1, "exactly one profile write for one event");

  // Crash-after-D1-commit redelivery: the outbox row comes back; the drain is
  // absorbed by event_key and the acked row is never applied again.
  insertOutbox(outbox, {
    payload: profilePayload("m1", "u1", { fields: { rp: 77 } }),
  });
  await drainOnce({
    sql: doSql(outbox),
    d1,
    uuid: () => `00000000-0000-4000-8000-00000000000${++uuidSeq}`,
    now: () => 3000,
  });
  assert.deepEqual(await tick(), {
    ok: true,
    events: 0,
    players: 0,
    acked: 0,
    hasMore: false,
  });

  assert.equal(firestore.patches.length, 1);
  assert.equal(
    db.prepare("SELECT applied_at FROM ranked_events").get().applied_at,
    2000,
  );
  assert.equal(db.prepare("SELECT COUNT(*) AS n FROM ranked_events").get().n, 1);
});

test("a failed profile patch acks nothing and the retry applies exactly once", async () => {
  const outbox = new DatabaseSync(":memory:");
  outbox.exec(OUTBOX_DDL);
  insertOutbox(outbox, { uid: "u1" });
  const db = freshD1();
  const d1 = makeD1(db);
  await drainOnce({
    sql: doSql(outbox),
    d1,
    uuid: () => "00000000-0000-4000-8000-000000000001",
    now: () => 1,
  });

  let down = true;
  const patches = [];
  const firestore = {
    async patchFields(path) {
      if (down) throw new Error("firestore down");
      patches.push(path);
    },
  };
  const tick = () =>
    runApplyTick({
      firestore,
      exportPendingEvents: () => exportPendingEvents({ d1 }),
      ackAppliedEvents: ({ eventKeys }) =>
        ackAppliedEvents({ d1, eventKeys, now: () => 9 }),
    });

  await assert.rejects(() => tick(), /firestore down/);
  assert.equal(
    db.prepare("SELECT applied_at FROM ranked_events").get().applied_at,
    null,
    "no ack without a confirmed patch",
  );

  down = false;
  assert.deepEqual(await tick(), {
    ok: true,
    events: 1,
    players: 1,
    acked: 1,
    hasMore: false,
  });
  assert.deepEqual(patches, ["players/u1"]);
  assert.equal(
    db.prepare("SELECT applied_at FROM ranked_events").get().applied_at,
    9,
  );
});

test("the apply tick log carries counts only: no uid, event key or field value", async () => {
  const outbox = new DatabaseSync(":memory:");
  outbox.exec(OUTBOX_DDL);
  insertOutbox(outbox, {
    key: "profile:m1:uid-secret-123",
    uid: "uid-secret-123",
    payload: profilePayload("m1", "uid-secret-123", { fields: { rp: 732 } }),
  });
  const d1 = makeD1(freshD1());
  await drainOnce({
    sql: doSql(outbox),
    d1,
    uuid: () => "00000000-0000-4000-8000-000000000001",
    now: () => 1,
  });

  const logs = [];
  await runApplyTick({
    firestore: { async patchFields() {} },
    exportPendingEvents: () => exportPendingEvents({ d1 }),
    ackAppliedEvents: ({ eventKeys }) =>
      ackAppliedEvents({ d1, eventKeys, now: () => 2 }),
    log: (record) => logs.push(record),
  });

  assert.equal(logs.length, 1);
  assert.deepEqual(Object.keys(logs[0]).sort(), [
    "acked",
    "event",
    "events",
    "hasMore",
    "ok",
    "players",
  ]);
  const serialized = JSON.stringify(logs);
  for (const needle of [
    "uid-secret-123",
    "profile:m1",
    "732",
    "players/uid-secret-123",
  ]) {
    assert.equal(serialized.includes(needle), false, `leaked: ${needle}`);
  }
});
