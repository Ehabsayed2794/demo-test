// Production ingestion leg: one bounded poll over recently COMPLETED matches.
//
// The D6 seed poll snapshots human profiles into a match's Durable Object;
// this module snapshots the CONVERGED match history (the match document, its
// roundArchive subcollection and seasons/current) into that same object so
// `/rpc/settle` can be driven from DO-owned state. It deliberately has no
// persistent cursor: the look-back window overlaps the previous run, a match
// may be ingested many times, and the core's upserts make every replay harmless.
//
// Hard rules:
//   - The ONLY query is `queryCompletedMatchesCreatedAfter`: the server-side
//     filter is `createdAt > (now - windowMs)` AND `status == "complete"`, and
//     the page is bounded. A second, local status check is defence in depth.
//   - Every document comes from an Admin (service-credential) read through the
//     Firestore REST facade. NO client snapshot is accepted and NO Firestore
//     write is made, ever. Scores are stored as converged history only — the
//     core re-runs the engine at settlement; this leg never computes or
//     changes a result.
//   - NO uid, document value, token or path in a log line. Skips log ONE fixed
//     reason code; the summary logs counts only. A DO rejection propagates so
//     the next overlapping tick retries it.
//   - Missing facade / namespace, an invalid clock or an invalid window fail
//     closed before any call. A malformed row is skipped on its own, never
//     partially ingested; a corrupt archive skips the whole match.

import { isValidMatchId } from "./callable.js";

/** The default overlapping look-back window: 10 minutes (as in the seed leg). */
export const MATCH_WINDOW_MS = 10 * 60 * 1000;

const MATCH_DO_ORIGIN = "https://match-do";
const INGEST_MATCH_PATH = "/rpc/ingestMatch";
const ARCHIVES_COLLECTION = "roundArchive";
const SEASON_DOCUMENT = "seasons/current";
/** A match has at most a few dozen rounds; 100 is a generous hard bound. */
const MAX_ARCHIVES = 100;

function fail(reason) {
  throw new Error(`matchPoll: ${reason}.`);
}

/** A per-match skip: never a partial ingest, never a log of the offending value. */
function skip(reason) {
  const error = new Error(`matchPoll: ${reason}.`);
  error.reason = reason;
  return error;
}

/**
 * Decodes one Firestore REST value into the plain map/array shape the core's
 * `dynamicToKotlin` seam expects. An unknown shape fails closed: a guessed
 * pre-image could silently change a recomputed result.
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
    return fieldsToPlain(fields);
  }
  if ("arrayValue" in value) {
    const values = value.arrayValue?.values ?? [];
    if (!Array.isArray(values)) fail("an unreadable array value");
    return values.map(fromFirestoreValue);
  }
  fail("an unsupported Firestore value");
}

function fieldsToPlain(fields) {
  if (!fields || typeof fields !== "object" || Array.isArray(fields)) {
    fail("an unreadable field map");
  }
  const out = {};
  for (const [name, value] of Object.entries(fields)) {
    out[name] = fromFirestoreValue(value);
  }
  return out;
}

/** Turns any decode failure into one fixed, per-row skip reason. */
function decodeFields(fields, reason) {
  try {
    return fieldsToPlain(fields);
  } catch {
    throw skip(reason);
  }
}

/** The match id from a document name, or null when it is not routable. */
function matchIdOf(document) {
  const name = document?.name;
  if (typeof name !== "string" || name.length === 0) return null;
  const parts = name.split("/");
  const matchId = parts[parts.length - 1];
  return isValidMatchId(matchId) ? matchId : null;
}

/** The round document id from an archive document name. */
function archiveDocIdOf(document) {
  const name = document?.name;
  if (typeof name !== "string" || name.length === 0) {
    throw skip("archive-malformed");
  }
  const docId = name.split("/").pop();
  // `Settlement.parseArchive` keys history by the numeric round document id.
  if (typeof docId !== "string" || !/^\d+$/.test(docId)) {
    throw skip("archive-malformed");
  }
  return docId;
}

