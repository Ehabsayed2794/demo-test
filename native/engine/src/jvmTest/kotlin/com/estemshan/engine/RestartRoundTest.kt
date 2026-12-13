package com.estemshan.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Restart Round vote (owner ruling 2026-12-12): unanimous humans over the
 * electorate FROZEN at open, initiator auto-YES, bots hold no slot, 15-second
 * window constant, once-per-player-per-round allowance, expired = no. Pure
 * engine, no I/O; the Firestore shape and the round-reset execution are
 * proven in :services, never here.
 */
class RestartRoundTest {

  private val seats = setOf("p1", "p2", "p3", "p4")

  // ── window + eligibility ──────────────────────────────────────────

  @Test
  fun t15WindowIsFifteenSeconds() {
    assertEquals(15, RestartRound.voteWindowSec)
  }

  @Test
  fun t15EligibleExcludesBotHeldSeats() {
    assertEquals(
      setOf("p1", "p2", "p4"),
      eligibleRestartVoters(seats, setOf("p3")),
    )
    assertEquals(emptySet<String>(), eligibleRestartVoters(seats, seats))
  }

  // ── open: initiator auto-YES ──────────────────────────────────────

  @Test
  fun t15OpenCastsInitiatorYesAndLeavesOthersOpen() {
    val vote = openRestartVote("p1", seats, roundOpened = 3)
    assertEquals(RestartStatus.OPEN, vote.status)
    assertEquals(RestartChoice.YES, vote.votes["p1"])
    assertNull(vote.votes["p2"])
    assertNull(vote.votes["p3"])
    assertNull(vote.votes["p4"])
    assertEquals(3, vote.roundOpened)
    assertEquals("p1", vote.initiatorSeat)
  }

  @Test(expected = IllegalArgumentException::class)
  fun t15OpenRefusesNonEligibleInitiator() {
    openRestartVote("p3", eligibleRestartVoters(seats, setOf("p3")), roundOpened = 1)
  }

  // ── cast: immutable, frozen slots only ────────────────────────────

  @Test
  fun t15CastRecordsOnceAndLocks() {
    val open = openRestartVote("p1", seats, roundOpened = 1)
    val cast = castRestartVote(open, "p2", RestartChoice.YES)
    assertEquals(RestartChoice.YES, cast?.votes?.get("p2"))
    // Immutable: a second cast (even the same value) is refused here;
    // the services layer converges same-value re-casts before calling us.
    assertNull(castRestartVote(cast!!, "p2", RestartChoice.NO))
    assertNull(castRestartVote(cast, "p2", RestartChoice.YES))
  }

  @Test
  fun t15CastRefusesSlottessAndClosedVotes() {
    val open = openRestartVote("p1", seats, roundOpened = 1)
    assertNull(castRestartVote(open, "p9", RestartChoice.YES))
    val closed = open.copy(status = RestartStatus.PASSED)
    assertNull(castRestartVote(closed, "p2", RestartChoice.YES))
  }

  // ── resolve: unanimity of the frozen electorate ───────────────────

  @Test
  fun t15PassesOnlyWhenEveryFrozenSlotIsYes() {
    var vote = openRestartVote("p1", seats, roundOpened = 2)
    assertEquals(RestartStatus.OPEN, resolveRestartVote(vote, matchComplete = false))
    vote = castRestartVote(vote, "p2", RestartChoice.YES)!!
    vote = castRestartVote(vote, "p3", RestartChoice.YES)!!
    assertEquals(RestartStatus.OPEN, resolveRestartVote(vote, matchComplete = false))
    vote = castRestartVote(vote, "p4", RestartChoice.YES)!!
    assertEquals(RestartStatus.PASSED, resolveRestartVote(vote, matchComplete = false))
  }

  @Test
  fun t15SingleNoFailsImmediately() {
    var vote = openRestartVote("p1", seats, roundOpened = 2)
    vote = castRestartVote(vote, "p2", RestartChoice.NO)!!
    assertEquals(RestartStatus.FAILED_NO, resolveRestartVote(vote, matchComplete = false))
  }

  @Test
  fun t15DepartedUncastVoterBlocksPassage() {
    // Frozen electorate: p3 never cast and went bot-held — their slot stays
    // uncast, so unanimity is unreachable until expiry. A departure must
    // never manufacture a pass.
    var vote = openRestartVote("p1", seats, roundOpened = 2)
    vote = castRestartVote(vote, "p2", RestartChoice.YES)!!
    vote = castRestartVote(vote, "p4", RestartChoice.YES)!!
    assertEquals(RestartStatus.OPEN, resolveRestartVote(vote, matchComplete = false))
    assertEquals(RestartStatus.FAILED_TIMEOUT, resolveRestartVote(vote, matchComplete = true))
  }

  @Test
  fun t15DepartedVotersCastBallotStands() {
    // p3 cast YES, then went bot-held: the cast ballot counts.
    var vote = openRestartVote("p1", seats, roundOpened = 2)
    vote = castRestartVote(vote, "p2", RestartChoice.YES)!!
    vote = castRestartVote(vote, "p3", RestartChoice.YES)!!
    vote = castRestartVote(vote, "p4", RestartChoice.YES)!!
    assertEquals(RestartStatus.PASSED, resolveRestartVote(vote, matchComplete = false))
  }

  @Test
  fun t15EmptyElectorateIsTimeoutNotPass() {
    val vote = RestartVote(
      initiatorSeat = "p1",
      votes = emptyMap(),
      status = RestartStatus.OPEN,
      roundOpened = 1,
    )
    assertEquals(RestartStatus.FAILED_TIMEOUT, resolveRestartVote(vote, matchComplete = false))
  }

  @Test
  fun t15SoloHumanPassesAtOpenByConstruction() {
    // Only the initiator is a human: their auto-YES is the whole electorate.
    val vote = openRestartVote("p1", setOf("p1"), roundOpened = 1)
    assertEquals(RestartStatus.PASSED, resolveRestartVote(vote, matchComplete = false))
  }

  // ── once per player per round ─────────────────────────────────────

  @Test
  fun t15AllowanceIsOncePerPlayerPerRound() {
    assertTrue(canRequestRestart(emptyMap(), "p1", currentRound = 3))
    assertFalse(canRequestRestart(mapOf("p1" to 3), "p1", currentRound = 3))
    // Returns next round; other players unaffected this round.
    assertTrue(canRequestRestart(mapOf("p1" to 3), "p1", currentRound = 4))
    assertTrue(canRequestRestart(mapOf("p1" to 3), "p2", currentRound = 3))
  }
}
