// Application wiring for the Estemshan Ranked authority Worker.
//
// This module is imported by the Worker's entry point (src/index.js, which
// also exports the MatchDO class for wrangler) and by the tests. It never
// imports "cloudflare:workers", so plain Node can load it.
//
// Routes:
//   GET  /health          -> liveness + the callable manifest
//   POST /call/<name>     -> Firebase-callable envelope
//   POST /rpc/seedProfiles   -> service-only D6 seed (MatchDO)
//   POST /call/exportEvents  -> service-only D6 export (D1 ranked_events)
//   POST /call/ackEvents     -> service-only D6 ack (stamps applied_at)
//
// The three service routes are checked BEFORE the generic /call/ dispatcher
// and are deliberately absent from CALLABLES: they are not Firebase callables
// and a user id token can never authorize them (service-auth.js).
//
// The two storage-backed callables go to the Durable Object when
// env.MATCH_DO is bound; otherwise they fall back to the (unwired) bundle,
// which fails closed with 501. engineSmoke always calls the bundle
// directly (no storage needed).

import { CALLABLES, assertManifest } from "./manifest.js";
import { createHandlers, resolveHandlers, HANDLERS } from "./handlers.js";
import {
  bearerToken,
  fail,
  jsonResponse,
  methodNotAllowed,
  ok,
} from "./callable.js";
import { createFirebaseVerifier } from "./verifier.js";
import { serviceVerifierForEnv } from "./service-auth.js";
import {
  createServiceHandlers,
  serviceRouteName,
} from "./service-routes.js";
import { ackAppliedEvents, exportPendingEvents } from "./export-leg.js";
import { createFirestoreRest } from "./firestore-rest.js";
import { runApplyTick } from "./apply-tick.js";
import { runSeedPoll } from "./seed-poll.js";
import { runMatchPoll } from "./match-poll.js";
import { logEvent } from "./logging.js";

const SERVICE = "estemshan-ranked";

// Production verifier, built once per project from the Worker env.
// FIREBASE_PROJECT_ID is read per request from `env` (workerd passes a
// fresh env object per fetch). No project id -> no verifier -> deny-all.
// The JWKS fetch lives behind the verifier's own cache; a network failure
// throws and the dispatch layer answers 503, never 401.
let cachedVerifier = null;
function verifierForEnv(env) {
  const projectId = env?.FIREBASE_PROJECT_ID;
  if (typeof projectId !== "string" || projectId.length === 0) {
    return async () => null;
  }
  if (!cachedVerifier || cachedVerifier.projectId !== projectId) {
    const jwksUrl = env?.FIREBASE_JWKS_URL;
    cachedVerifier = {
      projectId,
      verifier: createFirebaseVerifier({
        projectId,
        ...(typeof jwksUrl === "string" && jwksUrl.length > 0 ? { jwksUrl } : {}),
      }),
    };
  }
  return cachedVerifier.verifier;
}

// Boot-time guard: a manifest/handler mismatch must stop the Worker, not turn
// into a runtime 500 on the first request.
assertManifest(HANDLERS);

function health() {
  return jsonResponse({
    ok: true,
    service: SERVICE,
    runtime: "cloudflare-worker",
    callables: CALLABLES,
  });
}

async function dispatch(request, name, verifyToken, handlers) {
  if (request.method !== "POST") {
    return methodNotAllowed("Callable requests must use POST.");
  }

  if (!Object.hasOwn(handlers, name)) {
    return fail("NOT_FOUND", `Unknown callable: ${name}`);
  }

  // Auth is checked before the body is read and before the handler runs. The
  // verifier is injected so the scaffold has no token dependency; the default
  // verifier returns null and therefore rejects everything. A verifier that
  // THROWS (its network is down, it can't reach the identity provider, ...) must
  // not reject the whole fetch into a non-JSON 500 — degrade to a JSON envelope.
  let auth;
  try {
    const token = bearerToken(request);
    auth = token ? await verifyToken(token) : null;
  } catch {
    return fail(
      "UNAVAILABLE",
      "The token verifier is unavailable. Try again later.",
    );
  }
  if (!auth) {
    return fail(
      "UNAUTHENTICATED",
      "The request does not carry a verified identity.",
    );
  }

  let body;
  try {
    body = await request.json();
  } catch {
    return fail("INVALID_ARGUMENT", "Request body is not valid JSON.");
  }

  if (
    body === null ||
    typeof body !== "object" ||
    Array.isArray(body) ||
    !Object.hasOwn(body, "data")
  ) {
    return fail(
      "INVALID_ARGUMENT",
      "Request body must be a JSON object with a data field.",
    );
  }

  try {
    const result = await handlers[name]({ data: body.data, auth, request });
    return ok(result);
  } catch (error) {
    if (error && typeof error === "object" && typeof error.code === "string") {
      return fail(
        error.code,
        typeof error.message === "string" && error.message.length > 0
          ? error.message
          : error.code,
        error.details,
      );
    }
    return fail("INTERNAL", "The callable failed.");
  }
}

