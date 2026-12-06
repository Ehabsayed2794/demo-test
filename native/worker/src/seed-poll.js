// D6 seed leg, pull side: one bounded poll over recently created matches.
//
// The push trigger (Firebase side) can miss a creation, and a Worker-side poll
// needs no trigger deploy at all. This module is the Worker half: it queries a
// bounded, OVERLAPPING window of `matches` (default 10 minutes), and for each
// match pushes the human roster's Firestore pre-images into that match's
// Durable Object through the existing `/rpc/seedProfiles` seam.
//
// There is deliberately NO persistent cursor. The window overlaps the previous
// run, a match may be seen many times, and the DO's per-uid upsert makes every
// replay harmless. Dedupe is per run only.
//
// Hard rules:
//   - `players[]` IS the human roster. A seat occupant outside it is a bot and
//     is never read and never seeded (seats are not consulted at all).
//   - NO Firestore write, ever. This module only queries and reads.
//   - NO uid, profile value, token or path in a log line. Skips log a fixed
//     reason code; the summary logs counts.
//   - Missing Firestore facade / match namespace fails closed before any call.
//     A malformed roster or missing profile skips that match (never a partial
//     seed). A DO rejection propagates: the run failed, and the next overlap
//     retries it.
//   - A client-supplied snapshot is impossible here: every profile comes from
//     an Admin read of `players/{uid}`.

import { isValidMatchId } from "./callable.js";

/** The default overlapping look-back window: 10 minutes. */
export const SEED_WINDOW_MS = 10 * 60 * 1000;

const SEED_PROFILES_PATH = "/rpc/seedProfiles";
const MATCH_DO_ORIGIN = "https://match-do";
const PLAYERS_COLLECTION = "players";
const MAX_UID_LENGTH = 128;

function fail(reason) {
  throw new Error(`seedPoll: ${reason}.`);
}

/** A per-match skip: never a partial seed, never a log of the offending value. */
function skip(reason) {
  const error = new Error(`seedPoll: ${reason}.`);
  error.reason = reason;
  return error;
}

/**
 * Decodes one Firestore REST value (`{ stringValue }`, `{ mapValue }`, ...)
 * into the plain JS value the DO's "plain maps in" seam expects.
 *
 * A shape this module does not understand fails closed instead of guessing:
 * a wrong pre-image is worse than an unseeded match, which settles closed.
 */
function fromFirestoreValue(value) {
  if (value === null || value === undefined) return null;
  if (typeof value !== "object" || Array.isArray(value)) {
    fail("an unreadable Firestore value");
  }
  if ("nullValue" in value) return null;
  if ("stringValue" in value) return value.stringValue;
  if ("booleanValue" in value) return value.booleanValue;
  if ("integerValue" in value) {
    const parsed = Number(value.integerValue);
    if (!Number.isSafeInteger(parsed)) fail("an unreadable integer value");
    return parsed;
  }
  if ("doubleValue" in value) {
    const parsed = Number(value.doubleValue);
    if (!Number.isFinite(parsed)) fail("an unreadable double value");
    return parsed;
  }
  if ("timestampValue" in value) return value.timestampValue;
  if ("referenceValue" in value) return value.referenceValue;
  if ("bytesValue" in value) return value.bytesValue;
  if ("geoPointValue" in value) {
    const point = value.geoPointValue ?? {};
    return {
      latitude: Number(point.latitude) || 0,
      longitude: Number(point.longitude) || 0,
    };
  }
  if ("mapValue" in value) {
    const fields = value.mapValue?.fields ?? {};
    if (fields === null || typeof fields !== "object" || Array.isArray(fields)) {
      fail("an unreadable map value");
    }
    const out = {};
    for (const [name, child] of Object.entries(fields)) {
      out[name] = fromFirestoreValue(child);
    }
    return out;
  }
  if ("arrayValue" in value) {
    const values = value.arrayValue?.values ?? [];
    if (!Array.isArray(values)) fail("an unreadable array value");
    return values.map(fromFirestoreValue);
  }
  fail("an unsupported Firestore value");
}

/** The match id from a document name, or null when it is not routable. */
function matchIdOf(document) {
  const name = document?.name;
  if (typeof name !== "string" || name.length === 0) return null;
  const parts = name.split("/");
  const matchId = parts[parts.length - 1];
  return isValidMatchId(matchId) ? matchId : null;
}

/**
 * The human roster of a match document.
 *
 * Mirrors the Firebase seed leg's `humanSeedUids`: `players[]` only, strings
 * only, non-blank, distinct. An absent, empty or malformed roster is
 * fail-closed (skipped), because there is no safe way to tell a human from a
 * bot without it.
 */
