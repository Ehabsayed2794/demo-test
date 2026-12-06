// D6 apply leg — hermetic tests for the Worker-side Firestore REST write path.
//
// Built-in modules only (node:test, node:assert) plus WebCrypto globals and a
// fake fetch: no socket, no credential file, no npm install, no emulator, no
// live Firebase/Cloudflare. A real RSA keypair is generated in-process solely
// so the JWT can be signature-verified locally — the private key never leaves
// memory and is never logged.
//
// Pinned here:
//   - OAuth2 JWT is RS256 with the datastore scope; token is cached ~50 min and
//     refreshed once on 401;
//   - updateMask contains ONLY folded fields, and fields must match it exactly;
//   - merges are absolute values in page order (later wins, earlier-only kept);
//   - ack is a single call with exactly the applied keys, after every PATCH;
//   - no ack on any failure; no calls at all without a credential facade;
//   - no uid, value, token or email ever reaches a log line.

import test from "node:test";
import assert from "node:assert/strict";

import {
  FOLDED_FIELDS,
  createFirestoreRest,
} from "../src/firestore-rest.js";
import { runApplyTick } from "../src/apply-tick.js";

const { privateKey, publicKey } = await crypto.subtle.generateKey(
  {
    name: "RSASSA-PKCS1-v1_5",
    modulusLength: 2048,
    publicExponent: new Uint8Array([1, 0, 1]),
    hash: "SHA-256",
  },
  true,
  ["sign", "verify"],
);

const exportedKey = await crypto.subtle.exportKey("pkcs8", privateKey);
const keyBase64 = btoa(
  String.fromCharCode(...new Uint8Array(exportedKey)),
);
const privateKeyPem =
  "-----BEGIN PRIVATE KEY-----\n" +
  keyBase64.match(/.{1,64}/g).join("\n") +
  "\n-----END PRIVATE KEY-----\n";

const EMAIL = "seed@project.iam.gserviceaccount.com";
const serviceAccountJson = {
  client_email: EMAIL,
  private_key: privateKeyPem,
  private_key_id: "key-1",
  project_id: "test-project",
};

function jsonRes(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function captureFetch(handler) {
  const calls = [];
  const impl = async (url, init) => {
    calls.push({ url: String(url), init });
    return handler(String(url), init, calls.length);
  };
  return Object.assign(impl, { calls });
}

function isTokenUrl(url) {
  return url.startsWith("https://oauth2.googleapis.com/token");
}

function tokenRes(index) {
  return jsonRes({ access_token: `token-${index}`, expires_in: 3600 });
}

function bytesFromBase64Url(segment) {
  const padded = segment
    .replace(/-/g, "+")
    .replace(/_/g, "/")
    .padEnd(Math.ceil(segment.length / 4) * 4, "=");
  const binary = atob(padded);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) out[i] = binary.charCodeAt(i);
  return out;
}

function parseSegment(segment) {
  return JSON.parse(new TextDecoder().decode(bytesFromBase64Url(segment)));
}

function makeRest(fetchImpl, { now = () => 1_700_000_000_000, log = () => {} } = {}) {
  return createFirestoreRest({
    fetchImpl,
    now,
    cryptoObj: crypto,
    serviceAccountJson,
    projectId: "test-project",
    log,
  });
}

function makeExport(page, { fail = false } = {}) {
  const fake = {
    calls: 0,
    async run() {
      this.calls += 1;
      if (fail) throw new Error("simulated ledger outage");
      return typeof page === "function" ? page() : page;
    },
  };
  return fake;
}

function makeAck({ fail = false } = {}) {
  const fake = {
    calls: [],
    async run(args) {
      this.calls.push(args);
      if (fail) throw new Error("simulated ack outage");
      return { ok: true, acked: args.eventKeys.length };
    },
  };
  return fake;
}

function makeFirestore({ failOnPath } = {}) {
  const fake = {
    patches: [],
    async patchFields(path, fields, mask) {
      this.patches.push({ path, fields, mask });
      if (path === failOnPath) throw new Error("simulated patch outage");
      return { name: path };
    },
  };
  return fake;
}

function event(key, uid, fields, occurredAt) {
  return {
    eventKey: key,
    kind: "profileUpdate",
    matchId: "m1",
    uid,
    version: occurredAt,
    settledAt: occurredAt,
    fields,
    occurredAt,
  };
}

