package com.estemshan.functions

import com.estemshan.engine.Dealer
import com.estemshan.engine.Suit
import com.estemshan.functions.Fixtures.archiveFields
import com.estemshan.functions.Fixtures.matchFields
import com.estemshan.functions.Fixtures.rawRound
import com.estemshan.functions.Fixtures.round1Golden
import com.estemshan.functions.Fixtures.round1Parts
import kotlinx.coroutines.test.runTest
import kotlin.js.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Durable Object storage adapter, exercised against REAL SQL.
 *
 * The tests run inside the jsTest runner on Node and open an in-memory
 * `node:sqlite` database (experimental but present in Node ≥ 22.5; warning
 * only, no flag). The `sqlHandle` handed to the adapter is a ~15-line JS
 * shim exposing the same surface as the DO's `ctx.storage.sql` (`exec` →
 * cursor with `toArray()`), so every INSERT / UPDATE / SELECT the adapter
 * issues runs against actual SQLite semantics — not a mock of them.
 *
 * Cross-runtime equivalence for the *logic* is carried by the shared
 * orchestration; what is proven HERE is the adapter itself: JSON fidelity,
 * sentinel resolution at the write boundary, claim handling, and the
 * round/archive read shapes.
 */
class DoStorageTest {

  // ── harness ─────────────────────────────────────────────────────────

  /** Fresh in-memory database with the DO schema applied. */
  private fun freshDb(): dynamic {
    val db: dynamic = js("new (require('node:sqlite').DatabaseSync)(':memory:')")
    db.exec(DO_SCHEMA)
    return db
  }

  /** The DO's `ctx.storage.sql` surface, backed by node:sqlite. */
  private fun sqlHandle(db: dynamic): dynamic {
    // The IR intrinsic does not reliably resolve Kotlin locals inside a
    // multi-statement js() IIFE, so the handle reaches the database through
    // a per-test global instead. Test process is single-threaded; every
    // test re-seeds the global before creating its adapter.
    val globals: dynamic = js("globalThis")
    globals.__SQLITE_TEST_DB = db
    return js("({ exec: function (query) { var b = Array.prototype.slice.call(arguments, 1); var s = globalThis.__SQLITE_TEST_DB.prepare(query); var rows = s.all.apply(s, b); return { toArray: function () { return rows; } }; } })")
  }

  private fun seedMatch(db: dynamic, matchId: String, fields: Map<String, Any?>) {
    val v = (fields["version"] as? Number)?.toLong() ?: 0
    val stmt: dynamic = js("db.prepare('INSERT INTO match_state(match_id, version, data, created_at, updated_at) VALUES (?,?,?,?,?)')")
    stmt.run(matchId, v.toDouble(), toJson(fields), 1_000.0, 2_000.0)
  }

  private fun seedArchive(db: dynamic, matchId: String, round: Int, data: Map<String, Any?>) {
    val stmt: dynamic = js("db.prepare('INSERT INTO round_archive(match_id, round, data) VALUES (?,?,?)')")
    stmt.run(matchId, round.toDouble(), toJson(data))
  }

  private fun seedHands(db: dynamic, matchId: String, round: Int, seatId: String, cards: List<Map<String, Any?>>) {
    val stmt: dynamic = js("db.prepare('INSERT INTO hands(match_id, round, seat_id, data) VALUES (?,?,?,?)')")
    stmt.run(matchId, round.toDouble(), seatId, toJson(mapOf("round" to round, "seatId" to seatId, "cards" to cards)))
  }

