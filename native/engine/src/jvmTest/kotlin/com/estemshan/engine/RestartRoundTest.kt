package com.estemshan.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Restart Round vote (owner ruling 2026-12-12): unanimous humans, initiator
 * auto-YES, bots hold no slot, 15-second window constant, once-per-player-
 * per-round allowance, expired = no. Pure engine, no I/O; the Firestore
 * shape and the round-reset execution are proven in :services, never here.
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

  // ── cast: immutable, eligible only ────────────────────────────────

  @Test
  fun t15CastRecordsOnceAndLocks() {
    val open = openRestartVote("p1", seats, roundOpened = 1)
    val cast = castRestartVote(open, "p2", RestartChoice.YES, seats)
    assertEquals(RestartChoice.YES, cast?.votes?.get("p2"))
    // Immutable: a second cast (even the same value) is refused here;
    // the services layer converges same-value re-casts before calling us.
    assertNull(castRestartVote(cast!!, "p2", RestartChoice.NO, seats))
    assertNull(castRestartVote(cast, "p2", RestartChoice.YES, seats))
  }

  @Test
  fun t15CastRefusesIneligibleAndClosedVotes() {
    val open = openRestartVote("p1", seats, roundOpened = 1)
    assertNull(castRestartVote(open, "p9", RestartChoice.YES, seats))
    val closed = open.copy(status = RestartStatus.PASSED)
    assertNull(castRestartVote(closed, "p2", RestartChoice.YES, seats))
  }

  // ── resolve: unanimity of current eligible humans ─────────────────

  @Test
  fun t15PassesOnlyWhenEveryEligibleHumanSaidYes() {
    var vote = openRestartVote("p1", seats, roundOpened = 2)
    assertEquals(RestartStatus.OPEN, resolveRestartVote(vote, seats, matchComplete = false))
    vote = castRestartVote(vote, "p2", RestartChoice.YES, seats)!!
    vote = castRestartVote(vote, "p3", RestartChoice.YES, seats)!!
    assertEquals(RestartStatus.OPEN, resolveRestartVote(vote, seats, matchComplete = false))
    vote = castRestartVote(vote, "p4", RestartChoice.YES, seats)!!
    assertEquals(RestartStatus.PASSED, resolveRestartVote(vote, seats, matchComplete = false))
  }

  @Test
  fun t15SingleNoFailsImmediately() {
    var vote = openRestartVote("p1", seats, roundOpened = 2)
    vote = castRestartVote(vote, "p2", RestartChoice.NO, seats)!!
    assertEquals(RestartStatus.FAILED_NO, resolveRestartVote(vote, seats, matchComplete = false))
    // Terminal stays terminal even if the NO voter later leaves the electorate.
    assertEquals(RestartStatus.FAILED_NO, resolveRestartVote(vote.copy(status = RestartStatus.FAILED_NO), setOf("p1", "p3", "p4"), matchComplete = false))
  }

  @Test
  fun t15BotHeldVoterLeavesTheDenominator() {
    // p3 goes bot-held after opening: their missing ballot no longer blocks.
    var vote = openRestartVote("p1", seats, roundOpened = 2)
    vote = castRestartVote(vote, "p2", RestartChoice.YES, seats)!!
    vote = castRestartVote(vote, "p4", RestartChoice.YES, seats)!!
    val humans = eligibleRestartVoters(seats, setOf("p3"))
    assertEquals(RestartStatus.PASSED, resolveRestartVote(vote, humans, matchComplete = false))
  }

  @Test
  fun t15InitiatorNoLongerEligibleDropsTheirAutoYes() {
    // Initiator went bot-held: their auto-YES leaves the tally with them.
    val vote = openRestartVote("p1", seats, roundOpened = 2)
    val humans = eligibleRestartVoters(seats, setOf("p1"))
    assertEquals(RestartStatus.OPEN, resolveRestartVote(vote, humans, matchComplete = false))
  }

  @Test
  fun t15NoEligibleHumansIsTimeoutNotPass() {
    val vote = openRestartVote("p1", seats, roundOpened = 2)
    assertEquals(RestartStatus.FAILED_TIMEOUT, resolveRestartVote(vote, emptySet(), matchComplete = false))
  }

  @Test
  fun t15MatchCompleteUnresolvedIsTimeout() {
    val vote = openRestartVote("p1", seats, roundOpened = 2)
    assertEquals(RestartStatus.FAILED_TIMEOUT, resolveRestartVote(vote, seats, matchComplete = true))
    // …but a unanimous ballot already cast still passes.
    var full = vote
    full = castRestartVote(full, "p2", RestartChoice.YES, seats)!!
    full = castRestartVote(full, "p3", RestartChoice.YES, seats)!!
    full = castRestartVote(full, "p4", RestartChoice.YES, seats)!!
    assertEquals(RestartStatus.PASSED, resolveRestartVote(full, seats, matchComplete = true))
  }

  @Test
  fun t15SoloHumanPassesAtOpenByConstruction() {
    // Only the initiator is a human: their auto-YES is the whole electorate.
    val vote = openRestartVote("p1", setOf("p1"), roundOpened = 1)
    assertEquals(RestartStatus.PASSED, resolveRestartVote(vote, setOf("p1"), matchComplete = false))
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
