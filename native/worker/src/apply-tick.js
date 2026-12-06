// D6 apply leg: the Worker-side tick that moves committed folds into Firestore
// account state (`players/{uid}`). It is the privileged counterpart of the
// seed leg; no settlement logic is re-run here and no read-before-write is
// performed — every value in a profileUpdate row is ABSOLUTE.
//
// The page is the one already implemented in export-leg.js: profileUpdate only,
// oldest-first, bounded (100). This module deliberately does not re-filter,
// re-sort or re-parse it.
//
// Hard invariants:
//   - Merge by uid IN PAGE ORDER: a later event's value wins for a field it
//     carries; fields carried only by an earlier event are preserved.
//   - One PATCH per uid, then ONE ackAppliedEvents call with exactly the event
//     keys of this page, and only after EVERY PATCH succeeded.
//   - No PATCH failure, export failure or validation failure is swallowed: an
//     exception means ZERO ack, so the unapplied rows are exported next tick.
//   - With no credential/Firestore facade there is no outbound call at all.
//   - Logs are counts only — no uid, field name, value, token or path.

import { PROFILE_UPDATE_KIND } from "./export-leg.js";
import { FOLDED_FIELDS } from "./firestore-rest.js";

const FOLDED_FIELD_SET = new Set(FOLDED_FIELDS);

function fail(reason) {
  throw new Error(`applyTick: ${reason}.`);
}

function validateEvent(event) {
  if (!event || typeof event !== "object" || Array.isArray(event)) {
    fail("an export page entry is malformed");
  }
  if (
    typeof event.eventKey !== "string" ||
    event.eventKey.length === 0 ||
    event.eventKey.length > 512
  ) {
    fail("an event key is unusable");
  }
  if (
    typeof event.uid !== "string" ||
    event.uid.trim().length === 0 ||
    event.uid.length > 128
  ) {
    fail("a roster uid is unusable");
  }
  if (event.kind !== PROFILE_UPDATE_KIND) {
    fail("a non-profile row reached the apply leg");
  }
  if (
    !event.fields ||
    typeof event.fields !== "object" ||
    Array.isArray(event.fields)
  ) {
    fail("an event has no plain field map");
  }
  for (const field of Object.keys(event.fields)) {
    if (!FOLDED_FIELD_SET.has(field)) {
      fail("an event carries a field outside the folded contract");
    }
  }
}

/**
 * Runs one apply-leg tick over the injected seams.
 *
 * `firestore` must be a live `createFirestoreRest(...)` facade (or a fake with
 * the same `patchFields(path, fields, mask)` shape). The caller passes null
 * when the service-account Secret is absent; this function then fails closed
 * before touching D1 or the network.
 */
export async function runApplyTick({
  firestore,
  exportPendingEvents,
  ackAppliedEvents,
  log = () => {},
} = {}) {
  if (!firestore || typeof firestore.patchFields !== "function") {
    fail("the privileged Firestore facade is not available");
  }
  if (
    typeof exportPendingEvents !== "function" ||
    typeof ackAppliedEvents !== "function"
  ) {
    fail("the export/ack seams are not available");
  }

  const page = await exportPendingEvents();
  if (!page || page.ok !== true || !Array.isArray(page.events)) {
    fail("the export page is unreadable");
  }

  const events = page.events;
  if (events.length === 0) {
    // A replay with nothing pending is a quiet success. The zero-key ack is a
    // local no-op in ackAppliedEvents (no D1 statement is issued).
    const ack = await ackAppliedEvents({ eventKeys: [] });
    const summary = {
      ok: true,
      events: 0,
      players: 0,
      acked: Number(ack?.acked) || 0,
      hasMore: page.hasMore === true,
    };
    log({ event: "apply_tick", ...summary });
    return summary;
  }

  // Page order is the verdict order. Map insertion order is the first time a
  // uid appears, which keeps the PATCH order deterministic and replayable.
  const mergedByUid = new Map();
  const eventKeys = [];
  for (const event of events) {
    validateEvent(event);
    eventKeys.push(event.eventKey);
    const merged = mergedByUid.get(event.uid) ?? {};
    for (const [field, value] of Object.entries(event.fields)) {
      merged[field] = value;
    }
    mergedByUid.set(event.uid, merged);
  }

  let players = 0;
  for (const [uid, fields] of mergedByUid) {
    const mask = Object.keys(fields);
    // patchFields re-validates the mask against FOLDED_FIELDS; the double pin
    // is deliberate — this is the only path that can write rp/tier.
    await firestore.patchFields(`players/${uid}`, fields, mask);
    players += 1;
  }

  // Reached only after EVERY PATCH succeeded. Exactly once, exactly this page.
  const ack = await ackAppliedEvents({ eventKeys });
  const summary = {
    ok: true,
    events: events.length,
    players,
    acked: Number(ack?.acked) || 0,
    hasMore: page.hasMore === true,
  };
  log({ event: "apply_tick", ...summary });
  return summary;
}