  private fun rawMatch(db: dynamic, matchId: String = "m1"): Map<String, Any?> {
    val stmt: dynamic = js("db.prepare('SELECT data FROM match_state WHERE match_id = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId) as Array<dynamic>
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  private fun versionColumn(db: dynamic, matchId: String = "m1"): Int {
    val stmt: dynamic = js("db.prepare('SELECT version FROM match_state WHERE match_id = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId) as Array<dynamic>
    return (rows[0].version as Number).toInt()
  }

  private fun claimCount(db: dynamic, matchId: String = "m1"): Int {
    val stmt: dynamic = js("db.prepare('SELECT COUNT(*) AS n FROM settlement_claim WHERE match_id = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId) as Array<dynamic>
    return (rows[0].n as Number).toInt()
  }

  private fun insertClaim(db: dynamic, matchId: String, data: String) {
    val stmt: dynamic = js("db.prepare('INSERT INTO settlement_claim(match_id, data, created_at) VALUES (?,?,?)')")
    stmt.run(matchId, data, 1_000.0)
  }

  private fun seedConvergedRound1(db: dynamic, matchId: String = "m1") {
    seedMatch(db, matchId, matchFields(finalScores = mapOf("p1" to 25, "p2" to -1, "p3" to 12, "p4" to 14)))
    val golden = round1Golden()
    val parts = round1Parts()
    seedArchive(db, matchId, 1, rawRound(golden, parts.plays, parts.actions))
  }

  // ── profile seeding (O-06 D6) ──────────────────────────────────────────

  /** A Firestore-shaped `players/{uid}` profile; `rank` stays the legacy field the fold ignores. */
  private fun profileDoc(uid: String, rp: Int? = null): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    out["uid"] = uid
    out["displayName"] = "Player-$uid"
    out["roomId"] = "room-77"
    out["rank"] = "Gold III"
    if (rp != null) out["rp"] = rp
    return out
  }

  private fun seedProfile(db: dynamic, uid: String, profile: Map<String, Any?>) {
    val stmt: dynamic = js("db.prepare('INSERT INTO profiles(uid, data, updated_at) VALUES (?,?,?)')")
    stmt.run(uid, toJson(profile), 1_000.0)
  }

  private fun seedProfiles(db: dynamic, uids: List<String> = listOf("u1", "u2", "u3", "u4"), rp: Int? = 690) {
    for (uid in uids) seedProfile(db, uid, profileDoc(uid, rp))
  }

  /** Reads the stored profile row for [uid]; asserts there is exactly one. */
  private fun profileOf(db: dynamic, uid: String): Map<String, Any?> {
    val stmt: dynamic = js("db.prepare('SELECT data FROM profiles WHERE uid = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(uid) as Array<dynamic>
    assertEquals(1, rows.size, "expected exactly one profile row for $uid")
    @Suppress("UNCHECKED_CAST")
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  private fun settleData(matchId: String = "m1"): Any? = json("matchId" to matchId)

  // ── full timeout resolution through REAL SQLite ────────────────────────

  private val timeoutAnchorMillis = 1_000_000L
  private val timeoutSeats: Map<String, String> =
    linkedMapOf("p1" to "u1", "p2" to "u2", "p3" to "u3", "p4" to "u4")

  private fun fastRoundDoc(): Map<String, Any?> = mutableMapOf(
    "roomId" to "room-1",
    "players" to listOf("u1", "u2", "u3", "u4"),
    "status" to "starting",
    "currentRound" to 14,
    "maxRounds" to 18,
    "completedRound" to 0,
    "extendedRounds" to emptyList<Int>(),
    "dealer" to timeoutSeats.getValue("p1"),
    "turn" to null,
    "seats" to timeoutSeats,
    "version" to 1,
    "biddingOpen" to true,
    "bids" to linkedMapOf<String, Int?>(*listOf("p1", "p2", "p3", "p4").map { it to null }.toTypedArray()),
    "lastBidSeat" to null,
    "cardLog" to emptyList<Map<String, Any?>>(),
    "lastCardSeat" to null,
    "cardPhase" to null,
    "biddingLog" to emptyList<Map<String, Any?>>(),
    "gameState" to mapOf("initialized" to true, "dealtRound" to 14),
    "gameType" to "FULL",
    "scoringMode" to "NORMAL",
    "mode" to "RANKED",
    "botTier" to "MEDIUM",
    "botPersonality" to "BALANCED",
    "decisionTimerSeconds" to 15,
    "updatedAt" to timeoutAnchorMillis,
  )

  private fun seedDealtHands(db: dynamic, matchId: String = "m1", round: Int = 14) {
    val hands = Dealer.dealHands(11L)
    for ((seat, cards) in hands) {
      val stored = cards.map { card ->
        mapOf("suit" to card.suit.name, "rank" to mapOf("v" to card.rank.v, "s" to card.rank.s))
      }
      seedHands(db, matchId, round, seat, stored)
    }
  }

  // ── tests ───────────────────────────────────────────────────────────

  @Test
  fun aSeededMatchRoundTripsWithUnicodeAndNesting() = runTest {
    val db = freshDb()
    val doc = LinkedHashMap(matchFields())
    doc["title"] = "صيادة الصغيرة — \"لا تُجهل\""
    doc["meta"] = mapOf("nested" to listOf(1, "اثنان", true))
    seedMatch(db, "m1", doc)

    val adapter = DoSettlementDb(sqlHandle(db))
    val read = adapter.readMatch("m1")

    assertNotNull(read)
    assertEquals("صيادة الصغيرة — \"لا تُجهل\"", read["title"])
    @Suppress("UNCHECKED_CAST")
    val meta = read["meta"] as Map<String, Any?>
    assertEquals(listOf(1.0, "اثنان", true), meta["nested"])
    assertEquals(7.0, (read["version"] as Number).toDouble())
  }

  @Test
  fun aMissingMatchReadsNull() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))
    assertNull(adapter.readMatch("nope"))
  }

  @Test
  fun corruptMatchJsonFailsClosedAsFailedPrecondition() = runTest {
    val db = freshDb()
    val stmt: dynamic = js("db.prepare('INSERT INTO match_state(match_id, version, data, created_at, updated_at) VALUES (?,?,?,?,?)')")
    stmt.run("m1", 1.0, "{corrupt", 1_000.0, 2_000.0)

    val adapter = DoSettlementDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> { adapter.readMatch("m1") }

    assertEquals("failed-precondition", error.code)
  }

  @Test
  fun theArchiveReadComesBackOrderedByRound() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    for (round in listOf(2, 1, 3)) {
      seedArchive(db, "m1", round, archiveFields(round, emptyList(), emptyList()))
    }

    val adapter = DoSettlementDb(sqlHandle(db))
    val archives = adapter.readArchives("m1")

    assertEquals(listOf("1", "2", "3"), archives.keys.toList())
  }

  @Test
  fun handsFilterByRoundAndSeatsAndParseAsEngineCards() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    val spades = mapOf("suit" to "SPADES", "rank" to mapOf("v" to 14, "s" to "A"))
    val hearts = mapOf("suit" to "HEARTS", "rank" to mapOf("v" to 11, "s" to "J"))
    seedHands(db, "m1", 1, "p1", listOf(spades, hearts))
    seedHands(db, "m1", 1, "p2", listOf(mapOf("suit" to "CLUBS", "rank" to mapOf("v" to 5, "s" to "5"))))
    // Stale round-2 row for p1 — must not leak into round-1 reads.
    seedHands(db, "m1", 2, "p1", listOf(mapOf("suit" to "DIAMONDS", "rank" to mapOf("v" to 2, "s" to "2"))))

    val adapter = DoTimeoutDb(sqlHandle(db))
    val hands = adapter.readHands("m1", 1, listOf("p1", "p2"))

    assertEquals(setOf("p1", "p2"), hands.keys)
    assertEquals(2, hands.getValue("p1").size)
    assertEquals(Suit.SPADES, hands.getValue("p1")[0].suit)
    assertEquals(14, hands.getValue("p1")[0].rank.v)
    assertEquals(1, hands.getValue("p2").size)
  }

  @Test
  fun aCorruptArchiveFailsClosedAsFailedPrecondition() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    val stmt: dynamic = js("db.prepare('INSERT INTO round_archive(match_id, round, data) VALUES (?,?,?)')")
    stmt.run("m1", 1.0, "{corrupt")

    val adapter = DoSettlementDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> { adapter.readArchives("m1") }

