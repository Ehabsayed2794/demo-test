// D6 seed poll — hermetic tests for the Worker-side pull leg.
//
// Built-in modules only (node:test, node:assert): the Firestore facade and the
// MATCH_DO namespace are fakes, so there is no socket, no credential, no
// emulator and no live Firebase/Cloudflare/D1.
//
// Pinned here:
//   - `players[]` is the ONLY roster source; a bot seat occupant is never read;
//   - an absent/empty/malformed roster fails closed BEFORE any profile read or
//     DO call;
//   - a missing profile skips the match instead of seeding a partial roster;
//   - a replay sends a byte-identical envelope (no clock or random field);
//   - duplicate match documents seed once per run;
//   - a DO rejection propagates instead of being swallowed;
//   - missing binding/credential fails closed before any call;
//   - no uid, profile value or token reaches a log line;
//   - this module never writes to Firestore.

import test from "node:test";
import assert from "node:assert/strict";

import { SEED_WINDOW_MS, runSeedPoll } from "../src/seed-poll.js";

const BASE = "projects/test/databases/(default)/documents";

function jsonRes(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function matchDoc(matchId, players, extraFields = {}) {
  const fields = { ...extraFields };
  if (players !== undefined) {
    fields.players =
      players === null
        ? { nullValue: null }
        : {
            arrayValue: {
              values: players.map((uid) =>
                typeof uid === "string" ? { stringValue: uid } : uid,
              ),
            },
          };
  }
  return { name: `${BASE}/matches/${matchId}`, fields };
}

function playerDoc(fields = { rp: { integerValue: "732" }, tier: { stringValue: "Gold" } }) {
  return { name: `${BASE}/players/u1`, fields };
}

function fakeFirestore({ matches = [], players = {} } = {}) {
  const queries = [];
  const reads = [];
  const writes = [];
  return {
    queries,
    reads,
    writes,
    async queryMatchesCreatedAfter(isoTime, limit) {
      queries.push({ isoTime, limit });
      return matches;
    },
    async readDoc(path) {
      reads.push(path);
      return Object.hasOwn(players, path) ? players[path] : null;
    },
    // The seed leg must never write. If it ever calls this, the test fails
    // loudly instead of silently mutating account state.
    async patchFields(...args) {
      writes.push(args);
      throw new Error("seed-poll must never write to Firestore");
    },
  };
}

function fakeNamespace({
  respond = () => jsonRes({ ok: true, seeded: 1, skipped: 0 }),
} = {}) {
  const calls = [];
  const namespace = {
    idFromName(name) {
      calls.push({ kind: "idFromName", name });
      return `id:${name}`;
    },
    get(id) {
      calls.push({ kind: "get", id });
      return {
        async fetch(url, init) {
          calls.push({ kind: "fetch", id, url, init });
          return respond(url, init);
        },
      };
    },
  };
  return { namespace, calls };
}

function fetches(calls) {
  return calls.filter((call) => call.kind === "fetch");
}

// ── the roster ───────────────────────────────────────────────────────────

test("seeds only players[] and never reads a bot seat occupant", async () => {
  const firestore = fakeFirestore({
    matches: [
      matchDoc("m1", ["u1", "u2"], {
        seats: {
          mapValue: {
            fields: {
              p1: { stringValue: "u1" },
              p2: { stringValue: "u2" },
              p3: { stringValue: "bot:unranked:p3" },
            },
          },
        },
      }),
    ],
    players: {
      "players/u1": playerDoc({ rp: { integerValue: "732" }, tier: { stringValue: "Gold" } }),
      "players/u2": playerDoc({ rp: { integerValue: "10" } }),
      "players/bot:unranked:p3": playerDoc({ rp: { integerValue: "9999" } }),
    },
  });
  const { namespace, calls } = fakeNamespace();

  const summary = await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
  });

  assert.deepEqual(firestore.reads, ["players/u1", "players/u2"]);
  assert.deepEqual(summary, {
    ok: true,
    matches: 1,
    seeded: 1,
    skipped: 0,
    players: 2,
  });
  assert.deepEqual(
    calls.filter((call) => call.kind === "idFromName").map((call) => call.name),
    ["match:m1"],
  );
  const call = fetches(calls)[0];
  assert.equal(call.url, "https://match-do/rpc/seedProfiles");
  assert.equal(call.init.method, "POST");
  assert.deepEqual(call.init.headers, { "content-type": "application/json" });
  assert.deepEqual(JSON.parse(call.init.body), {
    data: {
      matchId: "m1",
      players: [
        { uid: "u1", data: { rp: 732, tier: "Gold" } },
        { uid: "u2", data: { rp: 10 } },
      ],
    },
  });
});