function humanRoster(document) {
  const decoded = fromFirestoreValue(document?.fields?.players);
  if (!Array.isArray(decoded) || decoded.length === 0) {
    throw skip("no-human-roster");
  }
  const uids = [];
  for (const value of decoded) {
    if (
      typeof value !== "string" ||
      value.trim().length === 0 ||
      value.length > MAX_UID_LENGTH ||
      value.includes("/")
    ) {
      throw skip("malformed-roster");
    }
    if (!uids.includes(value)) uids.push(value);
  }
  if (uids.length === 0) throw skip("no-human-roster");
  return uids;
}

/** `players/{uid}` fields as a plain map; an empty/malformed document skips. */
function profileData(document) {
  if (!document || typeof document !== "object" || Array.isArray(document)) {
    throw skip("profile-malformed");
  }
  const fields = document.fields;
  if (!fields || typeof fields !== "object" || Array.isArray(fields)) {
    throw skip("profile-malformed");
  }
  const data = {};
  for (const [name, value] of Object.entries(fields)) {
    data[name] = fromFirestoreValue(value);
  }
  return data;
}

/**
 * Runs one seed poll over the injected seams.
 *
 * `firestore` is the `createFirestoreRest(...)` facade (or a fake with the
 * same `queryMatchesCreatedAfter(isoTime)` / `readDoc(path)` shape) built from
 * the Worker's service-account Secret. `matchNamespace` is `env.MATCH_DO`.
 *
 * Returns `{ ok, matches, seeded, skipped, players }`; a malformed match is
 * counted in `skipped` and a DO rejection throws.
 */
export async function runSeedPoll({
  firestore,
  matchNamespace,
  now = Date.now,
  log = () => {},
  windowMs = SEED_WINDOW_MS,
} = {}) {
  if (
    !firestore ||
    typeof firestore.queryMatchesCreatedAfter !== "function" ||
    typeof firestore.readDoc !== "function"
  ) {
    fail("the Firestore facade is not available");
  }
  if (
    !matchNamespace ||
    typeof matchNamespace.idFromName !== "function" ||
    typeof matchNamespace.get !== "function"
  ) {
    fail("the match namespace is not available");
  }
  if (typeof now !== "function") fail("the clock is not available");
  if (!Number.isFinite(windowMs) || windowMs <= 0) fail("the window is invalid");

  const documents = await firestore.queryMatchesCreatedAfter(
    new Date(now() - windowMs).toISOString(),
  );
  if (!Array.isArray(documents)) fail("the matches query returned an unreadable page");

  const seen = new Set();
  let seeded = 0;
  let skipped = 0;
  let players = 0;

  for (const document of documents) {
    const matchId = matchIdOf(document);
    if (matchId === null) {
      skipped += 1;
      log({ event: "seed_poll_skip", reason: "invalid-match" });
      continue;
    }
    if (seen.has(matchId)) continue;
    seen.add(matchId);

    let uids;
    try {
      uids = humanRoster(document);
    } catch (error) {
      skipped += 1;
      log({ event: "seed_poll_skip", reason: error?.reason ?? "malformed-match" });
      continue;
    }

    const roster = [];
    let complete = true;
    for (const uid of uids) {
      const profile = await firestore.readDoc(`${PLAYERS_COLLECTION}/${uid}`);
      if (!profile) {
        skipped += 1;
        log({ event: "seed_poll_skip", reason: "profile-missing" });
        complete = false;
        break;
      }
      let data;
      try {
        data = profileData(profile);
      } catch (error) {
        skipped += 1;
        log({ event: "seed_poll_skip", reason: error?.reason ?? "profile-malformed" });
        complete = false;
        break;
      }
      roster.push({ uid, data });
    }
    if (!complete) continue;

    const stub = matchNamespace.get(matchNamespace.idFromName(`match:${matchId}`));
    const response = await stub.fetch(`${MATCH_DO_ORIGIN}${SEED_PROFILES_PATH}`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ data: { matchId, players: roster } }),
    });
    if (!response || response.ok !== true) {
      fail(`the match object rejected the seed (${response?.status ?? "unknown"})`);
    }

    let result;
    try {
      result = await response.json();
    } catch {
      fail("the match object returned an unreadable response");
    }
    if (!result || result.ok !== true) {
      fail(`the match object rejected the seed (${result?.error?.code ?? "unknown"})`);
    }

    seeded += 1;
    players += roster.length;
  }

  const summary = { matches: seen.size, seeded, skipped, players };
  log({ event: "seed_poll", ...summary });
  return { ok: true, ...summary };
}
