// D6 seed leg — /rpc/seedProfiles.
//
// Two layers are pinned here:
//   1. the pure DO RPC table (src/do-rpc.js), because match-do.js imports
//      "cloudflare:workers" and cannot be loaded by plain Node;
//   2. the outer Worker route, with a fake MATCH_DO namespace, covering
//      service auth (fail closed), the absence of a user uid on the service
//      seam, the forward path, and the error envelope.
//
// The authority-core bundle is NOT rebuilt by these tests (that writes under
// native/authority-core). The real DO seam is covered by the workerd E2E /
// E9 harness once the core bundle is rebuilt; the absence path is pinned
// here so a stale bundle is a 501, never a fabricated seed.

import test from "node:test";
import assert from "node:assert/strict";

import { createWorker } from "../src/app.js";
import { CALLABLES } from "../src/manifest.js";
import { HANDLERS } from "../src/handlers.js";
import {
  DO_ROUTES,
  callDoRpc,
  routeForPath,
  validateDoRpcBody,
} from "../src/do-rpc.js";

const SERVICE_TOKEN = "service-token";
const SERVICE_SUBJECT = "serviceAccounts/e9-test";
const USER_AUTH = Object.freeze({ uid: "user-uid" });

// Same shape as the Firebase verifier: the token's `sub` becomes `uid`.
async function verifyToken(token) {
  if (token === "user-token") return USER_AUTH;
  if (token === SERVICE_TOKEN) return Object.freeze({ uid: SERVICE_SUBJECT });
  return null;
}

