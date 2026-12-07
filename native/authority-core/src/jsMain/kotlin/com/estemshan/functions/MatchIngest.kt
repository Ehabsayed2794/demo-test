package com.estemshan.functions

/**
 * Production ingestion seam for the Worker's match poll (`/rpc/ingestMatch`).
 *
 * The Worker reads the converged match document, its `roundArchive` children
 * and `seasons/current` with its service credential and passes the decoded
 * plain maps here. This seam is the single validation point: nothing is
 * trusted because a caller reached the DO, and nothing is written until every
 * input has been parsed by the SAME parsers settlement uses
 * ([Settlement.parseMatch] / [Settlement.parseArchive], plus
 * [parseLazyResetSeason]). A corrupt row throws [AuthorityError] before any
 * SQL write, so the next overlapping poll can retry it.
 *
 * Storage is DO-owned SQLite only: [DO_SCHEMA]'s `match_state`,
 * `round_archive` and `season_state` are upserted by primary key, so a replay
 * of the same window is harmless. Profile pre-images are never invented here:
 * when the envelope carries them they go through the existing
 * [seedProfilesIntoStore] seam (which alone decides who is human and skips
 * bots); the normal path relies on the seed poll that runs immediately before
 * this one in `runScheduled`.
 *
 * There is deliberately NO `suspend`, no `await` and no fetch in this file.
 * The whole parse/validate/upsert stretch is synchronous, so it runs in one
 * uninterrupted DO SQL transaction-like stretch. No Firestore write and no
 * client-supplied score is ever treated as authoritative: the claimed scores
 * in the converged document are stored as claimed history, and settlement
 * re-runs the engine before writing a result.
 *
 * The one hard refusal: an existing `settlement_claim` means the match is
 * already settled. This seam then returns a read-only replay result and does
 * NOT overwrite `match_state` (whose final scores may have been corrected by
 * settlement) or any other row.
 */

/** Bounded archive read/ingest, matching the Worker's `MAX_ARCHIVES`. */
internal const val MATCH_INGEST_ARCHIVE_LIMIT = 100

// ── local SQL helpers (the adapter's equivalents are private to DoStorage) ─

private fun bind(value: Any?): Any? = when (value) {
  // A Kotlin Long is a heap object on JS; SQLite needs a plain number.
  is Long -> value.toDouble()
  else -> value
}

private fun call(sql: dynamic, query: String, bindings: Array<out Any?>): dynamic {
  val params = arrayOfNulls<Any?>(bindings.size + 1)
  params[0] = query
  for (i in bindings.indices) params[i + 1] = bind(bindings[i])
  val result: dynamic = js("sql.exec.apply(sql, params)")
  return result
}

private fun exec(sql: dynamic, query: String, vararg bindings: Any?) {
  try {
    call(sql, query, bindings)
  } catch (e: dynamic) {
    throw AuthorityError("internal", "The match store rejected the operation.")
  }
}

private fun rows(sql: dynamic, query: String, vararg bindings: Any?): List<Map<String, Any?>> {
  val array = try {
    call(sql, query, bindings).toArray() as Array<dynamic>
  } catch (e: dynamic) {
    throw AuthorityError("internal", "The match store rejected the operation.")
  }
  return array.map { row ->
    if (row == null) {
      throw AuthorityError("internal", "The match store returned a malformed row.")
    }
    val entries = js("Object.entries(row)") as Array<Array<dynamic>>
    val out = LinkedHashMap<String, Any?>(entries.size)
    for (entry in entries) {
      out[entry[0] as String] = entry[1]
    }
    out
  }
}

private fun hasClaim(sql: dynamic, matchId: String): Boolean =
  rows(
    sql,
    "SELECT 1 AS present FROM settlement_claim WHERE match_id = ?",
    matchId,
  ).isNotEmpty()

private fun nowMillis(): Long = (js("Date.now()") as Double).toLong()

/** Mirrors `native/worker/src/callable.js`'s `isValidMatchId`. */
private fun workerMatchIdOk(value: Any?): Boolean =
  value is String && value.length in 1..128 &&
    value.all { it.code in 0x21..0x7e && it != '/' && it != '\\' }

private fun mapOfFields(value: Any?, what: String): Map<String, Any?> {
  @Suppress("UNCHECKED_CAST")
  val map = (dynamicToKotlin(value) as? Map<*, *>)?.let { raw ->
    val out = LinkedHashMap<String, Any?>(raw.size)
    for ((key, child) in raw) {
      if (key !is String) break
      out[key] = child
    }
    if (out.size == raw.size) out else null
  } ?: throw AuthorityError(
    "invalid-argument",
    "ingestMatch: $what must be an object.",
  )
  return map
}

/**
 * Validates and upserts one converged match snapshot. Called by
 * `WorkerApi.ingestMatch` with `ctx.storage.sql` (or a `node:sqlite` shim).
 *
 * Returns counts only — no matchId, uid, document value or error text is
 * echoed in an error message or a log line.
 */
