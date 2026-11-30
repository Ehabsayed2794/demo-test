// Owner checklist items 10 + 16 — the log-hygiene guarantee.
//
// Proves, per emission sink, that a Worker/DO log record can carry only the
// allow-listed operational fields and never a uid, payload, email, phone,
// token or raw document data. Also pins that `console` is reachable from one
// file only (src/logging.js), and that the drain still deletes outbox rows
// while their uid/payload never reach a log line (owner ruling 3).

import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

import {
  FORBIDDEN_LOG_FIELDS,
  SAFE_LOG_FIELDS,
  logDrainFailed,
  logDrainSucceeded,
  logDrainUnbound,
  logEvent,
  safeLogRecord,
} from "../src/logging.js";
import { createWorker } from "../src/app.js";
import { HANDLERS } from "../src/handlers.js";
import { drainOnce } from "../src/d1-drain.js";

const SRC_DIR = join(dirname(fileURLToPath(import.meta.url)), "..", "src");

/** Run `fn` (sync or async) while capturing every console.log line. */
async function capture(fn) {
  const lines = [];
  const original = console.log;
  console.log = (message) => {
    lines.push(String(message));
  };
  try {
    const result = await fn();
    return { result, lines };
  } finally {
    console.log = original;
  }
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
);`;

const LEDGER_DDL = `CREATE TABLE IF NOT EXISTS ranked_events (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,
  match_id    TEXT NOT NULL,
  player_id   TEXT NOT NULL,
  payload     TEXT NOT NULL,
  occurred_at INTEGER NOT NULL,
  applied_at  INTEGER
);`;

function freshOutbox() {
  const db = new DatabaseSync(":memory:");
  db.exec(OUTBOX_DDL);
  return db;
}

function freshD1() {
  const db = new DatabaseSync(":memory:");
  db.exec(IDENTITIES_DDL);
  db.exec(LEDGER_DDL);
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
function makeD1(db) {
  return {
    prepare(sql) {
      return { bind: (...binds) => ({ sql, binds }) };
    },
    async batch(statements) {
      db.exec("BEGIN");
      try {
        for (const { sql, binds } of statements) {
          db.prepare(sql).run(...binds);
        }
        db.exec("COMMIT");
        return [];
      } catch (error) {
        db.exec("ROLLBACK");
        throw error;
      }
    },
  };
}

function seedOutbox(db, row) {
  db.prepare(
    "INSERT INTO match_outbox(event_key, kind, match_id, uid, payload, occurred_at) VALUES (?,?,?,?,?,?)",
  ).run(
    row.event_key,
    row.kind,
    row.match_id,
    row.uid,
    row.payload,
    row.occurred_at,
  );
}

test("the allow-list keeps operational fields and drops every forbidden/unknown one", () => {
  const record = safeLogRecord("callable", {
    name: "settleMatch",
    status: 200,
    ms: 12,
    matchId: "MIXED-Case-1",
    kind: "rankedLedger",
    kinds: ["rankedLedger", "timeout"],
    code: "FAILED_PRECONDITION",
    attempts: 2,
    undrained_rows: 3,
    ranked_events_drained: 0,
    // All of the below must be dropped structurally.
    uid: "uid-secret",
    playerId: "player-secret",
    player_id: "player-secret",
    email: "player@example.com",
    phone: "+15551234567",
    token: "eyJhbGciOiJSUzI1NiJ9.payload.sig",
    payload: '{"secret":true}',
    body: { data: 1 },
    data: { uid: "uid-secret" },
    document: { raw: true },
    error: new Error("raw document data"),
    message: "raw document data",
    stack: "raw stack",
    match_id: "m1",
    arbitrary: 1,
  });

  assert.deepEqual(record, {
    event: "callable",
    matchId: "MIXED-Case-1",
    name: "settleMatch",
    status: 200,
    ms: 12,
    kind: "rankedLedger",
    kinds: ["rankedLedger", "timeout"],
    code: "FAILED_PRECONDITION",
    attempts: 2,
    undrained_rows: 3,
    ranked_events_drained: 0,
  });
  assert.deepEqual(
    SAFE_LOG_FIELDS.filter((field) => FORBIDDEN_LOG_FIELDS.includes(field)),
    [],
    "the allow-list and the forbidden list must be disjoint",
  );
});

test("email-, phone- and token-shaped values are dropped even in allowed keys", () => {
  const record = safeLogRecord("S62_D1_DRAIN", {
    matchId: "player@example.com",
    name: "a@b.co",
    code: "eyJhbGciOiJSUzI1NiJ9abcdefgh",
    kind: "+15551234567",
    kinds: ["rankedLedger", "player@example.com"],
  });
  assert.deepEqual(record, { event: "S62_D1_DRAIN" });
});

test("name is pinned to the manifest callables and code to error codes, not free text", () => {
  assert.deepEqual(
    safeLogRecord("callable", {
      name: "uid-abc123DEF456",
      code: "uid-abc123DEF456",
    }),
    { event: "callable" },
  );
  assert.deepEqual(
    safeLogRecord("callable", {
      name: "engineSmoke",
      code: "FAILED_PRECONDITION",
    }),
    { event: "callable", name: "engineSmoke", code: "FAILED_PRECONDITION" },
  );
});

test("numeric fields are finite, bounded integers, never strings or free-form values", () => {
  assert.deepEqual(
    safeLogRecord("S62_D1_DRAIN", {
      attempts: -1,
      undrained_rows: 1.5,
      ranked_events_drained: "1",
      ms: Number.NaN,
      status: 99,
    }),
    { event: "S62_D1_DRAIN" },
  );
  assert.deepEqual(
    safeLogRecord("S62_D1_DRAIN", {
      attempts: 1_000_000_001,
      undrained_rows: Number.POSITIVE_INFINITY,
      ranked_events_drained: 1e12,
      ms: 86_400_001,
      status: 600,
    }),
    { event: "S62_D1_DRAIN" },
  );
  assert.deepEqual(
    safeLogRecord("S62_D1_DRAIN", {
      attempts: 0,
      undrained_rows: 1_000_000_000,
      ranked_events_drained: 1,
      ms: 0,
      status: 599,
    }),
    {
      event: "S62_D1_DRAIN",
      status: 599,
      ms: 0,
      attempts: 0,
      undrained_rows: 1_000_000_000,
      ranked_events_drained: 1,
    },
  );
});

test("an invalid event name degrades to a constant, never to caller text", () => {
  assert.deepEqual(safeLogRecord("has space", { status: 200 }), {
    event: "invalid_event",
    status: 200,
  });
  assert.deepEqual(safeLogRecord(42, {}), { event: "invalid_event" });
  assert.deepEqual(safeLogRecord("callable", null), { event: "callable" });
  assert.deepEqual(safeLogRecord("callable", ["not", "an", "object"]), {
    event: "callable",
  });
});

test("the emitted line is exactly one JSON object and carries no sentinel data", async () => {
  const uid = "UID-SENTINEL-9f3";
  const payload = '{"email":"player@example.com"}';
  const { lines } = await capture(() =>
    logEvent("S62_D1_DRAIN", {
      matchId: "match-1",
      kind: "rankedLedger",
      kinds: ["rankedLedger", "timeout"],
      ranked_events_drained: 2,
      uid,
      payload,
      email: "player@example.com",
      phone: "+15551234567",
    }),
  );

  assert.equal(lines.length, 1);
  assert.deepEqual(JSON.parse(lines[0]), {
    event: "S62_D1_DRAIN",
    matchId: "match-1",
    kind: "rankedLedger",
    kinds: ["rankedLedger", "timeout"],
    ranked_events_drained: 2,
  });
  for (const needle of [uid, payload, "player@example.com", "+15551234567"]) {
    assert.equal(lines[0].includes(needle), false, `leaked: ${needle}`);
  }
});

test("the callable path logs only event/name/status/ms — the verified uid never appears", async () => {
  const uid = "uid-callable-sentinel";
  const payload = "PAYLOAD-SENTINEL-email-player@example.com";
  const w = createWorker({
    verifyToken: async () => ({ uid }),
    handlers: {
      ...HANDLERS,
      engineSmoke: async ({ auth, data }) => ({
        uid: auth.uid,
        echo: data,
      }),
    },
  });
  const request = new Request("https://worker.test/call/engineSmoke", {
    method: "POST",
    headers: {
      authorization: "Bearer token-callable-sentinel",
      "content-type": "application/json",
    },
    body: JSON.stringify({ data: { note: payload, email: "player@example.com" } }),
  });

  const { result: response, lines } = await capture(() => w.fetch(request));
  assert.equal(response.status, 200);
  // The uid and payload really were in play — they came back in the result.
  const body = await response.json();
  assert.equal(body.result.uid, uid);
  assert.equal(body.result.echo.note, payload);

  assert.equal(lines.length, 1);
  const record = JSON.parse(lines[0]);
  assert.deepEqual(Object.keys(record).sort(), ["event", "ms", "name", "status"]);
  assert.equal(record.event, "callable");
  assert.equal(record.name, "engineSmoke");
  assert.equal(record.status, 200);
  assert.equal(Number.isInteger(record.ms), true);
  for (const needle of [uid, payload, "player@example.com", "token-callable-sentinel"]) {
    assert.equal(lines[0].includes(needle), false, `leaked: ${needle}`);
  }
});

test("a verifier's extra identity fields are never logged", async () => {
  const w = createWorker({
    verifyToken: async () => ({
      uid: "uid-verifier-sentinel",
      email: "verifier-player@example.com",
      phone: "+15557654321",
      token: "verifier-token-sentinel",
    }),
    handlers: { ...HANDLERS, engineSmoke: async () => ({ ok: true }) },
  });

  const { lines } = await capture(() =>
    w.fetch(
      new Request("https://worker.test/call/engineSmoke", {
        method: "POST",
        headers: {
          authorization: "Bearer verifier-token-sentinel",
          "content-type": "application/json",
        },
        body: JSON.stringify({ data: {} }),
      }),
    ),
  );

  assert.equal(lines.length, 1);
  const record = JSON.parse(lines[0]);
  assert.deepEqual(Object.keys(record).sort(), ["event", "ms", "name", "status"]);
  assert.equal(record.event, "callable");
  assert.equal(record.name, "engineSmoke");
  assert.equal(record.status, 200);
  assert.equal(Number.isInteger(record.ms), true);
  for (const needle of [
    "uid-verifier-sentinel",
    "verifier-player@example.com",
    "+15557654321",
    "verifier-token-sentinel",
  ]) {
    assert.equal(lines[0].includes(needle), false, `leaked: ${needle}`);
  }
});

test("an unknown callable with an email-shaped name logs the status, not the name", async () => {
  const w = createWorker({ verifyToken: async () => ({ uid: "u" }) });

  const { result: response, lines } = await capture(() =>
    w.fetch(
      new Request("https://worker.test/call/player%40example.com", {
        method: "POST",
      }),
    ),
  );

  assert.equal(response.status, 404);
  assert.equal(lines.length, 1);
  const record = JSON.parse(lines[0]);
  assert.deepEqual(Object.keys(record).sort(), ["event", "ms", "status"]);
  assert.equal(record.event, "callable");
  assert.equal(record.status, 404);
  assert.equal(lines[0].includes("@"), false);
  assert.equal(lines[0].includes("example.com"), false);
});

test("the alarm's unbound path emits only the undrained row count", async () => {
  const { lines } = await capture(() => logDrainUnbound(7));

  assert.equal(lines.length, 1);
  assert.deepEqual(JSON.parse(lines[0]), {
    event: "S62_D1_UNBOUND",
    undrained_rows: 7,
  });
});

test("a successful drain deletes the rows and never logs their uid/payload", async () => {
  const uid = "uid-drain-sentinel";
  const email = "drain-player@example.com";
  const phone = "+15550001111";
  const payload = JSON.stringify({ outcomeKind: "APPLIED", email, phone });

  const outbox = freshOutbox();
  seedOutbox(outbox, {
    event_key: "evt-1",
    kind: "rankedLedger",
    match_id: "match-1",
    uid,
    payload,
    occurred_at: 1,
  });
  const d1Db = freshD1();
  const d1 = makeD1(d1Db);

  const { result, lines } = await capture(async () => {
    const drained = await drainOnce({
      sql: doSql(outbox),
      d1,
      uuid: () => "player-uuid-1",
      now: () => 2,
    });
    logDrainSucceeded(drained.drained);
    return drained;
  });

  assert.deepEqual(result, { drained: 1 });
  assert.equal(
    outbox.prepare("SELECT COUNT(*) AS n FROM match_outbox").get().n,
    0,
    "owner ruling 3: rows are deleted at drain",
  );
  // The uid really was drained into the identities link (the payload is the
  // ledger's business) — the point is the row was processed, and none of its
  // uid/payload/PII reached a log line.
  const identity = d1Db
    .prepare("SELECT provider_uid, player_id FROM identities")
    .get();
  assert.equal(identity.provider_uid, uid);
  assert.equal(identity.player_id, "player-uuid-1");
  const event = d1Db.prepare("SELECT player_id FROM ranked_events").get();
  assert.equal(event.player_id, "player-uuid-1");

  assert.equal(lines.length, 1);
  assert.deepEqual(JSON.parse(lines[0]), {
    event: "S62_D1_DRAIN",
    ranked_events_drained: 1,
  });
  for (const needle of [uid, email, phone, payload, "player-uuid-1"]) {
    assert.equal(lines[0].includes(needle), false, `leaked: ${needle}`);
  }
});

test("a failed drain logs the attempt number only — never the error text or a row", async () => {
  const uid = "uid-failure-sentinel";
  const email = "failure-player@example.com";
  const payload = '{"phone":"+15552223333"}';

  const outbox = freshOutbox();
  seedOutbox(outbox, {
    event_key: "evt-fail",
    kind: "rankedLedger",
    match_id: "match-fail",
    uid,
    payload,
    occurred_at: 1,
  });
  const failingD1 = {
    prepare(sql) {
      return { bind: (...binds) => ({ sql, binds }) };
    },
    async batch() {
      throw new Error(`D1 failed for ${uid} (${email}) payload=${payload}`);
    },
  };

  const { lines } = await capture(async () => {
    await assert.rejects(
      () =>
        drainOnce({
          sql: doSql(outbox),
          d1: failingD1,
          uuid: () => "player-uuid-1",
          now: () => 2,
        }),
      /D1 failed/,
    );
    logDrainFailed(3);
  });

  assert.equal(
    outbox.prepare("SELECT COUNT(*) AS n FROM match_outbox").get().n,
    1,
    "a failed drain keeps the rows for the retry",
  );
  assert.equal(lines.length, 1);
  assert.deepEqual(JSON.parse(lines[0]), {
    event: "S62_D1_DRAIN_FAILED",
    attempts: 3,
  });
  for (const needle of ["D1 failed", uid, email, "+15552223333", payload]) {
    assert.equal(lines[0].includes(needle), false, `leaked: ${needle}`);
  }
});

test("console is reachable from the logging surface only; the alarm uses its emitters", () => {
  const files = readdirSync(SRC_DIR)
    .filter((file) => file.endsWith(".js"))
    .sort();
  const withConsole = [];
  for (const file of files) {
    const text = readFileSync(join(SRC_DIR, file), "utf8");
    const calls = text.match(/\bconsole\.\w+\s*\(/g) ?? [];
    if (calls.length > 0) {
      withConsole.push(`${file}:${calls.length}`);
    }
  }
  assert.deepEqual(withConsole, ["logging.js:1"]);

  const matchDo = readFileSync(join(SRC_DIR, "match-do.js"), "utf8");
  assert.equal(/\bconsole\./.test(matchDo), false);
  for (const emitter of [
    "logDrainUnbound",
    "logDrainSucceeded",
    "logDrainFailed",
  ]) {
    assert.match(matchDo, new RegExp(`\\b${emitter}\\(`), `${emitter} is unused`);
  }
});
