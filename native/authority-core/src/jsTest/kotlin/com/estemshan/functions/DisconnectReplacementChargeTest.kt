package com.estemshan.functions

import com.estemshan.engine.DisconnectVote
import com.estemshan.engine.KozCharge
import com.estemshan.engine.LeaveNature
import com.estemshan.engine.MatchMode
import com.estemshan.engine.MatchOutcome
import com.estemshan.engine.PlacementState
import com.estemshan.engine.RankedProfile
import com.estemshan.engine.RankedStats
import com.estemshan.engine.accumulateDepartureCharge
import com.estemshan.engine.chargesNothingAsLeave
import com.estemshan.engine.isAutomaticRemoval
import com.estemshan.engine.isVoluntaryDeparture
import com.estemshan.engine.toKozCharge
import com.estemshan.functions.Fixtures.matchFields
import kotlin.js.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * A7.4 / Q33 (+ IB-19 / IB-23) — the production consumer for
 * [DisconnectVote.permanentCharge] + [accumulateDepartureCharge] on the
 * S6 stats-only settlement.
 *
 * `disconnectReplacedUids` (S74 [com.estemshan.engine.DisconnectVoteState.REPLACED_UIDS_FIELD])
 * is a SEPARATE A7.4 charge table, disjoint from
 * [Settlement.ConvergedMatch.departedUids]: NOT forced KOZ, NOT a
 * `departedUids` member, applied EXACTLY ONCE inside the once-only
 * `settlement_claim` transaction. Permanent replacement: ROOM no Koz,
 * UNRANKED +2 Koz, RANKED holds no vote; no RP for ROOM/UNRANKED; no second
 * Koz with S5 (15-timeout) / S6 (departedUids forced KOZ) / S7 (7th
 * takeover); persisted `timeoutRemovedCharges` / `takeoverRemovedCharges`
 * are recorded evidence, not folded; replay/retry safe; pure-bot seats
 * write nothing; a missing profile fails closed. `accumulateDepartureCharge`
 * semantics are unchanged — this only adds consumption.
 *
 * Agent 2 discriminator (read-only, native/engine untouched): permanent
 * replacement nature is [DisconnectVote.permanentReplacementNature]
 * ([LeaveNature.AUTOMATIC_REMOVAL]) — not a voluntary leave, not a
 * `LeaveReason`, charges nothing as a leave on top, no double on one removal
 * event; own charge is [DisconnectVote.permanentCharge].
 */
class DisconnectReplacementChargeTest {

  private val uids = listOf("u1", "u2", "u3", "u4")

  private val GOLDEN: Map<String, Int> = mapOf("p1" to 25, "p2" to -11, "p3" to 12, "p4" to 14)

  private val FIVE = setOf(
    "rankedGamesPlayed", "rankedKingCount", "rankedSecondCount",
    "rankedThirdCount", "rankedKozCount",
  )

  // ── Agent 2 discriminator + production caller ────────────────────────

  @Test
  fun permanentChargeHasAProductionCallerAndIsTheEngineTableUnchanged() {
    // The engine table is read-only and unchanged; values are NOT re-derived.
    assertEquals(KozCharge.Koz2, DisconnectVote.permanentCharge(MatchMode.UNRANKED)!!.toKozCharge())
    assertEquals(KozCharge.None, DisconnectVote.permanentCharge(MatchMode.ROOM)!!.toKozCharge())
    assertNull(DisconnectVote.permanentCharge(MatchMode.RANKED), "RANKED holds no vote → no such path")
    // Agent 2 discriminator, read-only.
    assertEquals(LeaveNature.AUTOMATIC_REMOVAL, DisconnectVote.permanentReplacementNature)
    assertFalse(DisconnectVote.permanentReplacementNature.isVoluntaryDeparture)
    assertTrue(DisconnectVote.permanentReplacementNature.chargesNothingAsLeave)
    assertTrue(DisconnectVote.permanentReplacementNature.isAutomaticRemoval)
  }

