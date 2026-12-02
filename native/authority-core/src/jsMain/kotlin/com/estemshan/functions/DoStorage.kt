package com.estemshan.functions

import com.estemshan.engine.Card

/**
 * The Durable Object storage adapter (O-06).
 *
 * The same ports the Firebase adapter implements, over `ctx.storage.sql`
 * instead of the Admin SDK. **Every call is synchronous by construction** —
 * `sql.exec` is synchronous and this file contains no `await`, so a whole
 * settle/timeout sequence executes as one uninterrupted stretch (reads →
 * writes) and is atomic by the DO's implicit-transaction semantics (design
 * note D1). Cursors are drained inline; an `await` appearing here is a
 * merge-blocker.
 *
 * Rows store the exact Firestore-shaped plain maps the core parses, as JSON
 * text. The match document is read and rewritten wholesale on every write;
 * `biddingLog` / `cardLog` arrays are extended in place for the core's
 * ArrayUnionSentinel writes. `match_state.version` and the JSON blob are
 * always updated in ONE statement.
 *
 * Throws [AuthorityError] on every store failure — the exports layer maps
 * it like every other authority failure; raw SQLite messages never reach
 * a client.
 */

// ── SQL helpers ────────────────────────────────────────────────────────

private fun nowMillis(): Long = (js("Date.now()") as Double).toLong()

private fun bind(v: Any?): Any? = when (v) {
  // Kotlin Long becomes a heap object on JS ({low_1, high_1}); its raw
  // bytes would never compare equal in SQLite. Bind as a plain number.
  is Long -> v.toDouble()
  else -> v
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
  return array.map { row -> rowToMap(row) }
}

/**
 * node:sqlite hands back rows with a NULL prototype — the isPlainObject
 * gate in dynamicToKotlin rejects them, and would pass them through as
 * opaque dynamic objects. Rows from this store contain only JSON text and
 * integers, so convert them field-by-field instead.
 */
private fun rowToMap(row: dynamic): Map<String, Any?> {
  if (row == null) throw AuthorityError("internal", "The match store returned a malformed row.")
  val entries = js("Object.entries(row)") as Array<Array<dynamic>>
  val out = LinkedHashMap<String, Any?>(entries.size)
  for (entry in entries) {
    val key = entry[0] as String
    out[key] = when (val v = entry[1]) {
      null, is String, is Boolean, is Number -> v
      else -> dynamicToKotlin(v)
    }
  }
  return out
}

private fun one(sql: dynamic, query: String, vararg bindings: Any?): Map<String, Any?>? {
  val found = rows(sql, query, *bindings)
  if (found.size > 1) {
    throw AuthorityError("internal", "The match store returned ambiguous rows.")
  }
  return found.firstOrNull()
}

// ── JSON helpers ───────────────────────────────────────────────────────

internal fun toJsonNative(value: Any?): Any? = when (value) {
  null, is String, is Boolean -> value
  is Long -> value.toDouble()
  is Number -> value
  is Map<*, *> -> {
    val out: dynamic = js("{}")
    for ((k, v) in value) {
      out[k as String] = toJsonNative(v)
    }
    out
  }
  is List<*> -> value.map { toJsonNative(it) }.toTypedArray()
  is Array<*> -> value.map { toJsonNative(it) }.toTypedArray()
  else -> value
}

internal fun toJson(value: Any?): String =
  kotlin.js.JSON.stringify(toJsonNative(value))

internal fun parseJson(text: String): Any? =
  dynamicToKotlin(kotlin.js.JSON.parse(text))

// ── match document read/write ──────────────────────────────────────────

private fun readMatchJson(sql: dynamic, matchId: String): Map<String, Any?>? =
  one(sql, "SELECT data FROM match_state WHERE match_id = ?", matchId)?.let { row ->
    parseRowJson(row["data"], "match")
  }

private fun parseRowJson(text: Any?, what: String): Map<String, Any?> {
  val s = text as? String
    ?: throw AuthorityError("failed-precondition", "the stored $what is not JSON text.")
  val parsed = try {
    parseJson(s)
  } catch (e: dynamic) {
    throw AuthorityError("failed-precondition", "the stored $what is corrupt.")
  }
  return parsed as? Map<String, Any?>
    ?: throw AuthorityError("failed-precondition", "the stored $what is not an object.")
}

