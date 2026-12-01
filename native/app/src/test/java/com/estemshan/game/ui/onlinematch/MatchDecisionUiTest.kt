package com.estemshan.game.ui.onlinematch

import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.DisconnectVoteState
import com.estemshan.services.model.GameState
import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.VoteKickDoc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchDecisionUiTest {

  private val seats = mapOf(
    "p1" to "u1",
    "p2" to "u2",
    "p3" to "u3",
    "p4" to "u4",
  )

  private fun doc(
    disconnectVote: Map<String, DisconnectVoteState> = emptyMap(),
    takeoverRemovedUids: List<String> = emptyList(),
    disconnectReplacedUids: List<String> = emptyList(),
  ): MatchDoc = MatchDoc(
    roomId = "room-1",
    players = seats.values.toList(),
    status = MatchDoc.STATUS_STARTING,
    currentRound = 1,
    maxRounds = 18,
    extendedRounds = emptyList(),
    dealer = "u1",
    turn = null,
    seats = seats,
    version = 1,
    biddingOpen = false,
    bids = emptyMap(),
    lastBidSeat = null,
    cardLog = emptyList(),
    lastCardSeat = null,
    cardPhase = null,
    biddingLog = emptyList(),
    gameState = GameState.NOT_DEALT,
    disconnectVote = disconnectVote,
    takeoverRemovedUids = takeoverRemovedUids,
    disconnectReplacedUids = disconnectReplacedUids,
  )

  private fun openVote(votes: Map<String, String?>): VoteKickDoc = VoteKickDoc(
    matchId = "m1",
    targetSeat = "p2",
    initiatorSeat = "p1",
    reason = "idle",
    votes = votes,
    status = VoteKickDoc.STATUS_OPEN,
    roundOpened = 7,
    version = 1,
  )

  @Test
  fun noDocumentMeansNoDecisions() {
    assertEquals(MatchDecisionUi(), buildMatchDecisionUi(null, null, "p1", 1_000L))
  }

  @Test
  fun voteKickEligibilityComesFromTheDocumentNotTheApp() {
    val open = openVote(mapOf("p1" to null, "p3" to null, "p4" to VoteKickDoc.VOTE_YES))
    val ui = buildMatchDecisionUi(doc(), open, "p1", 1_000L).voteKick!!
    assertTrue(ui.isOpen)
    assertTrue(ui.canVote)
    assertFalse(ui.alreadyVoted)
    assertEquals(1, ui.yesCount)
    assertEquals(0, ui.noCount)

    val voted = buildMatchDecisionUi(doc(), open, "p4", 1_000L).voteKick!!
    assertTrue(voted.alreadyVoted)
    assertFalse(voted.canVote)

    val terminal = open.copy(status = VoteKickDoc.STATUS_PASSED)
    assertFalse(buildMatchDecisionUi(doc(), terminal, "p1", 1_000L).voteKick!!.canVote)
  }

  @Test
  fun waitCountdownUsesDeadlineAndLocalClock() {
    val marker = DisconnectVoteState(
      seatId = "p2",
      phase = DisconnectVotePhase.WAIT,
      detectedAtMillis = 1_000L,
      deadlineMillis = 91_000L,
    )
    val ui = buildMatchDecisionUi(doc(disconnectVote = mapOf("p2" to marker)), null, "p1", 81_000L)
      .disconnectVote!!
    assertTrue(ui.isWaiting)
    assertEquals(10_000L, ui.remainingMillis)
    assertTrue(ui.weCanVote)
    assertFalse(ui.ourSeatIsHeld)
  }

  @Test
  fun removalMarkersUseSeatToUidMapping() {
    val ui = buildMatchDecisionUi(
      doc(takeoverRemovedUids = listOf("u1"), disconnectReplacedUids = listOf("u3")),
      null,
      "p1",
      1_000L,
    )
    assertTrue(ui.ourSeatRemovedByTakeover)
    assertFalse(ui.ourSeatPermanentlyReplaced)

    val replaced = buildMatchDecisionUi(
      doc(takeoverRemovedUids = emptyList(), disconnectReplacedUids = listOf("u1")),
      null,
      "p1",
      1_000L,
    )
    assertTrue(replaced.ourSeatPermanentlyReplaced)
    assertFalse(replaced.ourSeatRemovedByTakeover)
  }
}