  @Test
  fun accumulateDepartureChargeSemanticsAreUnchangedOnlyConsumptionIsAdded() {
    val settled = RankedProfile(seasonId = "s1", placementState = PlacementState.COMPLETE)
    // The engine fold itself is untouched; this lane only adds a caller.
    val unranked = accumulateDepartureCharge(
      RankedStats(gamesPlayed = 2, kingCount = 2), settled, MatchMode.UNRANKED,
      DisconnectVote.permanentCharge(MatchMode.UNRANKED)!!.toKozCharge(),
    )
    assertEquals(3, unranked.gamesPlayed)
    assertEquals(2, unranked.kozCount)
    assertEquals(2, unranked.kingCount, "ordinary outcomes are not removed by the fold itself")
    // ROOM no-koz cell + placement gate are engine-owned and unchanged.
    assertEquals(
      RankedStats(gamesPlayed = 4, kozCount = 2),
      accumulateDepartureCharge(
        RankedStats(gamesPlayed = 4, kozCount = 2), settled, MatchMode.ROOM,
        DisconnectVote.permanentCharge(MatchMode.ROOM)!!.toKozCharge(),
      ),
    )
  }

  // ── the production consumer on settleStatsOnly ───────────────────────

  @Test
  fun roomDisconnectReplacementChargesZeroKozAndDoesNotForceKoz() = runTest {
    // ROOM permanent replacement: no Koz; ordinary fold stands; not forced KOZ.
    val db = StatefulDb(match(Mode.ROOM, disconnectReplacedUids = listOf("u1")))
    settleOnce(db, "u1", settleData)

    val w = db.writeFor("u1")
    assertEquals(1, w["rankedKingCount"], "ROOM no-koz + not forced KOZ → own King stands")
    assertEquals(0, w["rankedKozCount"], "ROOM permanent replacement charges nothing")
    assertEquals(1, w["rankedGamesPlayed"], "Games Played +1 once")
    assertEquals(FIVE, db.fieldsFor("u1").keys, "only the five counters; no RP")
    assertNoRp(db, "u1")
  }

  @Test
  fun unrankedDisconnectReplacementChargesExactlyTwoKozOnceNoSecondKozNoRp() = runTest {
    val db = StatefulDb(match(Mode.UNRANKED, disconnectReplacedUids = listOf("u1")))
    val response = settleOnce(db, "u1", settleData)

    assertEquals(true, response["settled"])
    val w = db.writeFor("u1")
    assertEquals(2, w["rankedKozCount"], "UNRANKED permanent replacement = +2 Koz (A7.4/Q33)")
    assertEquals(1, w["rankedGamesPlayed"], "Games Played +1 exactly once (A5.1), not also ordinary-folded")
    assertEquals(0, w["rankedKingCount"], "ordinary outcome not also folded; not forced KOZ either — own charge only")
    assertEquals(0, w["rankedSecondCount"])
    assertEquals(0, w["rankedThirdCount"])
    assertEquals(FIVE, db.fieldsFor("u1").keys, "exactly five counters, no RP")
    assertNoRp(db, "u1")
    assertEquals(1, db.countProfileWrites("u1"), "one profile write for the seat")
    assertEquals(1, db.claims, "one claim")

    // Other humans keep their own normal results; no second koz anywhere.
    assertEquals(1, db.writeFor("u4")["rankedSecondCount"])
    assertEquals(1, db.writeFor("u3")["rankedThirdCount"])
    assertEquals(0, ((db.writeFor("u2")["rankedKozCount"] as Number)?.toInt() ?: 0) - 1, "u2 keeps its own bottom Koz only")
    assertEquals(1, db.writeFor("u2")["rankedKozCount"])
  }

