package com.estemshan.game.ui.onlinematch

import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.DisconnectVoteState
import com.estemshan.engine.ManualPausePhase
import com.estemshan.engine.ManualPauseState
import com.estemshan.engine.MatchMode
import com.estemshan.services.model.GameState
import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.VoteKickDoc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    manualPause: ManualPauseState? = null,
    mode: MatchMode = MatchMode.ROOM,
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
    mode = mode,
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
    manualPause = manualPause,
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

  @Test
  fun aManualPauseBallotProjectsItsCountdownAndDimsTheGearRow() {
    val ballot = ManualPauseState(
      phase = ManualPausePhase.VOTE,
      deadlineMillis = 31_000L,
      answeredCount = 1,
    )
    val ui = buildMatchDecisionUi(doc(manualPause = ballot), null, "p1", 1_000L)
    val manual = ui.manualPause!!
    assertEquals(ManualPausePhase.VOTE, manual.phase)
    assertEquals(1, manual.answeredCount)
    assertTrue(manual.isBallotOpen)
    assertTrue(manual.canVote)
    assertEquals(31_000L, manual.ballotDeadlineMillis)
    assertEquals(30_000L, manual.remainingMillis)
    assertFalse("a vote already running is not a second gear-row open", ui.canOpenManualPause)
  }

  @Test
  fun aWaitingManualPauseReopensOnlyUntilAReopenedBallotRuns() {
    val waiting = ManualPauseState(
      phase = ManualPausePhase.WAIT,
      deadlineMillis = 91_000L,
    )
    val idle = buildMatchDecisionUi(doc(manualPause = waiting), null, "p1", 1_000L)
    assertTrue(idle.manualPause!!.isWaiting)
    assertFalse(idle.manualPause!!.isBallotOpen)
    assertTrue("a WAIT with no reopened ballot can be reopened", idle.canOpenManualPause)
    assertEquals(90_000L, idle.manualPause!!.remainingMillis)

    val reopened = waiting.copy(revoteDeadlineMillis = 101_000L)
    val running = buildMatchDecisionUi(doc(manualPause = reopened), null, "p1", 1_000L)
    assertTrue(running.manualPause!!.isBallotOpen)
    assertTrue(running.manualPause!!.canVote)
    assertEquals(101_000L, running.manualPause!!.ballotDeadlineMillis)
    assertEquals(
      "the reopened ballot extends the effective pause to its own close",
      100_000L,
      running.manualPause!!.remainingMillis,
    )
    assertFalse("a reopened ballot is already running", running.canOpenManualPause)
  }

  @Test
  fun theGearRowIsDimmedForRankedAndForTheHeldSeat() {
    assertFalse(
      "RANKED never asks the manual-pause question",
      buildMatchDecisionUi(doc(mode = MatchMode.RANKED), null, "p1", 1_000L).canOpenManualPause,
    )
    val held = DisconnectVoteState(
      seatId = "p1",
      phase = DisconnectVotePhase.HOLD,
      detectedAtMillis = 1_000L,
    )
    assertFalse(
      "the disconnect flow holds our seat",
      buildMatchDecisionUi(doc(disconnectVote = mapOf("p1" to held)), null, "p1", 1_000L)
        .canOpenManualPause,
    )
    assertTrue(
      "an opponent's held seat does not disqualify the caller",
      buildMatchDecisionUi(doc(disconnectVote = mapOf("p1" to held)), null, "p2", 1_000L)
        .canOpenManualPause,
    )
  }

  @Test
  fun aReopenedDisconnectBallotStaysOpenInsideThePause() {
    val waiting = DisconnectVoteState(
      seatId = "p2",
      phase = DisconnectVotePhase.WAIT,
      detectedAtMillis = 1_000L,
      deadlineMillis = 91_000L,
    )
    val paused = buildMatchDecisionUi(
      doc(disconnectVote = mapOf("p2" to waiting)), null, "p1", 100_000L,
    ).disconnectVote!!
    assertTrue(paused.isWaiting)
    assertFalse("the pause is not a ballot until it is reopened", paused.isBallotOpen)

    val reopened = waiting.copy(revoteDeadlineMillis = 120_000L)
    val running = buildMatchDecisionUi(
      doc(disconnectVote = mapOf("p2" to reopened)), null, "p1", 100_000L,
    ).disconnectVote!!
    assertTrue(running.isWaiting)
    assertTrue("the reopened ballot still asks the table", running.isBallotOpen)
    assertEquals(120_000L, running.revoteDeadlineMillis)
  }

  @Test
  fun onlyTheHeldSeatItselfCannotAnswerItsDisconnectBallot() {
    val ballot = DisconnectVoteState(
      seatId = "p2",
      phase = DisconnectVotePhase.VOTE,
      detectedAtMillis = 1_000L,
      deadlineMillis = 31_000L,
    )
    val fields = doc(disconnectVote = mapOf("p2" to ballot))
    assertTrue(buildMatchDecisionUi(fields, null, "p1", 1_000L).disconnectVote!!.weCanVote)
    assertFalse(buildMatchDecisionUi(fields, null, "p2", 1_000L).disconnectVote!!.weCanVote)
    assertTrue(
      "the held seat sees its own ballot but cannot answer it",
      buildMatchDecisionUi(fields, null, "p2", 1_000L).disconnectVote!!.ourSeatIsHeld,
    )
  }
}