private fun readMatchWithVersion(
  sql: dynamic,
  matchId: String,
): Pair<Map<String, Any?>, Long>? {
  val row = one(sql, "SELECT data, version FROM match_state WHERE match_id = ?", matchId)
    ?: return null
  val parsed = parseRowJson(row["data"], "match")
  return parsed to ((row["version"] as? Number)?.toLong() ?: 0L)
}

/**
 * Applies the core's partial update map onto the persisted document and
 * returns the merged document. Sentinel semantics resolved here, at the
 * commit boundary:
 * - ServerTimestampSentinel → wall-clock epoch millis;
 * - ArrayUnionSentinel → the named JSON array is EXTENDED in place;
 * - everything else → wholesale replacement of the field (mirrors the
 *   Firestore `update` behaviour the logic was written against).
 */
private fun applyMatchUpdates(
  sql: dynamic,
  matchId: String,
  updates: Map<String, Any?>,
): Map<String, Any?> {
  val doc = readMatchWithVersion(sql, matchId)?.first
    ?: throw AuthorityError(
      "failed-precondition",
      "match '$matchId' vanished between read and write.",
    )
  val out = LinkedHashMap(doc)
  for ((k, v) in updates) {
    when (v) {
      is ServerTimestampSentinel -> out[k] = nowMillis()
      is ArrayUnionSentinel -> {
        val current = (out[k] as? List<Any?>) ?: emptyList()
        out[k] = current + v.elements
      }
      else -> out[k] = v
    }
  }
  return out
}

/** One statement for the JSON blob and the duplicated version column. */
private fun writeMatchState(
  sql: dynamic,
  matchId: String,
  doc: Map<String, Any?>,
  version: Long,
) {
  exec(
    sql,
    "UPDATE match_state SET data = ?, version = ?, updated_at = ? WHERE match_id = ?",
    toJson(doc), version, nowMillis(), matchId,
  )
}

private fun versionOf(doc: Map<String, Any?>): Long =
  (doc["version"] as? Number)?.toLong() ?: 0L

// ── settlement adapter ─────────────────────────────────────────────────

class DoSettlementDb(private val sql: dynamic) : SettlementDb {

  override suspend fun readMatch(matchId: String): Map<String, Any?>? =
    readMatchJson(sql, matchId)

  override suspend fun readArchives(matchId: String): Map<String, Map<String, Any?>> {
    val out = LinkedHashMap<String, Map<String, Any?>>()
    for (row in rows(
      sql,
      "SELECT round, data FROM round_archive WHERE match_id = ? ORDER BY round",
      matchId,
    )) {
      // A corrupt archive must fail closed: silently dropping it would make a
      // settled round look unplayed and could change the recomputed scores.
      val round = (row["round"] as? Number)?.toInt()
        ?: throw AuthorityError("failed-precondition", "a stored archive round is not a number.")
      out[round.toString()] = parseRowJson(row["data"], "archive")
    }
    return out
  }

  override suspend fun <T> transact(block: suspend (SettlementDb.SettlementTx) -> T): T =
    block(DoSettlementTx(sql))

  // O-06 D3+D7 (Step 3): the audit record is staged in the DO-local
  // match_outbox (one synchronous INSERT, after the claim has committed —
  // never inside transact; the S62 contract forbids failing settlement from
  // the ledger). The DO's alarm() drains outbox rows to D1 ranked_events.
  // A corrupt/absent matchId yields no event_key and mirrors the Admin
  // adapter's silent no-op; a store failure throws AuthorityError, which
  // the core's appendQuietly catches and logs — the audit row can be lost,
  // never the settlement.
  override suspend fun appendLedger(record: Map<String, Any?>) {
    val docId = SettlementLedger.ledgerDocId(record) ?: return
    val resolved = LinkedHashMap(record)
    for ((key, value) in resolved) {
      if (value is ServerTimestampSentinel) resolved[key] = nowMillis()
    }
    val settledBy = (resolved["settledBy"] as? String)?.takeIf { it.isNotBlank() }
      ?: throw AuthorityError(
        "failed-precondition",
        "appendLedger: the audit record carries no settler — refusing to write an unattributable row.",
      )
    // One kind today ('rankedLedger'); CORRECTED/APPLIED/FAILED are told apart
    // by the record's outcomeKind inside the payload, not by a second kind.
    val kind = "rankedLedger"
    val matchId = resolved["matchId"] as String
    // The sentinel was resolved into `resolved` above. Reuse that ONE
    // timestamp for both the staging row and the corrections mirror (and
    // therefore as the window's recency key) — two clocks here would let
    // the two copies disagree about which correction is newer.
    val occurredAt = (resolved["appendedAt"] as? Number)?.toLong() ?: nowMillis()
    val payload = toJson(resolved)
    exec(
      sql,
      "INSERT OR IGNORE INTO match_outbox (event_key, kind, match_id, uid, payload, occurred_at) " +
        "VALUES (?, ?, ?, ?, ?, ?)",
      docId, kind, matchId, settledBy, payload, occurredAt,
    )
    // R25: the DO's own materialised window, written in the same best-effort
    // stretch as the ledger row. INSERT OR IGNORE on the deterministic docId
    // keeps a redelivery from widening the detector's sample. Only CORRECTED
    // rows are mirrored — exactly the Admin path's appendTargets rule.
    if (resolved["outcomeKind"] == SettlementLedger.OUTCOME_CORRECTED) {
      exec(
        sql,
        "INSERT OR IGNORE INTO corrections_window (event_key, match_id, payload, occurred_at) " +
          "VALUES (?, ?, ?, ?)",
        docId, matchId, payload, occurredAt,
      )
    }
  }

