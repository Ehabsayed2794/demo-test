#!/usr/bin/env node
// E9 platform-eviction leg — READY TO RUN, NEVER RUN BY THE BUILD.
//
// This harness is the manual-gated companion to
// docs/implementation/Stage0_E9_Recovery_Report.md §8.1 / §10: it does NOT
// replace the report's local 144/144 evidence and it does NOT claim a platform
// pass. It drives the D6 seed/export routes against a real, owner-approved
// deployment so the platform eviction can be judged from observable state.
//
// SAFETY RULES (enforced below, not just documented):
//   - `--plan` is the default when no mode is given. It performs NO network
//     call and reads NO credential.
//   - `--execute` additionally requires the exact approval flag
//     `--approve=E9-PLATFORM-EVICTION`, `E9_BASE_URL`, `SERVICE_ID_TOKEN`
//     (read from the operator's environment only) and `--match`/`--profiles`.
//   - No credential, uid, profile field, payload or event key is ever
//     printed. Output is limited to counts, booleans, matchId and status.
//   - `--ack` is opt-in and must only be used after the Firebase apply-leg has
//     written `players/{uid}`. Acking before the apply would lose progress.
//   - This script never deploys, never calls wrangler, never reads or writes
//     a database directly, and never changes billing.
//
// MANUAL APPROVAL STEPS (all required, in order):
//   1. Owner gives written approval for the retained throwaway account
//      (docs/decisions/2026-10-30-test-account-retained.md), explicitly
//      including a real DO eviction. No billing may be enabled.
//   2. Confirm the deployment under E9_BASE_URL is the throwaway one, not
//      production. Confirm HTTPS (or localhost) and the Worker's /health.
//   3. Export SERVICE_ID_TOKEN in the operator shell only — a Firebase ID token
//      minted for a service account whose subject is in the Worker's
//      SERVICE_IDENTITY_SUBJECTS allow-list. Never commit it, never paste it
//      into a chat, never pass it on the command line.
//   4. Prepare a profiles JSON file OUTSIDE the repo with the shape
//      { "matchId": "...", "players": [{ "uid": "...", "data": { ... } }] }.
//      Only human seats; bots are omitted. The match must ALREADY exist on
//      the DO (`match_state`) — seeding never creates it. A
//      FAILED_PRECONDITION "the match does not exist" means the DO has not
//      received that match document: stop and record it; do not work around.
//   5. Run: --plan
//   6. Run: --execute --phase=before --match=<id> --profiles=<file>
//      (seeds twice; proves the idempotent upsert before eviction).
//   7. Settle the match through the app and record the human-seat count.
//      The settlement stages one profileUpdate outbox row per seated human.
//   8. Evict the Durable Object from the Cloudflare dashboard:
//      Workers & Pages -> <worker> -> Durable Objects -> namespace ->
//      match:<id> -> Evict. Record the dashboard confirmation + timestamp.
//   9. Run: --execute --phase=after --match=<id> --profiles=<file>
//      The harness exports (it deliberately does NOT re-seed: that would
//      roll the post-settlement profiles back to the pre-image) and requires
//      at least one `profile:<matchId>:` event per human seat. Missing
//      events after recovery are a FAIL: the outbox did not survive the
//      eviction.
//  10. Only after the apply-leg has written Firestore, run the same command
//      with --ack and record the acked count.
//  11. Paste the counts (never uids/keys) into Stage0_E9_Recovery_Report.md
//      as the platform-leg evidence, and state explicitly that this was a
//      real eviction on the retained account.
//
// Exit codes: 0 = pass/plan, 1 = check failed, 2 = usage/approval/env error.

import { readFileSync } from "node:fs";

const APPROVAL = "E9-PLATFORM-EVICTION";
const args = process.argv.slice(2);

function flag(name) {
  return args.includes(name);
}

function value(name) {
  const prefix = `${name}=`;
  const match = args.find((arg) => arg.startsWith(prefix));
  return match ? match.slice(prefix.length) : null;
}

function fail(message) {
  console.error(`E9: ${message}`);
  process.exit(2);
}

function check(label, condition, detail) {
  if (condition) {
    console.log(`PASS  ${label}`);
    return true;
  }
  console.log(`FAIL  ${label}${detail === undefined ? "" : ` — ${detail}`}`);
  return false;
}

const PLAN = flag("--plan");
const EXECUTE = flag("--execute");

function usage() {
  console.error(
    [
      "Usage:",
      "  node scripts/e9-platform-eviction.mjs --plan",
      "  node scripts/e9-platform-eviction.mjs --execute --approve=E9-PLATFORM-EVICTION \\",
      "    --phase=before|after --match=<matchId> --profiles=<profiles.json> [--ack]",
      "",
      "Execute requires E9_BASE_URL and SERVICE_ID_TOKEN in the environment.",
      "No credential is read in --plan mode.",
    ].join("\n"),
  );
}

