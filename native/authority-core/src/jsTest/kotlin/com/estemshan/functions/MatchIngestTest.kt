package com.estemshan.functions

import kotlinx.coroutines.test.runTest
import kotlin.js.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The production ingestion seam against REAL SQL (`node:sqlite`), using the
 * same ~15-line `ctx.storage.sql` shim as DoStorageTest. What is proven here:
 *
 *  - the settlement parsers gate a converged snapshot before any write;
 *  - match_state / round_archive / season_state are upserted by primary key,
 *    so an overlapping replay is idempotent;
 *  - profile pre-images, when supplied, go through seedProfilesIntoStore's
 *    human-only rules instead of a duplicated writer;
 *  - a settlement_claim makes the whole seam read-only;
 *  - corrupt input throws AuthorityError BEFORE any row is written.
 */
class MatchIngestTest {

  // ── harness ─────────────────────────────────────────────────────────

  private fun freshDb(): dynamic {
    val db: dynamic = js("new (require('node:sqlite').DatabaseSync)(':memory:')")
    db.exec(DO_SCHEMA)
    // Pin the per-test global here as well as in sqlHandle: direct assertions
    // can run BEFORE the first adapter call in a test, and must not read the
    // previous test's database through the shared shim.
    val globals: dynamic = js("globalThis")
    globals.__SQLITE_TEST_DB = db
    return db
  }

  private fun sqlHandle(db: dynamic): dynamic {
    val globals: dynamic = js("globalThis")
    globals.__SQLITE_TEST_DB = db
    return js("({ exec: function (query) { var b = Array.prototype.slice.call(arguments, 1); var s = globalThis.__SQLITE_TEST_DB.prepare(query); var rows = s.all.apply(s, b); return { toArray: function () { return rows; } }; } })")
  }

  private fun query(db: dynamic, statement: String, vararg args: Any?): Array<dynamic> {
    val globals: dynamic = js("globalThis")
    globals.__SQLITE_TEST_QUERY = statement
    globals.__SQLITE_TEST_ARGS = args
    globals.__SQLITE_TEST_STMT = js("globalThis.__SQLITE_TEST_DB.prepare(globalThis.__SQLITE_TEST_QUERY)")
    return js("globalThis.__SQLITE_TEST_STMT.all.apply(globalThis.__SQLITE_TEST_STMT, globalThis.__SQLITE_TEST_ARGS)") as Array<dynamic>
  }

  private fun count(db: dynamic, statement: String): Int =
    (query(db, statement)[0].n as Number).toInt()

  private fun matchRowCount(db: dynamic): Int =
    count(db, "SELECT COUNT(*) AS n FROM match_state")

  private fun archiveRowCount(db: dynamic): Int =
    count(db, "SELECT COUNT(*) AS n FROM round_archive")

  private fun seasonRowCount(db: dynamic): Int =
    count(db, "SELECT COUNT(*) AS n FROM season_state")

  private fun profileRowCount(db: dynamic): Int =
    count(db, "SELECT COUNT(*) AS n FROM profiles")

  private fun claimRowCount(db: dynamic): Int =
    count(db, "SELECT COUNT(*) AS n FROM settlement_claim")

