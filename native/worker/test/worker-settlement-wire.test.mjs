// Static wire-vocabulary pins for the Android Worker settlement client.
//
// Hermetic: built-in modules only, no network, no workerd, Worker sources
// imported only for their envelope helpers. This suite ties the three copies
// of the vocabulary together — the Worker envelope (`src/callable.js`), the
// Kotlin mapping vocabulary (`CallableSettlement.kt`), and the new Worker
// client (`WorkerSettlement.kt`) — so a drift in any one fails here.
//
// This suite is part of the `npm test` script (see package.json): it was
// appended after match-poll, which itself follows the original 16.

import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import { authorityCode, fail, httpStatusFor, ok } from "../src/callable.js";
import { CALLABLES } from "../src/manifest.js";

const read = (relative) =>
  readFileSync(new URL(relative, import.meta.url), "utf8");

const workerSettlementKt = read(
  "../../../native/services/src/main/java/com/estemshan/services/WorkerSettlement.kt",
);
const callableSettlementKt = read(
  "../../../native/services/src/main/java/com/estemshan/services/CallableSettlement.kt",
);
const onlineServicesKt = read(
  "../../../native/app/src/main/java/com/estemshan/game/data/OnlineServices.kt",
);
const workerPackageJson = JSON.parse(read("../package.json"));

test("the Worker speaks the {result} / {error.status} callable envelope", async () => {
  const settled = ok({ settled: true, replayed: false, you: { previousRp: 600, delta: 30 } });
  assert.equal(settled.status, 200);
  assert.deepEqual(await settled.json(), {
    result: { settled: true, replayed: false, you: { previousRp: 600, delta: 30 } },
  });

  const race = fail("FAILED_PRECONDITION", "match is not settled yet", { matchId: "m1" });
  assert.equal(race.status, 400);
  assert.deepEqual(await race.json(), {
    error: {
      status: "FAILED_PRECONDITION",
      message: "match is not settled yet",
      details: { matchId: "m1" },
    },
  });

  assert.equal(httpStatusFor("NOT_FOUND"), 404);
  assert.equal(httpStatusFor("UNAVAILABLE"), 503);
  assert.equal(httpStatusFor("DEADLINE_EXCEEDED"), 504);
  assert.equal(httpStatusFor("INTERNAL"), 500);
  assert.equal(authorityCode("failed-precondition"), "FAILED_PRECONDITION");
  assert.equal(authorityCode("not-a-real-code"), "INTERNAL");
});

test("settleMatch is declared on the Worker manifest", () => {
  assert.deepEqual([...CALLABLES], [
    "engineSmoke",
    "settleMatch",
    "resolveDecisionTimeout",
  ]);
});

test("WorkerSettlement sends the {data:{matchId}} bearer call and nothing else", () => {
  assert.match(workerSettlementKt, /\/call\/settleMatch/);
  assert.match(workerSettlementKt, /"data"/);
  assert.match(workerSettlementKt, /"matchId"/);
  assert.match(workerSettlementKt, /Authorization/);
  assert.match(workerSettlementKt, /Bearer /);
  // The one request body is built from the matchId alone: no scores, no uid
  // field is ever serialized into the payload.
  assert.match(workerSettlementKt, /requestBody\(matchId\)/);
  assert.doesNotMatch(workerSettlementKt, /"scores"/);
  assert.doesNotMatch(workerSettlementKt, /"uid"/);
});

test("WorkerSettlement parses through the unchanged SettlementResponse mapping", () => {
  assert.match(workerSettlementKt, /SettlementResponse\.forData/);
  assert.match(workerSettlementKt, /SettlementResponse\.forCodeName/);
  // The owner-approved ingestion-race override, named once beside the path.
  assert.match(workerSettlementKt, /"NOT_FOUND"/);
  assert.match(workerSettlementKt, /"FAILED_PRECONDITION"/);
  // And no silent fallback: the Worker client never imports or calls into
  // the Firebase callable SDK (doc comments may name it; code may not use it).
  assert.doesNotMatch(workerSettlementKt, /getHttpsCallable/);
  assert.doesNotMatch(
    workerSettlementKt,
    /import com\.google\.firebase\.functions/,
  );
});

test("the legacy mapping vocabulary is still the one both paths share", () => {
  for (const code of ["DEADLINE_EXCEEDED", "UNAVAILABLE", "INTERNAL"]) {
    assert.ok(
      callableSettlementKt.includes(code),
      `CallableSettlement.kt must still name retryable code ${code}`,
    );
  }
  for (const key of ["settled", "replayed", "previousRp", "delta"]) {
    assert.ok(
      callableSettlementKt.includes(`"${key}"`),
      `CallableSettlement.kt must still read "${key}"`,
    );
  }
});

test("the cutover flag names exactly one active settlement path", () => {
  assert.match(workerSettlementKt, /enum class SettlementPath/);
  assert.match(workerSettlementKt, /WORKER/);
  assert.match(workerSettlementKt, /LEGACY_CALLABLE/);
  assert.match(workerSettlementKt, /object SettlementCutover/);
  assert.match(workerSettlementKt, /SettlementPath\.WORKER/);

  // The seam builds the settlement port through the cutover, with the Worker
  // client and the legacy callable as the two (mutually exclusive) factories.
  assert.match(onlineServicesKt, /SettlementCutover\.create\(/);
  assert.match(onlineServicesKt, /WorkerSettlement\(/);
  assert.match(onlineServicesKt, /CallableSettlement\(FirebaseModule\.functions\)/);
});

test("match-poll is part of the CI test script, appended after the existing 16", () => {
  const script = workerPackageJson.scripts.test;
  assert.ok(script.includes("test/match-poll.test.mjs"));
  assert.ok(
    script.indexOf("test/match-poll.test.mjs") >
      script.indexOf("test/scheduled-wiring.test.mjs"),
    "match-poll must be appended, not inserted or reordered",
  );
  const files = script.trim().split(/\s+/).slice(2); // drop "node --test"
  assert.equal(files.length, 18);
  assert.equal(files.at(-1), "test/worker-settlement-wire.test.mjs");
});
