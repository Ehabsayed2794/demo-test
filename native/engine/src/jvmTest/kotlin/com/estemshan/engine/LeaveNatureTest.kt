package com.estemshan.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A6.12 (2026-10-22; Q14b(1); canonical rules A6.12 + Q14b + Q14d(1) + Q32 +
 * Q33 + Q37 + A7.3 + A7.4 + A8.3; docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md
 * §4 E3.5 / §5.2 "Departure charges" / §5.3 T-14/T-15/T-16 / §5.10 S5+S7,
 * IB-19/IB-23; docs/decisions/2026-10-27-s7-takeover-timeout-precedence.md):
 * the voluntary/involuntary discriminator [LeaveNature] added to
 * [LeaveReason.nature].
 *
 * What this pins:
 *  - every [LeaveReason] carries the correct [LeaveNature];
 *  - exactly one nature is a voluntary departure (A6.12); a non-voluntary
 *    disconnect / app close charges nothing as a *leave*; automatic removals
 *    are not departures but keep their own charge and are never additionally
 *    charged as a leave; no double on one removal event; no new KOZ value;
 *  - [LeaveMatch.decideLeave] returns IDENTICAL [KozCharge] for every
 *    pre-existing input (regression goldens, snapshotted before the change)
 *    and the four-row [LeaveReason] contract stays intact: a non-voluntary
 *    disconnect is classified by [LeaveNature.NON_VOLUNTARY_DISCONNECT],
 *    NOT by a fifth reason;
 *  - [KozCharge], [DisconnectVote.permanentCharge], [DisconnectVoteCharge],
 *    [DisconnectVoteCharge.toKozCharge], [seventhTakeoverCharge],
 *    [RankedStats.accumulateDepartureCharge], `MatchMode` are UNCHANGED in
 *    value; no rule value moved;
 *  - 7th takeover + permanent replacement stay non-[LeaveReason] automatic
 *    removals on their own tables ([seventhTakeoverNature],
 *    [DisconnectVote.permanentReplacementNature]);
 *  - exhaustive `when` over [LeaveReason] and [LeaveNature] compiles.
 */
class LeaveNatureTest {

  private val modes = MatchMode.entries.toList()

  // ── 1. discriminator classification: every existing value, constructed correctly ─

  @Test
  fun explicitLeaveIsTheOnlyVoluntaryLeave() {
    assertEquals(LeaveNature.VOLUNTARY_LEAVE, LeaveReason.EXPLICIT_LEAVE.nature)
    assertTrue(LeaveReason.EXPLICIT_LEAVE.isVoluntaryDeparture)
    assertFalse(LeaveReason.EXPLICIT_LEAVE.isAutomaticRemoval)
    // A6.12: exactly one nature is a departure; exactly one existing reason is voluntary.
    assertEquals(listOf(LeaveReason.EXPLICIT_LEAVE), LeaveReason.entries.filter { it.isVoluntaryDeparture })
    assertEquals(listOf(LeaveNature.VOLUNTARY_LEAVE), LeaveNature.entries.filter { it.isVoluntaryDeparture })
  }

  @Test
  fun fifteenTimeoutIsAnAutomaticRemovalNotAVoluntaryLeave() {
    assertEquals(LeaveNature.AUTOMATIC_REMOVAL, LeaveReason.FIFTEEN_TIMEOUT.nature)
    assertFalse(LeaveReason.FIFTEEN_TIMEOUT.isVoluntaryDeparture)
    assertTrue(LeaveReason.FIFTEEN_TIMEOUT.isAutomaticRemoval)
    // Q14b(1): not a departure but not uncharged; own charge; not added as leave.
  }

  @Test
  fun voteKickIsAnAutomaticRemovalNotAVoluntaryLeave() {
    assertEquals(LeaveNature.AUTOMATIC_REMOVAL, LeaveReason.VOTE_KICK.nature)
    assertFalse(LeaveReason.VOTE_KICK.isVoluntaryDeparture)
    assertTrue(LeaveReason.VOTE_KICK.isAutomaticRemoval)
    // Q14d(1): own 2-Koz charge; not a voluntary leave; no double.
  }

  @Test
  fun nonVoluntaryDisconnectIsNotVoluntaryAndChargesNothingAsLeave() {
    // A6.12 / Q14b(1) + DepartureContractTest: the disconnect row is not a
    // LeaveReason; the nature classifies it without widening the four-row table.
    assertTrue(LeaveNature.NON_VOLUNTARY_DISCONNECT.chargesNothingAsLeave)
    assertFalse(LeaveNature.NON_VOLUNTARY_DISCONNECT.isVoluntaryDeparture)
    assertFalse(LeaveNature.NON_VOLUNTARY_DISCONNECT.isAutomaticRemoval)
    assertTrue(LeaveReason.entries.none { it.nature == LeaveNature.NON_VOLUNTARY_DISCONNECT })
  }