function pageOf(events, hasMore = false) {
  return { ok: true, events, hasMore };
}

// ── firestore-rest.js ────────────────────────────────────────────────────

test("the OAuth2 assertion is a real RS256 JWT with the datastore scope", async () => {
  const fetchImpl = captureFetch(async (url) => {
    if (isTokenUrl(url)) return tokenRes(1);
    return jsonRes({ name: "doc", fields: {} });
  });
  const rest = makeRest(fetchImpl);
  await rest.readDoc("players/u1");

  const tokenCall = fetchImpl.calls.find((call) => isTokenUrl(call.url));
  assert.ok(tokenCall, "a token exchange happened");
  assert.equal(
    tokenCall.init.headers["content-type"],
    "application/x-www-form-urlencoded",
  );
  const form = new URLSearchParams(tokenCall.init.body);
  assert.equal(
    form.get("grant_type"),
    "urn:ietf:params:oauth:grant-type:jwt-bearer",
  );
  const assertion = form.get("assertion");
  const [header, claims, signature] = assertion.split(".");
  assert.equal(parseSegment(header).alg, "RS256");
  assert.equal(parseSegment(header).kid, "key-1");
  assert.equal(parseSegment(claims).iss, EMAIL);
  assert.equal(
    parseSegment(claims).scope,
    "https://www.googleapis.com/auth/datastore",
  );
  assert.equal(parseSegment(claims).aud, "https://oauth2.googleapis.com/token");
  const valid = await crypto.subtle.verify(
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    publicKey,
    bytesFromBase64Url(signature),
    new TextEncoder().encode(`${header}.${claims}`),
  );
  assert.equal(valid, true, "the JWT is signed by the injected private key");
});

test("a token is cached until ~50 minutes and a stale token is refreshed", async () => {
  let clock = 1_700_000_000_000;
  let tokens = 0;
  const fetchImpl = captureFetch(async (url) => {
    if (isTokenUrl(url)) {
      tokens += 1;
      return tokenRes(tokens);
    }
    return jsonRes({ name: "doc", fields: {} });
  });
  const rest = makeRest(fetchImpl, { now: () => clock });

  await rest.readDoc("players/u1");
  assert.equal(tokens, 1);
  assert.equal(
    fetchImpl.calls.filter((c) => isTokenUrl(c.url)).length,
    1,
  );

  clock += 60 * 1000;
  await rest.readDoc("players/u1");
  assert.equal(tokens, 1, "a one-minute-old token is reused");

  clock += 50 * 60 * 1000;
  await rest.readDoc("players/u1");
  assert.equal(tokens, 2, "a 50-minute-old token is exchanged again");
  const lastFirestore = fetchImpl.calls
    .filter((c) => !isTokenUrl(c.url))
    .at(-1);
  assert.equal(lastFirestore.init.headers.authorization, "Bearer token-2");
});

test("a 401 triggers exactly one token refresh and one retry", async () => {
  let tokens = 0;
  const fetchImpl = captureFetch(async (url, init) => {
    if (isTokenUrl(url)) {
      tokens += 1;
      return tokenRes(tokens);
    }
    if (init.headers.authorization === "Bearer token-1") {
      return jsonRes({ error: { status: "UNAUTHENTICATED" } }, 401);
    }
    return jsonRes({ name: "doc", fields: {} });
  });
  const rest = makeRest(fetchImpl);

  const doc = await rest.readDoc("players/u1");
  assert.equal(doc.name, "doc");
  assert.equal(tokens, 2, "one original token plus one refresh");
  const firestoreCalls = fetchImpl.calls.filter((c) => !isTokenUrl(c.url));
  assert.equal(firestoreCalls.length, 2, "the request was retried once");
  assert.equal(firestoreCalls[1].init.headers.authorization, "Bearer token-2");

  await rest.readDoc("players/u2");
  assert.equal(tokens, 2, "the refreshed token is now cached");
});

test("updateMask accepts ONLY folded fields and rejects extra fields before HTTP", async () => {
  const fetchImpl = captureFetch(async () => jsonRes({}));
  const rest = makeRest(fetchImpl);

  await assert.rejects(
    () =>
      rest.patchFields(
        "players/u1",
        { rp: 1, displayName: "x" },
        ["rp", "displayName"],
      ),
    /non-folded field/,
  );
  await assert.rejects(
    () => rest.patchFields("players/u1", { rp: 1 }, ["tier"]),
    /must match updateMask exactly/,
  );
  await assert.rejects(
    () =>
      rest.patchFields("players/u1", { rp: 1, displayName: "x" }, ["rp"]),
    /must match updateMask exactly/,
  );
  assert.equal(fetchImpl.calls.length, 0, "nothing was sent for a bad mask");
  assert.equal(FOLDED_FIELDS.length, 13);
});

