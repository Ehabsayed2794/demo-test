package com.estemshan.functions

import com.estemshan.functions.applyleg.ApplyFirestoreDb
import com.estemshan.functions.applyleg.getFirestore as applyFirestore
import kotlinx.coroutines.await

/**
 * The real adapters behind the apply-leg seams. Only the exported scheduled
 * entry point constructs these; every unit test injects fakes and never
 * touches Admin, the network or an environment variable.
 */

/**
 * The Worker client for `/call/exportEvents` + `/call/ackEvents`: exactly two
 * JSON POSTs, no other I/O.
 *
 * Both are D6 service routes, not Firebase callables: the payload is the body
 * itself (no `{ data }` wrapper) and the bearer is a service-account ID token.
 * The Worker wraps every success as `{ result: ... }`; a malformed success is
 * a failure here, never a silently-empty page or a silent ack.
 */
class WorkerApplyTransport(private val post: SeedJsonPost) : ExportLegTransport {

  override suspend fun export(url: String, token: String): ExportPage {
    val result = resultOf(
      post(url, emptyMap<String, Any?>(), bearer(token)),
      "export",
    )
    if (result["ok"] != true) throw ApplyFailure("export-rejected")
    val rawEvents = result["events"] as? List<*>
      ?: throw ApplyFailure("export-events-missing")
    val events = rawEvents.map { toExportedEvent(it) }
    // Absent is treated as "no more": hasMore only decides whether the next
    // tick is expected to have work, never whether this page is applied.
    val hasMore = result["hasMore"] as? Boolean ?: false
    return ExportPage(events, hasMore)
  }

  override suspend fun ack(url: String, token: String, eventKeys: List<String>): Int {
    val result = resultOf(
      post(url, mapOf("eventKeys" to eventKeys), bearer(token)),
      "ack",
    )
    if (result["ok"] != true) throw ApplyFailure("ack-rejected")
    val acked = intOf(result["acked"]) ?: throw ApplyFailure("ack-count-invalid")
    if (acked < 0) throw ApplyFailure("ack-count-invalid")
    return acked
  }

  private fun bearer(token: String): Map<String, String> =
    mapOf("authorization" to "Bearer $token")
}

/**
 * Field-level Admin write, one atomic batch per page.
 *
 * `WriteBatch.update` (never `set`) is the design's "untracked-document-safe"
 * requirement: only the folded fields are written; `displayName`, rank,
 * room/match pointers and every other field survive untouched. A batch is
 * atomic, so a failed commit writes nothing and the orchestrator acks nothing.
 */
class AdminProfileFieldApplier(
  private val db: ApplyFirestoreDb,
) : ProfileFieldApplier {

  constructor() : this(defaultApplyFirestore())

  override suspend fun applyAll(updates: List<ProfileFieldUpdate>) {
    if (updates.isEmpty()) return
    val batch = db.batch()
    for (update in updates) {
      batch.update(db.collection("players").doc(update.uid), toPlain(update.fields))
    }
    batch.commit().await()
  }
}

private fun defaultApplyFirestore(): ApplyFirestoreDb {
  ensureDefaultAdminApp()
  return applyFirestore()
}

// ── parsing ──────────────────────────────────────────────────────────────

private fun resultOf(envelope: Map<String, Any?>, leg: String): Map<String, Any?> =
  envelope["result"] as? Map<String, Any?>
    ?: throw ApplyFailure("$leg-response-not-object")

/**
 * Re-validates one exported event before anything is written. The Worker
 * already fails closed on a corrupt ledger row; this is the second gate at
 * the write boundary, and it names only a fixed reason code.
 */
private fun toExportedEvent(raw: Any?): ExportedProfileEvent {
  val event = raw as? Map<String, Any?>
    ?: throw ApplyFailure("event-not-object")

  val eventKey = (event["eventKey"] as? String)
    ?.takeIf { it.isNotBlank() && it.length <= 512 }
    ?: throw ApplyFailure("event-key")
  if (event["kind"] != PROFILE_UPDATE_KIND) throw ApplyFailure("event-kind")
  val matchId = (event["matchId"] as? String)
    ?.takeIf { it.isNotBlank() }
    ?: throw ApplyFailure("match-id")
  val uid = (event["uid"] as? String)
    ?.takeIf { it.isNotBlank() && it.length <= 128 }
    ?: throw ApplyFailure("uid")
  val version = intOf(event["version"]) ?: throw ApplyFailure("version")
  val settledAt = when (val value = event["settledAt"]) {
    null -> null
    else -> longOf(value) ?: throw ApplyFailure("settled-at")
  }
  val fields = event["fields"] as? Map<String, Any?>
    ?: throw ApplyFailure("fields")

  return ExportedProfileEvent(
    eventKey = eventKey,
    matchId = matchId,
    uid = uid,
    version = version,
    settledAt = settledAt,
    fields = fields,
  )
}

/** A JSON number is a Double at runtime; only an exact Int is accepted. */
private fun intOf(value: Any?): Int? {
  val number = value as? Number ?: return null
  val asDouble = number.toDouble()
  if (!asDouble.isFinite()) return null
  val asInt = asDouble.toInt()
  return if (asInt.toDouble() == asDouble) asInt else null
}

/** A JSON number is a Double at runtime; only an exact Long is accepted. */
private fun longOf(value: Any?): Long? {
  val number = value as? Number ?: return null
  val asDouble = number.toDouble()
  if (!asDouble.isFinite()) return null
  val asLong = asDouble.toLong()
  return if (asLong.toDouble() == asDouble) asLong else null
}