  /**
   * R25 (owner ruling 2026-12-01): the bounded, newest-first corrections
   * window over the DO's OWN [corrections_window] table — no D1 call, and
   * therefore nothing asynchronous in the settlement stretch. The Admin
   * adapter reads its corrections-only Firestore collection with an
   * orderBy/limit on the same resolved `appendedAt`; this is that read on
   * the DO path.
   *
   * Fail-closed by shape: a row whose JSON cannot be parsed (or is not an
   * object) throws [AuthorityError], which the best-effort detector catches
   * and reports as `S62_LEDGER_READ_FAILED` — the settlement has already
   * committed, so a corrupt window can only silence the diagnostic, never
   * change the outcome. Non-correction rows (a hand-written row in this
   * table) are dropped rather than trusted; a bounded read can only
   * widen/shrink the detector's sample, never fabricate a signature.
   */
  override suspend fun readCorrectionWindow(): List<Map<String, Any?>> {
    val out = ArrayList<Map<String, Any?>>(SettlementLedger.DETECT_WINDOW)
    for (row in rows(
      sql,
      "SELECT payload FROM corrections_window ORDER BY occurred_at DESC, event_key DESC LIMIT ?",
      SettlementLedger.DETECT_WINDOW,
    )) {
      val record = parseRowJson(row["payload"], "correction")
      if (record["outcomeKind"] == SettlementLedger.OUTCOME_CORRECTED) out.add(record)
    }
    return out
  }

  private class DoSettlementTx(private val sql: dynamic) : SettlementDb.SettlementTx {

    /**
     * The ABSOLUTE fields this stretch wrote to each seated profile, kept in
     * commit order. They are staged as `profileUpdate` outbox rows when the
     * claim lands — the same stretch, so a committed settlement can never
     * export a pre-image and a replay (which returns before writeClaim)
     * never stages a second copy.
     */
    private val pendingProfileUpdates = LinkedHashMap<String, Map<String, Any?>>()

    override suspend fun readClaim(matchId: String): Map<String, Any?>? =
      one(sql, "SELECT data FROM settlement_claim WHERE match_id = ?", matchId)?.let { row ->
        // A corrupt claim must NOT look like "no claim yet" — that would
        // let a second settlement double-apply.
        parseRowJson(row["data"], "claim")
      }

    // Seasons/current snapshot (per-match DO, seeded at match start). Absent
    // row -> null (bootstrap); present row parsed by the same fail-closed
    // lazyResetSeasonOf the Admin adapter uses (AuthorityError port).
    override suspend fun currentLazyResetSeason(): String? {
      val row = one(sql, "SELECT data FROM season_state WHERE id = 'current'")
        ?: return null
      return parseLazyResetSeason(exists = true, data = parseRowJson(row["data"], "season"))
    }

    // O-06 D6 (Step 2): the DO-owned profile store. A corrupt profile must
    // NOT look like a missing one — refusing loudly here is what keeps a
    // settlement from folding RP against a pre-image it cannot trust.
    override suspend fun readProfile(uid: String): Map<String, Any?>? =
      one(sql, "SELECT data FROM profiles WHERE uid = ?", uid)?.let { row ->
        parseRowJson(row["data"], "profile")
      }