    assertEquals("failed-precondition", error.code)
  }

  @Test
  fun aCorruptHandFailsClosedAsFailedPrecondition() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    val stmt: dynamic = js("db.prepare('INSERT INTO hands(match_id, round, seat_id, data) VALUES (?,?,?,?)')")
    stmt.run("m1", 1.0, "p1", "{corrupt")

    val adapter = DoTimeoutDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> { adapter.readHands("m1", 1, listOf("p1")) }

    assertEquals("failed-precondition", error.code)
  }

  @Test
  fun anUnreadableCardFailsClosedAsFailedPrecondition() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    seedHands(db, "m1", 1, "p1", listOf(mapOf("suit" to "NOT_A_SUIT", "rank" to mapOf("v" to 14))))

    val adapter = DoTimeoutDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> { adapter.readHands("m1", 1, listOf("p1")) }

    assertEquals("failed-precondition", error.code)
  }

  @Test
  fun updateMatchExtendsTheLogAndResolvesSentinels() = runTest {
    val db = freshDb()
    val seeded = LinkedHashMap(matchFields())
    seeded["biddingLog"] = emptyList<Map<String, Any?>>()
    seeded["bids"] = mapOf("p1" to 3)
    seedMatch(db, "m1", seeded)

    val adapter = DoTimeoutDb(sqlHandle(db))
    adapter.transact { tx ->
      tx.updateMatch(
        "m1",
        mapOf(
          "biddingLog" to AuthoritySentinels.arrayUnion(
            toPlain(mapOf("seatId" to "p1", "actionType" to "SubmitDashCallDecision", "round" to 1)),
          ),
          "updatedAt" to AuthoritySentinels.serverTimestamp(),
          "version" to 8,
        ),
      )
    }

    val raw = rawMatch(db)
    @Suppress("UNCHECKED_CAST")
    val log = raw["biddingLog"] as List<Map<String, Any?>>
    assertEquals(1, log.size)
    assertEquals("p1", log[0]["seatId"])
    assertTrue((raw["updatedAt"] as Number).toLong() > 0, "the sentinel must resolve to epoch millis")
    assertEquals(8, (raw["version"] as Number).toInt())
    assertEquals(8, versionColumn(db))
  }

  @Test
  fun updateMatchReplacesTheBidsMapWholesale() = runTest {
    val db = freshDb()
    val seeded = LinkedHashMap(matchFields())
    seeded["bids"] = mapOf("p1" to 3)
    seedMatch(db, "m1", seeded)

    val adapter = DoTimeoutDb(sqlHandle(db))
    adapter.transact { tx ->
      tx.updateMatch("m1", mapOf("bids" to mapOf("p1" to 4, "p2" to 1), "version" to 8))
    }

    @Suppress("UNCHECKED_CAST")
    val bids = rawMatch(db)["bids"] as Map<String, Any?>
    assertEquals(mapOf("p1" to 4.0, "p2" to 1.0), bids)
  }

  /**
   * The full RP golden through the DO adapter over real SQLite: the converged
   * claim is corrected to the recomputed result, the claim commits exactly
   * once, the progression lands on the same numbers the fake-path goldens
   * pin (KING 690→732 crossing into Gold II, SECOND →717, THIRD →690 sign
   * clamp, KOZ →682), and the merge-write leaves every untracked profile
   * field intact. The replay answers with the recorded outcome and writes
   * nothing.
   */
  @Test
  fun aConvergedMatchSettlesCorrectsClaimsAndReplays() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    seedProfiles(db)

    val adapter = DoSettlementDb(sqlHandle(db))
    val response = settleOnce(adapter, "u1", settleData())

    assertEquals(true, response["ok"])
    assertEquals(true, response["corrected"])
    assertEquals(mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14), response["finalScores"])
    assertEquals(1, claimCount(db))
    assertEquals(8, versionColumn(db), "the correction write bumps version exactly once")

    // Progression, verified through the store — not the fake:
    assertEquals(732, profileOf(db, "u1")["rp"])
    assertEquals(717, profileOf(db, "u4")["rp"])
    assertEquals(690, profileOf(db, "u3")["rp"])
    assertEquals(682, profileOf(db, "u2")["rp"])
    assertEquals("Gold", profileOf(db, "u1")["tier"])
    assertEquals("II", profileOf(db, "u1")["division"])
    assertEquals(1, profileOf(db, "u1")["rankedGamesPlayed"])
    assertEquals(1, profileOf(db, "u1")["rankedKingCount"])
    assertEquals(1, profileOf(db, "u2")["rankedKozCount"])
    // The merge-write preserves every field the fold does not own.
    assertEquals("Player-u1", profileOf(db, "u1")["displayName"])
    assertEquals("room-77", profileOf(db, "u1")["roomId"])
    assertEquals("Gold III", profileOf(db, "u1")["rank"])

    val replay = settleOnce(adapter, "u2", settleData())
    assertEquals(true, replay["replayed"])
    assertEquals(1, claimCount(db), "a replay must not write a second claim")
    assertEquals(8, versionColumn(db), "a replay must not touch the document")
    assertEquals(682, profileOf(db, "u2")["rp"], "a replay folds no second progression")
  }

  /**
   * A ROOM completion settles statistics-only on main (S6/A8.4; the old
   * "NOT_RANKED no-op" is gone): career counters fold per seat, the claim
   * rides the once-only property with EMPTY movements, and no RP is folded.
   * The replay answers with the recorded outcome and does not re-count.
   */
  @Test
  fun aRoomMatchSettlesStatsOnlyAndWritesCountersOnly() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields(mode = "ROOM"))
    seedProfiles(db)

    val adapter = DoSettlementDb(sqlHandle(db))
    val response = settleOnce(adapter, "u1", settleData())

    assertEquals(true, response["settled"])
    assertEquals(1, profileOf(db, "u1")["rankedGamesPlayed"])
    assertEquals(1, profileOf(db, "u1")["rankedKingCount"])
    assertEquals(1, profileOf(db, "u2")["rankedKozCount"])
    assertEquals(1, profileOf(db, "u3")["rankedThirdCount"])
    assertEquals(1, profileOf(db, "u4")["rankedSecondCount"])
    assertEquals(690, profileOf(db, "u1")["rp"], "a ROOM completion never folds RP")
    assertEquals(7, versionColumn(db), "the stats-only path writes no correction")
    assertEquals(1, claimCount(db))

    val replay = settleOnce(adapter, "u2", settleData())
    assertEquals(true, replay["replayed"])
    assertEquals(1, claimCount(db), "a replay must not write a second claim")
    assertEquals(1, profileOf(db, "u1")["rankedGamesPlayed"], "a replay must not double-count")
  }

  /** Fresh in-memory database holding ONLY the shared (central) identity schema — the local stand-in for the shared D1. */
  private fun freshCentralDb(): dynamic {
    val db: dynamic = js("new (require('node:sqlite').DatabaseSync)(':memory:')")
    db.exec(CENTRAL_SCHEMA)
    return db
  }

  /** Reads the staged outbox rows, oldest matchId first. */
  private fun outboxRows(db: dynamic): List<Map<String, Any?>> {
    val stmt: dynamic = js("db.prepare('SELECT event_key, kind, match_id, uid, payload, occurred_at FROM match_outbox ORDER BY event_key')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all() as Array<dynamic>
    return rows.map { row ->
      @Suppress("UNCHECKED_CAST")
      linkedMapOf<String, Any?>(
        "event_key" to row.event_key as String,
        "kind" to row.kind as String,
        "match_id" to row.match_id as String,
        "uid" to row.uid as String,
        "payload" to parseJson(row.payload as String) as Map<String, Any?>,
        "occurred_at" to (row.occurred_at as Number).toLong(),
      )
    }
  }

  /** Ledger rows only — a settled match also stages one profileUpdate per human seat. */
  private fun ledgerRows(db: dynamic): List<Map<String, Any?>> =
    outboxRows(db).filter { it["kind"] == "rankedLedger" }

  /** D6 rows only — the absolute folded fields staged with the claim. */
  private fun profileUpdateRows(db: dynamic): List<Map<String, Any?>> =
    outboxRows(db).filter { it["kind"] == "profileUpdate" }

  private fun correctedLedgerRecord(matchId: String = "m1", settledBy: String = "u1"): Map<String, Any?> =
    linkedMapOf(
      "schemaVersion" to 1,
      "matchId" to matchId,
      "mode" to "RANKED",
      "gameType" to "FULL",
      "players" to listOf("u1", "u2", "u3", "u4"),
      "outcomeKind" to SettlementLedger.OUTCOME_CORRECTED,
      "corrected" to true,
      "settledBy" to settledBy,
      "appendedAt" to AuthoritySentinels.serverTimestamp(),
    )

  /**
   * D3/D7 (Step 3): the audit leg stages ONE outbox row per append, keyed by
   * the deterministic ledgerDocId — the DO's only ledger write. The sentinel
   * is resolved at the adapter boundary, like every other authority write.
   */
  @Test
  fun theLedgerAppendStagesOneOutboxRowKeyedByTheMatch() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))

    adapter.appendLedger(correctedLedgerRecord())

    val rows = outboxRows(db)
    assertEquals(1, rows.size)
    assertEquals("m1", rows[0]["event_key"])
    assertEquals("rankedLedger", rows[0]["kind"])
    assertEquals("m1", rows[0]["match_id"])
    assertEquals("u1", rows[0]["uid"])
    @Suppress("UNCHECKED_CAST")
    assertEquals("CORRECTED", (rows[0]["payload"] as Map<String, Any?>)["outcomeKind"])
    @Suppress("UNCHECKED_CAST")
    assertTrue((rows[0]["payload"] as Map<String, Any?>)["appendedAt"] is Number, "the sentinel must be resolved at commit, not stored raw")
  }

  @Test
  fun aFailedLedgerRecordUsesTheFailEventKey() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))

    adapter.appendLedger(
      linkedMapOf(
        "schemaVersion" to 1,
        "matchId" to "m1",
        "players" to listOf("u1", "u2", "u3", "u4"),
        "outcomeKind" to SettlementLedger.OUTCOME_FAILED,
        "settledBy" to "u1",
        "failureReason" to Settlement.Reason.HISTORY_CORRUPT,
        "failureMessage" to "archive 3 is corrupt",
        "appendedAt" to AuthoritySentinels.serverTimestamp(),
      ),
    )

    val rows = outboxRows(db)
    assertEquals(1, rows.size)
    assertEquals("m1-fail-HISTORY_CORRUPT", rows[0]["event_key"])
  }

  @Test
  fun appendingTheSameLedgerEventTwiceStagesOneRow() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))

    adapter.appendLedger(correctedLedgerRecord())
    adapter.appendLedger(correctedLedgerRecord())

    assertEquals(1, outboxRows(db).size, "INSERT OR IGNORE dedupes on the event_key")
  }

  @Test
  fun aLedgerRecordWithoutMatchIdStagesNothing() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))

    adapter.appendLedger(linkedMapOf("outcomeKind" to SettlementLedger.OUTCOME_APPLIED, "settledBy" to "u1"))

    assertEquals(0, outboxRows(db).size, "an unidentifiable ledger record is never staged")
  }

  /**
   * The end-to-end pin for the S62 contract on the DO path: a settlement applies,
   * appends exactly one ledger event, and a replay appends none. The claim
   * remains the once-only record; the ledger rides best-effort behind it.
   */
  @Test
  fun aConvergedMatchStagesOneLedgerEventAndAReplayStagesNone() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    seedProfiles(db)

    val adapter = DoSettlementDb(sqlHandle(db))
    settleOnce(adapter, "u1", settleData())
    settleOnce(adapter, "u2", settleData())

    val rows = ledgerRows(db)
    assertEquals(1, rows.size, "one settlement ⇒ one rankedLedger outbox row; the replay appends nothing")
    assertEquals("m1", rows[0]["event_key"])
    assertEquals("CORRECTED", (rows[0]["payload"] as Map<String, Any?>)["outcomeKind"])
  }

  /**
   * The owner's exactly-once requirement, at the DO layer: a settlement
   * applied through one adapter instance, then re-applied (duplicate request)
   * and re-read through a FRESH adapter (simulated DO restart/eviction), can
   * never count the match twice — the claim is the once-only record; RP,
   * profiles, the claim and the outbox row are each applied exactly once.
   */
  @Test
  fun aMatchSettledThenReReadByAFreshAdapterNeverDoubleCounts() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    seedProfiles(db)

    // First instance (the live DO).
    val first = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())
    assertEquals(true, first["settled"])

    // A completely fresh adapter over the SAME persisted store — what the
    // DO answering after an eviction/restart sees.
    val restarted = DoSettlementDb(sqlHandle(db))
    val replay = settleOnce(restarted, "u1", settleData())

    assertEquals(true, replay["replayed"])
    assertEquals(1, claimCount(db), "a restart/redelivery must not write a second claim")
    assertEquals(8, versionColumn(db), "a restart must not touch the document")
    assertEquals(732, profileOf(db, "u1")["rp"], "a restart must not fold progression twice")
    assertEquals(1, ledgerRows(db).size, "a restart must not stage a second ledger event")
  }

  /** Counts identity rows in the given (central) store for assertions of the idempotent resolver. */
  private fun identityRowCount(db: dynamic): Int {
    val stmt: dynamic = js("db.prepare('SELECT COUNT(*) AS n FROM identities')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all() as Array<dynamic>
    return (rows[0].n as Number).toInt()
  }

  @Test
  fun identitiesResolverReturnsStableAndUniquePlayerIds() = runTest {
    // The identities table lives in the SHARED store (D1 stand-in), never in a per-match DO.
    val centralDb = freshCentralDb()
    val centralSql = sqlHandle(centralDb)
    val first = PlayerId.resolveOrCreate(centralSql, "u1")
    val repeated = PlayerId.resolveOrCreate(centralSql, "u1")
    val other = PlayerId.resolveOrCreate(centralSql, "u2")

    assertEquals(first, repeated, "the resolver is stable for the same uid")
    assertNotEquals(first, other, "different uids resolve to different player_ids")
    assertEquals(2, identityRowCount(centralDb), "resolving the same uid twice writes one row, not two")
  }

  /**
   * The owner's requirement, pinned as a test: two independent per-match DO
   * databases (two different matches), ONE shared identities store. An identical
   * uid settled through either match must land on ONE player_id — the per-match
   * store never holds nor forks the mapping.
   */
  @Test
  fun theSameUidResolvesToOnePlayerIdAcrossIndependentMatches() = runTest {
    val centralDb = freshCentralDb()
    val centralSql = sqlHandle(centralDb)

    // Match A: open its own, independent per-match database.
    val matchA = freshDb()
    val resolvedInMatchA = PlayerId.resolveOrCreate(centralSql, "u1")

    // Match B: a completely separate per-match database (as a second GameHost DO would have).
    val matchB = freshDb()
    val resolvedInMatchB = PlayerId.resolveOrCreate(centralSql, "u1")

    assertEquals(resolvedInMatchA, resolvedInMatchB, "the same uid must resolve to ONE player_id across matches")
    assertEquals(1, identityRowCount(centralDb), "two matches must not create two identity rows")
  }

  /**
   * Regression guard for the design error we corrected: the per-match DO schema
   * must never re-gain an `identities` table. Per-match storage is not allowed to
   * be the source of truth for account identity.
   */
  @Test
  fun perMatchStorageDoesNotOwnTheIdentityTable() = runTest {
    val matchDb = freshDb()
    val stmt: dynamic = js("matchDb.prepare(\"SELECT name FROM sqlite_master WHERE type='table' AND name='identities'\")")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all() as Array<dynamic>
    assertEquals(0, rows.size, "the per-match DO schema must not contain an identities table")
  }

  /**
   * A missing profile is not a settled table: the whole settlement fails
   * closed BEFORE any write — the match stays settleable once the account is
   * repaired, and no seat is ever folded against an invented pre-image.
   */
  @Test
  fun aMissingProfileFailsClosedAndWritesNothing() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    seedProfiles(db, uids = listOf("u1", "u2", "u3")) // u4 has no profile document
    val before = rawMatch(db)

    val adapter = DoSettlementDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> { settleOnce(adapter, "u1", settleData()) }

    assertEquals("failed-precondition", error.code)
    assertEquals(toJson(before), toJson(rawMatch(db)), "the document must be untouched")
    assertEquals(0, claimCount(db))
    assertEquals(7, versionColumn(db))
  }

  /**
   * A corrupt profile is not a missing one: the ranked contract parse refuses
   * the document wholesale (failed-precondition), leaving the match untouched
   * for inspection. Anything else would let a torn fold half-apply.
   */
  @Test
  fun aCorruptProfileFailsClosedAndWritesNothing() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    seedProfiles(db, uids = listOf("u2", "u3", "u4"))
    val corrupt = LinkedHashMap(profileDoc("u1"))
    corrupt["rp"] = "not-a-number"
    seedProfile(db, "u1", corrupt)
    val before = rawMatch(db)

    val adapter = DoSettlementDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> { settleOnce(adapter, "u1", settleData()) }

    assertEquals("failed-precondition", error.code)
    assertEquals(toJson(before), toJson(rawMatch(db)), "the document must be untouched")
    assertEquals(0, claimCount(db))
    assertEquals(7, versionColumn(db))
  }

  @Test
  fun aNonPlayerIsDeniedBeforeAnyWrite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())

    val adapter = DoSettlementDb(sqlHandle(db))
    assertFailsWith<AuthorityError> { settleOnce(adapter, "not-a-player", settleData()) }
    assertEquals(0, claimCount(db))
  }

  @Test
  fun aCorruptClaimFailsClosedAndWritesNothing() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    insertClaim(db, "m1", "{corrupt")

    val adapter = DoSettlementDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> { settleOnce(adapter, "u1", settleData()) }

    assertEquals("failed-precondition", error.code)
    assertEquals("the stored claim is corrupt.", error.message)
    assertEquals(1, claimCount(db), "the corrupt row is left in place for inspection")
  }

  @Test
  fun timeoutCountsUpsertPerPlayerAndDistinguishAbsentFromZero() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    val adapter = DoTimeoutDb(sqlHandle(db))

    assertNull(adapter.transact { tx -> tx.readTimeoutCount("m1", "u1") })
    assertEquals(false, adapter.transact { tx -> tx.timeoutCountExists("m1", "u1") })

    adapter.transact { tx -> tx.writeTimeoutCount("m1", "u1", 0) }
    assertEquals(0.0, (adapter.transact { tx -> tx.readTimeoutCount("m1", "u1") } as Number).toDouble())
    assertEquals(true, adapter.transact { tx -> tx.timeoutCountExists("m1", "u1") })

    adapter.transact { tx -> tx.writeTimeoutCount("m1", "u1", 1) }
    adapter.transact { tx -> tx.writeTimeoutCount("m1", "u1", 7) }
    assertEquals(7.0, (adapter.transact { tx -> tx.readTimeoutCount("m1", "u1") } as Number).toDouble())
  }

  // ── reclaim through REAL SQLite (O-06 Step 4 / D8) ─────────────────────

  private fun seedInactivity(db: dynamic, matchId: String, uid: String, fields: Map<String, Any?>) {
    val stmt: dynamic = js("db.prepare('INSERT INTO inactivity(match_id, uid, data) VALUES (?,?,?)')")
    stmt.run(matchId, uid, toJson(fields))
  }

  private fun rawInactivity(db: dynamic, matchId: String = "m1", uid: String = "u1"): Map<String, Any?>? {
    val stmt: dynamic = js("db.prepare('SELECT data FROM inactivity WHERE match_id = ? AND uid = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId, uid) as Array<dynamic>
    if (rows.isEmpty()) return null
    @Suppress("UNCHECKED_CAST")
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  /** A match where seat p1 (u1) was borrowed in trick 0 and the trick has since finished (4 cards). */
  private fun borrowedSeatDoc(): Map<String, Any?> = mutableMapOf(
    "roomId" to "room-1",
    "players" to listOf("u1", "u2", "u3", "u4"),
    "status" to "playing",
    "currentRound" to 1,
    "seats" to timeoutSeats,
    "version" to 1,
    "cardLog" to listOf(
      mapOf("seatId" to "p1", "round" to 1),
      mapOf("seatId" to "p2", "round" to 1),
      mapOf("seatId" to "p3", "round" to 1),
      mapOf("seatId" to "p4", "round" to 1),
    ),
    "biddingLog" to emptyList<Map<String, Any?>>(),
    "inactiveTakeovers" to mapOf(
      "p1" to mapOf(
        "takenOverAtMillis" to 10_000,
        "roundAtTakeover" to 1,
        "trickAtTakeover" to 0,
      ),
    ),
  )

  @Test
  fun reclaimSucceedsWhenBorrowedAndTrickFinishedThroughRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", borrowedSeatDoc())
    seedInactivity(
      db, "m1", "u1",
      mapOf("inactiveAccumulatedMillis" to 5_000, "inactiveWindowStartMillis" to null, "inactiveTakeoverCount" to 2),
    )

    val adapter = DoTimeoutDb(sqlHandle(db))
    val response = reclaimOnce(adapter, "u1", json("matchId" to "m1"), DecisionClock { 20_000 })

    assertEquals(true, response["reclaimed"])
    assertEquals("p1", response["seatId"])

    @Suppress("UNCHECKED_CAST")
    val marker = rawMatch(db)["inactiveTakeovers"] as Map<String, Any?>
    assertEquals(emptyMap<String, Any?>(), marker, "the reclaim must clear seat p1's borrowed marker")
    assertEquals(2, versionColumn(db), "the reclaim write must bump version exactly once")

    val inactivity = rawInactivity(db)
    assertNotNull(inactivity)
    assertEquals(0.0, (inactivity["inactiveAccumulatedMillis"] as Number).toDouble(), "the clock must be zeroed")
    assertNull(inactivity["inactiveWindowStartMillis"])
  }

  @Test
  fun theCarriedTakeoverCountSurvivesAReclaimThroughRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", borrowedSeatDoc())
    seedInactivity(
      db, "m1", "u1",
      mapOf("inactiveAccumulatedMillis" to 5_000, "inactiveWindowStartMillis" to null, "inactiveTakeoverCount" to 3),
    )

    val adapter = DoTimeoutDb(sqlHandle(db))
    val response = reclaimOnce(adapter, "u1", json("matchId" to "m1"), DecisionClock { 20_000 })

    assertEquals(true, response["reclaimed"])
    val inactivity = rawInactivity(db)
    assertNotNull(inactivity)
    assertEquals(3.0, (inactivity["inactiveTakeoverCount"] as Number).toDouble(), "the takeover count is carried, never reset")
    // The baseline cursor: 1 round × 1_000_000 + 1 card for p1 × 1_000.
    assertEquals(1_001_000.0, (inactivity["inactiveSeatActionCursor"] as Number).toDouble())
  }

  @Test
  fun aReclaimedInactivityWritePersistsAcrossAFreshAdapter() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", borrowedSeatDoc())
    seedInactivity(
      db, "m1", "u1",
      mapOf("inactiveAccumulatedMillis" to 5_000, "inactiveWindowStartMillis" to null, "inactiveTakeoverCount" to 2),
    )

    val first = DoTimeoutDb(sqlHandle(db))
    reclaimOnce(first, "u1", json("matchId" to "m1"), DecisionClock { 20_000 })

    // A completely fresh adapter over the SAME persisted store — what the
    // DO answering after an eviction/restart sees.
    val restarted = DoTimeoutDb(sqlHandle(db))
    val reread = restarted.transact { tx -> tx.readInactivity("m1", "u1") }

    assertNotNull(reread)
    assertEquals(toJson(rawInactivity(db)), toJson(reread))
    assertEquals(2.0, (reread["inactiveTakeoverCount"] as Number).toDouble())
    assertEquals(0.0, (reread["inactiveAccumulatedMillis"] as Number).toDouble())
  }

  @Test
  fun aMissingInactivityDocumentReadsAsAFreshClockThroughRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", borrowedSeatDoc())
    // No inactivity row at all: the trusted first-window state, not a crash.

    val adapter = DoTimeoutDb(sqlHandle(db))
    val response = reclaimOnce(adapter, "u1", json("matchId" to "m1"), DecisionClock { 20_000 })

    assertEquals(true, response["reclaimed"])
    val inactivity = rawInactivity(db)
    assertNotNull(inactivity, "the reclaim must still write the zeroed clock")
    assertEquals(0.0, (inactivity["inactiveAccumulatedMillis"] as Number).toDouble())
    assertNull(inactivity["inactiveTakeoverCount"], "a missing document carries no count — it reads as 0")
  }

  @Test
  fun aCorruptInactivityDocumentFailsClosedAndWritesNothingThroughRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", borrowedSeatDoc())
    val stmt: dynamic = js("db.prepare('INSERT INTO inactivity(match_id, uid, data) VALUES (?,?,?)')")
    stmt.run("m1", "u1", "{corrupt")
    val before = toJson(rawMatch(db))

    val adapter = DoTimeoutDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> {
      reclaimOnce(adapter, "u1", json("matchId" to "m1"), DecisionClock { 20_000 })
    }

    assertEquals("failed-precondition", error.code)
    assertEquals(before, toJson(rawMatch(db)), "a corrupt inactivity doc must leave the document untouched")
    assertEquals(1, versionColumn(db))
  }

  @Test
  fun anExpiredBiddingDecisionResolvesThroughRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", fastRoundDoc())
    seedDealtHands(db)

    val adapter = DoTimeoutDb(sqlHandle(db))
    // u3 triggers it (host-less); the acting seat is p1 (dealer, u1).
    val response = resolveTimeoutOnce(
      adapter,
      "u3",
      json("matchId" to "m1"),
      DecisionClock { timeoutAnchorMillis + 20_000 },
    )

    assertEquals(true, response["resolved"])
    assertEquals("p1", response["seatId"])
    assertEquals("BIDDING", response["deadlinePhase"])
    assertEquals(20, response["deadlineSeconds"])

    val raw = rawMatch(db)
    // Round-14 fast round waits on the dealer's first ESTIMATE: the bot's
    // write shape is bids/ + biddingOpen + lastBidSeat, not biddingLog.
    @Suppress("UNCHECKED_CAST")
    val bids = raw["bids"] as Map<String, Any?>
    assertTrue(bids["p1"] != null, "the MEDIUM estimate must land in bids")
    assertEquals("p1", raw["lastBidSeat"])
    assertTrue(versionColumn(db) > 1, "the decision write must bump version")
    assertEquals(
      1.0,
      (adapter.transact { tx -> tx.readTimeoutCount("m1", "u1") } as Number).toDouble(),
      "the first human timeout must create the counter at 1",
    )
  }

  @Test
  fun anUnexpiredDeadlineWritesNothingThroughRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", fastRoundDoc())
    seedDealtHands(db)
    val before = toJson(rawMatch(db))

    val adapter = DoTimeoutDb(sqlHandle(db))
    val response = resolveTimeoutOnce(
      adapter,
      "u3",
      json("matchId" to "m1"),
      DecisionClock { timeoutAnchorMillis + 19_999 },
    )

    assertEquals(false, response["resolved"])
    assertEquals("NOT_YET_EXPIRED", response["reason"])
    assertEquals(before, toJson(rawMatch(db)), "an unexpired trigger must write nothing")
    assertNull(adapter.transact { tx -> tx.readTimeoutCount("m1", "u1") })
  }

  @Test
  fun aCorruptHandFailsTimeoutResolutionClosedThroughRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", fastRoundDoc())
    seedDealtHands(db)
    // Corrupt the acting seat's hand AFTER dealing — the resolver must fail
    // closed, never decide a trick on partial data, and never write.
    val stmt: dynamic = js("db.prepare('UPDATE hands SET data = ? WHERE match_id = ? AND round = ? AND seat_id = ?')")
    stmt.run("{corrupt", "m1", 14.0, "p1")
    val before = toJson(rawMatch(db))

    val adapter = DoTimeoutDb(sqlHandle(db))
    val error = assertFailsWith<AuthorityError> {
      resolveTimeoutOnce(
        adapter,
        "u3",
        json("matchId" to "m1"),
        DecisionClock { timeoutAnchorMillis + 20_000 },
      )
    }

    assertEquals("failed-precondition", error.code)
    assertEquals(before, toJson(rawMatch(db)), "a corrupt hand must leave the document untouched")
    assertNull(adapter.transact { tx -> tx.readTimeoutCount("m1", "u1") })
  }

  // ── R25: the DO-local corrections window ───────────────────────────────

  private suspend fun captureConsole(block: suspend () -> Unit): List<String> {
    val globals: dynamic = js("globalThis")
    val original: dynamic = globals.console.log
    globals.__CAPTURED_LOG_LINES = js("[]")
    globals.console.log = js(
      "function(line) { globalThis.__CAPTURED_LOG_LINES.push(String(line)); }",
    )
    try {
      block()
    } finally {
      globals.console.log = original
    }
    @Suppress("UNCHECKED_CAST")
    return (globals.__CAPTURED_LOG_LINES as Array<String>).toList()
  }

  private fun insertCorrection(db: dynamic, key: String, payload: String, occurredAt: Long) {
    val stmt: dynamic = js("db.prepare('INSERT INTO corrections_window(event_key, match_id, payload, occurred_at) VALUES (?,?,?,?)')")
    stmt.run(key, key, payload, occurredAt.toDouble())
  }

  @Test
  fun noCorrectionReadsAsAnEmptyWindow() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))
    assertEquals(emptyList<Map<String, Any?>>(), adapter.readCorrectionWindow())

    // An APPLIED settlement stages its ledger row but no correction mirror.
    seedMatch(
      db, "m1",
      matchFields(finalScores = mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14)),
    )
    seedArchive(db, "m1", 1, rawRound(round1Golden(), round1Parts().plays, round1Parts().actions))
    seedProfiles(db)
    val agreed = settleOnce(adapter, "u1", settleData())
    assertEquals(false, agreed["corrected"])
    assertEquals(emptyList<Map<String, Any?>>(), adapter.readCorrectionWindow())
    assertEquals(1, ledgerRows(db).size, "the agreed ledger row is still staged")
  }

  @Test
  fun aCorrectionMaterialisesItsFullRecordNewestFirstAndBounded() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))
    // 60 corrections, each with a deterministic appendedAt. The window must
    // stop at DETECT_WINDOW and never fall back to the oldest rows.
    for (i in 1..60) {
      val record = linkedMapOf<String, Any?>(
        "schemaVersion" to 1,
        "matchId" to "m$i",
        "players" to listOf("u1", "u2", "u3", "u4"),
        "outcomeKind" to SettlementLedger.OUTCOME_CORRECTED,
        "settledBy" to "u1",
        "appendedAt" to (i.toLong() * 1_000L),
      )
      adapter.appendLedger(record)
    }
    val window = adapter.readCorrectionWindow()
    assertEquals(SettlementLedger.DETECT_WINDOW, window.size)
    assertEquals((60 downTo 11).map { "m$it" }, window.map { it["matchId"] })
    // The mirror reuses the ALREADY-RESOLVED appendedAt, not a second clock.
    assertEquals(60_000, (window[0]["appendedAt"] as Number).toLong())

    val mirror: dynamic = js("db.prepare('SELECT occurred_at FROM corrections_window WHERE event_key = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = mirror.all("m60") as Array<dynamic>
    assertEquals(1, rows.size)
    assertEquals(60_000, (rows[0].occurred_at as Number).toLong())
  }

  @Test
  fun aCorruptCorrectionFailsClosedAndOnlySilencesTheDetector() = runTest {
    val db = freshDb()
    val handle = sqlHandle(db)
    insertCorrection(db, "m0", "{corrupt", 1L)
    val adapter = DoSettlementDb(handle)

    val error = assertFailsWith<AuthorityError> { adapter.readCorrectionWindow() }
    assertEquals("failed-precondition", error.code)

    seedConvergedRound1(db)
    seedProfiles(db)
    var response: Map<String, Any?>? = null
    val lines = captureConsole { response = settleOnce(adapter, "u1", settleData()) }
    assertEquals(true, response!!["settled"], "a corrupt window never changes the settlement")
    assertEquals(1, claimCount(db))
    assertEquals("S62_LEDGER_READ_FAILED matchId=m1", lines.single { it.startsWith("S62_LEDGER_READ_FAILED") })
    for (line in lines) {
      assertFalse(line.contains("u1"), "no uid may be logged: $line")
    }
  }

  // ── D6 substrate: profileUpdate staging + seed/export seams ─────────────

  @Test
  fun profileUpdatesAreStagedOncePerHumanWithAbsoluteFieldsAndNeverOnReplay() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    seedProfiles(db)
    val adapter = DoSettlementDb(sqlHandle(db))

    val first = settleOnce(adapter, "u1", settleData())
    assertEquals(true, first["corrected"])
    val rows = profileUpdateRows(db)
    assertEquals(4, rows.size, "one export row per human seat, staged with the claim")
    assertEquals(
      setOf("profile:m1:u1", "profile:m1:u2", "profile:m1:u3", "profile:m1:u4"),
      rows.map { it["event_key"] }.toSet(),
    )
    for (row in rows) {
      @Suppress("UNCHECKED_CAST")
      val payload = row["payload"] as Map<String, Any?>
      assertEquals(row["uid"], payload["uid"])
      assertEquals("m1", payload["matchId"])
      assertEquals(8, (payload["version"] as Number).toInt(), "the post-correction match version")
      assertTrue((payload["settledAt"] as Number).toLong() > 0)
      assertTrue((row["occurred_at"] as Number).toLong() > 0)
      @Suppress("UNCHECKED_CAST")
      val fields = payload["fields"] as Map<String, Any?>
      assertTrue(fields.containsKey("rp"), "the staged fields are the absolute folded values")
      assertFalse(fields.containsKey("displayName"), "account fields the fold does not own stay out")
    }
    val kingPayload = rows.single { it["uid"] == "u1" }["payload"] as Map<String, Any?>
    @Suppress("UNCHECKED_CAST")
    val kingFields = kingPayload["fields"] as Map<String, Any?>
    assertEquals(732, (kingFields["rp"] as Number).toInt())

    settleOnce(adapter, "u2", settleData())
    assertEquals(4, profileUpdateRows(db).size, "a replay stages no second export row")
    assertEquals(1, claimCount(db))
  }

  @Test
  fun noProfileUpdateIsStagedForABotSeat() = runTest {
    val db = freshDb()
    val fields = LinkedHashMap(
      matchFields(
        mode = "ROOM",
        seats = mapOf("p1" to "u1", "p2" to "u2", "p3" to "u3", "p4" to "bot-4"),
      ),
    )
    seedMatch(db, "m1", fields)
    seedProfiles(db, uids = listOf("u1", "u2", "u3"))
    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())
    assertEquals(true, response["settled"])
    assertEquals(3, profileUpdateRows(db).size)
    assertFalse(profileUpdateRows(db).any { it["uid"] == "bot-4" }, "a bot has no account to export")
  }

  private fun seedPayload(vararg players: Pair<String, Int>): Any? = toPlain(
    linkedMapOf<String, Any?>(
      "matchId" to "m1",
      "players" to players.map { (uid, rp) ->
        linkedMapOf<String, Any?>(
          "uid" to uid,
          "data" to linkedMapOf<String, Any?>("uid" to uid, "rp" to rp),
        )
      },
    ),
  )

  @Test
  fun seedSeamUpsertsOnlyHumansAndIsIdempotent() = runTest {
    val db = freshDb()
    seedMatch(
      db, "m1",
      matchFields(seats = mapOf("p1" to "u1", "p2" to "u2", "p3" to "u3", "p4" to "bot-4")),
    )
    val handle = sqlHandle(db)
    val first = seedProfilesIntoStore(handle, seedPayload("u1" to 690, "bot-4" to 9999))
    assertEquals(true, first["ok"])
    assertEquals(1, first["seeded"])
    assertEquals(1, first["skipped"])
    assertEquals(690, (profileOf(db, "u1")["rp"] as Number).toInt())
    val stmt: dynamic = js("db.prepare('SELECT COUNT(*) AS n FROM profiles WHERE uid = ?')")
    @Suppress("UNCHECKED_CAST")
    val botRows = stmt.all("bot-4") as Array<dynamic>
    assertEquals(0, (botRows[0].n as Number).toInt(), "a bot seat never gets a profile")

    seedProfilesIntoStore(handle, seedPayload("u1" to 700))
    assertEquals(1, rowCount("SELECT COUNT(*) AS n FROM profiles"), "re-seeding upserts, never duplicates")
    assertEquals(700, (profileOf(db, "u1")["rp"] as Number).toInt())
  }

  private fun rowCount(query: String): Int {
    // The IR intrinsic does not reliably resolve Kotlin locals inside a
    // multi-statement js() IIFE — pass the SQL through a process-global.
    val globals: dynamic = js("globalThis")
    globals.__SQLITE_TEST_QUERY = query
    val stmt: dynamic = js("globalThis.__SQLITE_TEST_DB.prepare(globalThis.__SQLITE_TEST_QUERY)")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all() as Array<dynamic>
    return (rows[0].n as Number).toInt()
  }

  @Test
  fun seedSeamRefusesMalformedEnvelopesWithoutEchoingAnyUid() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    val handle = sqlHandle(db)
    val bad = listOf<Any?>(
      toPlain(linkedMapOf<String, Any?>("players" to emptyList<Any?>())),
      toPlain(linkedMapOf<String, Any?>("matchId" to "../bad", "players" to emptyList<Any?>())),
      toPlain(linkedMapOf<String, Any?>("matchId" to "m1", "players" to "not-an-array")),
      toPlain(
        linkedMapOf<String, Any?>(
          "matchId" to "m1",
          "players" to listOf(linkedMapOf<String, Any?>("uid" to "SECRET-UID", "data" to 42)),
        ),
      ),
      toPlain(linkedMapOf<String, Any?>("matchId" to "no-such-match", "players" to emptyList<Any?>())),
    )
    for (input in bad) {
      val error = assertFailsWith<AuthorityError> { seedProfilesIntoStore(handle, input) }
      assertFalse(error.message?.contains("SECRET-UID") == true, "no uid in an error: ${error.message}")
    }
    assertEquals(0, rowCount("SELECT COUNT(*) AS n FROM profiles"), "a rejected seed writes nothing")
  }

  @Test
  fun exportSeamReturnsBoundedAbsoluteEventsAndFailsClosedOnCorruption() = runTest {
    val db = freshDb()
    seedConvergedRound1(db)
    seedProfiles(db)
    val handle = sqlHandle(db)
    settleOnce(DoSettlementDb(handle), "u1", settleData())

    val result = exportEventsFromStore(handle, toPlain(emptyMap<String, Any?>()))
    assertEquals(true, result["ok"])
    assertEquals(false, result["hasMore"])
    @Suppress("UNCHECKED_CAST")
    val events = result["events"] as List<Map<String, Any?>>
    assertEquals(4, events.size)
    assertTrue(events.all { it["kind"] == "profileUpdate" })
    assertTrue(events.none { (it["eventKey"] as String).startsWith("m1") }, "no ledger row leaks")
    @Suppress("UNCHECKED_CAST")
    val fields = events.single { it["uid"] == "u1" }["fields"] as Map<String, Any?>
    assertEquals(732, (fields["rp"] as Number).toInt())

    val stmt: dynamic = js("db.prepare(\"UPDATE match_outbox SET payload = '{corrupt' WHERE kind = 'profileUpdate'\")")
    stmt.run()
    val error = assertFailsWith<AuthorityError> { exportEventsFromStore(handle, null) }
    assertEquals("failed-precondition", error.code)
    assertFalse(error.message?.contains("u1") == true, "no uid in an export error")
  }

  @Test
  fun exportSeamCapsThePageAtOneHundred() = runTest {
    val db = freshDb()
    val payload = toJson(
      linkedMapOf<String, Any?>(
        "matchId" to "m1", "uid" to "u1", "version" to 7,
        "settledAt" to 1L, "fields" to emptyMap<String, Any?>(),
      ),
    )
    val stmt: dynamic = js("db.prepare('INSERT INTO match_outbox(event_key, kind, match_id, uid, payload, occurred_at) VALUES (?,?,?,?,?,?)')")
    for (i in 1..101) {
      stmt.run("profile:m$i:u1", "profileUpdate", "m$i", "u1", payload, i.toDouble())
    }
    val result = exportEventsFromStore(sqlHandle(db), null)
    assertEquals(true, result["hasMore"])
    @Suppress("UNCHECKED_CAST")
    val events = result["events"] as List<Map<String, Any?>>
    assertEquals(PROFILE_EXPORT_PAGE_LIMIT, events.size)
    assertEquals("profile:m1:u1", events[0]["eventKey"], "oldest-first, stable for polling")
  }
}