test("an absent, empty or null roster fails closed before any read or DO call", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1"), matchDoc("m2", []), matchDoc("m3", null)],
  });
  const { namespace, calls } = fakeNamespace();

  const summary = await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
  });

  assert.deepEqual(firestore.reads, []);
  assert.deepEqual(calls, []);
  assert.deepEqual(summary, {
    ok: true,
    matches: 3,
    seeded: 0,
    skipped: 3,
    players: 0,
  });
});

test("a malformed roster entry fails closed before any read or DO call", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1", ["u1", { integerValue: "7" }])],
  });
  const { namespace, calls } = fakeNamespace();

  const summary = await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
  });

  assert.deepEqual(firestore.reads, []);
  assert.deepEqual(calls, []);
  assert.equal(summary.skipped, 1);
});

test("a match id that is not routable is skipped without a read", async () => {
  const firestore = fakeFirestore({ matches: [matchDoc("has space", ["u1"])] });
  const { namespace, calls } = fakeNamespace();

  const summary = await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
  });

  assert.deepEqual(firestore.reads, []);
  assert.deepEqual(calls, []);
  assert.equal(summary.skipped, 1);
});

test("a duplicated roster uid is read and seeded once", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1", ["u1", "u1"])],
    players: { "players/u1": playerDoc({ rp: { integerValue: "1" } }) },
  });
  const { namespace, calls } = fakeNamespace();

  await runSeedPoll({ firestore, matchNamespace: namespace, now: () => 1_000 });

  assert.deepEqual(firestore.reads, ["players/u1"]);
  assert.deepEqual(JSON.parse(fetches(calls)[0].init.body).data.players, [
    { uid: "u1", data: { rp: 1 } },
  ]);
});

// ── the profile read ────────────────────────────────────────────────────

test("a missing profile skips the match instead of seeding a partial roster", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1", ["u1", "u2"])],
    players: { "players/u1": playerDoc({ rp: { integerValue: "1" } }) },
  });
  const { namespace, calls } = fakeNamespace();

  const summary = await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
  });

  assert.deepEqual(firestore.reads, ["players/u1", "players/u2"]);
  assert.deepEqual(calls, []);
  assert.equal(summary.skipped, 1);
  assert.equal(summary.seeded, 0);
});

test("a profile with an unreadable value is skipped, never guessed", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1", ["u1"])],
    players: {
      "players/u1": playerDoc({ rp: { integerValue: "not-a-number" } }),
    },
  });
  const { namespace, calls } = fakeNamespace();

  const summary = await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
  });

  assert.deepEqual(calls, []);
  assert.equal(summary.skipped, 1);
});

// ── replay, dedupe and rejection ────────────────────────────────────────

test("a replay sends a byte-identical envelope", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1", ["u1"])],
    players: { "players/u1": playerDoc({ rp: { integerValue: "5" } }) },
  });
  const { namespace, calls } = fakeNamespace();

  await runSeedPoll({ firestore, matchNamespace: namespace, now: () => 1_000 });
  await runSeedPoll({ firestore, matchNamespace: namespace, now: () => 2_000 });

  const bodies = fetches(calls).map((call) => call.init.body);
  assert.equal(bodies.length, 2);
  assert.equal(bodies[0], bodies[1], "no clock or random field in the envelope");
});