  @Test
  fun returnedAllowedIsNoDepartureAtAll() {
    assertEquals(LeaveNature.NOT_A_DEPARTURE, LeaveReason.RETURNED_ALLOWED.nature)
    assertFalse(LeaveReason.RETURNED_ALLOWED.isVoluntaryDeparture)
    assertFalse(LeaveReason.RETURNED_ALLOWED.isAutomaticRemoval)
    assertTrue(LeaveNature.NOT_A_DEPARTURE.chargesNothingAsLeave)
  }

  // ── 2. the three-way distinction the task requires ─────────────────────

  @Test
  fun voluntaryVsNonVoluntaryVsAutomaticRemovalAreAllDistinguished() {
    val natures = LeaveReason.entries.map { it.nature }.toSet()
    assertTrue(LeaveNature.VOLUNTARY_LEAVE in natures)
    assertTrue(LeaveNature.AUTOMATIC_REMOVAL in natures)
    // The non-voluntary disconnect is a NATURE, not a LeaveReason: the
    // four-row table is pinned, so no reason maps to it.
    assertTrue(LeaveReason.entries.none { it.nature == LeaveNature.NON_VOLUNTARY_DISCONNECT })
    assertTrue(LeaveNature.NON_VOLUNTARY_DISCONNECT in LeaveNature.entries)
    // three pairwise-distinct categories exist alongside the no-departure case.
    assertEquals(
      setOf(
        LeaveNature.VOLUNTARY_LEAVE,
        LeaveNature.NON_VOLUNTARY_DISCONNECT,
        LeaveNature.AUTOMATIC_REMOVAL,
        LeaveNature.NOT_A_DEPARTURE,
      ),
      LeaveNature.entries.toSet(),
    )
  }

  @Test
  fun chargesNothingAsLeaveHoldsForEverythingButVoluntary() {
    for (nature in LeaveNature.entries) {
      assertEquals(
        "chargesNothingAsLeave(${nature})",
        nature != LeaveNature.VOLUNTARY_LEAVE,
        nature.chargesNothingAsLeave,
      )
    }
  }

  // ── 3. automatic removals keep own charge; no double; not LeaveReasons ──

  @Test
  fun seventhTakeoverIsAutomaticRemovalOnItsOwnTableNotALeaveReason() {
    assertEquals(LeaveNature.AUTOMATIC_REMOVAL, seventhTakeoverNature)
    assertFalse(seventhTakeoverNature.isVoluntaryDeparture)
    assertTrue(seventhTakeoverNature.isAutomaticRemoval)
    // S7 own charge UNCHANGED; no LeaveReason value added for it.
    assertEquals(KozCharge.Koz1, seventhTakeoverCharge(MatchMode.ROOM))
    assertEquals(KozCharge.Koz2, seventhTakeoverCharge(MatchMode.RANKED))
    assertEquals(KozCharge.Koz2, seventhTakeoverCharge(MatchMode.UNRANKED))
    assertFalse(LeaveReason.entries.any { it.name == "SEVENTH_TAKEOVER" })
    assertFalse(LeaveReason.entries.any { it.name == "PERMANENT_REPLACEMENT" })
  }

  @Test
  fun permanentReplacementIsAutomaticRemovalOnItsOwnTableNotALeaveReason() {
    assertEquals(LeaveNature.AUTOMATIC_REMOVAL, DisconnectVote.permanentReplacementNature)
    assertFalse(DisconnectVote.permanentReplacementNature.isVoluntaryDeparture)
    assertTrue(DisconnectVote.permanentReplacementNature.isAutomaticRemoval)
    // A7.4 / Q33 permanent-charge values UNCHANGED; no LeaveReason value added for it.
    assertEquals(DisconnectVoteCharge.KOZ2, DisconnectVote.permanentCharge(MatchMode.UNRANKED))
    assertEquals(DisconnectVoteCharge.NONE, DisconnectVote.permanentCharge(MatchMode.ROOM))
    assertEquals(null, DisconnectVote.permanentCharge(MatchMode.RANKED))
    // toKozCharge mapping UNCHANGED.
    assertEquals(KozCharge.Koz2, DisconnectVoteCharge.KOZ2.toKozCharge())
    assertEquals(KozCharge.None, DisconnectVoteCharge.NONE.toKozCharge())
  }