    // Merge-write ONLY the fields the core passes (the ranked-progression
    // contract): everything the profile already holds that this path does not
    // own — displayName, room/match pointers, the legacy `rank`, and every
    // field the fold never touches — is preserved by construction.
    override fun writeProfile(uid: String, fields: Map<String, Any?>) {
      val current = one(sql, "SELECT data FROM profiles WHERE uid = ?", uid)
        ?.let { parseRowJson(it["data"], "profile") }
        ?: LinkedHashMap()
      val merged = LinkedHashMap(current)
      for ((key, value) in fields) merged[key] = value
      exec(
        sql,
        "INSERT INTO profiles (uid, data, updated_at) VALUES (?, ?, ?) " +
          "ON CONFLICT(uid) DO UPDATE SET data = excluded.data, updated_at = excluded.updated_at",
        uid, toJson(merged), nowMillis(),
      )
      // Copy: the caller may reuse its map after this call; the staged
      // payload must be the values committed by THIS transaction.
      pendingProfileUpdates[uid] = LinkedHashMap(fields)
    }

    override fun writeCorrection(
      matchId: String,
      scores: Map<String, Int>,
      winners: List<String>,
      version: Int,
    ) {
      val merged = applyMatchUpdates(
        sql,
        matchId,
        mapOf(
          "finalScores" to LinkedHashMap(scores),
          "winnerIds" to winners,
          "version" to version,
        ),
      )
      writeMatchState(sql, matchId, merged, version.toLong())
    }

    override fun writeClaim(matchId: String, record: Map<String, Any?>) {
      val resolved = LinkedHashMap(record)
      val settledAt = resolved["settledAt"]
      if (settledAt is ServerTimestampSentinel) {
        resolved["settledAt"] = nowMillis()
      }
      val createdAt = nowMillis()
      exec(
        sql,
        "INSERT INTO settlement_claim (match_id, data, created_at) VALUES (?, ?, ?)",
        matchId, toJson(resolved), createdAt,
      )
      // D6 export substrate: one absolute-value profileUpdate row per
      // human seat, staged in the SAME stretch as the claim. Replays never
      // reach writeClaim, and the deterministic event_key + INSERT OR IGNORE
      // make a duplicate delivery a no-op at the staging layer too.
      val occurredAt = (resolved["settledAt"] as? Number)?.toLong() ?: createdAt
      stageProfileUpdates(matchId, resolved["settledAt"], occurredAt)
    }

    private fun stageProfileUpdates(matchId: String, settledAt: Any?, occurredAt: Long) {
      if (pendingProfileUpdates.isEmpty()) return
      // Read the committed match document INSIDE this stretch (local SQL —
      // no network, no await): `players[]` is the only authority on which
      // seats are human. A uid occupying a seat but absent from `players`
      // is a bot; the fold may have written a profile for it, but no
      // account state exists to export, so it is skipped.
      val row = one(sql, "SELECT data, version FROM match_state WHERE match_id = ?", matchId)
        ?: throw AuthorityError(
          "failed-precondition",
          "profileUpdate staging: match '$matchId' vanished before its claim committed.",
        )
      val match = parseRowJson(row["data"], "match")
      val humans = (match["players"] as? List<*>)?.mapNotNull { it as? String }?.toSet()
        ?: emptySet()
      val version = (row["version"] as? Number)?.toLong() ?: 0L
      for ((uid, fields) in pendingProfileUpdates) {
        if (uid !in humans) continue
        val payload = linkedMapOf<String, Any?>(
          "matchId" to matchId,
          "uid" to uid,
          "version" to version,
          "settledAt" to settledAt,
          "fields" to LinkedHashMap(fields),
        )
        exec(
          sql,
          "INSERT OR IGNORE INTO match_outbox (event_key, kind, match_id, uid, payload, occurred_at) " +
            "VALUES (?, ?, ?, ?, ?, ?)",
          "profile:$matchId:$uid", "profileUpdate", matchId, uid, toJson(payload), occurredAt,
        )
      }
    }
  }
}

// ── D6 Worker seams (firebase-free, over the existing sql handle) ──────

/** The Worker's export page is bounded independently of R25's DETECT_WINDOW. */
internal const val PROFILE_EXPORT_PAGE_LIMIT = 100

