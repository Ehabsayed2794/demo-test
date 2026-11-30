// Structured logging for the Worker and the Match Durable Object — one JSON
// object per line on stdout.
//
// HARD GUARANTEE (owner checklist items 10 + 16; owner ruling 3 of 2026-11-09):
// an emitted record carries only allow-listed operational fields — the event
// name, a callable name, an HTTP status, a duration in milliseconds, a matchId,
// counts, event kinds and error codes. It NEVER carries a uid, a bearer/ID
// token, an email, a phone number, a payload, a request body or any raw
// document data.
//
// Enforcement is structural, not by convention:
//   - `safeLogRecord` builds the record from FIELD_VALIDATORS; any key not on
//     the allow-list is dropped before serialization, so a future call site
//     cannot leak a value even if it passes one by mistake;
//   - every allowed string field is shape-checked AND scanned for email /
//     phone / JWT shapes; `name` is pinned to the manifest's callable set and
//     `code` to SCREAMING_SNAKE error codes, so a uid or PII cannot ride in
//     through an allowed key;
//   - numbers are finite, bounded integers — never free-form values;
//   - `console.log` below is the ONLY console call under src/ (pinned by
//     test/logging.test.mjs).
//
// The drain/alarm emitters at the bottom are the sole logging surface for the
// MatchDO alarm; they intentionally accept only a count, never a row, a uid,
// a payload or an error object. A D1 failure is logged as an attempt number —
// the raw error is never echoed (it may embed a uid or document data).

import { isValidMatchId } from "./callable.js";
import { CALLABLES } from "./manifest.js";

const EVENT_NAME = /^[A-Za-z][A-Za-z0-9_]{0,63}$/;
const IDENTIFIER = /^[A-Za-z][A-Za-z0-9_.:-]{0,63}$/;
const ERROR_CODE = /^[A-Z][A-Z0-9_]{0,63}$/;
const EMAIL_LIKE = /[^\s@]+@[^\s@]+\.[^\s@]+/;
const JWT_LIKE = /\beyJ[A-Za-z0-9_-]{8,}/;

const MAX_COUNT = 1_000_000_000;
const MAX_DURATION_MS = 86_400_000;
const MAX_KINDS = 8;

function isCount(value) {
  return Number.isSafeInteger(value) && value >= 0 && value <= MAX_COUNT;
}

function isHttpStatus(value) {
  return Number.isInteger(value) && value >= 100 && value <= 599;
}

function isDurationMs(value) {
  return Number.isInteger(value) && value >= 0 && value <= MAX_DURATION_MS;
}

/** Whole-string phone shape: optional +, 10–15 digits, common separators only. */
function looksLikePhone(value) {
  const compact = value.trim();
  if (!/^\+?[0-9][0-9\s().-]{5,}[0-9]$/.test(compact)) {
    return false;
  }
  const digits = compact.replace(/[^0-9]/g, "").length;
  return digits >= 10 && digits <= 15;
}

function containsSensitiveValue(value) {
  return EMAIL_LIKE.test(value) || JWT_LIKE.test(value) || looksLikePhone(value);
}

function isSafeIdentifier(value) {
  return (
    typeof value === "string" &&
    IDENTIFIER.test(value) &&
    !containsSensitiveValue(value)
  );
}

/** The callable name is never caller text: it must be one of the manifest names. */
function isCallableName(value) {
  return (
    typeof value === "string" &&
    CALLABLES.includes(value) &&
    !containsSensitiveValue(value)
  );
}

/** Error codes are the worker's canonical SCREAMING_SNAKE codes only. */
function isErrorCode(value) {
  return (
    typeof value === "string" &&
    ERROR_CODE.test(value) &&
    !containsSensitiveValue(value)
  );
}

function isSafeMatchId(value) {
  return isValidMatchId(value) && !containsSensitiveValue(value);
}

function isKindList(value) {
  return (
    Array.isArray(value) &&
    value.length > 0 &&
    value.length <= MAX_KINDS &&
    value.every(isSafeIdentifier)
  );
}

/**
 * The complete allow-list. A key absent here can never reach stdout.
 * Keep this set deliberately small: matchId, counts, kinds, error codes and
 * the fixed callable telemetry (name/status/ms) already emitted before this
 * guarantee existed.
 */
const FIELD_VALIDATORS = Object.freeze({
  matchId: isSafeMatchId,
  name: isCallableName,
  status: isHttpStatus,
  ms: isDurationMs,
  kind: isSafeIdentifier,
  kinds: isKindList,
  code: isErrorCode,
  attempts: isCount,
  undrained_rows: isCount,
  ranked_events_drained: isCount,
});

/** Every key the surface accepts (exported for tests and documentation). */
export const SAFE_LOG_FIELDS = Object.freeze(Object.keys(FIELD_VALIDATORS));

/**
 * Documented for reviewers and pinned by tests. None of these is on the
 * allow-list, so all are dropped structurally — this array does not drive the
 * filtering, it only names the classes of data the guarantee is about.
 */
export const FORBIDDEN_LOG_FIELDS = Object.freeze([
  "uid",
  "playerId",
  "player_id",
  "email",
  "phone",
  "token",
  "idToken",
  "refreshToken",
  "authorization",
  "bearer",
  "payload",
  "body",
  "data",
  "details",
  "document",
  "doc",
  "profile",
  "player",
  "secret",
  "password",
  "error",
  "message",
  "stack",
  "raw",
  "request",
  "match_id",
]);

/**
 * Build the exact record that would be emitted. Pure: no I/O, no console.
 * Unknown/invalid fields are dropped, never coerced.
 */
export function safeLogRecord(event, fields = {}) {
  const record = {
    event: typeof event === "string" && EVENT_NAME.test(event) ? event : "invalid_event",
  };
  if (fields === null || typeof fields !== "object" || Array.isArray(fields)) {
    return record;
  }
  for (const [key, isValid] of Object.entries(FIELD_VALIDATORS)) {
    if (!Object.hasOwn(fields, key)) {
      continue;
    }
    let value;
    try {
      value = fields[key];
    } catch {
      continue;
    }
    if (!isValid(value)) {
      continue;
    }
    record[key] = Array.isArray(value) ? Object.freeze([...value]) : value;
  }
  return record;
}

/** The single emitter. Every log line in src/ goes through here. */
export function logEvent(event, fields = {}) {
  console.log(JSON.stringify(safeLogRecord(event, fields)));
}

// ── MatchDO alarm emitters ────────────────────────────────────────────────
// These are the only logging calls MatchDO.alarm makes. They take a count so
// no row, uid, payload or error object can ever be handed to the logger.

/** No D1 binding yet: rows remain staged; report how many. */
export function logDrainUnbound(undrainedRows) {
  logEvent("S62_D1_UNBOUND", { undrained_rows: undrainedRows });
}

/** A confirmed-good drain: report how many ledger events were written. */
export function logDrainSucceeded(rankedEventsDrained) {
  logEvent("S62_D1_DRAIN", { ranked_events_drained: rankedEventsDrained });
}

/** A failed drain: report the attempt number only — never the error text. */
export function logDrainFailed(attempts) {
  logEvent("S62_D1_DRAIN_FAILED", { attempts });
}
