package com.estemshan.functions

import com.estemshan.functions.Fixtures.archiveFields
import com.estemshan.functions.Fixtures.matchFields
import com.estemshan.functions.Fixtures.rawRound
import com.estemshan.functions.Fixtures.round1Golden
import com.estemshan.functions.Fixtures.round1Parts
import com.estemshan.functions.Settlement.ConvergedMatch
import com.estemshan.functions.Settlement.RecomputedMatch
import com.estemshan.engine.GameType
import com.estemshan.engine.MatchMode
import kotlinx.coroutines.test.runTest
import kotlin.js.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * PR #199 Step 5 (D9) — the RP/ledger goldens re-headed at real SQLite.
 *
 * Sources (authority-core equivalents first, then the :functions originals):
 * - `SettlementTest` (authority-core) — fold goldens run over fake ports.
 * - `SettlementTest` (:functions) — the same goldens over the Firebase fake.
 * - `RpApplicationTest` (:functions) — the 13-field progression contract.
 * - `SettlementLedgerTest` (:functions) — record shape, repeat detector,
 *   hook wiring, console lines.
 *
 * The target pattern is `DoStorageTest`: `DoSettlementDb` over an in-memory
 * `node:sqlite` database via [freshDb]/[seedProfiles]/`settleOnce`. Every
 * RP/ledger golden below settles through that adapter and asserts on the
 * SQLite rows themselves (`profiles`, `settlement_claim`, `match_outbox`),
 * never on a fake. [profileOf]/[claimOf]/[outboxRows] read the stored
 * rows back through `node:sqlite`, so a misdirected award or a leaking
 * `you` fails on stored state.
 *
 * What D9's "already ported" set is (so this file does not duplicate it):
 * - Base four-seat deltas (KING 690→732 Gold II, SECOND →717, THIRD →690,
 *   KOZ →682) are asserted by `DoStorageTest`'s
 *   aConvergedMatchSettlesCorrectsClaimsAndReplays over real SQLite — but
 *   that test only checks `rp` (+ one tier/division pair + two counters).
 *   The FULL stored profile rows (13 contract fields, the `you` slice,
 *   claim movements) are the missing half and live here.
 * - Ledger staging basics (one outbox row per append, fail-event key,
 *   INSERT OR IGNORE dedupe, no-matchId no-op, settle→1/replay→0, fresh
 *   adapter restart exact-once) are pinned in `DoStorageTest`. The
 *   outbox payload fields (APPLIED vs CORRECTED, claimed-vs-final diff,
 *   FAILED via settleOnce, stats-only/denied staging nothing) are missing
 *   there and live here.
 * - Missing/corrupt-profile fail-closed and corrupt-claim fail-closed are
 *   pinned in `DoStorageTest` (same fold, same code path).
 *
 * Honestly not ported (listed in the Step-5 report as Unverified, with
 * reasons): fake-observable goldens (write-order event log,
 * reads-before-writes interleaving, profileReads counters), emulator
 * goldens (`SettlementRpEmulatorTest`, `SettlementLedgerEmulatorTest` —
 * they need a live Firebase emulator). The `s1`→`s2` season-alignment
 * winner IS now ported (seasonIdIsPreservedWhenCurrentS2…): the DO
 * adapter's season_state snapshot + DoSettlementTx.currentLazyResetSeason
 * landed after Step 5, which unblocked it.
 */
class RpGoldenPortTest {

  // ── harness (mirrors DoStorageTest; private to this class) ─────────────

  private fun freshDb(): dynamic {
    val db: dynamic = js("new (require('node:sqlite').DatabaseSync)(':memory:')")
    db.exec(DO_SCHEMA)
    return db
  }

  private fun sqlHandle(db: dynamic): dynamic {
    // Identical shim to DoStorageTest: the handle reaches the database
    // through a per-test global; every test re-seeds it before use.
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

  private fun seedConverged(db: dynamic, fields: Map<String, Any?> = matchFields(), matchId: String = "m1") {
    seedMatch(db, matchId, fields)
    val golden = round1Golden()
    val parts = round1Parts()
    seedArchive(db, matchId, 1, rawRound(golden, parts.plays, parts.actions))
  }

  /**
   * A Firestore-shaped `players/{uid}` profile. `rank` is the legacy
   * field the fold ignores; it reads "Unranked" so the parse's unplaced
   * read (rp absent ⇒ 0, NOT_STARTED) matches the RpApplicationTest
   * fixtures whose profiles carry no legacy rank at all. Extra contract
   * fields (highestRankTier, demotionShield, placementState, seasonId,
   * tier/division, counters) ride [extra] exactly where the source
   * fixtures put them.
   */
  private fun rpProfile(
    uid: String,
    rp: Int?,
    extra: Map<String, Any?> = emptyMap(),
  ): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    out["uid"] = uid
    out["displayName"] = "Player-$uid"
    out["roomId"] = "room-77"
    out["rank"] = "Unranked"
    if (rp != null) out["rp"] = rp
    for ((k, v) in extra) out[k] = v
    return out
  }

  private fun seedProfile(db: dynamic, uid: String, doc: Map<String, Any?>) {
    val stmt: dynamic = js("db.prepare('INSERT INTO profiles(uid, data, updated_at) VALUES (?,?,?)')")
    stmt.run(uid, toJson(doc), 1_000.0)
  }

  private fun seedProfiles(db: dynamic, docs: Map<String, Map<String, Any?>>) {
    for ((uid, doc) in docs) seedProfile(db, uid, doc)
  }

  /** Seeds the per-match seasons/current snapshot (season_state, id='current'). */
  private fun seedSeason(db: dynamic, doc: Map<String, Any?>) {
    val stmt: dynamic = js("db.prepare('INSERT OR REPLACE INTO season_state(id, data) VALUES (?,?)')")
    stmt.run("current", toJson(doc))
  }

  /** Uniform seated table of `[uids]` each at `[rp]` (null = no rp key). */
  private fun uniformProfiles(rp: Int?): Map<String, Map<String, Any?>> =
    listOf("u1", "u2", "u3", "u4").associateWith { rpProfile(it, rp) }