/**
 * The Worker's match-id shape guard, mirroring `native/worker/src/callable.js`
 * `isValidMatchId`: short, printable, no whitespace or path separators.
 * Kept here so the authority core refuses a bad id even if a caller forgot
 * to; the message never echoes the rejected value.
 */
private fun workerMatchIdOk(value: Any?): Boolean =
  value is String && value.length in 1..128 &&
    value.all { it.code in 0x21..0x7e && it != '/' && it != '\\' }

/**
 * `/rpc/seedProfiles` substrate: validate the trigger's envelope and upsert
 * the supplied `players/{uid}` pre-images into the DO's OWN `profiles`
 * table, idempotently by uid. No fetch, no Admin SDK, no ambient auth —
 * the Worker has already authenticated the service caller and passes the
 * verified payload plus `ctx.storage.sql`.
 *
 * Only uids in the match document's `players[]` are account holders. A uid
 * that occupies a seat but is not in that roster is a bot: it is SKIPPED,
 * never given a profile the fold could settle against. A match that is
 * absent or has no readable roster fails closed — there is no way to tell
 * humans from bots, so nothing is written. Malformed entries refuse the
 * whole batch (one bad entry makes the seed untrustable), and no uid or
 * profile field is echoed in an error or a log line.
 */
fun seedProfilesIntoStore(sql: dynamic, data: Any?): Map<String, Any?> {
  val envelope = dynamicToKotlin(data) as? Map<*, *>
    ?: throw AuthorityError("invalid-argument", "seedProfiles: the payload must be an object.")
  val matchId = envelope["matchId"]
  if (!workerMatchIdOk(matchId)) {
    throw AuthorityError("invalid-argument", "seedProfiles: matchId is required.")
  }
  val row = one(sql, "SELECT data FROM match_state WHERE match_id = ?", matchId)
    ?: throw AuthorityError("failed-precondition", "seedProfiles: the match does not exist.")
  val match = parseRowJson(row["data"], "match")
  val humans = (match["players"] as? List<*>)?.mapNotNull { it as? String }?.toSet()
    ?: throw AuthorityError("failed-precondition", "seedProfiles: the match has no player roster.")
  @Suppress("UNCHECKED_CAST")
  val players = envelope["players"] as? List<*>
    ?: throw AuthorityError("invalid-argument", "seedProfiles: players must be an array.")

  var seeded = 0
  var skipped = 0
  for (entry in players) {
    val player = entry as? Map<*, *>
      ?: throw AuthorityError("invalid-argument", "seedProfiles: a player entry is malformed.")
    val uid = player["uid"] as? String
    if (uid.isNullOrBlank() || uid.length > 128) {
      throw AuthorityError("invalid-argument", "seedProfiles: a player entry has no usable uid.")
    }
    @Suppress("UNCHECKED_CAST")
    val profile = player["data"] as? Map<String, Any?>
      ?: throw AuthorityError("invalid-argument", "seedProfiles: a player entry has no profile data.")
    if (uid !in humans) {
      skipped++
      continue
    }
    exec(
      sql,
      "INSERT INTO profiles (uid, data, updated_at) VALUES (?, ?, ?) " +
        "ON CONFLICT(uid) DO UPDATE SET data = excluded.data, updated_at = excluded.updated_at",
      uid, toJson(profile), nowMillis(),
    )
    seeded++
  }
  return linkedMapOf("ok" to true, "seeded" to seeded, "skipped" to skipped)
}

/**
 * `/rpc/exportEvents` substrate: the bounded, oldest-first page of
 * `profileUpdate` rows the settlement staged in `match_outbox` (the same
 * rows the D3 alarm drains to D1 `ranked_events`). Absolute folded values
 * only; no re-fold, no computation, no Firestore, no logging of uids.
 *
 * Delivery is at-least-once by design — a page is a read, never a mutation,
 * so an apply-leg retry sees the same rows and the idempotent `event_key`
 * makes re-applying them harmless. The caller owns pagination/ack; this
 * seam deliberately does not delete rows.
 */
