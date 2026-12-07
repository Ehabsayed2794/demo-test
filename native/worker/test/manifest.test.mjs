// The manifest contract: three sources, one pinned subset.
//
//   Kotlin  native/functions/src/jsMain/kotlin/Functions.kt   @JsName("...")
//   Firebase native/functions/index.js                        export map
//   Worker  native/worker/src/manifest.js                     CALLABLES
//
// The Kotlin source is the source of truth. The Firebase export map and the
// Worker manifest are projections of it, and the Worker deliberately serves
// ONLY the three V1 callables — the rest (season reset, matchmaking,
// playUnranked, leaderboards, ...) are Firebase functions outside the
// Worker's scope. So the checks are containment, not equality: the three
// Worker callables must exist in the Kotlin source and the Firebase export
// map, and nothing more is claimed about the rest of the surface.
//
// Built-in modules only: node:test, node:assert, node:fs, node:path, node:url.
// No dependencies, no network.

import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";

import { CALLABLES, assertManifest } from "../src/manifest.js";
import { HANDLERS } from "../src/handlers.js";
import { DO_ROUTES } from "../src/do-rpc.js";
import { serviceRouteName } from "../src/service-routes.js";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const KOTLIN = path.resolve(
  HERE,
  "../../functions/src/jsMain/kotlin/Functions.kt",
);
const FIREBASE = path.resolve(HERE, "../../functions/index.js");

// The V1 callable surface. Adding a callable is a deliberate contract change:
// update this pin, the Kotlin source, the Firebase manifest and the Worker
// manifest together.
const EXPECTED = [
  "engineSmoke",
  "resolveDecisionTimeout",
  "settleMatch",
];

function sorted(values) {
  return [...values].sort();
}

function kotlinCallableNames(source) {
  const lines = source.split(/\r?\n/);
  const names = [];

  for (let index = 0; index < lines.length; index += 1) {
    const match = /^\s*@JsName\("([^"]+)"\)\s*$/.exec(lines[index]);
    if (!match) {
      continue;
    }

    // A @JsName without @JsExport is not a callable entry point. Fail rather
    // than silently widening the contract.
    const window = lines
      .slice(Math.max(0, index - 3), index + 3)
      .join("\n");
    assert.match(
      window,
      /@JsExport/,
      `@JsName("${match[1]}") at Functions.kt:${index + 1} has no @JsExport`,
    );

    names.push(match[1]);
  }

  return names;
}

function firebaseCallableNames(source) {
  const block = /const exported = \{([\s\S]*?)\n\};/.exec(source);
  assert.ok(block, "native/functions/index.js has no `const exported = { ... }` block");

  return [...block[1].matchAll(/^\s*([A-Za-z_$][\w$]*)\s*:/gm)].map(
    (match) => match[1],
  );
}

test("Worker callables exist in the Kotlin @JsName source", async () => {
  const source = await readFile(KOTLIN, "utf8");
  const kotlin = kotlinCallableNames(source);

  assert.ok(kotlin.length > 0, "no @JsName callables found in Functions.kt");
  for (const name of CALLABLES) {
    assert.ok(
      kotlin.includes(name),
      `the Worker callable "${name}" is missing from Functions.kt`,
    );
  }
});

test("Worker callables exist in the Firebase export map", async () => {
  const source = await readFile(FIREBASE, "utf8");
  const firebase = firebaseCallableNames(source);

  assert.ok(firebase.length > 0, "no callables found in native/functions/index.js");
  for (const name of CALLABLES) {
    assert.ok(
      firebase.includes(name),
      `the Worker callable "${name}" is missing from native/functions/index.js`,
    );
  }
});

test("the callable set is the pinned V1 surface", () => {
  assert.deepEqual(sorted(CALLABLES), EXPECTED);
});

test("every declared callable has a handler and no handler is undeclared", () => {
  assert.doesNotThrow(() => assertManifest(HANDLERS));
});

test("assertManifest rejects a declared callable with no handler", () => {
  assert.throws(
    () => assertManifest({ ...HANDLERS, settleMatch: undefined }),
    /no handler for callable "settleMatch"/,
  );
});

test("assertManifest rejects a handler that is not declared", () => {
  assert.throws(
    () => assertManifest({ ...HANDLERS, extraCallable: async () => ({}) }),
    /handler "extraCallable" is not declared/,
  );
});

// ── the settlement contract (V1 pins) ───────────────────────────────────

test("ingestMatch is a DO service seam and NEVER a public callable", () => {
  // Production ingestion is the scheduled poll calling the MATCH_DO namespace
  // directly. It is a requiresUid:false DO route with no manifest entry, no
  // outer HTTP route and no callable handler of its own.
  assert.deepEqual(DO_ROUTES.ingestMatch, {
    path: "/rpc/ingestMatch",
    requiresUid: false,
  });
  assert.equal(CALLABLES.includes("ingestMatch"), false);
  assert.equal(HANDLERS.ingestMatch, undefined);
  assert.equal(serviceRouteName("/rpc/ingestMatch"), null);
});

test("the DO route table keeps the uid trust boundary: decisions carry a uid, service seams never do", () => {
  const byBoundary = (requiresUid) =>
    Object.entries(DO_ROUTES)
      .filter(([, route]) => route.requiresUid === requiresUid)
      .map(([name]) => name)
      .sort();

  assert.deepEqual(byBoundary(true), [
    "reclaimInactiveSeat",
    "resolveDecisionTimeout",
    "settleMatch",
  ]);
  assert.deepEqual(byBoundary(false), ["ingestMatch", "seedProfiles"]);
});

test("settleMatch stays a public callable with the unchanged manifest order", () => {
  // The public surface is exactly the three V1 callables, in the order the
  // Firebase manifest lists them. Adding one is a deliberate contract change.
  assert.deepEqual([...CALLABLES], [
    "engineSmoke",
    "settleMatch",
    "resolveDecisionTimeout",
  ]);
  assert.equal(typeof HANDLERS.settleMatch, "function");
  assert.equal(DO_ROUTES.settleMatch.path, "/rpc/settle");
  assert.equal(DO_ROUTES.settleMatch.requiresUid, true);
});