test("a valid PATCH sends absolute folded values and an exact updateMask", async () => {
  const fetchImpl = captureFetch(async (url) => {
    if (isTokenUrl(url)) return tokenRes(1);
    return jsonRes({ fields: {} });
  });
  const rest = makeRest(fetchImpl);
  await rest.patchFields(
    "players/u1",
    { rp: 732, tier: "Gold", demotionShield: false },
    ["rp", "tier", "demotionShield"],
  );

  const patch = fetchImpl.calls.find((call) => call.init.method === "PATCH");
  assert.ok(patch, "a PATCH was sent");
  assert.deepEqual(
    new URL(patch.url).searchParams.getAll("updateMask.fieldPaths"),
    ["rp", "tier", "demotionShield"],
  );
  assert.deepEqual(JSON.parse(patch.init.body), {
    fields: {
      rp: { integerValue: "732" },
      tier: { stringValue: "Gold" },
      demotionShield: { booleanValue: false },
    },
  });
  assert.equal(patch.init.headers.authorization, "Bearer token-1");
});

test("a bounded oldest-first query is issued as a Firestore runQuery", async () => {
  const fetchImpl = captureFetch(async (url) => {
    if (isTokenUrl(url)) return tokenRes(1);
    return jsonRes([{ document: { name: "matches/m1", fields: {} } }]);
  });
  const rest = makeRest(fetchImpl);
  const docs = await rest.queryMatchesCreatedAfter(
    "2026-01-01T00:00:00.000Z",
    5,
  );

  assert.equal(docs.length, 1);
  const post = fetchImpl.calls.find((call) => call.url.endsWith(":runQuery"));
  assert.ok(post, "runQuery was used");
  const query = JSON.parse(post.init.body).structuredQuery;
  assert.equal(query.from[0].collectionId, "matches");
  assert.equal(query.where.fieldFilter.op, "GREATER_THAN");
  assert.equal(
    query.where.fieldFilter.value.timestampValue,
    "2026-01-01T00:00:00.000Z",
  );
  assert.equal(query.limit, 5);
});

test("no credential means the REST facade cannot even be constructed", () => {
  const fetchImpl = captureFetch(async () => jsonRes({}));
  assert.throws(
    () =>
      createFirestoreRest({
        fetchImpl,
        now: () => 0,
        cryptoObj: crypto,
        serviceAccountJson: null,
        projectId: "test-project",
      }),
    /credential is required/,
  );
  assert.equal(fetchImpl.calls.length, 0);
});

// ── apply-tick.js ────────────────────────────────────────────────────────

test("two events for one uid merge in page order and are acked once", async () => {
  const firestore = makeFirestore();
  const exp = makeExport(
    pageOf([
      event("e1", "u1", { rp: 10, tier: "Silver" }, 1),
      event("e2", "u1", { rp: 20, seasonId: "s7" }, 2),
      event("e3", "u2", { rp: 5 }, 3),
    ]),
  );
  const ack = makeAck();

  const result = await runApplyTick({
    firestore,
    exportPendingEvents: exp.run.bind(exp),
    ackAppliedEvents: ack.run.bind(ack),
  });

  assert.deepEqual(
    firestore.patches.map((patch) => patch.path),
    ["players/u1", "players/u2"],
  );
  assert.deepEqual(firestore.patches[0].fields, {
    rp: 20,
    tier: "Silver",
    seasonId: "s7",
  });
  assert.deepEqual(firestore.patches[0].mask, ["rp", "tier", "seasonId"]);
  assert.ok(
    firestore.patches.every((patch) =>
      patch.mask.every((field) => FOLDED_FIELDS.includes(field)),
    ),
    "the apply leg never writes a field outside the folded contract",
  );
  assert.equal(ack.calls.length, 1, "exactly one ack for the page");
  assert.deepEqual(ack.calls[0].eventKeys, ["e1", "e2", "e3"]);
  assert.equal(result.events, 3);
  assert.equal(result.players, 2);
});