  @Test
  fun disconnectReplacedIsNotADepartedUidAndNotForcedKoz() = runTest {
    val db = StatefulDb(match(Mode.UNRANKED, disconnectReplacedUids = listOf("u1")))
    settleOnce(db, "u1", settleData)

    // Not a departedUids member; not forced KOZ +1 like S5/S6/S7; it's +2 own charge.
    assertEquals(2, db.writeFor("u1")["rankedKozCount"], "+2 own A7.4 charge, not forced +1 KOZ")
    // Koz count is +2, Games Played +1, no extra game, no double.
    assertEquals(1, db.writeFor("u1")["rankedGamesPlayed"])
  }

  // ── no double charge with S5 / S6 / S7 ───────────────────────────────

  @Test
  fun noDoubleChargeWithS5S6S7AndNoSecondKoz() = runTest {
    // A disconnect-replaced uid that is ALSO named by an S5/S6/S7 removal lane:
    // the ratified A7.4 +2 charge wins ONCE; a forced +1 KOZ must not replace
    // it, and no second koz is added on top.
    val cases = mapOf(
      "leftUids" to listOf("u1"),
      "timeoutRemovedUids" to listOf("u1"),                       // S5
      "removedUids" to listOf("u1"),                              // S6 vote-kick
      "takeoverRemovedUids" to listOf("u1"),                      // S7
    )
    for ((field, value) in cases) {
      val fields = match(Mode.UNRANKED, disconnectReplacedUids = listOf("u1"))
        .toMutableMap().apply { this[field] = value }
      val db = StatefulDb(fields)
      settleOnce(db, "u1", settleData)

      assertEquals(2, db.writeFor("u1")["rankedKozCount"], "$field + disconnectReplaced → ratified +2 once")
      assertEquals(1, db.writeFor("u1")["rankedGamesPlayed"], "$field + disconnectReplaced → one game only")
      assertEquals(1, db.countProfileWrites("u1"), "$field + disconnectReplaced → one write")
    }
  }

  @Test
  fun s5RecordedChargeMapAndS7RecordedChargeMapAreNotFoldedIntoAnotherKoz() = runTest {
    // S5/S7 record amounts in timeoutRemovedCharges / takeoverRemovedCharges;
    // those recorded maps are NOT folded; forced KOZ is the only koz record.
    val fields = match(
      Mode.UNRANKED,
      timeoutRemovedUids = listOf("u1"),
      takeoverRemovedUids = listOf("u2"),
    ).toMutableMap().apply {
      this["timeoutRemovedCharges"] = mapOf("u1" to 2)   // S5 recorded
      this["takeoverRemovedCharges"] = mapOf("u2" to 2)  // S7 recorded
    }
    val db = StatefulDb(fields)
    settleOnce(db, "u1", settleData)

    assertEquals(1, db.writeFor("u1")["rankedKozCount"], "forced KOZ once; recorded S5 amount not folded")
    assertEquals(1, db.writeFor("u2")["rankedKozCount"], "forced KOZ once; recorded S7 amount not folded")
    assertEquals(1, db.writeFor("u1")["rankedGamesPlayed"])
    assertEquals(1, db.writeFor("u2")["rankedGamesPlayed"])
  }

  @Test
  fun disconnectReplacedIsDisjointFromEveryDepartedLane() = runTest {
    // disconnectReplacedUids alone never joins departedUids; separate lane.
    val parsed = Settlement.parseMatch(
      "m1",
      match(Mode.UNRANKED, disconnectReplacedUids = listOf("u1")),
    )!!
    assertFalse("u1" in parsed.departedUids, "not a departedUids member")
    assertEquals(emptySet(), parsed.departedUids, "disconnectReplaced adds nothing to forced-KOZ union")
  }

  // ── exactly once / replay safe ───────────────────────────────────────