fun exportEventsFromStore(sql: dynamic, data: Any?): Map<String, Any?> {
  if (data != null && dynamicToKotlin(data) !is Map<*, *>) {
    throw AuthorityError("invalid-argument", "exportEvents: the payload must be an object.")
  }
  val rows = rows(
    sql,
    "SELECT event_key, match_id, uid, payload, occurred_at FROM match_outbox " +
      "WHERE kind = ? ORDER BY occurred_at ASC, event_key ASC LIMIT ?",
    "profileUpdate", PROFILE_EXPORT_PAGE_LIMIT + 1,
  )
  val hasMore = rows.size > PROFILE_EXPORT_PAGE_LIMIT
  val events = rows.take(PROFILE_EXPORT_PAGE_LIMIT).map { row ->
    // Fail closed on corrupt staged data rather than export a made-up
    // pre-image; the message names no uid.
    val payload = parseRowJson(row["payload"], "profileUpdate")
    linkedMapOf<String, Any?>(
      "eventKey" to row["event_key"] as String,
      "kind" to "profileUpdate",
      "matchId" to payload["matchId"],
      "uid" to payload["uid"],
      "version" to payload["version"],
      "settledAt" to payload["settledAt"],
      "fields" to payload["fields"],
      "occurredAt" to (row["occurred_at"] as? Number)?.toLong(),
    )
  }
  return linkedMapOf("ok" to true, "events" to events, "hasMore" to hasMore)
}

// ── shared-identity store ──────────────────────────────────────────────

/**
 * Schema for the SHARED (cross-match) identity store, not the per-match DO.
 * In production this is the D1 database that also holds the Ranked ledger
 * (`ranked_events`, `match_outbox`) — one source of truth for uid → player_id
 * used by every match and every service. The per-match DO deliberately does
 * NOT own this table; it only snapshots the rows it needs at match start.
 *
 * No PII anywhere: identities carry provider, uid and a random UUID only.
 */
internal const val CENTRAL_SCHEMA: String = """
CREATE TABLE IF NOT EXISTS identities (
  provider TEXT NOT NULL,
  provider_uid TEXT NOT NULL,
  player_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (provider, provider_uid)
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_identities_player ON identities(player_id);
"""

/**
 * Schema for the D1 Ranked ledger — the ledger PR #199's D3/D7 target.
 * Applied by the D1 provisioning milestone (owner-gated), never by the DO.
 * The drain resolves player_id inside the same batch (see
 * Stage0_O06_D3_D7_Design.md §2.1) so player_id is NOT NULL on every row.
 * `delta` is nullable because the D3/D7 drain stages rows without a balance
 * delta; `applied_at` is reserved for the post-D1 apply-leg milestone. Keep
 * this byte-compatible with worker/src/rp-apply.js and test/d1-drain.test.mjs.
 */
internal const val D1_LEDGER_SCHEMA: String = """
CREATE TABLE IF NOT EXISTS ranked_events (
  event_key   TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,
  match_id    TEXT NOT NULL,
  player_id   TEXT NOT NULL,
  delta       INTEGER,
  payload     TEXT,
  occurred_at INTEGER NOT NULL,
  applied_at  INTEGER
);
CREATE INDEX IF NOT EXISTS idx_ranked_events_player ON ranked_events(player_id);
"""

/** O-06 ownership (identity key): resolve a Firebase UID to the permanent,
 * random player_id used by the DO-side ranked tables. One transactional stretch,
 * race-safe: duplicate (provider, provider_uid) accounts can never share a
 * player_id, and the same UID always resolves to the same player_id for the life
 * of the database. No PII is stored — player_id is a random UUID.
 */
internal object PlayerId {

  /** Stable resolver: same (provider, uid) ⇒ same player_id, forever. */
  fun resolveOrCreate(sql: dynamic, uid: String, provider: String = "firebase"): String {
    if (uid.isBlank()) {
      throw AuthorityError("invalid-argument", "player_id: uid is required.")
    }
    val existing = one(sql, "SELECT player_id FROM identities WHERE provider = ? AND provider_uid = ?", provider, uid)
    if (existing != null) return existing["player_id"] as String
    val fresh = newPlayerId()
    // INSERT OR IGNORE is the same idempotent-upsert idiom the Rust settlement
    // claim uses: racing callers in the same transaction serialize, the loser
    // re-reads and gets the winner's row.
    exec(
      sql,
      "INSERT OR IGNORE INTO identities(provider, provider_uid, player_id, created_at) VALUES (?, ?, ?, ?)",
      provider, uid, fresh, nowMillis(),
    )
    return one(sql, "SELECT player_id FROM identities WHERE provider = ? AND provider_uid = ?", provider, uid)
      ?.get("player_id") as? String
      ?: throw AuthorityError("internal", "the identity table rejected the insert.")
  }

