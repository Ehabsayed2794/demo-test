// Production match ingestion poll — hermetic tests, built-in modules only.
//
// The Firestore facade and MATCH_DO namespace are fakes: no socket, no
// credential, no emulator, no live Firebase/Cloudflare/D1. Pinned here:
//   - a bounded, overlapping window and a complete-only query;
//   - Admin-read match / roundArchive / seasons/current with decoded values;
//   - a DO call with NO uid and NO Firestore write;
//   - malformed rows skip with fixed reason codes; a DO rejection propagates;
//   - replay is byte-identical, and no uid/value/token reaches a log line.

import test from "node:test";
import assert from "node:assert/strict";

import { MATCH_WINDOW_MS, runMatchPoll } from "../src/match-poll.js";

const BASE = "projects/test/databases/(default)/documents";

function jsonRes(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

const str = (value) => ({ stringValue: value });
const int = (value) => ({ integerValue: String(value) });
const map = (fields) => ({ mapValue: { fields } });
const arr = (values) => ({ arrayValue: { values } });

function matchDoc(matchId, overrides = {}) {
  return {
    name: `${BASE}/matches/${matchId}`,
    fields: {
      status: str("complete"),
      players: arr([str("uid-secret-u1"), str("uid-secret-u2")]),
      seats: map({
        p1: str("uid-secret-u1"),
        p2: str("uid-secret-u2"),
      }),
      completedRound: int(1),
      maxRounds: int(1),
      version: int(7),
      mode: str("RANKED"),
      gameType: str("FULL"),
      scoringMode: str("NORMAL"),
      dealer: str("uid-secret-u1"),
      finalScores: map({ p1: int(25), p2: int(-11) }),
      winnerIds: arr([str("p1")]),
      ...overrides,
    },
  };
}

function archiveDoc(matchId, round, overrides = {}) {
  return {
    name: `${BASE}/matches/${matchId}/roundArchive/${round}`,
    fields: {
      round: int(round),
      matchId: str(matchId),
      cardLog: arr([
        map({ seatId: str("p1"), card: map({ suit: str("SPADES"), rank: map({ v: int(14) }) }) }),
      ]),
      biddingLog: arr([
        map({ seatId: str("p1"), actionType: str("SubmitDashCallDecision"), declaredDashCall: { booleanValue: false } }),
      ]),
      estimates: map({ p1: int(3), p2: int(2) }),
      ...overrides,
    },
  };
}

function seasonDoc(overrides = {}) {
  return {
    name: `${BASE}/seasons/current`,
    fields: { seasonId: str("s1"), status: str("ACTIVE"), ...overrides },
  };
}

function fakeFirestore({
  matches = [],
  archives = {},
  season = seasonDoc(),
} = {}) {
  const queries = [];
  const lists = [];
  const reads = [];
  const writes = [];
  return {
    queries,
    lists,
    reads,
    writes,
    async queryCompletedMatchesCreatedAfter(isoTime, limit) {
      queries.push({ isoTime, limit });
      return matches;
    },
    async listCollection(path, limit) {
      lists.push({ path, limit });
      return archives[path] ?? [];
    },
    async readDoc(path) {
      reads.push(path);
      return path === "seasons/current" ? season : null;
    },
    // Any write attempt is a test failure, not a silent mutation.
    async patchFields(...args) {
      writes.push(args);
      throw new Error("match-poll must never write to Firestore");
    },
  };
}

function fakeNamespace({
  respond = () => jsonRes({ ok: true, ingested: 1, archives: 1, profiles: 0 }),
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

const fetches = (calls) => calls.filter((call) => call.kind === "fetch");
const archivesPath = (matchId) => `matches/${matchId}/roundArchive`;
const defaultArchives = (matchId) => ({
  [archivesPath(matchId)]: [archiveDoc(matchId, 1)],
});

function goodPoll(overrides = {}) {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1")],
    archives: defaultArchives("m1"),
    ...overrides.firestore,
  });
  const { namespace, calls } = fakeNamespace(overrides.namespace);
  return { firestore, namespace, calls };
}

// ── the window and the complete-only query ──────────────────────────────

test("the query is a bounded overlap: default 10 minutes, injectable", async () => {
  const now = 1_700_000_000_000;
  const firestore = fakeFirestore();
  const { namespace } = fakeNamespace();

  await runMatchPoll({ firestore, matchNamespace: namespace, now: () => now });
  await runMatchPoll({
    firestore,
    matchNamespace: namespace,
    now: () => now,
    windowMs: 60_000,
  });

  assert.equal(MATCH_WINDOW_MS, 600_000);
  assert.equal(firestore.queries[0].isoTime, new Date(now - 600_000).toISOString());
  assert.equal(firestore.queries[1].isoTime, new Date(now - 60_000).toISOString());
});

test("only complete matches are ingested; a non-complete row skips", async () => {
  const firestore = fakeFirestore({
    matches: [
      matchDoc("m1"),
      matchDoc("m2", { status: str("starting") }),
      matchDoc("m3", { status: { nullValue: null } }),
    ],
    archives: { ...defaultArchives("m1"), ...defaultArchives("m2"), ...defaultArchives("m3") },
  });
  const { namespace, calls } = fakeNamespace();
  const lines = [];

  const summary = await runMatchPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
    log: (line) => lines.push(line),
  });

  assert.deepEqual(summary, { ok: true, matches: 3, ingested: 1, skipped: 2 });
  assert.equal(fetches(calls).length, 1);
  assert.equal(JSON.parse(fetches(calls)[0].init.body).data.matchId, "m1");
  assert.deepEqual(
    lines.filter((line) => line.event === "match_poll_skip").map((line) => line.reason),
    ["not-complete", "not-complete"],
  );
  assert.deepEqual(firestore.lists.map((call) => call.path), [archivesPath("m1")]);
});