test("no ack happens after a PATCH failure", async () => {
  const firestore = makeFirestore({ failOnPath: "players/u2" });
  const exp = makeExport(
    pageOf([
      event("e1", "u1", { rp: 10 }, 1),
      event("e2", "u2", { rp: 20 }, 2),
    ]),
  );
  const ack = makeAck();

  await assert.rejects(
    () =>
      runApplyTick({
        firestore,
        exportPendingEvents: exp.run.bind(exp),
        ackAppliedEvents: ack.run.bind(ack),
      }),
    /simulated patch outage/,
  );
  assert.equal(firestore.patches.length, 2);
  assert.equal(ack.calls.length, 0, "a failed batch is never acknowledged");
});

test("no ack and no PATCH happen when the export page fails", async () => {
  const firestore = makeFirestore();
  const exp = makeExport(null, { fail: true });
  const ack = makeAck();

  await assert.rejects(
    () =>
      runApplyTick({
        firestore,
        exportPendingEvents: exp.run.bind(exp),
        ackAppliedEvents: ack.run.bind(ack),
      }),
    /simulated ledger outage/,
  );
  assert.equal(exp.calls, 1);
  assert.equal(firestore.patches.length, 0);
  assert.equal(ack.calls.length, 0);
});

test("a non-folded field in an event fails closed before any write or ack", async () => {
  const firestore = makeFirestore();
  const exp = makeExport(
    pageOf([event("e1", "u1", { rp: 10, displayName: "x" }, 1)]),
  );
  const ack = makeAck();

  await assert.rejects(
    () =>
      runApplyTick({
        firestore,
        exportPendingEvents: exp.run.bind(exp),
        ackAppliedEvents: ack.run.bind(ack),
      }),
    /outside the folded contract/,
  );
  assert.equal(firestore.patches.length, 0);
  assert.equal(ack.calls.length, 0);
});

test("a replay with no pending rows acks zero and writes nothing", async () => {
  const firestore = makeFirestore();
  const exp = makeExport(pageOf([]));
  const ack = makeAck();

  const result = await runApplyTick({
    firestore,
    exportPendingEvents: exp.run.bind(exp),
    ackAppliedEvents: ack.run.bind(ack),
  });

  assert.equal(firestore.patches.length, 0);
  assert.equal(ack.calls.length, 1);
  assert.deepEqual(ack.calls[0].eventKeys, []);
  assert.equal(result.events, 0);
  assert.equal(result.players, 0);
  assert.equal(result.acked, 0);
});

test("a missing credential facade makes no outbound call at all", async () => {
  const exp = makeExport(pageOf([]));
  const ack = makeAck();

  await assert.rejects(
    () =>
      runApplyTick({
        firestore: null,
        exportPendingEvents: exp.run.bind(exp),
        ackAppliedEvents: ack.run.bind(ack),
      }),
    /not available/,
  );
  assert.equal(exp.calls, 0, "D1 was not even read");
  assert.equal(ack.calls.length, 0);
});

test("log lines carry counts only — no uid, value, token or email", async () => {
  const SENSITIVE_UID = "sensitive-uid-123456";
  const SENSITIVE_VALUE = 987654321;
  const lines = [];
  const fetchImpl = captureFetch(async (url) => {
    if (isTokenUrl(url)) {
      return jsonRes({ access_token: "secret-token-xyz", expires_in: 3600 });
    }
    return jsonRes({ fields: {} });
  });
  const rest = makeRest(fetchImpl, {
    log: (entry) => lines.push(JSON.stringify(entry)),
  });
  const exp = makeExport(
    pageOf([event("e1", SENSITIVE_UID, { rp: SENSITIVE_VALUE }, 1)]),
  );
  const ack = makeAck();

  await runApplyTick({
    firestore: rest,
    exportPendingEvents: exp.run.bind(exp),
    ackAppliedEvents: ack.run.bind(ack),
    log: (entry) => lines.push(JSON.stringify(entry)),
  });

  const joined = lines.join("\n");
  assert.ok(lines.length > 0, "something was logged");
  for (const forbidden of [
    SENSITIVE_UID,
    String(SENSITIVE_VALUE),
    "secret-token-xyz",
    EMAIL,
    "players/",
  ]) {
    assert.equal(
      joined.includes(forbidden),
      false,
      `a log line leaked ${forbidden}`,
    );
  }
  assert.ok(
    lines.some((line) => line.includes('"events":1')),
    "the apply tick still reports its counts",
  );
});
