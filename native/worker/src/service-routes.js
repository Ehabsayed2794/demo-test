// The D6 service routes — deliberately NOT /call/<callable> dispatch entries.
//
//   POST /rpc/seedProfiles   -> MatchDO /rpc/seedProfiles (WorkerApi.seedProfiles)
//   POST /call/exportEvents  -> D1 ranked_events page (unapplied profileUpdate)
//   POST /call/ackEvents     -> stamp applied_at on the applied event keys
//
// All three require the service principal (service-auth.js), never a user id
// token, and none appears in manifest.js CALLABLES. The `/call/` spelling on
// the export pair is fixed by Stage0_O06_Export_Leg_Design.md; it is a
// service route, not a Firebase-callable contract.
//
// The seed route is the only path that reaches a MatchDO here. The DO has
// already committed to "plain maps in, plain maps out"; the Worker validates
// the envelope for a cheap 400 and forwards the payload unchanged. The
// detailed roster/bot/profile validation lives in authority-core
// (seedProfilesIntoStore), the single source of truth.
//
// The export pair is D1-backed: the DO alarm drains `match_outbox` into the
// shared `ranked_events` stream, and the scheduled apply-leg polls this
// route. There is NO cross-match DO enumeration and no Firestore read on the
// authority path.

import { authorityCode, callableError, isValidMatchId } from "./callable.js";
import { DO_ROUTES } from "./do-rpc.js";
import { ackAppliedEvents, exportPendingEvents } from "./export-leg.js";
import { unwrapCoreResult } from "./handlers.js";

/** path -> handler name. The one place the outer router looks. */
export const SERVICE_ROUTES = Object.freeze({
  "/rpc/seedProfiles": "seedProfiles",
  "/call/exportEvents": "exportEvents",
  "/call/ackEvents": "ackEvents",
});

/** The handler name for a path, or null (the router answers 404). */
export function serviceRouteName(path) {
  return SERVICE_ROUTES[path] ?? null;
}

/**
 * The DO answers two error shapes, and both must become a thrown callable
 * error here:
 *   - its own envelope validation: an HTTP 4xx with `{ error: { status } }`;
 *   - the core's typed failure: HTTP 200 with `{ ok: false, error: { code } }`
 *     (the same shape every public callable already unwraps).
 * Anything else goes through `unwrapCoreResult` untouched.
 */
function unwrapMatchDoResponse(response, result) {
  if (
    response.ok === false &&
    result &&
    typeof result === "object" &&
    result.error &&
    typeof result.error.status === "string"
  ) {
    throw callableError(
      authorityCode(result.error.status),
      typeof result.error.message === "string" &&
        result.error.message.length > 0
        ? result.error.message
        : result.error.status,
      result.error.details,
    );
  }
  return unwrapCoreResult(result);
}

function seedProfilesHandler(namespace) {
  return async (payload) => {
    const matchId = payload?.matchId;
    if (!isValidMatchId(matchId)) {
      throw callableError(
        "INVALID_ARGUMENT",
        "seedProfiles: matchId is required.",
      );
    }
    // Entry-level shape (plain object, string uid, plain-map data) is
    // validated by the DO seam (seedProfilesIntoStore) — the single source of
    // truth. The Worker only rejects the envelope cheaply.
    if (!Array.isArray(payload.players)) {
      throw callableError(
        "INVALID_ARGUMENT",
        "seedProfiles: players must be an array.",
      );
    }

    const stub = namespace.get(namespace.idFromName("match:" + matchId));

    let response;
    try {
      response = await stub.fetch(
        `https://match-do${DO_ROUTES.seedProfiles.path}`,
        {
          method: "POST",
          headers: { "content-type": "application/json" },
          // No uid: the service principal is already verified and the DO's
          // seed seam has no user identity to trust.
          body: JSON.stringify({ data: payload }),
        },
      );
    } catch {
      throw callableError(
        "UNAVAILABLE",
        "The match object is unavailable. Try again later.",
      );
    }

    let result;
    try {
      result = await response.json();
    } catch {
      throw callableError(
        "INTERNAL",
        "The match object returned an unreadable response.",
      );
    }
    return unwrapMatchDoResponse(response, result);
  };
}

/**
 * Builds the handlers available in THIS deployment. A missing binding makes
 * its route absent, and the dispatcher answers 501 UNIMPLEMENTED — fail
 * closed, never a made-up page or a silent success.
 *
 * `now` is injectable so tests can pin `applied_at` without a clock.
 */
export function createServiceHandlers({ env, now = () => Date.now() } = {}) {
  const handlers = {};

  const namespace = env?.MATCH_DO;
  if (namespace) {
    handlers.seedProfiles = seedProfilesHandler(namespace);
  }

  const d1 = env?.DB;
  if (d1) {
    handlers.exportEvents = () => exportPendingEvents({ d1 });
    handlers.ackEvents = (payload) =>
      ackAppliedEvents({ d1, eventKeys: payload?.eventKeys, now });
  }

  return Object.freeze(handlers);
}