  /** Reads the stored profile row; asserts there is exactly one. */
  private fun profileOf(db: dynamic, uid: String): Map<String, Any?> {
    val stmt: dynamic = js("db.prepare('SELECT data FROM profiles WHERE uid = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(uid) as Array<dynamic>
    assertEquals(1, rows.size, "expected exactly one profile row for $uid")
    @Suppress("UNCHECKED_CAST")
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  private fun claimOf(db: dynamic, matchId: String = "m1"): Map<String, Any?> {
    val stmt: dynamic = js("db.prepare('SELECT data FROM settlement_claim WHERE match_id = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId) as Array<dynamic>
    assertEquals(1, rows.size, "expected exactly one claim row for $matchId")
    @Suppress("UNCHECKED_CAST")
    return parseJson(rows[0].data as String) as Map<String, Any?>
  }

  private fun insertClaimRaw(db: dynamic, matchId: String, data: String) {
    val stmt: dynamic = js("db.prepare('INSERT INTO settlement_claim(match_id, data, created_at) VALUES (?,?,?)')")
    stmt.run(matchId, data, 1_000.0)
  }

  private fun claimCount(db: dynamic, matchId: String = "m1"): Int {
    val stmt: dynamic = js("db.prepare('SELECT COUNT(*) AS n FROM settlement_claim WHERE match_id = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId) as Array<dynamic>
    return (rows[0].n as Number).toInt()
  }

  private fun versionColumn(db: dynamic, matchId: String = "m1"): Int {
    val stmt: dynamic = js("db.prepare('SELECT version FROM match_state WHERE match_id = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId) as Array<dynamic>
    return (rows[0].version as Number).toInt()
  }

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

  private fun settleData(matchId: String = "m1"): Any? = json("matchId" to matchId)

  /**
   * Deep-normalizes JSON-parsed numbers to Int (every profile/movement
   * number here is a small integral) so stored rows compare equal to the
   * Kotlin-Int expectations with plain map equality — the same numbers
   * RpApplicationTest compares against FakeRpDb writes, read back from a
   * TEXT column instead.
   */
  private fun normalize(value: Any?): Any? = when (value) {
    is Number -> value.toInt()
    is List<*> -> value.map { normalize(it) }
    is Map<*, *> -> value.entries.associate { (k, v) -> (k as? String ?: k.toString()) to normalize(v) }
    else -> value
  }

  private fun intOf(value: Any?): Int = (value as? Number)?.toInt() ?: throw AssertionError("expected a stored number, was $value")

  /**
   * The FULL 13-field ranked-progression contract write for one seat —
   * copied from RpApplicationTest's `expectedWrite` (that class's
   * contract). Defaults are what a settled Ranked profile in `s1`
   * carries.
   */
  private fun expectedWrite(
    rp: Int,
    tier: String,
    division: String,
    demotionShield: Boolean = false,
    highestRankTier: String = tier,
    highestRankDivision: String = division,
    seasonId: String = "s1",
    placementState: String = "SKIPPED",
    gamesPlayed: Int = 1,
    king: Int = 0,
    second: Int = 0,
    third: Int = 0,
    koz: Int = 0,
  ): Map<String, Any?> = linkedMapOf(
    "rp" to rp,
    "tier" to tier,
    "division" to division,
    "demotionShield" to demotionShield,
    "highestRankTier" to highestRankTier,
    "highestRankDivision" to highestRankDivision,
    "seasonId" to seasonId,
    "placementState" to placementState,
    "rankedGamesPlayed" to gamesPlayed,
    "rankedKingCount" to king,
    "rankedSecondCount" to second,
    "rankedThirdCount" to third,
    "rankedKozCount" to koz,
  )

  /**
   * Asserts the stored SQLite profile row equals the seeded document
   * merged with [write] — the 13-field merge-write, with every untracked
   * seed field (uid, displayName, roomId, legacy rank) preserved exactly.
   */
  private fun expectStoredProfile(db: dynamic, uid: String, seed: Map<String, Any?>, write: Map<String, Any?>) {
    val expected = LinkedHashMap<String, Any?>(seed)
    expected.putAll(write)
    assertEquals(normalize(expected), normalize(profileOf(db, uid)), "stored profile for '$uid'")
  }

  // ══ Section 1: RP movement goldens over real SQLite ════════════════════

  /**
   * Source: RpApplicationTest.fourSeatsProgressTogether (line 224) +
   * eachAwardFollowsItsSeatNotThePlayersList (line 271). Both assert the
   * same four stored numbers; the seat→uid assertion is the per-uid row
   * equality (write *order* is observable only on the fake's event log,
   * which stays in authority-core SettlementTest and is not a storage
   * property). Also pins this caller's `you` slice and the
   * agreed/no-correction shape (SettlementTest.agreedSettleRecordsWithoutCorrection).
   */
  @Test
  fun fourSeatsProgressTogetherAndEachAwardFollowsItsSeatOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(db, uniformProfiles(690))

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    assertEquals(true, response["settled"])
    // AGREED: the claim matches the recompute, so no correction write.
    assertEquals(false, response["corrected"], "the agreed fixture settles AGREED, not corrected")
    assertEquals(7, versionColumn(db), "an agreed settle writes no correction")
    assertEquals(1, claimCount(db))

    // KING 690→732 Gold II, SECOND →717 Gold II, THIRD →690 Gold III
    // (sign clamp), KOZ →682 Gold III — each award on its seat's uid.
    expectStoredProfile(db, "u1", rpProfile("u1", 690), expectedWrite(rp = 732, tier = "Gold", division = "II", king = 1))
    expectStoredProfile(db, "u4", rpProfile("u4", 690), expectedWrite(rp = 717, tier = "Gold", division = "II", second = 1))
    expectStoredProfile(db, "u3", rpProfile("u3", 690), expectedWrite(rp = 690, tier = "Gold", division = "III", third = 1))
    expectStoredProfile(db, "u2", rpProfile("u2", 690), expectedWrite(rp = 682, tier = "Gold", division = "III", koz = 1))

    // The caller's own slice, and nothing else, rides the response (RD13).
    assertEquals(
      mapOf("previousRp" to 690, "rp" to 732, "delta" to 42),
      response["you"],
    )
  }

  /**
   * Source: SettlementTest.crossTierRankedSettlementAwardsNoRp
   * (authority-core SettlementTest line 1252). A Bronze-to-Gold table is
   * two tiers apart (> RD29's one-tier band), so it settles with no RP
   * progression — full stored rows prove RP, rank, shield and Highest
   * Rank unchanged while statistics still fold and the claim settles.
   */
  @Test
  fun crossTierTableAwardsNoRpButStillFoldsStatsOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val seeds = mapOf(
      "u1" to rpProfile("u1", 30),   // Bronze III
      "u2" to rpProfile("u2", 600),  // Gold III
      "u3" to rpProfile("u3", 640),  // Gold III
      "u4" to rpProfile("u4", 700),  // Gold II
    )
    seedProfiles(db, seeds)

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    assertEquals(true, response["settled"])
    assertEquals(false, response["corrected"])
    assertEquals(1, claimCount(db))

    // Claim movements: every seat's delta is 0.
    @Suppress("UNCHECKED_CAST")
    val movements = claimOf(db)["movements"] as Map<String, Any?>
    movements.forEach { (uid, movement) ->
      @Suppress("UNCHECKED_CAST")
      assertEquals(0, intOf((movement as Map<String, Any?>)["delta"]), "tier-gap no-award movement for $uid")
    }

    // RP, rank and Highest Rank unchanged; Games Played still folds.
    expectStoredProfile(db, "u1", seeds.getValue("u1"), expectedWrite(rp = 30, tier = "Bronze", division = "III", king = 1))
    expectStoredProfile(db, "u2", seeds.getValue("u2"), expectedWrite(rp = 600, tier = "Gold", division = "III", koz = 1))
    expectStoredProfile(db, "u3", seeds.getValue("u3"), expectedWrite(rp = 640, tier = "Gold", division = "III", third = 1))
    expectStoredProfile(db, "u4", seeds.getValue("u4"), expectedWrite(rp = 700, tier = "Gold", division = "II", second = 1))

    // The caller's own movement reports the withheld award truthfully.
    assertEquals(mapOf("previousRp" to 30, "rp" to 30, "delta" to 0), response["you"])
  }

  /**
   * Source: SettlementTest.oneTierGapStillAwardsRp
   * (authority-core SettlementTest line 1288). One tier apart is
   * RD29-eligible and must still award RP ( Bronze III + Silver III/II
   * is exactly one tier of width).
   */
  @Test
  fun oneTierGapStillAwardsRpOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val seeds = mapOf(
      "u1" to rpProfile("u1", 30),   // Bronze III
      "u2" to rpProfile("u2", 300),  // Silver III
      "u3" to rpProfile("u3", 350),  // Silver II
      "u4" to rpProfile("u4", 400),  // Silver II
    )
    seedProfiles(db, seeds)

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    assertEquals(true, response["settled"])
    assertEquals(1, claimCount(db))

    @Suppress("UNCHECKED_CAST")
    val movements = claimOf(db)["movements"] as Map<String, Any?>
    @Suppress("UNCHECKED_CAST")
    val deltas = movements.values.map { (it as Map<String, Any?>)["delta"] }
    assertTrue(deltas.any { ((it as Number).toInt()) != 0 }, "one tier apart must still award RP, was $movements")
    assertTrue(intOf(profileOf(db, "u1")["rp"]) != 30, "the King seat's stored RP must have moved")
  }

  /**
   * Source: RpApplicationTest.anUnplacedTableClampsItsLossesAtTheFloor
   * (line 344). No `rp` key = unplaced account (RD30): reads as 0,
   * Bronze III; losses floor at 0 with an effective delta of 0.
   */
  @Test
  fun anUnplacedTableClampsItsLossesAtTheFloorOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(db, uniformProfiles(null))

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u2", settleData())

    expectStoredProfile(db, "u1", rpProfile("u1", null), expectedWrite(rp = 30, tier = "Bronze", division = "III", king = 1, placementState = "NOT_STARTED"))
    expectStoredProfile(db, "u4", rpProfile("u4", null), expectedWrite(rp = 15, tier = "Bronze", division = "III", second = 1, placementState = "NOT_STARTED"))
    expectStoredProfile(db, "u2", rpProfile("u2", null), expectedWrite(rp = 0, tier = "Bronze", division = "III", koz = 1, placementState = "NOT_STARTED"))
    expectStoredProfile(db, "u3", rpProfile("u3", null), expectedWrite(rp = 0, tier = "Bronze", division = "III", third = 1, placementState = "NOT_STARTED"))

    // The KOZ seat's own view: effective delta is 0 at the floor.
    assertEquals(mapOf("previousRp" to 0, "rp" to 0, "delta" to 0), response["you"])
  }

  /**
   * Source: RpApplicationTest.aLegacyProfileSettlesOnItsDefaults
   * (line 771) — "rank: Unranked, rp: 0, no contract fields" is settled
   * on the NOT_STARTED/Bronze III defaults (our seeded doc is exactly
   * that shape after the merge) and the write owns only the 13 fields.
   */
  @Test
  fun aLegacyProfileSettlesOnItsDefaultsOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(db, uniformProfiles(0))

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", rpProfile("u1", 0), expectedWrite(rp = 30, tier = "Bronze", division = "III", king = 1, placementState = "NOT_STARTED"))
  }