  private fun storedMatch(db: dynamic, matchId: String = "m1"): Map<String, Any?> {
    val rows = query(db, "SELECT data, version FROM match_state WHERE match_id = ?", matchId)
    assertEquals(1, rows.size)
    @Suppress("UNCHECKED_CAST")
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  private fun storedJson(db: dynamic, matchId: String = "m1"): String =
    query(db, "SELECT data FROM match_state WHERE match_id = ?", matchId)[0].data as String

  private fun storedVersion(db: dynamic, matchId: String = "m1"): Int =
    (query(db, "SELECT version FROM match_state WHERE match_id = ?", matchId)[0].version as Number).toInt()

  private fun storedArchive(db: dynamic, round: Int = 1): Map<String, Any?> {
    val rows = query(db, "SELECT data FROM round_archive WHERE match_id = ? AND round = ?", "m1", round.toDouble())
    assertEquals(1, rows.size)
    @Suppress("UNCHECKED_CAST")
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  private fun storedSeason(db: dynamic): Map<String, Any?> {
    val rows = query(db, "SELECT data FROM season_state WHERE id = 'current'")
    assertEquals(1, rows.size)
    @Suppress("UNCHECKED_CAST")
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  private fun goldenArchiveFields(): Map<String, Any?> {
    val golden = Fixtures.round1Golden()
    val parts = Fixtures.round1Parts()
    return Fixtures.rawRound(golden, parts.plays, parts.actions)
  }

  private fun activeSeason(): Map<String, Any?> =
    linkedMapOf("seasonId" to "s1", "status" to "ACTIVE")

  private fun archiveEntry(round: Int = 1, fields: Any? = goldenArchiveFields()): Map<String, Any?> =
    linkedMapOf("docId" to "$round", "fields" to fields)

  private fun envelope(
    matchId: Any? = "m1",
    match: Any? = Fixtures.matchFields(),
    archives: Any? = listOf(archiveEntry()),
    season: Any? = activeSeason(),
    players: Any? = null,
  ): dynamic = json(
    "matchId" to matchId,
    "match" to match,
    "archives" to archives,
    "season" to season,
    "players" to players,
  )

  private fun assertNothingWritten(db: dynamic) {
    assertEquals(0, matchRowCount(db))
    assertEquals(0, archiveRowCount(db))
    assertEquals(0, seasonRowCount(db))
    assertEquals(0, profileRowCount(db))
    assertEquals(0, claimRowCount(db))
  }

  // ── the happy path ──────────────────────────────────────────────────

  @Test
  fun aConvergedSnapshotIsValidatedByTheSettlementParsersAndUpserted() = runTest {
    val db = freshDb()
    val fields = Fixtures.matchFields()
    val archive = goldenArchiveFields()
    val season = activeSeason()

    val result = ingestMatchIntoStore(
      sqlHandle(db),
      envelope(match = fields, archives = listOf(archiveEntry(fields = archive)), season = season),
    )

    assertEquals(true, result["ok"])
    assertEquals(true, result["ingested"])
    assertEquals(1, (result["archives"] as Number).toInt())
    assertEquals(1, matchRowCount(db))
    assertEquals(1, archiveRowCount(db))
    assertEquals(1, seasonRowCount(db))
    assertEquals(0, profileRowCount(db))
    assertEquals(fields, storedMatch(db))
    assertEquals(7, storedVersion(db))
    assertEquals(archive, storedArchive(db))
    assertEquals(season, storedSeason(db))
    // The stored rows must be readable by the same parsers settleOnce uses.
    assertNotNull(Settlement.parseMatch("m1", storedMatch(db)))
    assertNotNull(Settlement.parseArchive("1", storedArchive(db)))
  }

  @Test
  fun aReplayIsIdempotentAndNeverDuplicatesRows() = runTest {
    val db = freshDb()
    val handle = sqlHandle(db)
    val payload = envelope()

    val first = ingestMatchIntoStore(handle, payload)
    val firstJson = storedJson(db)
    val second = ingestMatchIntoStore(handle, payload)

    assertEquals(true, first["ingested"])
    assertEquals(true, second["ingested"])
    assertEquals(firstJson, storedJson(db))
    assertEquals(1, matchRowCount(db))
    assertEquals(1, archiveRowCount(db))
    assertEquals(1, seasonRowCount(db))
  }

  @Test
  fun anUpsertReplacesUnsettledHistoryWithTheNewerConvergedSnapshot() = runTest {
    val db = freshDb()
    val handle = sqlHandle(db)
    ingestMatchIntoStore(handle, envelope())

    val newer = LinkedHashMap(Fixtures.matchFields())
    newer["version"] = 9
    ingestMatchIntoStore(handle, envelope(match = newer))

    assertEquals(9, storedVersion(db))
    assertEquals(newer, storedMatch(db))
    assertEquals(1, matchRowCount(db))
  }

  // ── the settlement-claim refusal ───────────────────────────────────

  @Test
  fun aSettledMatchIsNeverOverwritten() = runTest {
    val db = freshDb()
    // Simulate the committed post-settlement state: a corrected version plus
    // the once-only claim. Its JSON is deliberately not the ingested snapshot.
    val committed = linkedMapOf("status" to "complete", "version" to 8, "marker" to "committed")
    val insert: dynamic = js("db.prepare('INSERT INTO match_state(match_id, version, data, created_at, updated_at) VALUES (?,?,?,?,?)')")
    insert.run("m1", 8.0, toJson(committed), 1_000.0, 2_000.0)
    val claim: dynamic = js("db.prepare('INSERT INTO settlement_claim(match_id, data, created_at) VALUES (?,?,?)')")
    claim.run("m1", toJson(linkedMapOf("matchId" to "m1")), 3_000.0)
    val before = storedJson(db)

    val newer = LinkedHashMap(Fixtures.matchFields())
    newer["version"] = 99
    val result = ingestMatchIntoStore(
      sqlHandle(db),
      envelope(match = newer, season = linkedMapOf("seasonId" to "s2", "status" to "ACTIVE")),
    )

    assertEquals(true, result["ok"])
    assertEquals(false, result["ingested"])
    assertEquals(true, result["alreadySettled"])
    assertEquals(0, (result["archives"] as Number).toInt())
    assertEquals(0, (result["profiles"] as Number).toInt())
    assertEquals(before, storedJson(db), "match_state must stay byte-identical after settlement")
    assertEquals(committed, storedMatch(db))
    assertEquals(1, claimRowCount(db))
    assertEquals(0, archiveRowCount(db))
    assertEquals(0, seasonRowCount(db))
  }

  // ── fail closed ────────────────────────────────────────────────────

  @Test
  fun corruptInputThrowsBeforeAnyWrite() = runTest {
    val badId = envelope(matchId = "has space")
    val badMatch = envelope(match = mapOf("status" to "complete"))
    val notComplete = envelope(match = Fixtures.matchFields(status = "starting"))
    val noArchives = envelope(archives = emptyList<Any?>())
    val badArchiveId = envelope(archives = listOf(archiveEntry(round = 0)))
    val corruptArchive = envelope(archives = listOf(archiveEntry(fields = mapOf("round" to 1))))
    val duplicateArchive = envelope(
      archives = listOf(archiveEntry(), archiveEntry()),
    )
    val noSeasonId = envelope(season = mapOf("status" to "ACTIVE"))
    val runningWithoutTarget = envelope(
      season = linkedMapOf("seasonId" to "s1", "status" to "RUNNING"),
    )
    val notAnObject = json("matchId" to "m1", "match" to "not-a-map")

    val cases = listOf(
      null,
      badId,
      badMatch,
      notComplete,
      noArchives,
      badArchiveId,
      corruptArchive,
      duplicateArchive,
      noSeasonId,
      runningWithoutTarget,
      notAnObject,
    )
    for (payload in cases) {
      val db = freshDb()
      assertFailsWith<AuthorityError> { ingestMatchIntoStore(sqlHandle(db), payload) }
      assertNothingWritten(db)
    }
  }

  @Test
  fun anUnwiredStoreFailsClosed() = runTest {
    assertFailsWith<AuthorityError> { ingestMatchIntoStore(null, envelope()) }
    assertFailsWith<AuthorityError> { ingestMatchIntoStore(js("undefined"), envelope()) }
  }

  @Test
  fun aRunningSeasonWithItsTargetIsAcceptedByTheSameGate() = runTest {
    val db = freshDb()
    val season = linkedMapOf(
      "seasonId" to "s1",
      "status" to "RUNNING",
      "targetSeasonId" to "s2",
    )
    val result = ingestMatchIntoStore(sqlHandle(db), envelope(season = season))
    assertEquals(true, result["ok"])
    assertEquals(season, storedSeason(db))
  }

  // ── the profile seam ───────────────────────────────────────────────

  @Test
  fun suppliedProfilePreImagesUseTheSeedSeamsHumanOnlyRules() = runTest {
    val db = freshDb()
    val handle = sqlHandle(db)
    val players = listOf(
      json("uid" to "u1", "data" to json("rp" to 690, "displayName" to "Player-u1")),
      json("uid" to "bot-1", "data" to json("rp" to 9999)),
    )

    val result = ingestMatchIntoStore(handle, envelope(players = players))

    assertEquals(true, result["ingested"])
    assertEquals(1, (result["profiles"] as Number).toInt())
    assertEquals(1, profileRowCount(db))
    val profileStmt: dynamic = js("db.prepare('SELECT data FROM profiles WHERE uid = ?')")
    val rows = profileStmt.all("u1") as Array<dynamic>
    assertEquals(1, rows.size)
    @Suppress("UNCHECKED_CAST")
    val profile = parseJson(rows[0].data as String) as Map<String, Any?>
    assertEquals(690, (profile["rp"] as Number).toInt())
    assertEquals("Player-u1", profile["displayName"])

    // The bot seat occupant is never given an account profile.
    val botRows = profileStmt.all("bot-1") as Array<dynamic>
    assertEquals(0, botRows.size)

    // A replay upserts instead of duplicating.
    ingestMatchIntoStore(handle, envelope(players = players))
    assertEquals(1, profileRowCount(db))
  }

  @Test
  fun corruptProfileDataFailsTheWholeIngestBeforeAnyWrite() = runTest {
    val db = freshDb()
    val players = listOf(json("uid" to "u1", "data" to "not-a-map"))
    assertFailsWith<AuthorityError> {
      ingestMatchIntoStore(sqlHandle(db), envelope(players = players))
    }
    assertEquals(0, matchRowCount(db))
    assertEquals(0, profileRowCount(db))
  }
}