fun ingestMatchIntoStore(sql: dynamic, data: Any?): Map<String, Any?> {
  if (sql == null) {
    throw AuthorityError(
      "unimplemented",
      "The Cloudflare storage layer is not wired in this build; the ingest fails closed.",
    )
  }

  val envelope = mapOfFields(data, "the payload")
  val matchId = envelope["matchId"]
  if (!workerMatchIdOk(matchId)) {
    throw AuthorityError("invalid-argument", "ingestMatch: matchId is required.")
  }
  @Suppress("UNCHECKED_CAST")
  val id = matchId as String

  // A settled match is read-only from here on. The check precedes the writes
  // AND the input parsing: after settlement the Firestore document may carry
  // a newer version or a correction, and neither may replace committed state.
  if (hasClaim(sql, id)) {
    return linkedMapOf(
      "ok" to true,
      "ingested" to false,
      "alreadySettled" to true,
      "archives" to 0,
      "profiles" to 0,
    )
  }

  val matchFields = mapOfFields(envelope["match"], "match")
  val parsed = Settlement.parseMatch(id, matchFields)
    ?: throw AuthorityError(
      "failed-precondition",
      "ingestMatch: match is not a converged match document.",
    )
  if (parsed.status != "complete") {
    throw AuthorityError("failed-precondition", "ingestMatch: match is not complete.")
  }

  @Suppress("UNCHECKED_CAST")
  val archiveEntries = envelope["archives"] as? List<*>
    ?: throw AuthorityError("invalid-argument", "ingestMatch: archives must be an array.")
  if (archiveEntries.isEmpty() || archiveEntries.size > MATCH_INGEST_ARCHIVE_LIMIT) {
    throw AuthorityError("failed-precondition", "ingestMatch: archives are absent or out of bounds.")
  }
  val archives = LinkedHashMap<String, Map<String, Any?>>(archiveEntries.size)
  for (entry in archiveEntries) {
    @Suppress("UNCHECKED_CAST")
    val item = entry as? Map<*, *>
      ?: throw AuthorityError("invalid-argument", "ingestMatch: an archive entry is malformed.")
    val docId = item["docId"] as? String
    val round = docId?.toIntOrNull()
    if (round == null || round < 1) {
      throw AuthorityError("invalid-argument", "ingestMatch: an archive has no usable round id.")
    }
    @Suppress("UNCHECKED_CAST")
    val fields = item["fields"] as? Map<String, Any?>
      ?: throw AuthorityError("invalid-argument", "ingestMatch: an archive has no fields.")
    if (Settlement.parseArchive(docId, fields) == null) {
      throw AuthorityError("failed-precondition", "ingestMatch: a roundArchive document is corrupt.")
    }
    if (archives.containsKey(docId)) {
      throw AuthorityError("invalid-argument", "ingestMatch: duplicate archive round.")
    }
    archives[docId] = fields
  }

  val season = mapOfFields(envelope["season"], "season")
  // Throws on a missing/unknown seasonId, an unknown status or a RUNNING
  // season without a target — the same gate settlement's adapter uses.
  parseLazyResetSeason(exists = true, data = season)

  @Suppress("UNCHECKED_CAST")
  val players = when (val raw = envelope["players"]) {
    null -> emptyList()
    is List<*> -> raw as List<Any?>
    else -> throw AuthorityError("invalid-argument", "ingestMatch: players must be an array.")
  }
  // Pre-gate the profile pre-images so a bad entry fails BEFORE any SQL write.
  // The authoritative roster/human-vs-bot decision still belongs to
  // seedProfilesIntoStore, which performs the write below.
  for (entry in players) {
    val player = entry as? Map<*, *>
      ?: throw AuthorityError("invalid-argument", "ingestMatch: a player entry is malformed.")
    val uid = player["uid"] as? String
    if (uid.isNullOrBlank() || uid.length > 128) {
      throw AuthorityError("invalid-argument", "ingestMatch: a player entry has no usable uid.")
    }
    if (player["data"] !is Map<*, *>) {
      throw AuthorityError("invalid-argument", "ingestMatch: a player entry has no profile data.")
    }
  }

  // ── the synchronous DO SQL stretch: validation is complete, so every
  // statement below commits together under the DO's implicit transaction.
  val timestamp = nowMillis()
  val version = (matchFields["version"] as? Number)?.toLong() ?: 0L
  exec(
    sql,
    "INSERT INTO match_state (match_id, version, data, created_at, updated_at) " +
      "VALUES (?, ?, ?, ?, ?) " +
      "ON CONFLICT(match_id) DO UPDATE SET version = excluded.version, " +
      "data = excluded.data, updated_at = excluded.updated_at",
    id, version, toJson(matchFields), timestamp, timestamp,
  )
  for ((docId, fields) in archives) {
    exec(
      sql,
      "INSERT INTO round_archive (match_id, round, data) VALUES (?, ?, ?) " +
        "ON CONFLICT(match_id, round) DO UPDATE SET data = excluded.data",
      id, docId.toInt().toLong(), toJson(fields),
    )
  }
  exec(
    sql,
    "INSERT INTO season_state (id, data) VALUES ('current', ?) " +
      "ON CONFLICT(id) DO UPDATE SET data = excluded.data",
    toJson(season),
  )

  // Reuse the seed seam's own roster/human-bot rules rather than duplicating
  // them. With no profile pre-images in the envelope this is a cheap no-op;
  // the seed poll that ran before this poll owns the DO's profile snapshots.
  val seedResult = seedProfilesIntoStore(
    sql,
    linkedMapOf("matchId" to id, "players" to players),
  )
  val seeded = (seedResult["seeded"] as? Number)?.toInt() ?: 0

  return linkedMapOf(
    "ok" to true,
    "ingested" to true,
    "archives" to archives.size,
    "profiles" to seeded,
  )
}