  private fun newPlayerId(): String = js("crypto.randomUUID()") as String
}

// ── timeout adapter ────────────────────────────────────────────────────

class DoTimeoutDb(private val sql: dynamic) : TimeoutDb {

  override suspend fun readMatch(matchId: String): Map<String, Any?>? =
    readMatchJson(sql, matchId)

  override suspend fun readHands(
    matchId: String,
    round: Int,
    seats: List<String>,
  ): Map<String, List<Card>> {
    if (seats.isEmpty()) return emptyMap()
    val placeholders = seats.joinToString(",") { "?" }
    val out = LinkedHashMap<String, List<Card>>()
    for (row in rows(
      sql,
      "SELECT seat_id, data FROM hands WHERE match_id = ? AND round = ? AND seat_id IN ($placeholders)",
      matchId,
      round,
      *seats.toTypedArray(),
    )) {
      // A corrupt hand must fail closed: dropping a card would decide tricks
      // on partial data, which is worse than refusing to resolve the timeout.
      val seat = row["seat_id"] as? String
        ?: throw AuthorityError("failed-precondition", "a stored hand has no seat.")
      val fields = parseRowJson(row["data"], "hand")
      val handRound = (fields["round"] as? Number)?.toInt()
        ?: throw AuthorityError("failed-precondition", "the stored hand for '$seat' has no round.")
      if (handRound != round) {
        throw AuthorityError(
          "failed-precondition",
          "the stored hand for '$seat' is for round $handRound, not $round.",
        )
      }
      val rawCards = fields["cards"] as? List<*>
        ?: throw AuthorityError("failed-precondition", "the stored hand for '$seat' has no cards.")
      val cards = rawCards.map { raw ->
        parseStoredCard(raw)
          ?: throw AuthorityError(
            "failed-precondition",
            "the stored hand for '$seat' contains an unreadable card.",
          )
      }
      out[seat] = cards
    }
    return out
  }

  override suspend fun <T> transact(block: suspend (TimeoutDb.TimeoutTx) -> T): T =
    block(DoTimeoutTx(sql))

  private class DoTimeoutTx(private val sql: dynamic) : TimeoutDb.TimeoutTx {

    override suspend fun readMatch(matchId: String): Map<String, Any?>? =
      readMatchJson(sql, matchId)

    override fun updateMatch(matchId: String, updates: Map<String, Any?>) {
      val merged = applyMatchUpdates(sql, matchId, updates)
      writeMatchState(sql, matchId, merged, versionOf(merged))
    }

    override suspend fun readTimeoutCount(matchId: String, uid: String): Any? =
      one(sql, "SELECT count FROM timeout_counts WHERE match_id = ? AND uid = ?", matchId, uid)?.get("count")

    override suspend fun timeoutCountExists(matchId: String, uid: String): Boolean =
      one(sql, "SELECT count FROM timeout_counts WHERE match_id = ? AND uid = ?", matchId, uid) != null

    override fun writeTimeoutCount(matchId: String, uid: String, count: Int) {
      exec(
        sql,
        "INSERT INTO timeout_counts (match_id, uid, count) VALUES (?, ?, ?) " +
          "ON CONFLICT(match_id, uid) DO UPDATE SET count = excluded.count",
        matchId, uid, count,
      )
    }

    // (O-06 Step 4 / D8): the private inactivity document, mirroring
    // AdminTimeoutDb's inactivity/{uid} shape. A corrupt row fails closed
    // (failed-precondition via parseRowJson), never as "no document";
    // an absent row is null — the trusted fresh-clock state. The write
    // is a full replacement, never a merge (TimeoutDb.TimeoutTx contract).
    override suspend fun readInactivity(matchId: String, uid: String): Map<String, Any?>? =
      one(sql, "SELECT data FROM inactivity WHERE match_id = ? AND uid = ?", matchId, uid)?.let { row ->
        parseRowJson(row["data"], "inactivity")
      }

    override fun writeInactivity(matchId: String, uid: String, fields: Map<String, Any?>) {
      exec(
        sql,
        "INSERT INTO inactivity (match_id, uid, data) VALUES (?, ?, ?) " +
          "ON CONFLICT(match_id, uid) DO UPDATE SET data = excluded.data",
        matchId, uid, toJson(fields),
      )
    }
  }
}