function jsonRes(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function fakeNamespace(fetchImpl) {
  const calls = [];
  const namespace = {
    idFromName(name) {
      calls.push({ kind: "idFromName", name });
      return `id:${name}`;
    },
    get(id) {
      calls.push({ kind: "get", id });
      return {
        fetch: async (url, init) => {
          calls.push({ kind: "fetch", id, url, init });
          return fetchImpl(url, init);
        },
      };
    },
  };
  return { namespace, calls };
}

function serviceRequest(
  path,
  body,
  { token = SERVICE_TOKEN, method = "POST" } = {},
) {
  const headers = {};
  if (token !== null) {
    headers.authorization = `Bearer ${token}`;
  }
  if (body !== undefined) {
    headers["content-type"] = "application/json";
  }
  return new Request(`https://worker.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

const SEED_BODY = Object.freeze({
  matchId: "m1",
  players: [{ uid: "u1", data: { rp: 732, tier: "Gold" } }],
});

function envWith(namespace, extra = {}) {
  return {
    SERVICE_IDENTITY_SUBJECTS: SERVICE_SUBJECT,
    ...(namespace ? { MATCH_DO: namespace } : {}),
    ...extra,
  };
}

// ── the pure DO route table ──────────────────────────────────────────────

test("the DO route table wires seedProfiles without a uid and every decision route with one", () => {
  assert.deepEqual(
    Object.fromEntries(
      Object.entries(DO_ROUTES).map(([name, route]) => [name, route.path]),
    ),
    {
      settleMatch: "/rpc/settle",
      resolveDecisionTimeout: "/rpc/timeout",
      reclaimInactiveSeat: "/rpc/reclaim",
      seedProfiles: "/rpc/seedProfiles",
      ingestMatch: "/rpc/ingestMatch",
    },
  );
  assert.equal(DO_ROUTES.seedProfiles.requiresUid, false);
  assert.equal(DO_ROUTES.ingestMatch.requiresUid, false);
  for (const name of [
    "settleMatch",
    "resolveDecisionTimeout",
    "reclaimInactiveSeat",
  ]) {
    assert.equal(DO_ROUTES[name].requiresUid, true, name);
  }
});

test("an unknown DO path has no route", () => {
  assert.equal(routeForPath("/rpc/nope"), null);
  assert.equal(routeForPath("/rpc/settle/extra"), null);
});

test("seedProfiles validates the envelope but never demands a user uid", () => {
  const route = routeForPath("/rpc/seedProfiles");
  const data = { matchId: "m1", players: [] };

  assert.deepEqual(
    validateDoRpcBody({ route, body: { data }, matchId: "m1" }),
    { uid: null, data },
  );
  // A stray uid is ignored, never forwarded to the service seam.
  assert.deepEqual(
    validateDoRpcBody({
      route,
      body: { uid: "attacker", data },
      matchId: "m1",
    }),
    { uid: null, data },
  );

  const cases = [
    [{ data: null }, "INVALID_ARGUMENT", "data must be a JSON object."],
    [
      { data: { matchId: "m1", players: [] } },
      "INTERNAL",
      "The match object has no name.",
      null,
    ],
    [
      { data: { matchId: "has space", players: [] } },
      "INVALID_ARGUMENT",
      "seedProfiles: matchId is required.",
    ],
    [
      { data: { matchId: "m2", players: [] } },
      "INVALID_ARGUMENT",
      "seedProfiles: matchId does not belong to this match object.",
    ],
    [
      { data: { players: [] } },
      "INVALID_ARGUMENT",
      "seedProfiles: matchId is required.",
    ],
  ];
  for (const [body, status, message, matchId = "m1"] of cases) {
    const checked = validateDoRpcBody({ route, body, matchId });
    assert.equal(checked.error.status, status, message);
    assert.equal(checked.error.message, message);
  }
});

test("a decision route still requires a trusted, well-formed uid", () => {
  const route = routeForPath("/rpc/settle");
  const data = { matchId: "m1" };
  for (const uid of [undefined, null, "", "   ", "x".repeat(129)]) {
    const checked = validateDoRpcBody({ route, body: { uid, data }, matchId: "m1" });
    assert.equal(checked.error.status, "UNAUTHENTICATED", String(uid));
  }
  assert.deepEqual(
    validateDoRpcBody({ route, body: { uid: "u1", data }, matchId: "m1" }),
    { uid: "u1", data },
  );
});

test("a non-object RPC body is refused before any validation", () => {
  const route = routeForPath("/rpc/settle");
  for (const body of [null, [], "x", 42]) {
    const checked = validateDoRpcBody({ route, body, matchId: "m1" });
    assert.equal(checked.error.status, "INVALID_ARGUMENT");
  }
});

test("an absent core seam answers a core-style unimplemented code; it never fabricates a result", async () => {
  const route = routeForPath("/rpc/seedProfiles");
  assert.deepEqual(
    await callDoRpc({ api: null, route, uid: null, data: SEED_BODY, sql: {} }),
    {
      ok: false,
      error: {
        code: "unimplemented",
        message: "seedProfiles is not wired in this build.",
      },
    },
  );
  assert.equal(
    (await callDoRpc({ api: {}, route, uid: null, data: SEED_BODY, sql: {} }))
      .error.code,
    "unimplemented",
  );

  // A seam that throws (sync or a rejected Promise) is a typed internal
  // failure, not a runtime 500.
  for (const seedProfiles of [
    () => {
      throw new Error("boom");
    },
    async () => {
      throw new Error("boom");
    },
  ]) {
    assert.deepEqual(
      await callDoRpc({
        api: { seedProfiles },
        route,
        uid: null,
        data: SEED_BODY,
        sql: {},
      }),
      {
        ok: false,
        error: { code: "internal", message: "seedProfiles failed." },
      },
    );
  }
});

test("the seed seam is invoked as (data, sqlHandle); a decision seam as (uid, data, sqlHandle)", async () => {
  let seedArgs;
  const seedResult = await callDoRpc({
    api: {
      seedProfiles: function (data, sql) {
        seedArgs = { count: arguments.length, data, sql };
        return { ok: true, seeded: 1, skipped: 0 };
      },
    },
    route: routeForPath("/rpc/seedProfiles"),
    uid: "must-not-be-used",
    data: SEED_BODY,
    sql: "sql-handle",
  });
  assert.deepEqual(seedResult, { ok: true, seeded: 1, skipped: 0 });
  assert.equal(seedArgs.count, 2);
  assert.equal(seedArgs.data, SEED_BODY);
  assert.equal(seedArgs.sql, "sql-handle");

  let settleArgs;
  await callDoRpc({
    api: {
      settleMatch: function (uid, data, sql) {
        settleArgs = { count: arguments.length, uid, data, sql };
        return { ok: true };
      },
    },
    route: routeForPath("/rpc/settle"),
    uid: "u1",
    data: { matchId: "m1" },
    sql: "sql-handle",
  });
  assert.equal(settleArgs.count, 3);
  assert.equal(settleArgs.uid, "u1");
});

// ── the outer Worker service route ───────────────────────────────────────

test("a missing service token is refused before the DO is touched", async () => {
  const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY, { token: null }),
    envWith(namespace),
  );

  assert.equal(response.status, 401);
  assert.equal((await response.json()).error.status, "UNAUTHENTICATED");
  assert.equal(calls.length, 0);
});

test("a wrong service token is refused before the DO is touched", async () => {
  const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY, { token: "wrong" }),
    envWith(namespace),
  );

  assert.equal(response.status, 401);
  assert.equal(calls.length, 0);
});

test("a valid Firebase id token is NOT a service token", async () => {
  const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY, { token: "user-token" }),
    envWith(namespace),
  );

  assert.equal(response.status, 401);
  assert.equal(calls.length, 0);
});

test("an empty SERVICE_IDENTITY_SUBJECTS allow-list denies every service request (fail closed)", async () => {
  const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    { MATCH_DO: namespace },
  );

  assert.equal(response.status, 401);
  assert.equal(calls.length, 0);
});

test("a throwing service verifier answers 503, never 401 and never a bare 500", async () => {
  const w = createWorker({
    verifyToken,
    verifyServiceToken: async () => {
      throw new Error("jwks down");
    },
  });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    { MATCH_DO: fakeNamespace(async () => jsonRes({ ok: true })).namespace },
  );

  assert.equal(response.status, 503);
  assert.equal((await response.json()).error.status, "UNAVAILABLE");
});

test("the verified payload is forwarded to /rpc/seedProfiles with NO uid and the result passes through", async () => {
  const { namespace, calls } = fakeNamespace(async () =>
    jsonRes({ ok: true, seeded: 1, skipped: 0 }),
  );
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    envWith(namespace),
  );

  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    result: { ok: true, seeded: 1, skipped: 0 },
  });
  assert.deepEqual(
    calls.map((call) => call.kind),
    ["idFromName", "get", "fetch"],
  );
  assert.equal(calls[0].name, "match:m1");
  assert.equal(calls[2].url, "https://match-do/rpc/seedProfiles");
  assert.equal(calls[2].init.method, "POST");
  assert.deepEqual(JSON.parse(calls[2].init.body), { data: SEED_BODY });
  assert.equal(
    Object.hasOwn(JSON.parse(calls[2].init.body), "uid"),
    false,
    "the service hop must not carry a user uid",
  );
});

test("invalid seed input is rejected with 400 before the DO hop", async () => {
  const cases = [
    [{ players: [] }, "seedProfiles: matchId is required."],
    [{ matchId: "has space", players: [] }, "seedProfiles: matchId is required."],
    [{ matchId: "m1" }, "seedProfiles: players must be an array."],
  ];
  for (const [body, message] of cases) {
    const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
    const w = createWorker({ verifyToken });
    const response = await w.fetch(
      serviceRequest("/rpc/seedProfiles", body),
      envWith(namespace),
    );
    assert.equal(response.status, 400, message);
    assert.equal((await response.json()).error.message, message);
    assert.equal(calls.length, 0, "the DO must not be called");
  }
});

test("a non-JSON service body is rejected before the DO hop", async () => {
  const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
  const w = createWorker({ verifyToken });
  const response = await w.fetch(
    new Request("https://worker.test/rpc/seedProfiles", {
      method: "POST",
      headers: {
        authorization: `Bearer ${SERVICE_TOKEN}`,
        "content-type": "application/json",
      },
      body: "{not json",
    }),
    envWith(namespace),
  );
  assert.equal(response.status, 400);
  assert.equal((await response.json()).error.status, "INVALID_ARGUMENT");
  assert.equal(calls.length, 0);
});

test("GET on the seed route is 405 and never reaches the DO", async () => {
  const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", undefined, { method: "GET" }),
    envWith(namespace),
  );

  assert.equal(response.status, 405);
  assert.equal(calls.length, 0);
});

test("a DO failure envelope maps onto the callable envelope", async () => {
  const cases = [
    ["failed-precondition", 400, "FAILED_PRECONDITION"],
    ["invalid-argument", 400, "INVALID_ARGUMENT"],
    ["unimplemented", 501, "UNIMPLEMENTED"],
    ["bogus", 500, "INTERNAL"],
  ];
  for (const [code, status, mapped] of cases) {
    const { namespace } = fakeNamespace(async () =>
      jsonRes({ ok: false, error: { code, message: `do said ${code}` } }),
    );
    const w = createWorker({ verifyToken });
    const response = await w.fetch(
      serviceRequest("/rpc/seedProfiles", SEED_BODY),
      envWith(namespace),
    );
    assert.equal(response.status, status, code);
    const body = await response.json();
    assert.equal(body.error.status, mapped, code);
    assert.equal(body.error.message, `do said ${code}`, code);
  }
});

test("an unreachable DO yields 503; an unreadable DO response yields 500", async () => {
  const down = fakeNamespace(async () => {
    throw new Error("do not care");
  });
  const w1 = createWorker({ verifyToken });
  const downResponse = await w1.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    envWith(down.namespace),
  );
  assert.equal(downResponse.status, 503);
  assert.equal((await downResponse.json()).error.status, "UNAVAILABLE");

  const unreadable = fakeNamespace(
    async () => new Response("not json", { status: 200 }),
  );
  const w2 = createWorker({ verifyToken });
  const badResponse = await w2.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    envWith(unreadable.namespace),
  );
  assert.equal(badResponse.status, 500);
  assert.equal((await badResponse.json()).error.status, "INTERNAL");
});

test("a stale core bundle is a 501 through the route, never a 200 error body", async () => {
  // The built bundle today has no seedProfiles export. This fake DO answers
  // exactly what match-do.js would for that build: HTTP 200 wrapping the
  // core-style { ok:false, error:{ code } } result.
  const route = routeForPath("/rpc/seedProfiles");
  const { namespace } = fakeNamespace(async () =>
    jsonRes(
      await callDoRpc({
        api: {},
        route,
        uid: null,
        data: SEED_BODY,
        sql: {},
      }),
    ),
  );
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    envWith(namespace),
  );

  assert.equal(response.status, 501);
  const body = await response.json();
  assert.equal(body.error.status, "UNIMPLEMENTED");
  assert.match(body.error.message, /not wired in this build/);
});

test("a DO envelope rejection keeps its HTTP status and message", async () => {
  const { namespace } = fakeNamespace(async () =>
    jsonRes(
      {
        error: {
          status: "FAILED_PRECONDITION",
          message: "seedProfiles: the match does not exist.",
        },
      },
      400,
    ),
  );
  const w = createWorker({ verifyToken });

  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    envWith(namespace),
  );

  assert.equal(response.status, 400);
  assert.deepEqual((await response.json()).error, {
    status: "FAILED_PRECONDITION",
    message: "seedProfiles: the match does not exist.",
  });
});

test("without a MATCH_DO binding the authenticated route answers 501", async () => {
  const w = createWorker({ verifyToken });
  const response = await w.fetch(
    serviceRequest("/rpc/seedProfiles", SEED_BODY),
    envWith(null),
  );
  assert.equal(response.status, 501);
  assert.equal((await response.json()).error.status, "UNIMPLEMENTED");
});

test("seedProfiles is not a public callable and /call/seedProfiles stays a 404", async () => {
  assert.equal(CALLABLES.includes("seedProfiles"), false);
  assert.equal(HANDLERS.seedProfiles, undefined);

  const { namespace, calls } = fakeNamespace(async () => jsonRes({ ok: true }));
  const w = createWorker({ verifyToken });
  const response = await w.fetch(
    serviceRequest("/call/seedProfiles", { data: SEED_BODY }, { token: "user-token" }),
    envWith(namespace),
  );
  assert.equal(response.status, 404);
  assert.equal((await response.json()).error.status, "NOT_FOUND");
  assert.equal(calls.length, 0);
});

test("seed logs carry no uid, profile field, token or payload", async () => {
  const { namespace } = fakeNamespace(async () =>
    jsonRes({ ok: true, seeded: 1, skipped: 0 }),
  );
  const w = createWorker({ verifyToken });

  const lines = [];
  const original = console.log;
  console.log = (message) => lines.push(String(message));
  try {
    const response = await w.fetch(
      serviceRequest("/rpc/seedProfiles", {
        matchId: "m1",
        players: [
          {
            uid: "uid-secret-123",
            data: { email: "player@example.com", rp: 732 },
          },
        ],
      }),
      envWith(namespace),
    );
    assert.equal(response.status, 200);
  } finally {
    console.log = original;
  }

  assert.equal(lines.length, 1, "one service_call line");
  const record = JSON.parse(lines[0]);
  assert.deepEqual(Object.keys(record).sort(), [
    "event",
    "kind",
    "ms",
    "status",
  ]);
  assert.equal(record.event, "service_call");
  assert.equal(record.kind, "seedProfiles");
  for (const needle of [
    "uid-secret-123",
    "player@example.com",
    "732",
    SERVICE_TOKEN,
  ]) {
    assert.equal(lines[0].includes(needle), false, `leaked: ${needle}`);
  }
});