  // ── 4. KozCharge unchanged; no new value ───────────────────────────────

  @Test
  fun kozChargeShapeIsUnchangedNoNewValue() {
    // Exactly three sealed cases; a new charge value would fail here rather
    // than slipping past a list that was hand-written after the change.
    // java.declaredClasses avoids kotlin-reflect (not on this test runtime).
    val cases = KozCharge::class.java.declaredClasses.filter { KozCharge::class.java.isAssignableFrom(it) }
    assertEquals(3, cases.size)
  }

  // ── 5. decideLeave outputs IDENTICAL for every existing input (regression) ─

  /**
   * Snapshotted goldens of `decideLeave` BEFORE adding the discriminator
   * (LeaveMatch.kt original table + LeaveMatchTest + DepartureContractTest +
   * `native/authority-core` TimeoutResolution + `native/stage0` RuleVectorCases).
   * key = "reason/mode" → exact KozCharge.
   */
  private val originalGoldens: Map<String, KozCharge> = buildMap {
    // original EXPLICIT_LEAVE
    put("EXPLICIT_LEAVE/RANKED", KozCharge.Koz2)
    put("EXPLICIT_LEAVE/UNRANKED", KozCharge.Koz2)
    put("EXPLICIT_LEAVE/ROOM", KozCharge.Koz1)
    // original FIFTEEN_TIMEOUT
    put("FIFTEEN_TIMEOUT/RANKED", KozCharge.Koz2)
    put("FIFTEEN_TIMEOUT/UNRANKED", KozCharge.Koz2)
    put("FIFTEEN_TIMEOUT/ROOM", KozCharge.Koz1)
    // original VOTE_KICK (mode-independent engine output; not held in ROOM)
    put("VOTE_KICK/RANKED", KozCharge.Koz2)
    put("VOTE_KICK/UNRANKED", KozCharge.Koz2)
    put("VOTE_KICK/ROOM", KozCharge.Koz2)
    // original RETURNED_ALLOWED
    put("RETURNED_ALLOWED/RANKED", KozCharge.None)
    put("RETURNED_ALLOWED/UNRANKED", KozCharge.None)
    put("RETURNED_ALLOWED/ROOM", KozCharge.None)
  }

  @Test
  fun decideLeaveReturnsIdenticalKozChargeForEveryOriginalInput() {
    val originalReasons = listOf(
      LeaveReason.EXPLICIT_LEAVE,
      LeaveReason.FIFTEEN_TIMEOUT,
      LeaveReason.VOTE_KICK,
      LeaveReason.RETURNED_ALLOWED,
    )
    for (reason in originalReasons) {
      for (mode in modes) {
        val key = "${reason.name}/${mode.name}"
        assertEquals(
          "decideLeave($mode, $reason) must be byte-identical to pre-change output",
          originalGoldens.getValue(key),
          LeaveMatch.decideLeave(mode, reason),
        )
      }
    }
    // every original golden was actually checked (4 reasons × 3 modes = 12).
    assertEquals(12, originalGoldens.size)
  }

  @Test
  fun everyOriginalLeaveReasonStillExistsUnchanged() {
    // no original value removed/renamed; no fifth value introduced to break
    // the four-row table that DepartureContractTest pins in :services.
    for (name in listOf("EXPLICIT_LEAVE", "FIFTEEN_TIMEOUT", "VOTE_KICK", "RETURNED_ALLOWED")) {
      assertTrue("original $name must still exist", LeaveReason.entries.any { it.name == name })
    }
    assertEquals(4, LeaveReason.entries.size)
  }

  // ── 6. exhaustive matching ─────────────────────────────────────────────

  /** Exhaustive `when` over [LeaveReason]: no `else`, a new value cannot slip past. */
  private fun exhaustiveReason(reason: LeaveReason): String = when (reason) {
    LeaveReason.EXPLICIT_LEAVE -> "voluntary"
    LeaveReason.FIFTEEN_TIMEOUT -> "automatic"
    LeaveReason.VOTE_KICK -> "automatic"
    LeaveReason.RETURNED_ALLOWED -> "not-a-departure"
  }

  /** Exhaustive `when` over [LeaveNature]: no `else`. */
  private fun exhaustiveNature(nature: LeaveNature): String = when (nature) {
    LeaveNature.VOLUNTARY_LEAVE -> "voluntary"
    LeaveNature.NON_VOLUNTARY_DISCONNECT -> "non-voluntary"
    LeaveNature.AUTOMATIC_REMOVAL -> "automatic"
    LeaveNature.NOT_A_DEPARTURE -> "not-a-departure"
  }