// ── the payload ──────────────────────────────────────────────────────────

test("Admin-read documents are decoded and sent to /rpc/ingestMatch with no uid", async () => {
  const firestore = fakeFirestore({
    matches: [matchDoc("m1")],
    archives: { [archivesPath("m1")]: [archiveDoc("m1", 1)] },
    season: seasonDoc({ targetSeasonId: str("s2") }),
  });
  const { namespace, calls } = fakeNamespace();

  await runMatchPoll({ firestore, matchNamespace: namespace, now: () => 1_000 });

  assert.deepEqual(firestore.reads, ["seasons/current"]);
  assert.deepEqual(firestore.lists, [
    { path: archivesPath("m1"), limit: 101 },
  ]);
  assert.deepEqual(
    calls.filter((call) => call.kind === "idFromName").map((call) => call.name),
    ["match:m1"],
  );
  const fetch = fetches(calls)[0];
  assert.equal(fetch.url, "https://match-do/rpc/ingestMatch");
  assert.equal(fetch.init.method, "POST");
  assert.deepEqual(fetch.init.headers, { "content-type": "application/json" });
  const body = JSON.parse(fetch.init.body);
  assert.deepEqual(Object.keys(body), ["data"]);
  assert.deepEqual(Object.keys(body.data).sort(), ["archives", "match", "matchId", "season"]);
  assert.equal(body.data.matchId, "m1");
  assert.equal(body.data.match.status, "complete");
  assert.deepEqual(body.data.match.players, ["uid-secret-u1", "uid-secret-u2"]);
  assert.deepEqual(body.data.match.finalScores, { p1: 25, p2: -11 });
  assert.deepEqual(body.data.season, {
    seasonId: "s1",
    status: "ACTIVE",
    targetSeasonId: "s2",
  });
  assert.equal(body.data.archives.length, 1);
  assert.equal(body.data.archives[0].docId, "1");
  assert.equal(body.data.archives[0].fields.cardLog[0].card.rank.v, 14);
  assert.equal(body.data.archives[0].fields.biddingLog[0].declaredDashCall, false);
  assert.deepEqual(body.data.archives[0].fields.estimates, { p1: 3, p2: 2 });
  assert.equal(JSON.stringify(body).includes("uid:"), false);
});

