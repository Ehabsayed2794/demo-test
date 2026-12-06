// Static wiring pin for the cron trigger. This suite reads wrangler.toml as
// text and checks the shape of the object createWorker() returns — it never
// invokes scheduled() (no cron, no network, no credential) and it must NOT
// import src/index.js or src/match-do.js: those reach "cloudflare:workers",
// which exists only inside workerd. src/app.js is the Node-loadable module.

import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import { createWorker } from "../src/app.js";

const wranglerToml = readFileSync(
  new URL("../wrangler.toml", import.meta.url),
  "utf8",
);

test("createWorker() exposes both fetch and scheduled handlers", () => {
  const worker = createWorker();

  assert.equal(typeof worker.fetch, "function");
  assert.equal(typeof worker.scheduled, "function");
});

test("wrangler.toml keeps the D1 binding and adds the every-minute cron below it", () => {
  // The pre-existing deployment config must survive verbatim in substance:
  // entry point, the [[d1_databases]] stanza, and the DO migration.
  assert.match(wranglerToml, /^main\s*=\s*"src\/index\.js"$/m);
  assert.match(wranglerToml, /^\[\[d1_databases\]\]$/m);
  assert.match(wranglerToml, /^binding\s*=\s*"DB"$/m);
  assert.match(
    wranglerToml,
    /^database_name\s*=\s*"estemshan-ranked-events"$/m,
  );
  assert.match(wranglerToml, /^\[\[migrations\]\]$/m);

  // The cron trigger is appended BELOW the D1 binding and migrations.
  assert.match(wranglerToml, /^\[triggers\]$/m);
  assert.match(wranglerToml, /^crons\s*=\s*\["\* \* \* \* \*"\]$/m);
  assert.ok(
    wranglerToml.indexOf("[triggers]") > wranglerToml.indexOf("[[d1_databases]]"),
    "[triggers] must come after the [[d1_databases]] stanza",
  );
  assert.ok(
    wranglerToml.indexOf("[triggers]") > wranglerToml.indexOf("[[migrations]]"),
    "[triggers] must come after the [[migrations]] stanza",
  );

  // Secrets are Worker Secrets, never inline config.
  assert.doesNotMatch(
    wranglerToml,
    /FIREBASE_SERVICE_ACCOUNT_JSON|FIREBASE_PROJECT_ID/,
  );
});