test("duplicate match documents seed once per run", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1", ["u1"]), matchDoc("m1", ["u1"])],
    players: { "players/u1": playerDoc({ rp: { integerValue: "5" } }) },
  });
  const { namespace, calls } = fakeNamespace();

  const summary = await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
  });

  assert.equal(fetches(calls).length, 1);
  assert.equal(summary.matches, 1);
  assert.equal(summary.seeded, 1);
});

test("a DO rejection propagates instead of being swallowed", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1", ["u1"])],
    players: { "players/u1": playerDoc() },
  });

  const httpRejected = fakeNamespace({
    respond: () =>
      jsonRes({ error: { status: "FAILED_PRECONDITION", message: "no" } }, 400),
  });
  await assert.rejects(
    () =>
      runSeedPoll({
        firestore,
        matchNamespace: httpRejected.namespace,
        now: () => 1_000,
      }),
    /match object rejected the seed/,
  );

  const coreRejected = fakeNamespace({
    respond: () => jsonRes({ ok: false, error: { code: "failed-precondition" } }),
  });
  await assert.rejects(
    () =>
      runSeedPoll({
        firestore,
        matchNamespace: coreRejected.namespace,
        now: () => 1_000,
      }),
    /match object rejected the seed/,
  );

  const unreachable = fakeNamespace({
    respond: () => {
      throw new Error("do down");
    },
  });
  await assert.rejects(() =>
    runSeedPoll({
      firestore,
      matchNamespace: unreachable.namespace,
      now: () => 1_000,
    }),
  );
});

// ── bindings, window and hygiene ────────────────────────────────────────

test("a missing Firestore facade or match namespace fails closed before any call", async () => {
  await assert.rejects(() => runSeedPoll({}), /Firestore facade is not available/);
  await assert.rejects(
    () =>
      runSeedPoll({
        firestore: fakeFirestore(),
        matchNamespace: null,
      }),
    /match namespace is not available/,
  );
});

test("the query window is a bounded overlap, defaulting to 10 minutes and injectable", async () => {
  const now = 1_700_000_000_000;
  const firestore = fakeFirestore();
  const { namespace } = fakeNamespace();

  await runSeedPoll({ firestore, matchNamespace: namespace, now: () => now });
  await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => now,
    windowMs: 60_000,
  });

  assert.equal(
    firestore.queries[0].isoTime,
    new Date(now - SEED_WINDOW_MS).toISOString(),
  );
  assert.equal(firestore.queries[0].isoTime, new Date(now - 600_000).toISOString());
  assert.equal(firestore.queries[1].isoTime, new Date(now - 60_000).toISOString());
});

test("no uid, profile value or token reaches a log line, and nothing is written", async () => {
  const firestore = fakeFirestore({
    matches: [
      matchDoc("m1", ["uid-secret-123"], {
        seats: {
          mapValue: {
            fields: { p4: { stringValue: "bot-secret-999" } },
          },
        },
      }),
    ],
    players: {
      "players/uid-secret-123": playerDoc({
        email: { stringValue: "player@example.com" },
        rp: { integerValue: "732" },
        tier: { stringValue: "Gold" },
      }),
    },
  });
  const { namespace } = fakeNamespace();
  const lines = [];

  await runSeedPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
    log: (line) => lines.push(line),
  });

  assert.equal(lines.length, 1);
  const record = lines[0];
  assert.equal(record.event, "seed_poll");
  assert.deepEqual(Object.keys(record).sort(), [
    "event",
    "matches",
    "players",
    "seeded",
    "skipped",
  ]);
  for (const needle of [
    "uid-secret-123",
    "bot-secret-999",
    "player@example.com",
    "Gold",
    "732",
  ]) {
    assert.equal(JSON.stringify(lines).includes(needle), false, `leaked: ${needle}`);
  }
  assert.deepEqual(firestore.writes, [], "the seed poll never writes to Firestore");
});