// ── fixed skip reasons ──────────────────────────────────────────────────

test("malformed or incomplete rows skip with fixed reason codes and no DO call", async () => {
  const cases = [
    {
      name: "unroutable match id",
      firestore: {
        matches: [matchDoc("has space")],
        archives: { [archivesPath("has space")]: [archiveDoc("has space", 1)] },
      },
      reason: "invalid-match",
    },
    {
      name: "unreadable match fields",
      firestore: {
        matches: [matchDoc("m1", { completedRound: { integerValue: "not-a-number" } })],
        archives: defaultArchives("m1"),
      },
      reason: "malformed-match",
    },
    {
      name: "no archives",
      firestore: { matches: [matchDoc("m1")], archives: {} },
      reason: "archives-missing",
    },
    {
      name: "unroutable archive doc id",
      firestore: {
        matches: [matchDoc("m1")],
        archives: { [archivesPath("m1")]: [{ name: `${BASE}/matches/m1/roundArchive/round-one`, fields: {} }] },
      },
      reason: "archive-malformed",
    },
    {
      name: "unreadable archive fields",
      firestore: {
        matches: [matchDoc("m1")],
        archives: {
          [archivesPath("m1")]: [archiveDoc("m1", 1, { cardLog: arr([{ integerValue: "oops" }]) })],
        },
      },
      reason: "archive-malformed",
    },
    {
      name: "missing season",
      firestore: { matches: [matchDoc("m1")], archives: defaultArchives("m1"), season: null },
      reason: "season-missing",
    },
    {
      name: "unreadable season",
      firestore: {
        matches: [matchDoc("m1")],
        archives: defaultArchives("m1"),
        season: { name: `${BASE}/seasons/current`, fields: { seasonId: { integerValue: "bad" } } },
      },
      reason: "season-malformed",
    },
  ];

  for (const testCase of cases) {
    const firestore = fakeFirestore(testCase.firestore);
    const { namespace, calls } = fakeNamespace();
    const lines = [];
    const summary = await runMatchPoll({
      firestore,
      matchNamespace: namespace,
      now: () => 1_000,
      log: (line) => lines.push(line),
    });
    assert.equal(summary.skipped, 1, testCase.name);
    assert.equal(summary.ingested, 0, testCase.name);
    assert.equal(fetches(calls).length, 0, testCase.name);
    assert.deepEqual(
      lines
        .filter((line) => line.event === "match_poll_skip")
        .map((line) => line.reason),
      [testCase.reason],
      testCase.name,
    );
    assert.deepEqual(firestore.writes, [], testCase.name);
  }
});

test("an oversized archive page skips instead of being silently truncated", async () => {
  const archiveList = Array.from({ length: 101 }, (_, index) =>
    archiveDoc("m1", index + 1),
  );
  const firestore = fakeFirestore({
    matches: [matchDoc("m1")],
    archives: { [archivesPath("m1")]: archiveList },
  });
  const { namespace, calls } = fakeNamespace();
  const lines = [];

  const summary = await runMatchPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
    log: (line) => lines.push(line),
  });
  assert.equal(summary.skipped, 1);
  assert.equal(lines[0].reason, "archives-overflow");
  assert.equal(fetches(calls).length, 0);
});

// ── replay, dedupe and rejection ────────────────────────────────────────