function plan() {
  console.log("E9 platform-eviction leg — PLAN (no network, no credentials)");
  console.log("");
  console.log("Preconditions / manual approvals:");
  console.log("  1. Owner written approval: retained throwaway account + a real DO eviction.");
  console.log("  2. No billing, no deploy, no wrangler; E9_BASE_URL is the throwaway Worker.");
  console.log("  3. SERVICE_ID_TOKEN exported in the operator shell only (never committed).");
  console.log("  4. Profiles file outside the repo; human seats only.");
  console.log("  5. The match already exists on the DO; seeding does not create match_state.");
  console.log("");
  console.log("Phase before:");
  console.log("  - POST /rpc/seedProfiles twice; both counts must match (idempotent upsert).");
  console.log("  - Settle the match through the app; note the human-seat count.");
  console.log("");
  console.log("Manual eviction (dashboard, recorded by the operator):");
  console.log("  Workers & Pages -> <worker> -> Durable Objects -> match:<id> -> Evict.");
  console.log("");
  console.log("Phase after:");
  console.log("  - POST /call/exportEvents (NO re-seed: it would roll profiles back).");
  console.log("  - Require one `profile:<matchId>:` event per human seat.");
  console.log("  - Missing events = the outbox did not survive the eviction (FAIL).");
  console.log("  - --ack only after the apply-leg wrote players/{uid}.");
  console.log("");
  console.log("Evidence to record: counts, booleans, eviction timestamp — never uids/keys.");
  return 0;
}

function requireExecuteInputs() {
  if (value("--approve") !== APPROVAL) {
    fail(`--execute requires --approve=${APPROVAL}`);
  }
  const base = process.env.E9_BASE_URL;
  if (!base) {
    fail("--execute requires E9_BASE_URL");
  }
  const token = process.env.SERVICE_ID_TOKEN;
  if (!token) {
    fail("--execute requires SERVICE_ID_TOKEN in the environment");
  }
  const match = value("--match");
  if (!match) {
    fail("--execute requires --match=<matchId>");
  }
  const profilesPath = value("--profiles");
  if (!profilesPath) {
    fail("--execute requires --profiles=<profiles.json>");
  }
  const phase = value("--phase");
  if (phase !== "before" && phase !== "after") {
    fail("--execute requires --phase=before or --phase=after");
  }
  let url;
  try {
    url = new URL(base);
  } catch {
    fail("E9_BASE_URL is not a valid URL");
  }
  const local =
    url.hostname === "127.0.0.1" ||
    url.hostname === "localhost" ||
    url.hostname === "::1";
  if (url.protocol !== "https:" && !local) {
    fail("E9_BASE_URL must be HTTPS (or localhost for a local dry run)");
  }
  return {
    base: base.replace(/\/+$/, ""),
    token,
    match,
    profilesPath,
    phase,
    ack: flag("--ack"),
  };
}

function readProfiles(path, matchId) {
  let parsed;
  try {
    parsed = JSON.parse(readFileSync(path, "utf8"));
  } catch {
    fail("the profiles file is not readable JSON");
  }
  if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
    fail("the profiles file must be a JSON object");
  }
  if (!Array.isArray(parsed.players)) {
    fail("the profiles file must carry a players array");
  }
  for (const entry of parsed.players) {
    if (entry === null || typeof entry !== "object" || Array.isArray(entry)) {
      fail("every player entry must be an object");
    }
    if (typeof entry.uid !== "string" || entry.uid.trim().length === 0) {
      fail("every player entry needs a uid");
    }
    if (entry.data === null || typeof entry.data !== "object" || Array.isArray(entry.data)) {
      fail("every player entry needs a profile data object");
    }
  }
  if (
    parsed.matchId !== undefined &&
    typeof parsed.matchId === "string" &&
    parsed.matchId !== matchId
  ) {
    fail("the profiles file's matchId does not match --match");
  }
  return { matchId, players: parsed.players };
}

async function post(config, path, body) {
  let response;
  try {
    response = await fetch(`${config.base}${path}`, {
      method: "POST",
      headers: {
        authorization: `Bearer ${config.token}`,
        "content-type": "application/json",
      },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(15_000),
    });
  } catch {
    return { transport: "unreachable" };
  }
  let parsed;
  try {
    parsed = await response.json();
  } catch {
    return { transport: "unreadable", status: response.status };
  }
  return { status: response.status, body: parsed };
}

function resultOf(response) {
  if (response.transport) {
    return null;
  }
  const body = response.body;
  if (body && typeof body === "object" && body.result && typeof body.result === "object") {
    return body.result;
  }
  return null;
}

