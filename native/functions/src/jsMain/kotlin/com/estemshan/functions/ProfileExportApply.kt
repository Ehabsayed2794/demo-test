package com.estemshan.functions

/**
 * Firebase-side apply leg for D6 (Stage0_O06_Export_Leg_Design.md, ruling 5 of
 * 2026-12-01, service identity follow-up 2026-12-02).
 *
 * The DO settles a match and drains absolute folded `profileUpdate` rows into
 * D1 `ranked_events`. This leg is the only writer that carries those values
 * back into the account system of record: it POSTs `/call/exportEvents` with a
 * Firebase ID token for the dedicated service account, applies each returned
 * event to `players/{uid}` with field-level Firestore `update()` semantics,
 * then POSTs `/call/ackEvents` for exactly the keys it applied. The Worker's
 * ack stamps `applied_at`; nothing here reads or writes D1.
 *
 * Boundaries, deliberately:
 *  - NO computation. Every value is already absolute and folded, so
 *    re-applying a row is idempotent and a crash between the Firestore write
 *    and the ack loses nothing: the un-acked rows are re-exported next tick.
 *  - NO `rankedLedger` row. The export route returns only `profileUpdate`
 *    rows, and this leg refuses any other kind instead of applying audit state.
 *  - NO full-document write. `update()` never removes `displayName`, rank,
 *    room/match pointers or any field outside the folded map.
 *  - NO static shared secret. The bearer is the service account's Firebase ID
 *    token; the Worker verifies it with its existing RS256/JWKS verifier and
 *    pins the verified subject to its allow-list.
 */

/** The Worker routes, fixed by `native/worker/src/service-routes.js`. */
internal const val EXPORT_EVENTS_PATH = "/call/exportEvents"
internal const val ACK_EVENTS_PATH = "/call/ackEvents"

/** The only export kind this leg may apply; `rankedLedger` is audit state. */
internal const val PROFILE_UPDATE_KIND = "profileUpdate"

/** One exported `profileUpdate`, in the shape `/call/exportEvents` returns. */
data class ExportedProfileEvent(
  val eventKey: String,
  val matchId: String,
  val uid: String,
  val version: Int,
  val settledAt: Long?,
  val fields: Map<String, Any?>,
)

/** One bounded, oldest-first export page. */
data class ExportPage(val events: List<ExportedProfileEvent>, val hasMore: Boolean)

/** One field-level write: only [fields] on `players/{uid}` may change. */
data class ProfileFieldUpdate(val uid: String, val fields: Map<String, Any?>)

/** Counts only; no uid, event key, field value or token is ever reported. */
data class ApplyReport(
  val exported: Int,
  val applied: Int,
  val acked: Int,
  val hasMore: Boolean,
)

/**
 * A retriable apply-leg failure. [reason] is a fixed, non-sensitive token, so
 * it is safe to log and never echoes a uid, payload, token or response body.
 */
class ApplyFailure(val reason: String) : Throwable("D6 apply failed: $reason")

/** The Firestore write seam: one atomic, field-level batch per page. */
interface ProfileFieldApplier {
  suspend fun applyAll(updates: List<ProfileFieldUpdate>)
}

/** The two Worker hops, injected so tests never open a socket. */
interface ExportLegTransport {
  suspend fun export(url: String, token: String): ExportPage
  suspend fun ack(url: String, token: String, eventKeys: List<String>): Int
}

/**
 * Collapses a page into one field-level update per uid.
 *
 * The page is oldest-first, so a later event wins on a shared field while a
 * field only an earlier event carried is preserved (each event is an absolute
 * pre-image, not a delta). One update per document also keeps the Firestore
 * batch free of two writes to the same document, and the ack still names EVERY
 * exported key: an earlier pre-image is superseded by the merged values, never
 * silently dropped.
 */
fun mergedProfileUpdates(events: List<ExportedProfileEvent>): List<ProfileFieldUpdate> {
  val order = mutableListOf<String>()
  val merged = LinkedHashMap<String, LinkedHashMap<String, Any?>>()
  for (event in events) {
    val fields = merged[event.uid]
    if (fields == null) {
      order += event.uid
      merged[event.uid] = LinkedHashMap(event.fields)
    } else {
      fields.putAll(event.fields)
    }
  }
  return order.mapNotNull { uid ->
    val fields = merged.getValue(uid)
    if (fields.isEmpty()) null else ProfileFieldUpdate(uid, fields)
  }
}

/**
 * One apply-leg tick: mint one token, export one bounded page, apply it, ack
 * exactly the applied keys.
 *
 * Failure ordering is the guarantee:
 *  - export fails or is malformed -> nothing is applied, nothing is acked;
 *  - the Firestore batch fails      -> nothing is acked, the page is re-tried;
 *  - the ack fails                 -> the page is re-applied next tick, which
 *    is harmless because every value is absolute.
 *
 * An empty page performs no write and, deliberately, no ack call.
 */
suspend fun applyExportedProfiles(
  workerUrl: String,
  tokens: ServiceTokenSource,
  transport: ExportLegTransport,
  applier: ProfileFieldApplier,
): ApplyReport {
  val base = workerUrl.trimEnd('/')
  if (base.isBlank()) throw ApplyFailure("worker-url-missing")

  val token = tokens.idToken()
  if (token.isBlank()) throw ApplyFailure("id-token-missing")

  val page = transport.export(base + EXPORT_EVENTS_PATH, token)
  if (page.events.isEmpty()) {
    return ApplyReport(exported = 0, applied = 0, acked = 0, hasMore = page.hasMore)
  }

  val updates = mergedProfileUpdates(page.events)
  if (updates.isNotEmpty()) applier.applyAll(updates)

  val acked = transport.ack(base + ACK_EVENTS_PATH, token, page.events.map { it.eventKey })
  return ApplyReport(
    exported = page.events.size,
    applied = page.events.size,
    acked = acked,
    hasMore = page.hasMore,
  )
}