/**
 * Service-route dispatch. Deliberately separate from the callable dispatcher:
 * no `{ data }` envelope, no user principal, no CALLABLES lookup.
 *
 * Auth runs before the body is read and before any DO/D1 hop. A verifier
 * that throws (identity provider unreachable) answers 503, never 401; a
 * missing or wrong token answers 401. An unbound route answers 501 only to
 * an authenticated service caller.
 */
async function dispatchService(request, handler, verifyService) {
  if (request.method !== "POST") {
    return methodNotAllowed("Service requests must use POST.");
  }

  let verified;
  try {
    const token = bearerToken(request);
    verified = token ? await verifyService(token) : null;
  } catch {
    return fail(
      "UNAVAILABLE",
      "The service verifier is unavailable. Try again later.",
    );
  }
  if (!verified) {
    return fail(
      "UNAUTHENTICATED",
      "The request does not carry a verified service identity.",
    );
  }

  if (typeof handler !== "function") {
    return fail(
      "UNIMPLEMENTED",
      "This service route is not wired in this deployment.",
    );
  }

  let body;
  try {
    const text = await request.text();
    // The export route takes no parameters; an empty body is `{}`, not an
    // error. Every other route validates its own fields.
    body = text.trim().length === 0 ? {} : JSON.parse(text);
  } catch {
    return fail("INVALID_ARGUMENT", "Request body is not valid JSON.");
  }
  if (body === null || typeof body !== "object" || Array.isArray(body)) {
    return fail(
      "INVALID_ARGUMENT",
      "Request body must be a JSON object.",
    );
  }

  try {
    return ok(await handler(body));
  } catch (error) {
    if (error && typeof error === "object" && typeof error.code === "string") {
      return fail(
        error.code,
        typeof error.message === "string" && error.message.length > 0
          ? error.message
          : error.code,
        error.details,
      );
    }
    return fail("INTERNAL", "The service route failed.");
  }
}

/**
 * Forwards a submodule log record (seed poll / match poll / apply tick /
 * Firestore REST) to the allow-listed logger as its event name plus, at most,
 * a fixed skip reason or an HTTP status (summary counts are dropped here —
 * the logger's allow-list has no such fields); nothing here can carry a uid,
 * a token, a path or a payload value, and the raw error object is never
 * handed to the logger.
 */
function scheduledLog(record) {
  if (!record || typeof record !== "object" || Array.isArray(record)) return;
  const fields = {};
  if (
    (record.event === "seed_poll_skip" || record.event === "match_poll_skip") &&
    typeof record.reason === "string" &&
    /^[a-z0-9-]+$/.test(record.reason)
  ) {
    fields.kind = record.reason;
  }
  if (Number.isInteger(record.status)) fields.status = record.status;
  logEvent(typeof record.event === "string" ? record.event : "scheduled", fields);
}

/**
 * One cron tick (`scheduled` in wrangler.toml): seed poll, then match
 * ingestion poll, then apply tick, all over the privileged Firestore REST
 * client built from the Worker Secrets. The match poll runs AFTER the seed
 * so profiles are already in the DO when converged history arrives, and
 * BEFORE the apply tick so a settlement staged by a replay is ackable in the
 * same tick. The injected clock is the controller's scheduled time, so a
 * delayed tick still polls/acks against the instant it was scheduled for.
 *
 * Failure contract: the client cannot be built without its Secret (no
 * credential, no project id) — that is a fixed-code log line and a no-op
 * tick. Each leg is caught separately, so a seed/match failure never blocks
 * the apply leg (and vice versa); only allow-listed kind/code fields are
 * logged, never an error message, a uid, a token or a document value.
 */
async function runScheduled(controller, env) {
  const scheduledTime = controller?.scheduledTime;
  const now = () =>
    Number.isFinite(scheduledTime) ? scheduledTime : Date.now();

  let firestore;
  try {
    firestore = createFirestoreRest({
      serviceAccountJson: env?.FIREBASE_SERVICE_ACCOUNT_JSON,
      projectId: env?.FIREBASE_PROJECT_ID,
      now,
      log: scheduledLog,
    });
  } catch {
    logEvent("scheduled_config_failed", {
      kind: "firestore_rest",
      code: "CONFIGURATION",
    });
    return;
  }

  try {
    await runSeedPoll({
      firestore,
      matchNamespace: env?.MATCH_DO,
      now,
      log: scheduledLog,
    });
  } catch {
    logEvent("scheduled_phase_failed", {
      kind: "seed_poll",
      code: "SEED_POLL_FAILED",
    });
  }

  try {
    await runMatchPoll({
      firestore,
      matchNamespace: env?.MATCH_DO,
      now,
      log: scheduledLog,
    });
  } catch {
    logEvent("scheduled_phase_failed", {
      kind: "match_poll",
      code: "MATCH_POLL_FAILED",
    });
  }

  try {
    await runApplyTick({
      firestore,
      exportPendingEvents: () => exportPendingEvents({ d1: env?.DB }),
      ackAppliedEvents: ({ eventKeys }) =>
        ackAppliedEvents({ d1: env?.DB, eventKeys, now }),
      log: scheduledLog,
    });
  } catch {
    logEvent("scheduled_phase_failed", {
      kind: "apply_tick",
      code: "APPLY_TICK_FAILED",
    });
  }
}