function errorOf(response) {
  if (response.transport) {
    return response.transport;
  }
  const body = response.body;
  if (body && typeof body === "object" && body.error) {
    return `${body.error.status}: ${body.error.message}`;
  }
  return `HTTP ${response.status}`;
}

async function seedTwice(config, profiles) {
  const first = await post(config, "/rpc/seedProfiles", profiles);
  const second = await post(config, "/rpc/seedProfiles", profiles);
  const a = resultOf(first);
  const b = resultOf(second);
  const ok =
    check("seedProfiles #1 answers ok", a?.ok === true, errorOf(first)) &&
    check("seedProfiles #2 answers ok", b?.ok === true, errorOf(second)) &&
    check(
      "seedProfiles is idempotent (same seeded/skipped counts)",
      a?.seeded === b?.seeded && a?.skipped === b?.skipped,
      `first=${a?.seeded}/${a?.skipped} second=${b?.seeded}/${b?.skipped}`,
    ) &&
    check(
      "every seeded entry is accounted for by the match roster",
      Number.isInteger(a?.seeded) &&
        Number.isInteger(a?.skipped) &&
        a.seeded + a.skipped === profiles.players.length,
      `seeded=${a?.seeded} skipped=${a?.skipped} entries=${profiles.players.length}`,
    );
  if (ok) {
    console.log(
      `INFO  seeded=${a.seeded} skipped=${a.skipped} players=${profiles.players.length}`,
    );
  }
  return ok;
}

async function run(config) {
  const profiles = readProfiles(config.profilesPath, config.match);
  console.log(`E9 platform-eviction leg — EXECUTE (${config.phase})`);
  console.log(`INFO  base=${config.base} match=${config.match} players=${profiles.players.length}`);
  console.log("");

  if (config.phase === "before") {
    if (!(await seedTwice(config, profiles))) {
      return 1;
    }
    console.log("");
    console.log("NEXT (manual):");
    console.log("  1. Settle the match through the app; note the human-seat count.");
    console.log("  2. Evict the DO: Workers & Pages -> <worker> -> Durable Objects ->");
    console.log(`     match:${config.match} -> Evict. Record timestamp + confirmation.`);
    console.log("  3. Re-run with --phase=after (it never re-seeds).");
    console.log("  4. Use --ack only after the apply-leg wrote players/{uid}.");
    return 0;
  }

  // After eviction this leg is observational: a seed here would overwrite
  // the post-settlement profiles with the pre-image. The outbox is read-only
  // until the apply-leg acks it.
  const exported = await post(config, "/call/exportEvents", {});
  const page = resultOf(exported);
  if (!check("exportEvents answers ok", page?.ok === true, errorOf(exported))) {
    return 1;
  }
  if (!check("exportEvents returns an events array", Array.isArray(page.events))) {
    return 1;
  }
  const prefix = `profile:${config.match}:`;
  const mine = page.events.filter(
    (event) =>
      event !== null &&
      typeof event === "object" &&
      typeof event.eventKey === "string" &&
      event.eventKey.startsWith(prefix),
  );
  const expected = profiles.players.length;
  console.log(
    `INFO  export page=${page.events.length} hasMore=${page.hasMore === true} ` +
      `matchEvents=${mine.length} expected>=${expected}`,
  );
  if (
    !check(
      "one post-eviction profileUpdate per seeded human seat",
      mine.length >= expected,
      `expected at least ${expected}, saw ${mine.length}`,
    )
  ) {
    console.log(
      "FAIL  the DO outbox did not survive the platform eviction, or the match never settled.",
    );
    return 1;
  }
  if (page.hasMore === true) {
    console.log("WARN  export page is full; other matches may be hiding later events.");
  }

  if (config.ack) {
    const acked = await post(config, "/call/ackEvents", {
      eventKeys: mine.map((event) => event.eventKey),
    });
    const ackBody = resultOf(acked);
    if (!check("ackEvents answers ok", ackBody?.ok === true, errorOf(acked))) {
      return 1;
    }
    console.log(`INFO  acked=${ackBody.acked}`);
  } else {
    console.log("INFO  no --ack: applied_at remains NULL until the apply-leg confirms.");
  }

  console.log("");
  console.log("Record the counts above (never uids/keys) in Stage0_E9_Recovery_Report.md.");
  return 0;
}

if (args.includes("--help") || args.includes("-h")) {
  usage();
  process.exit(0);
}
if (PLAN && EXECUTE) {
  usage();
  fail("choose --plan OR --execute, not both");
}
if (PLAN || !EXECUTE) {
  process.exit(plan());
}

process.exit(await run(requireExecuteInputs()));
