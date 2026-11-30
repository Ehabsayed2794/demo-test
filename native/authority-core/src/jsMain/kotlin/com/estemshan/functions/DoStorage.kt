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
    exec(
      sql,
      "INSERT OR IGNORE INTO match_outbox (event_key, kind, match_id, uid, payload, occurred_at) " +
        "VALUES (?, ?, ?, ?, ?, ?)",
      docId, kind, resolved["matchId"] as String, settledBy, toJson(resolved), nowMillis(),
    )
  }

  // The corrections window (R25) is fail-closed on the DO path until the
  // post-D1 milestone wires a D1-backed window read; the core's detector
  // catches this and logs, so it never changes a settlement outcome.
  override suspend fun readCorrectionWindow(): List<Map<String, Any?>> {
    throw AuthorityError(
      "unimplemented",
      "the corrections window is not available on the Durable Object path yet; it needs the D1 binding (O-06, post-provisioning milestone). The repeat detector stays silent here by design.",
    )
  }

  private class DoSettlementTx(private val sql: dynamic) : SettlementDb.SettlementTx {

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
      exec(
        sql,
        "INSERT INTO settlement_claim (match_id, data, created_at) VALUES (?, ?, ?)",
        matchId, toJson(resolved), nowMillis(),
      )
    }
  }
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
