// Regression guard for the O-06 export collision.
//
// :functions depends on :authority-core, and Kotlin/JS re-exports a
// dependency's @JsExport declarations into the consumer bundle
// (`$jsExportAll$`). When :authority-core exported top-level `engineSmoke` /
// `settleMatch` / `resolveDecisionTimeout`, the :functions bundle threw at
// require() time:
//
//   TypeError: Cannot set property engineSmoke of #<Object>
//   which has only a getter
//
// — before native/functions/index.js's own guard could run. The Worker API is
// now a single `WorkerApi` namespace, so the Firebase callables keep their
// names and triggers. This test loads the REAL built bundle (with the Firebase
// SDKs stubbed: no network, no credentials, no emulator) and pins both halves.
//
// Skips (and reports the skip) when the :functions bundle has not been built —
// a skipped run is not a passing run.

import test from "node:test";
import assert from "node:assert/strict";
import { existsSync } from "node:fs";
import Module, { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const require = createRequire(import.meta.url);

const FUNCTIONS_BUNDLE = fileURLToPath(
  new URL(
    "../../functions/build/compileSync/js/main/productionExecutable/kotlin/functions.js",
    import.meta.url,
  ),
);
const FUNCTIONS_INDEX = fileURLToPath(
  new URL("../../functions/index.js", import.meta.url),
);

const skip = existsSync(FUNCTIONS_BUNDLE)
  ? false
  : "functions bundle not built (gradlew :functions:jsProductionExecutableCompileSync)";

// Minimal Firebase SDK stubs: just enough for the Kotlin bundle to load and
// for index.js to inspect the callables. Nothing is called.
class HttpsError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

const onCall = (fn) => {
  fn.__trigger = { httpsTrigger: {} };
  return fn;
};

const FieldValue = {
  serverTimestamp: () => ({ __sentinel: "serverTimestamp" }),
  arrayUnion: (...values) => ({ __sentinel: "arrayUnion", values }),
};

const makeDb = () => ({
  collection: () => ({
    doc: () => ({
      get: async () => ({ exists: false, data: () => undefined }),
      set: async () => {},
      update: async () => {},
    }),
  }),
  runTransaction: async (fn) => fn({ get: async () => ({ exists: false }) }),
});

// Scheduled functions carry `__endpoint`, not `__trigger` (the Worker/manifest
// guard and the Firebase CLI both dispatch on it). The stub mirrors the exact
// shape `FirebaseScheduler.kt` declares: (schedule, handler) => fn.
const onSchedule = (schedule, handler) => {
  const fn = (...args) => handler(...args);
  fn.__endpoint = { schedule };
  return fn;
};

// Firestore document triggers (D6 seed leg) carry the same `__endpoint` marker
// as scheduled functions — the Firebase CLI dispatch key — so the export loop
// below validates the seed trigger exactly like the scheduled exports.
const onDocumentCreated = (document, handler) => {
  const fn = (...args) => handler(...args);
  fn.__endpoint = { trigger: "firestore" };
  return fn;
};

const makeDbRef = (path = "") => ({
  child: (childPath) => makeDbRef(`${path}/${childPath}`),
  once: async (eventType) => ({
    key: path ? path.split("/").pop() : null,
    exists: () => false,
    forEach: () => true,
  }),
  remove: async () => ({}),
});

const makeDatabase = () => ({
  ref: (path) => makeDbRef(path ?? ""),
});

const STUBS = {
  "firebase-functions/v2/https": { HttpsError, onCall },
  "firebase-functions/v2/scheduler": { onSchedule },
  "firebase-functions/v2/firestore": { onDocumentCreated },
  "firebase-admin/firestore": { getFirestore: makeDb, FieldValue },
  "firebase-admin/auth": { getAuth: () => ({ deleteUser: async () => {} }) },
  "firebase-admin/database": { getDatabase: makeDatabase },
  "firebase-admin/app": { initializeApp: () => ({}) },
  "firebase-admin": { initializeApp: () => ({}) },
};

function withStubbedFirebase(load) {
  const original = Module._load;
  Module._load = function (request, parent, isMain) {
    if (Object.hasOwn(STUBS, request)) return STUBS[request];
    return original.apply(this, arguments);
  };
  try {
    return load();
  } finally {
    Module._load = original;
  }
}

test("the :functions bundle loads and every Firebase function carries its marker", { skip }, () => {
  // index.js requires the bundle and throws if an export lost its marker — so
  // this is also the load-time collision check. The export map is the whole
  // merged surface (callables + scheduled functions), not the V1 three the
  // Worker serves; every export must load and carry __trigger (onCall) or
  // __endpoint (onSchedule) — a name lost here is invisible to the CLI.
  const manifest = withStubbedFirebase(() => require(FUNCTIONS_INDEX));

  const names = Object.keys(manifest);
  assert.ok(names.length >= 3, "the Firebase export map is empty");
  for (const name of ["engineSmoke", "settleMatch", "resolveDecisionTimeout"]) {
    assert.ok(
      names.includes(name),
      `the V1 Worker callable "${name}" is missing from the Firebase export map`,
    );
  }
  for (const [name, fn] of Object.entries(manifest)) {
    assert.equal(typeof fn, "function", `${name} is not a function`);
    assert.ok(
      fn.__trigger || fn.__endpoint,
      `${name} has neither __trigger nor __endpoint`,
    );
  }

  const kotlin = withStubbedFirebase(() => require(FUNCTIONS_BUNDLE));
  const api = kotlin.WorkerApi;
  assert.equal(typeof api, "object", "the bundle has no WorkerApi namespace");
  assert.equal(typeof api.DO_SCHEMA, "string", "WorkerApi.DO_SCHEMA is missing");
  for (const name of ["engineSmoke", "settleMatch", "resolveDecisionTimeout"]) {
    assert.equal(typeof api[name], "function", `WorkerApi.${name} is missing`);
  }

  // The Firebase callables must be :functions' own onCall wrappers, never
  // authority-core's WorkerApi members that shadowed them before the fix.
  for (const name of ["engineSmoke", "settleMatch", "resolveDecisionTimeout"]) {
    assert.notEqual(
      kotlin[name],
      api[name],
      `${name} is authority-core's export, not the Firebase callable`,
    );
  }
});