  @Test
  fun exhaustiveWhenCompilesAndCoversEveryEntry() {
    for (reason in LeaveReason.entries) {
      // must not throw; every entry routes to a real branch.
      exhaustiveReason(reason)
      exhaustiveNature(reason.nature)
    }
    for (nature in LeaveNature.entries) exhaustiveNature(nature)
    // cross-check discriminator stays consistent with reason classification.
    assertEquals(exhaustiveNature(LeaveReason.EXPLICIT_LEAVE.nature), exhaustiveReason(LeaveReason.EXPLICIT_LEAVE))
    assertEquals(
      exhaustiveNature(LeaveReason.FIFTEEN_TIMEOUT.nature),
      exhaustiveReason(LeaveReason.FIFTEEN_TIMEOUT),
    )
    assertEquals(exhaustiveNature(LeaveReason.VOTE_KICK.nature), exhaustiveReason(LeaveReason.VOTE_KICK))
    assertEquals(
      exhaustiveNature(LeaveReason.RETURNED_ALLOWED.nature),
      exhaustiveReason(LeaveReason.RETURNED_ALLOWED),
    )
  }

  // ── 7. accumulateDepartureCharge unchanged; no double; no new value ────

  private val settled = skipPlacement("2026Q4")

  @Test
  fun accumulateDepartureChargeUnchangedForAllKozCharges() {
    for (mode in modes) {
      val before = RankedStats(gamesPlayed = 3, kingCount = 1, kozCount = 1)
      // KozCharge.None records nothing; Koz1/Koz2 amounts unchanged; ROOM closed; no new value.
      assertEquals(before, accumulateDepartureCharge(before, settled, mode, KozCharge.None))
      val k1 = accumulateDepartureCharge(before, settled, mode, KozCharge.Koz1)
      val k2 = accumulateDepartureCharge(before, settled, mode, KozCharge.Koz2)
      if (mode == MatchMode.ROOM) {
        assertEquals("ROOM records nothing (unchanged gate)", before, k1)
        assertEquals("ROOM records nothing (unchanged gate)", before, k2)
      } else {
        assertEquals(1, k1.kozCount - before.kozCount)
        assertEquals(2, k2.kozCount - before.kozCount)
        assertEquals(1, k1.gamesPlayed - before.gamesPlayed)
        assertEquals(1, k2.gamesPlayed - before.gamesPlayed)
      }
    }
  }

  @Test
  fun nonVoluntaryDisconnectAddsNoLeavePenaltyOnTopOfAnyOwnCharge() {
    // A6.12 / Q14b(1): the disconnect is a NATURE, not a LeaveReason. It adds
    // no leave penalty; its separate A7.4/Q33 replacement charge is applied
    // elsewhere and is never doubled here.
    assertTrue(LeaveNature.NON_VOLUNTARY_DISCONNECT.chargesNothingAsLeave)
    assertTrue(LeaveReason.entries.none { it.nature == LeaveNature.NON_VOLUNTARY_DISCONNECT })
    for (mode in modes) {
      val before = RankedStats(gamesPlayed = 2, kozCount = 2)
      assertEquals(before, accumulateDepartureCharge(before, settled, mode, KozCharge.None))
    }
  }

  @Test
  fun noDoubleChargeAcrossLeaveAndAutomaticRemovalSurfaces() {
    // one removal event is charged exactly once; the discriminator adds no
    // extra fold: a non-voluntary disconnect contributes no leave penalty,
    // and an automatic removal's own charge is the only one.
    val before = RankedStats(gamesPlayed = 2, kozCount = 2)
    // voluntary leave + nothing else; automatic removal + nothing else.
    val voluntary = accumulateDepartureCharge(
      before, settled, MatchMode.UNRANKED,
      LeaveMatch.decideLeave(MatchMode.UNRANKED, LeaveReason.EXPLICIT_LEAVE),
    )
    assertEquals(2, voluntary.kozCount - before.kozCount) // own +2, once
    val auto = accumulateDepartureCharge(
      before, settled, MatchMode.UNRANKED,
      seventhTakeoverCharge(MatchMode.UNRANKED),
    )
    assertEquals(2, auto.kozCount - before.kozCount) // own +2, once, not added to a leave
  }

  // ── 8. no rule value moved: MatchMode + cross-checks ───────────────────

  @Test
  fun matchModeUnchanged() {
    assertEquals(setOf("ROOM", "RANKED", "UNRANKED"), modes.map { it.name }.toSet())
    assertEquals(3, modes.size)
  }
}
