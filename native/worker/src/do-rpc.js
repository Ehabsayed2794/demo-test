// The Durable Object RPC route table — ONE source of truth for the paths
// match-do.js serves and the Worker-side DO handler map calls.
//
// `requiresUid` is the trust boundary, not a cosmetic flag:
//   - the three decision entry points carry the verified user uid and are
//     reachable only through the pinned public callable surface;
//   - the substrate seams (seedProfiles, ingestMatch, and exportEvents when
//     a direct-DO export is ever approved) carry NO user uid: the Worker has
//     already verified the service principal and the DO re-validates the
//     payload. A service caller must never be able to name a user.
//
// Keep this table in lock-step with WorkerApi.kt's `WorkerApi` exports.
// `reclaimInactiveSeat` is deliberately in this map (the DO and the handler
// map both wire it) but NOT in manifest.js CALLABLES: WorkerApi.kt states
// that promoting it to a public callable is a separate contract change.
//
// This module is pure — no "cloudflare:workers", no storage, no logging — so
// the plain-node tests can pin the routing/auth shape without a runtime.

import { isValidMatchId } from "./callable.js";

export const DO_ROUTES = Object.freeze({
  settleMatch: Object.freeze({ path: "/rpc/settle", requiresUid: true }),
  resolveDecisionTimeout: Object.freeze({
    path: "/rpc/timeout",
    requiresUid: true,
  }),
  reclaimInactiveSeat: Object.freeze({ path: "/rpc/reclaim", requiresUid: true }),
  seedProfiles: Object.freeze({ path: "/rpc/seedProfiles", requiresUid: false }),
  // Production ingestion leg: the Worker has already read the converged
  // Firestore documents with its service credential; the DO re-validates the
  // whole payload. No user uid is carried or needed — a caller cannot name a
  // player or supply its own scores through this seam.
  ingestMatch: Object.freeze({ path: "/rpc/ingestMatch", requiresUid: false }),
});

/** The route whose path matches, or null (the caller answers 404). */
export function routeForPath(path) {
  for (const [name, route] of Object.entries(DO_ROUTES)) {
    if (route.path === path) {
      return { name, ...route };
    }
  }
  return null;
}

/**
 * Validates one DO RPC envelope before any core/storage call.
 *
 * Returns `{ uid, data }` on success (uid is null for a service seam) or
 * `{ error: { status, message } }`. The messages never echo the rejected
 * matchId or uid: a malformed value can be caller text.
 */
export function validateDoRpcBody({ route, body, matchId }) {
  if (body === null || typeof body !== "object" || Array.isArray(body)) {
    return {
      error: {
        status: "INVALID_ARGUMENT",
        message: "Request body must be a JSON object.",
      },
    };
  }

  let uid = null;
  if (route.requiresUid) {
    uid = body.uid;
    if (typeof uid !== "string" || uid.trim().length === 0 || uid.length > 128) {
      return {
        error: {
          status: "UNAUTHENTICATED",
          message:
            "The match object requires a trusted, well-formed uid.",
        },
      };
    }
  }

  const data = body.data;
  if (data === null || typeof data !== "object" || Array.isArray(data)) {
    return {
      error: {
        status: "INVALID_ARGUMENT",
        message: "data must be a JSON object.",
      },
    };
  }

  if (!isValidMatchId(data.matchId)) {
    return {
      error: {
        status: "INVALID_ARGUMENT",
        message: `${route.name}: matchId is required.`,
      },
    };
  }

  if (matchId === null) {
    return {
      error: {
        status: "INTERNAL",
        message: "The match object has no name.",
      },
    };
  }

  if (matchId !== data.matchId) {
    return {
      error: {
        status: "INVALID_ARGUMENT",
        message: `${route.name}: matchId does not belong to this match object.`,
      },
    };
  }

  return { uid, data };
}

/**
 * Invokes the exact WorkerApi seam and awaits it. Missing seam → a core-style
 * `{ ok: false, error: { code: "unimplemented" } }` result (the bundle is
 * stale or the feature is not built): fail closed, never fabricate a result
 * and never throw a runtime TypeError into the DO's catch-all 500. The outer
 * Worker's `unwrapCoreResult` maps that shape onto the HTTP envelope.
 *
 * A service seam is called as `(data, sqlHandle)`; a decision seam as
 * `(uid, data, sqlHandle)` — pinning the arity here keeps the DO from
 * accidentally passing a null uid into WorkerApi.kt's strict signature.
 */
export async function callDoRpc({ api, route, uid, data, sql }) {
  const entry = api?.[route.name];
  if (typeof entry !== "function") {
    return {
      ok: false,
      error: {
        code: "unimplemented",
        message: `${route.name} is not wired in this build.`,
      },
    };
  }
  try {
    // The Kotlin seams return a Promise (suspend); await it inside the try so
    // a rejected bridge is the same typed internal failure as a sync throw.
    return await (route.requiresUid
      ? entry(uid, data, sql)
      : entry(data, sql));
  } catch {
    return {
      ok: false,
      error: {
        code: "internal",
        message: `${route.name} failed.`,
      },
    };
  }
}