/**
 * The converged match document: status is checked here as well as in the
 * query (a trusted-but-buggy facade must not let an in-progress match through),
 * and the whole field map is decoded before any read of its subcollections.
 */
function matchFieldsOf(document) {
  const plain = decodeFields(document?.fields, "malformed-match");
  if (plain.status !== "complete") throw skip("not-complete");
  return plain;
}

/** Decoded roundArchive documents, each paired with its round doc id. */
function archivesOf(documents) {
  if (!Array.isArray(documents) || documents.length === 0) {
    throw skip("archives-missing");
  }
  if (documents.length > MAX_ARCHIVES) throw skip("archives-overflow");
  return documents.map((document) => ({
    docId: archiveDocIdOf(document),
    fields: decodeFields(document?.fields, "archive-malformed"),
  }));
}

/** seasons/current as a decoded plain map; an absent/empty document skips. */
function seasonOf(document) {
  if (!document) throw skip("season-missing");
  const plain = decodeFields(document.fields, "season-malformed");
  if (Object.keys(plain).length === 0) throw skip("season-malformed");
  return plain;
}

/**
 * Runs one match ingestion poll over the injected seams.
 *
 * `firestore` is the `createFirestoreRest(...)` facade (or a fake with the
 * `queryCompletedMatchesCreatedAfter` / `listCollection` / `readDoc` shape).
 * `matchNamespace` is `env.MATCH_DO`. Returns
 * `{ ok, matches, ingested, skipped }`; a per-match malformed row is counted
 * in `skipped` and a DO rejection throws.
 */
export async function runMatchPoll({
  firestore,
  matchNamespace,
  now = Date.now,
  log = () => {},
  windowMs = MATCH_WINDOW_MS,
} = {}) {
  if (
    !firestore ||
    typeof firestore.queryCompletedMatchesCreatedAfter !== "function" ||
    typeof firestore.listCollection !== "function" ||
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

  const documents = await firestore.queryCompletedMatchesCreatedAfter(
    new Date(now() - windowMs).toISOString(),
  );
  if (!Array.isArray(documents)) fail("the completed-matches query returned an unreadable page");

  const seen = new Set();
  let ingested = 0;
  let skipped = 0;

  for (const document of documents) {
    const matchId = matchIdOf(document);
    if (matchId === null) {
      skipped += 1;
      log({ event: "match_poll_skip", reason: "invalid-match" });
      continue;
    }
    if (seen.has(matchId)) continue;
    seen.add(matchId);

    try {
      const match = matchFieldsOf(document);
      const archiveDocuments = await firestore.listCollection(
        `matches/${matchId}/${ARCHIVES_COLLECTION}`,
        MAX_ARCHIVES + 1,
      );
      const archives = archivesOf(archiveDocuments);
      const season = seasonOf(await firestore.readDoc(SEASON_DOCUMENT));

      const stub = matchNamespace.get(
        matchNamespace.idFromName(`match:${matchId}`),
      );
      const response = await stub.fetch(`${MATCH_DO_ORIGIN}${INGEST_MATCH_PATH}`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        // No uid: the service credential is already verified and the core
        // re-validates every field. The payload is converged history only.
        body: JSON.stringify({ data: { matchId, match, archives, season } }),
      });
      if (!response || response.ok !== true) {
        fail(`the match object rejected the ingest (${response?.status ?? "unknown"})`);
      }

      let result;
      try {
        result = await response.json();
      } catch {
        fail("the match object returned an unreadable response");
      }
      if (!result || result.ok !== true) {
        fail(`the match object rejected the ingest (${result?.error?.code ?? "unknown"})`);
      }
      ingested += 1;
    } catch (error) {
      // A DO rejection is a genuine run failure and must propagate; only the
      // per-match skip reason codes are absorbed here.
      if (error?.reason) {
        skipped += 1;
        log({ event: "match_poll_skip", reason: error.reason });
        continue;
      }
      throw error;
    }
  }

  const summary = { matches: seen.size, ingested, skipped };
  log({ event: "match_poll", ...summary });
  return { ok: true, ...summary };
}