  /**
   * Source: RpApplicationTest.aStrongerTablePaysMore (line 422). The
   * strength term alone: Bronze I (150, ordinal 2) pays KING 30 + 2×2 =
   * 34 where Bronze III pays 30; the weak-table baseline (delta 30) is
   * pinned in the same test.
   */
  @Test
  fun aStrongerTablePaysMoreOverRealSqlite() = runTest {
    val weakDb = freshDb()
    seedConverged(weakDb)
    seedProfiles(weakDb, uniformProfiles(0))
    val onWeak = settleOnce(DoSettlementDb(sqlHandle(weakDb)), "u1", settleData())
    assertEquals(30, (onWeak["you"] as Map<*, *>)["delta"])

    val strongDb = freshDb()
    seedConverged(strongDb)
    seedProfiles(strongDb, uniformProfiles(150))
    val onStrong = settleOnce(DoSettlementDb(sqlHandle(strongDb)), "u1", settleData())

    assertEquals(34, (onStrong["you"] as Map<*, *>)["delta"])
    expectStoredProfile(strongDb, "u1", rpProfile("u1", 150), expectedWrite(rp = 184, tier = "Bronze", division = "I", king = 1))
  }

  /**
   * Source: RpApplicationTest.aMixedTableIsAsymmetricBothWays
   * (line 460): one Bronze III vs three Bronze I. Every number derives
   * from RD5: u1 KING 48, u4 SECOND 163, u3 THIRD 139, u2 KOZ 125.
   */
  @Test
  fun aMixedTableIsAsymmetricBothWaysOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val seeds = mapOf(
      "u1" to rpProfile("u1", 0),
      "u2" to rpProfile("u2", 150),
      "u3" to rpProfile("u3", 150),
      "u4" to rpProfile("u4", 150),
    )
    seedProfiles(db, seeds)

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    assertEquals(mapOf("previousRp" to 0, "rp" to 48, "delta" to 48), response["you"])
    expectStoredProfile(db, "u1", seeds.getValue("u1"), expectedWrite(rp = 48, tier = "Bronze", division = "III", king = 1, placementState = "NOT_STARTED"))
    expectStoredProfile(db, "u4", seeds.getValue("u4"), expectedWrite(rp = 163, tier = "Bronze", division = "I", second = 1))
    // u3's peak defaults to the pre-match rung (Bronze I) and survives
    // the demotion down to Bronze II.
    expectStoredProfile(db, "u3", seeds.getValue("u3"), expectedWrite(rp = 139, tier = "Bronze", division = "II", third = 1, highestRankTier = "Bronze", highestRankDivision = "I"))
    expectStoredProfile(db, "u2", seeds.getValue("u2"), expectedWrite(rp = 125, tier = "Bronze", division = "II", koz = 1, highestRankTier = "Bronze", highestRankDivision = "I"))
  }

  /**
   * Source: RpApplicationTest.theHighestRankOnlyEverRaises (line 512):
   * a stored Platinum III peak survives a KING climbing to Gold II.
   */
  @Test
  fun theHighestRankOnlyEverRaisesOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val peaked = rpProfile("u1", 690, mapOf("highestRankTier" to "Platinum", "highestRankDivision" to "III"))
    seedProfiles(
      db,
      mapOf(
        "u1" to peaked,
        "u2" to rpProfile("u2", 690),
        "u3" to rpProfile("u3", 690),
        "u4" to rpProfile("u4", 690),
      ),
    )

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", peaked, expectedWrite(rp = 732, tier = "Gold", division = "II", king = 1, highestRankTier = "Platinum", highestRankDivision = "III"))
  }

  /**
   * Source: RpApplicationTest.aDemotionNeverLowersTheHighestRank
   * (line 546): one seeded peak (u2 Platinum III) and one defaulted peak
   * (u3 Bronze I), both demoting in the mixed table.
   */
  @Test
  fun aDemotionNeverLowersTheHighestRankOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val u2 = rpProfile("u2", 150, mapOf("highestRankTier" to "Platinum", "highestRankDivision" to "III"))
    val seeds = mapOf(
      "u1" to rpProfile("u1", 0),
      "u2" to u2,
      "u3" to rpProfile("u3", 150),
      "u4" to rpProfile("u4", 150),
    )
    seedProfiles(db, seeds)

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u2", u2, expectedWrite(rp = 125, tier = "Bronze", division = "II", koz = 1, highestRankTier = "Platinum", highestRankDivision = "III"))
    expectStoredProfile(db, "u3", seeds.getValue("u3"), expectedWrite(rp = 139, tier = "Bronze", division = "II", third = 1, highestRankTier = "Bronze", highestRankDivision = "I"))
  }

  /**
   * Source: RpApplicationTest.anArmedShieldHoldsTheRankOnDemotion
   * (line 588): u2 armed at 150 (Bronze I) in the mixed table; its KOZ
   * resolves to 125 (Bronze II) — the shield holds at 150, is consumed
   * (false), and both `you` and the claim report the held numbers.
   */
  @Test
  fun anArmedShieldHoldsTheRankOnDemotionOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val armed = rpProfile("u2", 150, mapOf("demotionShield" to true))
    seedProfiles(
      db,
      mapOf(
        "u1" to rpProfile("u1", 0),
        "u2" to armed,
        "u3" to rpProfile("u3", 150),
        "u4" to rpProfile("u4", 150),
      ),
    )

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u2", settleData())

    expectStoredProfile(db, "u2", armed, expectedWrite(rp = 150, tier = "Bronze", division = "I", koz = 1, demotionShield = false))
    assertEquals(mapOf("previousRp" to 150, "rp" to 150, "delta" to 0), response["you"])

    @Suppress("UNCHECKED_CAST")
    val movements = claimOf(db)["movements"] as Map<String, Any?>
    assertEquals(
      normalize(mapOf("previousRp" to 150, "rp" to 150, "delta" to 0)),
      normalize(movements.getValue("u2")),
      "the claim records the held movement, not the raw one",
    )
  }

  /**
   * Source: RpApplicationTest.anArmedPromotionKeepsItsShieldArmed
   * (line 630): u1 armed at 690, KING +42 → 732 (Gold II), RE-ARMED.
   */
  @Test
  fun anArmedPromotionKeepsItsShieldArmedOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val armed = rpProfile("u1", 690, mapOf("demotionShield" to true))
    seedProfiles(
      db,
      mapOf(
        "u1" to armed,
        "u2" to rpProfile("u2", 690),
        "u3" to rpProfile("u3", 690),
        "u4" to rpProfile("u4", 690),
      ),
    )

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", armed, expectedWrite(rp = 732, tier = "Gold", division = "II", king = 1, demotionShield = true))
    expectStoredProfile(db, "u4", rpProfile("u4", 690), expectedWrite(rp = 717, tier = "Gold", division = "II", second = 1))
  }

  /**
   * Source: RpApplicationTest.anArmedNeutralMatchConsumesTheShield
   * (line 665): u3 armed at 690, THIRD resolves to an effective 0 —
   * movement 0 spends the shield, demotionShield=false.
   */
  @Test
  fun anArmedNeutralMatchConsumesTheShieldOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val armed = rpProfile("u3", 690, mapOf("demotionShield" to true))
    seedProfiles(
      db,
      mapOf(
        "u1" to rpProfile("u1", 690),
        "u2" to rpProfile("u2", 690),
        "u3" to armed,
        "u4" to rpProfile("u4", 690),
      ),
    )

    settleOnce(DoSettlementDb(sqlHandle(db)), "u3", settleData())

    expectStoredProfile(db, "u3", armed, expectedWrite(rp = 690, tier = "Gold", division = "III", third = 1, demotionShield = false))
  }

  /**
   * Source: RpApplicationTest.aPlacementProfileAccumulatesNoStats
   * (line 697): u1 IN_PROGRESS — RP still resolves (+30 from the floor)
   * but every stored counter stays 0 (RD10). Non-placement seats fold
   * their one outcome in normally.
   */
  @Test
  fun aPlacementProfileAccumulatesNoStatsOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val placed = rpProfile("u1", null, mapOf("placementState" to "IN_PROGRESS"))
    seedProfiles(
      db,
      mapOf(
        "u1" to placed,
        "u2" to rpProfile("u2", null),
        "u3" to rpProfile("u3", null),
        "u4" to rpProfile("u4", null),
      ),
    )

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", placed, expectedWrite(rp = 30, tier = "Bronze", division = "III", placementState = "IN_PROGRESS", gamesPlayed = 0))
    expectStoredProfile(db, "u2", rpProfile("u2", null), expectedWrite(rp = 0, tier = "Bronze", division = "III", koz = 1, placementState = "NOT_STARTED"))
  }

  /**
   * Source: RpApplicationTest.seasonIdIsPreservedWhenCurrentAndAdoptedWhenAbsent
   * (line 736), s1 variant. With no season_state row, currentLazyResetSeason
   * is null and the alignment serves the bootstrap "s1": a present "s1" is
   * preserved, an absent one adopts "s1". The s2 variant is the next test.
   */
  @Test
  fun seasonIdIsPreservedWhenCurrentAndAdoptedWhenAbsentOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val current = rpProfile("u1", 690, mapOf("seasonId" to "s1"))
    seedProfiles(
      db,
      mapOf(
        "u1" to current,
        "u2" to rpProfile("u2", 690),
        "u3" to rpProfile("u3", 690),
        "u4" to rpProfile("u4", 690),
      ),
    )

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", current, expectedWrite(rp = 732, tier = "Gold", division = "II", king = 1, seasonId = "s1"))
    expectStoredProfile(db, "u2", rpProfile("u2", 690), expectedWrite(rp = 682, tier = "Gold", division = "III", koz = 1, seasonId = "s1"))
  }

  /**
   * Source: RpApplicationTest.seasonIdIsPreservedWhenCurrentAndAdoptedWhenAbsent
   * (line 736), s2 variant. seasons/current = {seasonId: "s2", status: "ACTIVE"}
   * snapshotted into season_state; u1 carries "s2" (preserved), u2 carries no
   * seasonId (adopts "s2"). Previously Unverified: the DO adapter had no
   * seasons/current backend. Now DoSettlementTx.currentLazyResetSeason reads
   * the season_state snapshot through the AuthorityError port of
   * lazyResetSeasonOf.
   */
  @Test
  fun seasonIdIsPreservedWhenCurrentS2AndAdoptedWhenAbsentOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedSeason(db, linkedMapOf<String, Any?>("seasonId" to "s2", "status" to "ACTIVE"))
    val current = rpProfile("u1", 690, mapOf("seasonId" to "s2"))
    seedProfiles(
      db,
      mapOf(
        "u1" to current,
        "u2" to rpProfile("u2", 690),
        "u3" to rpProfile("u3", 690),
        "u4" to rpProfile("u4", 690),
      ),
    )

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", current, expectedWrite(rp = 732, tier = "Gold", division = "II", king = 1, seasonId = "s2"))
    expectStoredProfile(db, "u2", rpProfile("u2", 690), expectedWrite(rp = 682, tier = "Gold", division = "III", koz = 1, seasonId = "s2"))
  }

  /**
   * A malformed seasons/current snapshot fails the WHOLE settlement closed:
   * no profile write, no claim. The season is adopted or reset, never guessed
   * (SettlementDb.kt alignSeatedProfilesToSeason; lazyResetSeasonOf port).
   */
  @Test
  fun aCorruptSeasonSingletonFailsTheSettlementClosedOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedSeason(db, linkedMapOf<String, Any?>("seasonId" to "s2", "status" to "PAUSED"))
    val seeds = uniformProfiles(690)
    seedProfiles(db, seeds)

    val error = assertFailsWith<AuthorityError> {
      settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())
    }
    assertEquals("failed-precondition", error.code)
    assertEquals(0, claimCount(db), "no claim may be written when the season cannot be read")
    for (uid in listOf("u1", "u2", "u3", "u4")) {
      assertEquals(seeds.getValue(uid), profileOf(db, uid), "profile for '$uid' must be untouched")
    }
  }

  /**
   * Source: RpApplicationTest.miniHalvesTheFinalDeltaOnce (line 806):
   * GM6's Mini ×0.5 applied once to the final delta, ties away from
   * zero (u4's +27 → +14 — 13.5 rounds up).
   */
  @Test
  fun miniHalvesTheFinalDeltaOnceOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db, matchFields(gameType = "MINI"))
    seedProfiles(db, uniformProfiles(690))

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", rpProfile("u1", 690), expectedWrite(rp = 711, tier = "Gold", division = "II", king = 1))
    expectStoredProfile(db, "u4", rpProfile("u4", 690), expectedWrite(rp = 704, tier = "Gold", division = "II", second = 1))
    expectStoredProfile(db, "u3", rpProfile("u3", 690), expectedWrite(rp = 690, tier = "Gold", division = "III", third = 1))
    expectStoredProfile(db, "u2", rpProfile("u2", 690), expectedWrite(rp = 686, tier = "Gold", division = "III", koz = 1))
  }

  /**
   * Source: RpApplicationTest.aKingTableSettlesAtTheCeiling (line 1563):
   * strength 36 at ordinal 18 — KING 30+36=66 → 3066, SECOND 51 → 3051,
   * THIRD/KOZ base clamped at 0 by the sign rule (stay 3000).
   */
  @Test
  fun aKingTableSettlesAtTheCeilingOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    val kingEarly = mapOf("tier" to "King", "division" to "")
    seedProfiles(
      db,
      listOf("u1", "u2", "u3", "u4").associateWith { rpProfile(it, 3000, kingEarly) },
    )

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    expectStoredProfile(db, "u1", rpProfile("u1", 3000, kingEarly), expectedWrite(rp = 3066, tier = "King", division = "", king = 1))
    expectStoredProfile(db, "u4", rpProfile("u4", 3000, kingEarly), expectedWrite(rp = 3051, tier = "King", division = "", second = 1))
    expectStoredProfile(db, "u3", rpProfile("u3", 3000, kingEarly), expectedWrite(rp = 3000, tier = "King", division = "", third = 1))
    expectStoredProfile(db, "u2", rpProfile("u2", 3000, kingEarly), expectedWrite(rp = 3000, tier = "King", division = "", koz = 1))
    assertEquals(mapOf("previousRp" to 3000, "rp" to 3066, "delta" to 66), response["you"])
  }

  // ══ Section 2: ledger/claim goldens over real SQLite ═══════════════════

  /**
   * Source: SettlementTest.agreedSettleAppendsAppliedRecordWithoutDetector
   * (authority-core SettlementTest line 1404) + RpApplicationTest's
   * theLedgerRowDoesNotGainMovements (line 1380). The CORRECTED half of
   * this is pinned in DoStorageTest; the APPLIED payload fields (and
   * that the audit row never gains movements/you) are missing there.
   */
  @Test
  fun anAgreedSettleStagesOneAppliedOutboxEventAndAReplayStagesNone() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(db, uniformProfiles(690))

    val adapter = DoSettlementDb(sqlHandle(db))
    settleOnce(adapter, "u1", settleData())
    settleOnce(adapter, "u2", settleData())

    val rows = outboxRows(db)
    assertEquals(1, rows.size, "one settlement ⇒ one rankedLedger outbox row; the replay appends nothing")
    val row = rows.single()
    assertEquals("m1", row["event_key"])
    assertEquals("rankedLedger", row["kind"])
    assertEquals("m1", row["match_id"])
    assertEquals("u1", row["uid"])

    @Suppress("UNCHECKED_CAST")
    val payload = row["payload"] as Map<String, Any?>
    assertEquals("APPLIED", payload["outcomeKind"])
    assertEquals(false, payload["corrected"])
    assertEquals("m1", payload["matchId"])
    assertEquals("RANKED", payload["mode"])
    assertEquals("FULL", payload["gameType"])
    assertEquals(listOf("u1", "u2", "u3", "u4"), payload["players"])
    assertEquals("u1", payload["settledBy"])
    assertEquals(emptyList<String>(), payload["changedSeats"])
    assertEquals(false, payload["winnerChanged"])
    assertNull(payload["movements"], "the ledger row stays the settlement shape — no movements")
    assertNull(payload["you"], "a stored you is a stored leak")
    assertTrue(payload["appendedAt"] is Number, "the sentinel must resolve to epoch millis at the DO boundary")
    assertTrue((row["occurred_at"] as Long) > 0, "occurred_at must be a positive epoch")
  }

  /**
   * Source: RpApplicationTest.progressionFollowsTheRecomputeNotTheClaim
   * (line 1343): the cheated claim (p2=99) costs the cheater the invented
   * award — KOZ −8 follows the recomputed table — and the claim still
   * documents what the client claimed.
   */
  @Test
  fun progressionFollowsTheRecomputeNotTheClaimOverRealSqlite() = runTest {
    val db = freshDb()
    val cheated = mapOf("p1" to 25, "p2" to 99, "p3" to 12, "p4" to 14)
    seedConverged(db, matchFields(finalScores = cheated))
    seedProfiles(db, uniformProfiles(690))

    val response = settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    assertEquals(true, response["corrected"])
    assertEquals(mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14), response["finalScores"])
    assertEquals(8, versionColumn(db), "the correction bumps version exactly once")
    expectStoredProfile(db, "u2", rpProfile("u2", 690), expectedWrite(rp = 682, tier = "Gold", division = "III", koz = 1))

    // The recorded outcome still documents what the client claimed.
    @Suppress("UNCHECKED_CAST")
    val outcome = claimOf(db)["outcome"] as Map<String, Any?>
    assertEquals(99, intOf((outcome["claimedScores"] as Map<String, Any?>)["p2"]))

    // The outbox payload carries the claimed-vs-final diff (the R25
    // signature): same match now stages CORRECTED with changedSeats [p2].
    val rows = outboxRows(db)
    assertEquals(1, rows.size)
    @Suppress("UNCHECKED_CAST")
    val payload = rows.single()["payload"] as Map<String, Any?>
    assertEquals("CORRECTED", payload["outcomeKind"])
    assertEquals(99, intOf((payload["claimedScores"] as Map<String, Any?>)["p2"]))
    assertEquals(-11, intOf((payload["finalScores"] as Map<String, Any?>)["p2"]))
    assertEquals(listOf("p2"), payload["changedSeats"])
    assertEquals(false, payload["winnerChanged"])
  }

  /**
   * Source: SettlementTest.recomputeFailureAppendsFailedRecordThenThrows
   * (authority-core SettlementTest line 1442): an incomplete history
   * fails closed AND stages exactly one FAILED outbox event, then throws.
   */
  @Test
  fun aRecomputeFailureStagesOneFailedOutboxEventOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(
      db,
      matchFields(
        completedRound = 2,
        finalScores = mapOf("p1" to 0, "p2" to 0, "p3" to 0, "p4" to 0),
      ),
    )
    seedProfiles(db, uniformProfiles(690))

    val error = assertFailsWith<AuthorityError> {
      settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())
    }

    assertEquals("failed-precondition", error.code)
    assertEquals(0, claimCount(db))
    assertEquals(7, versionColumn(db))

    val rows = outboxRows(db)
    assertEquals(1, rows.size, "one failure ⇒ one FAILED rankedLedger outbox row")
    val row = rows.single()
    assertEquals("m1-fail-HISTORY_INCOMPLETE", row["event_key"])
    assertEquals("m1", row["match_id"])
    assertEquals("u1", row["uid"])
    @Suppress("UNCHECKED_CAST")
    val payload = row["payload"] as Map<String, Any?>
    assertEquals("FAILED", payload["outcomeKind"])
    assertEquals("HISTORY_INCOMPLETE", payload["failureReason"])
    assertEquals("u1", payload["settledBy"])
    assertTrue(payload["appendedAt"] is Number, "the sentinel must resolve to epoch millis")
  }

  /**
   * Source: SettlementTest.malformedArchiveAppendsFailedRecord
   * (authority-core SettlementTest line 1467): a malformed archive is
   * corrupt history — the same FAILED ledger record, HISTORY_CORRUPT.
   */
  @Test
  fun aMalformedArchiveStagesOneFailedOutboxEventOverRealSqlite() = runTest {
    val db = freshDb()
    seedMatch(db, "m1", matchFields())
    seedArchive(
      db, "m1", 1,
      mapOf(
        "round" to 1,
        "cardLog" to listOf(mapOf("seatId" to "p1", "round" to 1)),
        "biddingLog" to emptyList<String>(),
      ),
    )
    seedProfiles(db, uniformProfiles(690))

    val error = assertFailsWith<AuthorityError> {
      settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())
    }

    assertEquals("failed-precondition", error.code)
    assertTrue(
      error.message.contains("roundArchive/1 is malformed"),
      "unexpected message: ${error.message}",
    )
    assertEquals(0, claimCount(db))

    val rows = outboxRows(db)
    assertEquals(1, rows.size)
    assertEquals("m1-fail-HISTORY_CORRUPT", rows.single()["event_key"])
    @Suppress("UNCHECKED_CAST")
    val payload = rows.single()["payload"] as Map<String, Any?>
    assertEquals("FAILED", payload["outcomeKind"])
    assertEquals("HISTORY_CORRUPT", payload["failureReason"])
  }

  /**
   * Source: SettlementTest.statsOnlyAndDeniedAttemptsAppendNothing
   * (authority-core SettlementTest line 1501). DoStorageTest pins the
   * counters and the non-member claimCount; the missing half — both
   * paths stage NO ledger event — is asserted here.
   */
  @Test
  fun statsOnlyAndDeniedAttemptsStageNoLedgerOverRealSqlite() = runTest {
    // ROOM: settles stats-only, counters fold, RP untouched, no outbox.
    val roomDb = freshDb()
    seedMatch(roomDb, "m1", matchFields(mode = "ROOM"))
    seedProfiles(roomDb, uniformProfiles(690))
    val roomAdapter = DoSettlementDb(sqlHandle(roomDb))

    val roomResponse = settleOnce(roomAdapter, "u1", settleData())
    assertEquals(true, roomResponse["settled"])
    assertNull(roomResponse["you"], "a stats-only settle reports no RP movement")
    assertEquals(1, intOf(profileOf(roomDb, "u1")["rankedGamesPlayed"]))
    assertEquals(1, intOf(profileOf(roomDb, "u1")["rankedKingCount"]))
    assertEquals(690, intOf(profileOf(roomDb, "u1")["rp"]), "a ROOM completion never folds RP")
    assertEquals(1, claimCount(roomDb))
    assertEquals(0, outboxRows(roomDb).size, "a stats-only settle never stages a ledger event")

    // Denied: a non-member dies before any write and stages nothing.
    val deniedDb = freshDb()
    seedConverged(deniedDb)
    seedProfiles(deniedDb, uniformProfiles(690))
    val deniedAdapter = DoSettlementDb(sqlHandle(deniedDb))

    val denied = assertFailsWith<AuthorityError> {
      settleOnce(deniedAdapter, "stranger", settleData())
    }
    assertEquals("permission-denied", denied.code)
    assertEquals(0, claimCount(deniedDb))
    assertEquals(0, outboxRows(deniedDb).size, "a denied attempt never stages a ledger event")
  }

  /**
   * Source: RpApplicationTest.theClaimRecordsAllFourMovements
   * (line 1403): the admin-only claim document holds all four
   * movements, keyed by uid, each exactly {previousRp, rp, delta} —
   * and nothing else; the outcome is caller-neutral (no `you`).
   */
  @Test
  fun theClaimRecordsAllFourMovementsOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(
      db,
      mapOf(
        "u1" to rpProfile("u1", 0),
        "u2" to rpProfile("u2", 150),
        "u3" to rpProfile("u3", 150),
        "u4" to rpProfile("u4", 150),
      ),
    )

    settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())

    val claim = claimOf(db)
    assertEquals(setOf("settledBy", "settledAt", "outcome", "movements"), claim.keys)
    assertEquals("u1", claim["settledBy"])
    assertTrue(claim["settledAt"] is Number, "settledAt resolves to epoch millis at the DO boundary")

    @Suppress("UNCHECKED_CAST")
    val outcome = claim["outcome"] as Map<String, Any?>
    assertNull(outcome["you"], "the stored outcome never carries the caller's slice")

    @Suppress("UNCHECKED_CAST")
    val movements = claim["movements"] as Map<String, Any?>
    assertEquals(setOf("u1", "u2", "u3", "u4"), movements.keys)
    assertEquals(
      normalize(mapOf("previousRp" to 0, "rp" to 48, "delta" to 48)),
      normalize(movements.getValue("u1")),
    )
    assertEquals(
      normalize(mapOf("previousRp" to 150, "rp" to 125, "delta" to -25)),
      normalize(movements.getValue("u2")),
    )
    movements.forEach { (uid, movement) ->
      @Suppress("UNCHECKED_CAST")
      assertEquals(setOf("previousRp", "rp", "delta"), (movement as Map<String, Any?>).keys, "movement for '$uid'")
    }
  }

  /**
   * Source: RpApplicationTest.aSecondCallerGetsOnlyItsOwnMovement
   * (line 870): one claim, replayed by two callers; each sees only its
   * own numbers, and the response never carries the four-seat table.
   * (DoStorageTest's replay asserts `replayed`; the per-caller slice is
   * the missing half.)
   */
  @Test
  fun aSecondCallerGetsOnlyItsOwnMovementOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(db, uniformProfiles(690))

    val adapter = DoSettlementDb(sqlHandle(db))
    val asU1 = settleOnce(adapter, "u1", settleData())
    val asU3 = settleOnce(adapter, "u3", settleData())

    assertEquals(mapOf("previousRp" to 690, "rp" to 732, "delta" to 42), asU1["you"])
    assertEquals(mapOf("previousRp" to 690, "rp" to 690, "delta" to 0), asU3["you"])
    assertNull(asU1["movements"], "the four-seat table is never returned to a client")
    assertNull(asU3["movements"], "the four-seat table is never returned to a client")

    @Suppress("UNCHECKED_CAST")
    val outcome = claimOf(db)["outcome"] as Map<String, Any?>
    assertNull(outcome["you"], "the stored claim is caller-neutral")
    assertEquals("u1", claimOf(db)["settledBy"])
    assertEquals(1, outboxRows(db).size, "the replay stages no second ledger event")
  }

  /**
   * Source: RpApplicationTest.aLegacyClaimReplaysWithoutAYou
   * (line 907): a claim recorded before progression existed (no
   * `movements`) still replays — with no `you`, no profile fold, and no
   * ledger event.
   */
  @Test
  fun aLegacyClaimReplaysWithoutAYouOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(db, uniformProfiles(690))
    val golden = mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14)
    val recorded = linkedMapOf<String, Any?>(
      "ok" to true,
      "settled" to true,
      "replayed" to false,
      "matchId" to "m1",
      "corrected" to false,
      "finalScores" to golden,
      "winnerIds" to listOf("p1"),
      "claimedScores" to golden,
      "claimedWinners" to listOf("p1"),
      "rounds" to 1,
    )
    insertClaimRaw(db, "m1", toJson(mapOf("settledBy" to "u1", "outcome" to recorded)))

    val replay = settleOnce(DoSettlementDb(sqlHandle(db)), "u2", settleData())

    assertEquals(true, replay["replayed"])
    assertNull(replay["you"], "a claim with no movements replays with no you")
    assertEquals(golden, normalize(replay["finalScores"]))
    assertEquals(690, intOf(profileOf(db, "u1")["rp"]), "a refused-replay fold must not move any stored profile")
    assertEquals(0, outboxRows(db).size, "a replay never stages a ledger event")
  }

  /**
   * Source: RpApplicationTest.aCorruptRecordedMovementRefusesTheReplay
   * (line 1637, first shape ported): a stored fractional movement is
   * corruption, not truncation — the replay refuses before any write.
   * (The other two corrupt shapes go through the exact same
   * wholeNumberInRange gate in youOf/movementNumber and are pinned
   * there on the fake port.)
   */
  @Test
  fun aCorruptRecordedMovementRefusesTheReplayOverRealSqlite() = runTest {
    val db = freshDb()
    seedConverged(db)
    seedProfiles(db, uniformProfiles(690))
    val golden = mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14)
    val recorded = linkedMapOf<String, Any?>(
      "ok" to true, "settled" to true, "replayed" to false,
      "matchId" to "m1", "corrected" to false,
      "finalScores" to golden, "winnerIds" to listOf("p1"),
      "claimedScores" to golden, "claimedWinners" to listOf("p1"), "rounds" to 1,
    )
    val movement = mapOf("previousRp" to 690.5, "rp" to 732, "delta" to 42)
    insertClaimRaw(
      db, "m1",
      toJson(mapOf("settledBy" to "u1", "outcome" to recorded, "movements" to mapOf("u1" to movement))),
    )

    val error = assertFailsWith<AuthorityError> {
      settleOnce(DoSettlementDb(sqlHandle(db)), "u1", settleData())
    }

    assertEquals("failed-precondition", error.code)
    assertTrue(error.message.contains("replay for 'u1'"), "message must name the replay: ${error.message}")
    assertEquals(690, intOf(profileOf(db, "u1")["rp"]), "a refused replay writes no profile")
    assertEquals(0, outboxRows(db).size, "a refused replay stages no ledger event")
  }

  // ══ Section 3: pure SettlementLedger goldens ════════════════════════════
  //
  // SettlementLedgerTest (:functions) was written against the same
  // :authority-core SettlementLedger object, which today has zero
  // authority-core coverage. The goldens below are that class's shapes
  // moved per D9: record schema, deterministic ids, append targets,
  // the R25 repeat detector, fail-closed parse, ASCII console lines and
  // the best-effort hook wiring. Pure logic — no SQLite; the storage
  // behaviour the detector never participates in is §2.

  private fun ledgerMatch(matchId: String = "m1"): ConvergedMatch = ConvergedMatch(
    matchId = matchId,
    mode = MatchMode.RANKED,
    status = "complete",
    order = listOf("p1", "p2", "p3", "p4"),
    players = listOf("u1", "u2", "u3", "u4"),
    dealerSeatFinal = "p1",
    gameType = GameType.FULL,
    classic = false,
    completedRound = 1,
    maxRounds = 1,
    claimedScores = mapOf("p1" to 25, "p2" to -1, "p3" to 12, "p4" to 14),
    claimedWinners = listOf("p1"),
    archives = emptyList(),
  )

  private fun ledgerRecomputed(
    finalScores: Map<String, Int> = mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14),
    winnerIds: List<String> = listOf("p1"),
    claimedScores: Map<String, Int> = mapOf("p1" to 25, "p2" to -1, "p3" to 12, "p4" to 14),
    claimedWinners: List<String> = listOf("p1"),
    corrected: Boolean = true,
  ): RecomputedMatch = RecomputedMatch(
    finalScores = finalScores,
    winnerIds = winnerIds,
    rounds = 1,
    corrected = corrected,
    claimedScores = claimedScores,
    claimedWinners = claimedWinners,
  )

  private fun ledgerEntry(
    matchId: String,
    players: List<String>,
    settledBy: String,
    outcomeKind: String = SettlementLedger.OUTCOME_CORRECTED,
  ): SettlementLedger.LedgerEntry =
    SettlementLedger.LedgerEntry(matchId, players, settledBy, outcomeKind)

  /** Source: SettlementLedgerTest.settlementRecordPinsTheSchemaShape (line 70). */
  @Test
  fun settlementRecordPinsTheSchemaShape() {
    val record = SettlementLedger.settlementRecord(ledgerMatch(), ledgerRecomputed(), "u1")
    assertEquals(
      setOf(
        "schemaVersion", "matchId", "mode", "gameType", "players",
        "outcomeKind", "corrected", "settledBy", "rounds",
        "claimedScores", "claimedWinners", "finalScores", "winnerIds",
        "changedSeats", "winnerChanged", "appendedAt",
      ),
      record.keys,
    )
    assertEquals(1, record["schemaVersion"])
    assertEquals("m1", record["matchId"])
    assertEquals("RANKED", record["mode"])
    assertEquals("FULL", record["gameType"])
    assertEquals(listOf("u1", "u2", "u3", "u4"), record["players"])
    assertEquals("CORRECTED", record["outcomeKind"])
    assertEquals(true, record["corrected"])
    assertEquals("u1", record["settledBy"])
    assertEquals(1, record["rounds"])
    assertEquals(mapOf("p1" to 25, "p2" to -1, "p3" to 12, "p4" to 14), record["claimedScores"])
    assertEquals(mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14), record["finalScores"])
    assertEquals(listOf("p2"), record["changedSeats"])
    assertEquals(false, record["winnerChanged"])
    assertTrue(record["appendedAt"] != null, "server timestamp sentinel must be present")
  }

  /** Source: SettlementLedgerTest.appliedRecordHasAnEmptyCorrectionDelta (line 98). */
  @Test
  fun appliedRecordHasAnEmptyCorrectionDelta() {
    val agreed = mapOf("p1" to 25, "p2" to -1, "p3" to 12, "p4" to 14)
    val record = SettlementLedger.settlementRecord(
      ledgerMatch(),
      ledgerRecomputed(finalScores = agreed, corrected = false),
      "u1",
    )
    assertEquals("APPLIED", record["outcomeKind"])
    assertEquals(false, record["corrected"])
    assertEquals(emptyList<String>(), record["changedSeats"])
    assertEquals(false, record["winnerChanged"])
  }

  /** Source: SettlementLedgerTest.correctedRecordCarriesTheClaimedVersusFinalDiff (line 112). */
  @Test
  fun correctedRecordCarriesTheClaimedVersusFinalDiff() {
    val record = SettlementLedger.settlementRecord(ledgerMatch(), ledgerRecomputed(), "u1")
    assertEquals(listOf("p2"), record["changedSeats"])

    val flipped = SettlementLedger.settlementRecord(
      ledgerMatch(),
      ledgerRecomputed(winnerIds = listOf("p2"), claimedWinners = listOf("p1")),
      "u2",
    )
    assertEquals(true, flipped["winnerChanged"])
  }

  /** Source: SettlementLedgerTest.failureRecordPinsTheSchemaShape (line 127). */
  @Test
  fun failureRecordPinsTheSchemaShape() {
    val record = SettlementLedger.failureRecord(
      ledgerMatch(),
      "u1",
      Settlement.Reason.HISTORY_INCOMPLETE,
      "settleMatch: roundArchive/2 is absent.",
    )
    assertEquals(
      setOf(
        "schemaVersion", "matchId", "mode", "gameType", "players",
        "outcomeKind", "settledBy", "failureReason", "failureMessage",
        "appendedAt",
      ),
      record.keys,
    )
    assertEquals("FAILED", record["outcomeKind"])
    assertEquals("HISTORY_INCOMPLETE", record["failureReason"])
    assertEquals("settleMatch: roundArchive/2 is absent.", record["failureMessage"])
    assertEquals("u1", record["settledBy"])
  }

  /** Source: SettlementLedgerTest.ledgerDocIdIsEventScopedAndDeterministic (line 149). */
  @Test
  fun ledgerDocIdIsEventScopedAndDeterministic() {
    val settlement = SettlementLedger.settlementRecord(ledgerMatch(), ledgerRecomputed(), "u1")
    assertEquals("m1", SettlementLedger.ledgerDocId(settlement))

    val failure = SettlementLedger.failureRecord(
      ledgerMatch(),
      "u1",
      Settlement.Reason.HISTORY_INCOMPLETE,
      "x",
    )
    assertEquals("m1-fail-HISTORY_INCOMPLETE", SettlementLedger.ledgerDocId(failure))
    assertEquals(SettlementLedger.ledgerDocId(failure), SettlementLedger.ledgerDocId(failure))

    assertNull(SettlementLedger.ledgerDocId(mapOf("outcomeKind" to "FAILED")))
  }

  /** Source: SettlementLedgerTest.onlyCorrectionsMaterializeIntoTheDetectorWindow (line 166). */
  @Test
  fun onlyCorrectionsMaterializeIntoTheDetectorWindow() {
    val corrected = SettlementLedger.settlementRecord(ledgerMatch(), ledgerRecomputed(), "u1")
    assertEquals(
      listOf(SettlementLedger.COLLECTION, SettlementLedger.COLLECTION_CORRECTIONS),
      SettlementLedger.appendTargets(corrected),
      "a CORRECTED row must be readable by the detector, so it goes in the window too",
    )

    val agreed = mapOf("p1" to 25, "p2" to -1, "p3" to 12, "p4" to 14)
    val applied = SettlementLedger.settlementRecord(
      ledgerMatch(),
      ledgerRecomputed(finalScores = agreed, claimedScores = agreed, corrected = false),
      "u1",
    )
    val failure = SettlementLedger.failureRecord(
      ledgerMatch(),
      "u1",
      Settlement.Reason.HISTORY_INCOMPLETE,
      "x",
    )
    assertEquals(listOf(SettlementLedger.COLLECTION), SettlementLedger.appendTargets(applied))
    assertEquals(listOf(SettlementLedger.COLLECTION), SettlementLedger.appendTargets(failure))
  }

  /** Source: SettlementLedgerTest.detectRepeatsFlagsTheSamePlayerAcrossCorrections (line 195). */
  @Test
  fun detectRepeatsFlagsTheSamePlayerAcrossCorrections() {
    val signatures = SettlementLedger.detectRepeats(
      listOf(
        ledgerEntry("m1", listOf("u1", "u2", "u3", "u4"), "u1"),
        ledgerEntry("m2", listOf("u2", "u5", "u6", "u7"), "u5"),
      ),
    )
    assertEquals(
      listOf(SettlementLedger.RepeatSignature(SettlementLedger.KIND_PLAYER, listOf("u2"), 2)),
      signatures,
    )
  }

  /** Source: SettlementLedgerTest.detectRepeatsFlagsTheSameTable (line 209). */
  @Test
  fun detectRepeatsFlagsTheSameTable() {
    val signatures = SettlementLedger.detectRepeats(
      listOf(
        ledgerEntry("m1", listOf("u4", "u1", "u2", "u3"), "u1"),
        ledgerEntry("m2", listOf("u3", "u4", "u1", "u2"), "u2"),
      ),
    )
    assertTrue(
      signatures.contains(
        SettlementLedger.RepeatSignature(
          SettlementLedger.KIND_TABLE,
          listOf("u1", "u2", "u3", "u4"),
          2,
        ),
      ),
      "expected a TABLE signature but was $signatures",
    )
    assertTrue(
      signatures.contains(SettlementLedger.RepeatSignature(SettlementLedger.KIND_PLAYER, listOf("u1"), 2)),
      "expected a PLAYER signature but was $signatures",
    )
  }

  /** Source: SettlementLedgerTest.singleCorrectionIsNotARepeat (line 234). */
  @Test
  fun singleCorrectionIsNotARepeat() {
    assertEquals(
      emptyList(),
      SettlementLedger.detectRepeats(listOf(ledgerEntry("m1", listOf("u1", "u2", "u3", "u4"), "u1"))),
    )
    assertEquals(emptyList(), SettlementLedger.detectRepeats(emptyList()))
  }

  /** Source: SettlementLedgerTest.appliedAndFailedEntriesDoNotCount (line 243). */
  @Test
  fun appliedAndFailedEntriesDoNotCount() {
    val entries = listOf(
      ledgerEntry("m1", listOf("u1", "u2", "u3", "u4"), "u1", SettlementLedger.OUTCOME_CORRECTED),
      ledgerEntry("m2", listOf("u1", "u2", "u3", "u4"), "u1", SettlementLedger.OUTCOME_APPLIED),
      ledgerEntry("m3", listOf("u1", "u2", "u3", "u4"), "u1", SettlementLedger.OUTCOME_FAILED),
    )
    assertEquals(emptyList(), SettlementLedger.detectRepeats(entries))
  }

  /** Source: SettlementLedgerTest.theSameMatchNeverDoubleCounts (line 253). */
  @Test
  fun theSameMatchNeverDoubleCounts() {
    val entries = listOf(
      ledgerEntry("m1", listOf("u1", "u2", "u3", "u4"), "u1"),
      ledgerEntry("m1", listOf("u1", "u2", "u3", "u4"), "u1"),
    )
    assertEquals(emptyList(), SettlementLedger.detectRepeats(entries))
  }

  /** Source: SettlementLedgerTest.parseEntryFailsClosedAndRoundTrips (line 262). */
  @Test
  fun parseEntryFailsClosedAndRoundTrips() {
    assertNull(SettlementLedger.parseEntry(null))
    assertNull(SettlementLedger.parseEntry(mapOf("matchId" to "m1")))
    assertNull(
      SettlementLedger.parseEntry(
        mapOf(
          "matchId" to "m1",
          "outcomeKind" to "CORRECTED",
          "settledBy" to "u1",
          "players" to listOf("u1", 2),
        ),
      ),
    )
    val parsed = SettlementLedger.parseEntry(
      mapOf(
        "matchId" to "m1",
        "outcomeKind" to "CORRECTED",
        "settledBy" to "u1",
        "players" to listOf("u1", "u2"),
      ),
    )
    assertEquals(
      SettlementLedger.LedgerEntry("m1", listOf("u1", "u2"), "u1", "CORRECTED"),
      parsed,
    )
  }

  /** Source: SettlementLedgerTest.consoleLinesAreAsciiAndGreppable (line 423). */
  @Test
  fun consoleLinesAreAsciiAndGreppable() {
    val corrected = SettlementLedger.settleLine(
      SettlementLedger.settlementRecord(ledgerMatch(), ledgerRecomputed(), "u1"),
    )
    assertTrue(
      corrected.startsWith("S62_SETTLE outcome=CORRECTED matchId=m1 players=u1,u2,u3,u4"),
      "was $corrected",
    )

    val failed = SettlementLedger.settleLine(
      SettlementLedger.failureRecord(
        ledgerMatch(),
        "u1",
        Settlement.Reason.HISTORY_INCOMPLETE,
        "x",
      ),
    )
    assertTrue(
      failed.startsWith(
        "S62_SETTLE outcome=FAILED matchId=m1 players=u1,u2,u3,u4 reason=HISTORY_INCOMPLETE",
      ),
      "was $failed",
    )

    val repeat = SettlementLedger.repeatLine(
      SettlementLedger.RepeatSignature(SettlementLedger.KIND_TABLE, listOf("u1", "u2"), 2),
    )
    assertEquals("S62_REPEAT kind=TABLE key=u1+u2 occurrences=2", repeat)

    assertEquals("S62_SETTLE outcome=NOOP matchId=m1 mode=ROOM", SettlementLedger.noOpLine("m1", "ROOM"))
    assertEquals(
      "S62_SETTLE outcome=DENIED matchId=m1 uid=u9 reason=NOT_MEMBER",
      SettlementLedger.deniedLine("m1", "u9", "NOT_MEMBER"),
    )

    for (line in listOf(corrected, failed, repeat)) {
      assertTrue(line.all { it.code < 128 }, "non-ASCII in $line")
    }
  }

  /**
   * The wired hook (append -> bounded window -> detector), via a fake
   * that answers the way AdminSettlementDb does — sources:
   * oneCorrectionThroughTheHookIsNotARepeat (line 321),
   * aSecondCorrectionAtTheSameTableIsReportedByTheHook (line 333),
   * aRepeatSurvivesAFloodOfCleanSettlesBetweenTheCorrections (line 357),
   * anAgreedSettleAppendsButNeverReadsTheWindow (line 397),
   * aWindowReadFailureIsLoggedAndTheSettlementStands (line 414).
   *
   * On the DO path the window read is `unimplemented` (DoSettlementDb.
   * readCorrectionWindow) and the detector is silent by design; that
   * half is covered by the §2 outbox tests. This fake exercises the
   * Admin-shaped window, i.e. the pure wiring contract.
   */
  private class FakeLedgerDb : SettlementDb {
    val appends = mutableListOf<Map<String, Any?>>()
    var windowReads = 0
    var windowThrows = false

    override suspend fun readMatch(matchId: String): Map<String, Any?>? = null

    override suspend fun readArchives(matchId: String): Map<String, Map<String, Any?>> = emptyMap()

    override suspend fun <T> transact(block: suspend (SettlementDb.SettlementTx) -> T): T =
      throw IllegalStateException("the ledger hook never transacts")

    override suspend fun appendLedger(record: Map<String, Any?>) {
      appends.add(record)
    }

    override suspend fun readCorrectionWindow(): List<Map<String, Any?>> {
      windowReads++
      if (windowThrows) throw IllegalStateException("ledger window failed (test)")
      return appends.filter { it["outcomeKind"] == SettlementLedger.OUTCOME_CORRECTED }.reversed()
    }
  }

  @Test
  fun oneCorrectionThroughTheHookIsNotARepeat() = runTest {
    val db = FakeLedgerDb()
    val signatures = SettlementLedger.recordSettlement(db, ledgerMatch(), ledgerRecomputed(), "u1")
    assertEquals(1, db.appends.size)
    assertEquals("CORRECTED", db.appends[0]["outcomeKind"])
    assertEquals(1, db.windowReads)
    assertEquals(emptyList(), signatures)
  }

  @Test
  fun aSecondCorrectionAtTheSameTableIsReportedByTheHook() = runTest {
    val db = FakeLedgerDb()
    SettlementLedger.recordSettlement(db, ledgerMatch(), ledgerRecomputed(), "u1")
    val signatures = SettlementLedger.recordSettlement(
      db,
      ledgerMatch().copy(matchId = "m2"),
      ledgerRecomputed(),
      "u1",
    )
    assertEquals(2, db.appends.size)
    assertEquals(
      listOf(
        SettlementLedger.RepeatSignature(
          SettlementLedger.KIND_TABLE,
          listOf("u1", "u2", "u3", "u4"),
          2,
        ),
      ),
      signatures.filter { it.kind == SettlementLedger.KIND_TABLE },
    )
    assertEquals(4, signatures.count { it.kind == SettlementLedger.KIND_PLAYER })
  }

  @Test
  fun aRepeatSurvivesAFloodOfCleanSettlesBetweenTheCorrections() = runTest {
    val db = FakeLedgerDb()
    val agreed = mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14)
    SettlementLedger.recordSettlement(db, ledgerMatch(), ledgerRecomputed(), "u1")

    repeat(60) { index ->
      SettlementLedger.recordSettlement(
        db,
        ledgerMatch().copy(matchId = "a$index"),
        ledgerRecomputed(finalScores = agreed, claimedScores = agreed, corrected = false),
        "u$index",
      )
    }

    val signatures = SettlementLedger.recordSettlement(
      db,
      ledgerMatch().copy(matchId = "m2"),
      ledgerRecomputed(),
      "u1",
    )
    assertEquals(
      listOf(
        SettlementLedger.RepeatSignature(
          SettlementLedger.KIND_TABLE,
          listOf("u1", "u2", "u3", "u4"),
          2,
        ),
      ),
      signatures.filter { it.kind == SettlementLedger.KIND_TABLE },
    )
    assertEquals(62, db.appends.size)
    assertEquals(2, db.windowReads)
  }

  @Test
  fun anAgreedSettleAppendsButNeverReadsTheWindow() = runTest {
    val db = FakeLedgerDb()
    val agreed = mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14)
    val signatures = SettlementLedger.recordSettlement(
      db,
      ledgerMatch(),
      ledgerRecomputed(finalScores = agreed, claimedScores = agreed, corrected = false),
      "u1",
    )
    assertEquals(1, db.appends.size)
    assertEquals("APPLIED", db.appends[0]["outcomeKind"])
    assertEquals(0, db.windowReads)
    assertEquals(emptyList(), signatures)
  }

  @Test
  fun aWindowReadFailureIsLoggedAndTheSettlementStands() = runTest {
    val db = FakeLedgerDb()
    db.windowThrows = true
    assertEquals(emptyList(), SettlementLedger.recordSettlement(db, ledgerMatch(), ledgerRecomputed(), "u1"))
    assertEquals(1, db.appends.size)
  }
}