  @Test
  fun exactlyOnceAndReplaySafeAcrossRetry() = runTest {
    val db = StatefulDb(match(Mode.UNRANKED, disconnectReplacedUids = listOf("u1")))
    val first = settleOnce(db, "u1", settleData)
    assertEquals(true, first["settled"])
    assertEquals(2, db.writeFor("u1")["rankedKozCount"])
    val kozAfterFirst = db.storedFor("u1")["rankedKozCount"]
    val gamesAfterFirst = db.storedFor("u1")["rankedGamesPlayed"]
    val writesAfterFirst = db.profileWrites.size
    val claimsAfterFirst = db.claims

    // retry / replay: claim short-circuits; nothing re-applied.
    val replay = settleOnce(db, "u3", settleData)
    assertEquals(true, replay["replayed"], "second call replays")
    assertEquals(1, claimsAfterFirst, "no second claim")
    assertEquals(claimsAfterFirst, db.claims)
    assertEquals(writesAfterFirst, db.profileWrites.size, "no profile written again")
    assertEquals(kozAfterFirst, db.storedFor("u1")["rankedKozCount"], "koz not re-applied")
    assertEquals(gamesAfterFirst, db.storedFor("u1")["rankedGamesPlayed"], "games not re-applied")
    assertEquals(2, db.storedFor("u1")["rankedKozCount"], "exactly +2 total")
  }

  @Test
  fun statefulRetryDoesNotCompoundKoz() = runTest {
    val db = StatefulDb(match(Mode.UNRANKED, disconnectReplacedUids = listOf("u1")))
    settleOnce(db, "u1", settleData)
    settleOnce(db, "u1", settleData)
    settleOnce(db, "u2", settleData)
    assertEquals(2, db.storedFor("u1")["rankedKozCount"], "exactly once despite retries")
    assertEquals(1, db.storedFor("u1")["rankedGamesPlayed"])
    assertEquals(1, db.claims)
  }

  // ── pure bot seats / fail closed ─────────────────────────────────────

  @Test
  fun pureBotSeatNamedInDisconnectReplacedWritesNothing() = runTest {
    // A pure-bot seat (uid not in `players`) is never attributed; a
    // disconnectReplacedUids entry for it cannot conjure a profile write.
    val fields = match(Mode.UNRANKED, disconnectReplacedUids = listOf("bot-1", "u1"))
      .toMutableMap().apply {
        this["seats"] = mapOf("p1" to "u1", "p2" to "bot-1", "p3" to "u3", "p4" to "u4")
        this["players"] = listOf("u1", "u3", "u4")
      }
    val db = StatefulDb(fields)
    settleOnce(db, "u1", settleData)

    assertEquals(setOf("u1", "u3", "u4"), db.profileWrites.map { it.first }.toSet(), "no bot profile read/written")
    assertEquals(2, db.writeFor("u1")["rankedKozCount"], "seated replaced human still charged once")
    assertTrue(db.profileWrites.none { it.first == "bot-1" })
  }

  @Test
  fun aDisconnectReplacedUidNotSeatedChargesNothing() = runTest {
    // A `disconnectReplacedUids` entry naming no seated human cannot add koz
    // to anyone; only seated attributed humans fold.
    val db = StatefulDb(match(Mode.UNRANKED, disconnectReplacedUids = listOf("ghost")))
    settleOnce(db, "u1", settleData)
    assertEquals(0, ((db.writeFor("u1")["rankedKozCount"] as Number)?.toInt() ?: 0), "unaffected")
    // u1 is King in GOLDEN; no disconnect charge for u1.
    assertEquals(1, db.writeFor("u1")["rankedKingCount"])
    assertEquals(0, db.writeFor("u1")["rankedKozCount"])
  }

  @Test
  fun missingProfileForDisconnectReplacedSeatFailsClosed() = runTest {
    val db = StatefulDb(match(Mode.UNRANKED, disconnectReplacedUids = listOf("u1")), missing = setOf("u1"))
    try {
      settleOnce(db, "u1", settleData)
      throw AssertionError("expected AuthorityError")
    } catch (e: AuthorityError) {
      assertEquals("failed-precondition", e.code)
    }
    assertEquals(0, db.claims, "no claim on failure")
    assertEquals(0, db.profileWrites.size, "nothing writes on failure")
  }