/**
 * Builds a Worker with an injectable token verifier and handler table.
 *
 * Production wiring will pass a verifier that checks the caller's Firebase ID
 * token (or the chosen identity provider) and returns `{ uid, ... }`. The
 * default verifier rejects every request, which is the safe default for a
 * scaffold with no credentials.
 *
 * `engine`: pass `null` to force fail-closed handlers (the pre-engine-seam
 * behaviour, pinned by the tests), an object with the three entry points to
 * inject your own engine (the O-06 slice passes a DO/D1-backed adapter),
 * or omit it to load the built :authority-core bundle lazily — falling
 * back to 501 UNIMPLEMENTED when the bundle is absent.
 *
 * `verifyServiceToken`: the service-principal verifier for the D6 substrate
 * routes (`/rpc/seedProfiles`, `/call/exportEvents`, `/call/ackEvents`). It
 * returns `{ uid }` for an accepted service-account token, or null. Omitted,
 * production wraps the SAME Firebase-ID-token verifier used by the callables
 * with the `SERVICE_IDENTITY_SUBJECTS` allow-list and DENIES when either the
 * verifier or the allow-list is absent. A user id token still cannot authorize
 * a service route: it is not in the allow-list.
 *
 * The Durable Object route activates per request when `env.MATCH_DO` is
 * bound (wrangler.toml) — no restart or code change needed.
 */
export function createWorker({
  verifyToken = undefined,
  verifyServiceToken = undefined,
  handlers,
  engine,
} = {}) {
  const table = handlers ?? createHandlers({ engine });
  assertManifest(table);

  return {
    async fetch(request, env, ctx) {
      // Last-resort envelope: an unexpected error anywhere above must never
      // escape as a non-JSON workerd 500 — clients switch on this shape.
      try {
        const url = new URL(request.url);

        if (url.pathname === "/health") {
          if (request.method !== "GET") {
            return methodNotAllowed("Use GET /health.");
          }
          return health();
        }

        // Service-only D6 substrate routes. Checked before /call/ so
        // /call/exportEvents and /call/ackEvents can never fall through to
        // the callable dispatcher (they are not callables).
        const serviceName = serviceRouteName(url.pathname);
        if (serviceName) {
          const started = Date.now();
          const serviceHandlers = createServiceHandlers({ env });
          const effectiveServiceVerifier =
            verifyServiceToken ?? serviceVerifierForEnv(env, verifyToken);
          const response = await dispatchService(
            request,
            serviceHandlers[serviceName],
            effectiveServiceVerifier,
          );
          // `kind` (not `name`) is used on purpose: `name` is pinned to the
          // manifest callables, and these routes must never be mistaken for
          // one. No body, token, uid or event is ever passed to the logger.
          logEvent("service_call", {
            kind: serviceName,
            status: response.status,
            ms: Date.now() - started,
          });
          return response;
        }

        if (url.pathname.startsWith("/call/")) {
          const raw = url.pathname.slice("/call/".length);
          let name;
          try {
            name = decodeURIComponent(raw);
          } catch {
            return fail("INVALID_ARGUMENT", "Malformed callable name.");
          }
          // Route storage-backed callables to the Durable Object when the
          // binding is present; otherwise the fallback table is used.
          // Admission: an explicitly injected verifier wins; otherwise the
          // production verifier is built from the Worker env; absent a
          // project id the fallback still denies every request.
          const started = Date.now();
          const effectiveVerifier = verifyToken ?? verifierForEnv(env);
          const response = await dispatch(
            request,
            name,
            effectiveVerifier,
            resolveHandlers({ env, fallback: table }),
          );
          logEvent("callable", {
            name,
            status: response.status,
            ms: Date.now() - started,
          });
          return response;
        }

        return fail("NOT_FOUND", `No route for ${url.pathname}.`);
      } catch {
        return fail("INTERNAL", "The callable failed.");
      }
    },

    // Cron entry point (wrangler.toml [triggers]): seed poll, then match
    // ingestion, then apply tick — see runScheduled. Kept on the same object as `fetch`
    // so the default export carries both handlers with no extra wiring.
    async scheduled(controller, env, ctx) {
      const run = runScheduled(controller, env);
      try {
        ctx?.waitUntil?.(run);
      } catch {
        // waitUntil itself failed: the returned promise still carries the run.
      }
      return run;
    },
  };
}

export { HANDLERS };
export default createWorker();