test("a replay sends a byte-identical envelope; duplicate documents ingest once", async () => {
  const { firestore, namespace, calls } = goodPoll({
    firestore: {
      matches: [matchDoc("m1"), matchDoc("m1")],
      archives: defaultArchives("m1"),
    },
  });

  const first = await runMatchPoll({ firestore, matchNamespace: namespace, now: () => 1_000 });
  const second = await runMatchPoll({ firestore, matchNamespace: namespace, now: () => 2_000 });

  const fetchCalls = fetches(calls);
  assert.equal(fetchCalls.length, 2);
  assert.equal(fetchCalls[0].init.body, fetchCalls[1].init.body);
  assert.deepEqual(first, { ok: true, matches: 1, ingested: 1, skipped: 0 });
  assert.deepEqual(second, first);
});

test("a DO rejection propagates instead of being swallowed", async () => {
  const base = { firestore: { matches: [matchDoc("m1")], archives: defaultArchives("m1") } };

  const httpRejected = goodPoll({
    ...base,
    namespace: {
      respond: () => jsonRes({ error: { status: "FAILED_PRECONDITION", message: "no" } }, 400),
    },
  });
  await assert.rejects(
    () => runMatchPoll({ firestore: httpRejected.firestore, matchNamespace: httpRejected.namespace, now: () => 1_000 }),
    /match object rejected the ingest/,
  );

  const coreRejected = goodPoll({
    ...base,
    namespace: { respond: () => jsonRes({ ok: false, error: { code: "corrupt" } }) },
  });
  await assert.rejects(
    () => runMatchPoll({ firestore: coreRejected.firestore, matchNamespace: coreRejected.namespace, now: () => 1_000 }),
    /match object rejected the ingest/,
  );

  const unreachable = goodPoll({
    ...base,
    namespace: {
      respond: () => {
        throw new Error("do down");
      },
    },
  });
  await assert.rejects(() =>
    runMatchPoll({ firestore: unreachable.firestore, matchNamespace: unreachable.namespace, now: () => 1_000 }),
  );
});

// ── bindings, hygiene, no writes ────────────────────────────────────────

test("a missing facade, namespace, clock or invalid window fails closed", async () => {
  await assert.rejects(() => runMatchPoll({}), /Firestore facade is not available/);
  const firestore = fakeFirestore();
  await assert.rejects(
    () => runMatchPoll({ firestore: { readDoc: firestore.readDoc }, matchNamespace: fakeNamespace().namespace }),
    /Firestore facade is not available/,
  );
  await assert.rejects(
    () => runMatchPoll({ firestore, matchNamespace: null }),
    /match namespace is not available/,
  );
  await assert.rejects(
    () => runMatchPoll({ firestore, matchNamespace: fakeNamespace().namespace, now: "no" }),
    /clock is not available/,
  );
  for (const windowMs of [0, -1, Number.NaN]) {
    await assert.rejects(() =>
      runMatchPoll({ firestore, matchNamespace: fakeNamespace().namespace, windowMs }),
    );
  }
});

test("no uid, value or token reaches a log line, and Firestore is never written", async () => {
  const { firestore, namespace } = goodPoll({
    firestore: {
      matches: [matchDoc("m1", { secretField: str("token-eyJ-secret"), email: str("player@example.com") })],
      archives: defaultArchives("m1"),
      season: seasonDoc({ note: str("phone +20 100 123 4567") }),
    },
  });
  const lines = [];

  await runMatchPoll({
    firestore,
    matchNamespace: namespace,
    now: () => 1_000,
    log: (line) => lines.push(line),
  });

  assert.equal(lines.length, 1);
  const record = lines[0];
  assert.equal(record.event, "match_poll");
  assert.deepEqual(Object.keys(record).sort(), ["event", "ingested", "matches", "skipped"]);
  for (const needle of [
    "uid-secret-u1",
    "uid-secret-u2",
    "token-eyJ-secret",
    "player@example.com",
    "+20 100 123 4567",
    "s1",
    "25",
  ]) {
    assert.equal(JSON.stringify(lines).includes(needle), false, `leaked: ${needle}`);
  }
  assert.deepEqual(firestore.writes, [], "the match poll never writes to Firestore");
});