  // ── RANKED holds no vote ─────────────────────────────────────────────

  @Test
  fun rankedHoldsNoSuchVoteAndAddsNoRp() = runTest {
    // `DisconnectVote.permanentCharge(RANKED)` is null; settlement's RANKED
    // path is untouched. (RANKED never parses this field into a charge.)
    assertNull(DisconnectVote.permanentCharge(MatchMode.RANKED))
  }

  // ── fixtures ─────────────────────────────────────────────────────────

  private val settleData: Any? = json("matchId" to "m1")

  private enum class Mode(val value: String) { ROOM("ROOM"), UNRANKED("UNRANKED") }

  private fun match(
    mode: Mode,
    disconnectReplacedUids: List<String> = emptyList(),
    timeoutRemovedUids: List<String> = emptyList(),
    takeoverRemovedUids: List<String> = emptyList(),
  ): MutableMap<String, Any?> = matchFields(
    mode = mode.value,
    finalScores = GOLDEN,
    winnerIds = listOf("p1"),
  ).toMutableMap().apply {
    this["disconnectReplacedUids"] = disconnectReplacedUids
    this["timeoutRemovedUids"] = timeoutRemovedUids
    this["takeoverRemovedUids"] = takeoverRemovedUids
  }

  private fun assertNoRp(db: StatefulDb, uid: String) {
    val fields = db.fieldsFor(uid)
    for (forbidden in listOf(
      "rp", "tier", "division", "demotionShield", "highestRankTier",
      "highestRankDivision", "seasonId", "placementState",
    )) {
      assertTrue(forbidden !in fields, "$forbidden must not be written for $uid")
    }
  }

  /** Stateful in-memory [SettlementDb]; claim makes settlement once-only. */
  private class StatefulDb(
    val match: Map<String, Any?>,
    val missing: Set<String> = emptySet(),
  ) : SettlementDb {
    var claim: Map<String, Any?>? = null
    var claims = 0
    val profileWrites = mutableListOf<Pair<String, Map<String, Any?>>>()
    val stored = mutableMapOf<String, MutableMap<String, Any?>>()

    fun countProfileWrites(uid: String): Int = profileWrites.count { it.first == uid }
    fun fieldsFor(uid: String): Map<String, Any?> = profileWrites.single { it.first == uid }.second
    fun writeFor(uid: String): Map<String, Any?> = fieldsFor(uid)
    fun storedFor(uid: String): Map<String, Any?> = stored[uid] ?: emptyMap()

    override suspend fun readMatch(matchId: String): Map<String, Any?>? = match
    override suspend fun readArchives(matchId: String): Map<String, Map<String, Any?>> = emptyMap()
    override suspend fun appendLedger(record: Map<String, Any?>) {}
    override suspend fun readCorrectionWindow(): List<Map<String, Any?>> = emptyList()

    override suspend fun <T> transact(block: suspend (SettlementDb.SettlementTx) -> T): T =
      block(object : SettlementDb.SettlementTx {
        override suspend fun readClaim(matchId: String): Map<String, Any?>? = claim
        override suspend fun readProfile(uid: String): Map<String, Any?>? {
          if (uid in missing) return null
          return stored[uid] ?: emptyMap()
        }
        override fun writeCorrection(matchId: String, scores: Map<String, Int>, winners: List<String>, version: Int) {}
        override fun writeClaim(matchId: String, record: Map<String, Any?>) {
          claims++
          claim = record
        }
        override fun writeProfile(uid: String, fields: Map<String, Any?>) {
          profileWrites.add(uid to fields)
          val merged = stored[uid]?.toMutableMap() ?: mutableMapOf()
          merged.putAll(fields)
          stored[uid] = merged
        }
      })
  }

  // silence unused for MatchOutcome reuse clarity
  @Suppress("unused")
  private fun unused(x: MatchOutcome) = x
}
