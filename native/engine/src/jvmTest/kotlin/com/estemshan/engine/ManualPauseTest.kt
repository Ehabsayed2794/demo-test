package com.estemshan.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Manual Pause vote (owner ruling 2026-12-13): the disconnect majority
 * generalized to a four-human electorate, the shared 30 s / 90 s windows,
 * and the persisted marker's fail-closed shapes. Pure engine, no I/O; the
 * resolver step and ballot storage are proven in :functions, never here.
 */
class ManualPauseTest {

  // ── windows reuse the disconnect constants ────────────────────────

  @Test
  fun t17WindowsMatchTheDisconnectFlow() {
    assertEquals(DisconnectVote.voteWindowSec, ManualPauseVote.voteWindowSec)
    assertEquals(DisconnectVote.waitWindowSec, ManualPauseVote.waitWindowSec)
    assertEquals(30, ManualPauseVote.voteWindowSec)
    assertEquals(90, ManualPauseVote.waitWindowSec)
  }

  // ── majority rule ─────────────────────────────────────────────────

  @Test
  fun t17TwoWaitAgainstOneContinuePauses() {
    assertEquals(
      DisconnectVoteStatus.WAIT,
      ManualPauseVote.decide(
        listOf(
          DisconnectVoteChoice.WAIT,
          DisconnectVoteChoice.WAIT,
          DisconnectVoteChoice.CONTINUE,
        ),
      ),
    )
  }

  @Test
  fun t17SplitTwoTwoIsNoAgreement() {
    assertEquals(
      DisconnectVoteStatus.NO_AGREEMENT,
      ManualPauseVote.decide(
        listOf(
          DisconnectVoteChoice.WAIT,
          DisconnectVoteChoice.WAIT,
          DisconnectVoteChoice.CONTINUE,
          DisconnectVoteChoice.CONTINUE,
        ),
      ),
    )
  }

  @Test
  fun t17TwoContinueWinsContinue() {
    assertEquals(
      DisconnectVoteStatus.CONTINUE,
      ManualPauseVote.decide(
        listOf(
          DisconnectVoteChoice.CONTINUE,
          DisconnectVoteChoice.CONTINUE,
          DisconnectVoteChoice.WAIT,
        ),
      ),
    )
  }

  @Test
  fun t17SingleBallotNeverDecides() {
    assertEquals(
      DisconnectVoteStatus.NO_AGREEMENT,
      ManualPauseVote.decide(listOf(DisconnectVoteChoice.WAIT)),
    )
    assertEquals(
      DisconnectVoteStatus.NO_AGREEMENT,
      ManualPauseVote.decide(emptyList()),
    )
  }

  // ── persisted shape ───────────────────────────────────────────────

  private fun fields(
    phase: ManualPausePhase,
    verdict: String? = null,
    revoteDeadline: Long? = null,
  ): Map<String, Any?> {
    val base = linkedMapOf<String, Any?>(
      ManualPauseState.DEADLINE_FIELD to 5_000L,
      ManualPauseState.PHASE_FIELD to phase.name,
    )
    if (verdict != null) base[ManualPauseState.VERDICT_FIELD] = verdict
    if (revoteDeadline != null) base[ManualPauseState.REVOTE_DEADLINE_FIELD] = revoteDeadline
    return base
  }

  @Test
  fun t17VoteAndWaitShapesParse() {
    assertEquals(
      ManualPauseState(ManualPausePhase.VOTE, deadlineMillis = 5_000L),
      ManualPauseState.parse(fields(ManualPausePhase.VOTE)),
    )
    assertEquals(
      ManualPauseState(
        ManualPausePhase.WAIT,
        deadlineMillis = 5_000L,
        verdict = DisconnectVoteStatus.WAIT,
      ),
      ManualPauseState.parse(fields(ManualPausePhase.WAIT, verdict = "WAIT")),
    )
    // A reopened ballot inside the pause (2026-12-13) parses in WAIT only.
    assertEquals(
      ManualPauseState(
        ManualPausePhase.WAIT,
        deadlineMillis = 5_000L,
        verdict = DisconnectVoteStatus.WAIT,
        revoteDeadlineMillis = 9_000L,
      ),
      ManualPauseState.parse(
        fields(ManualPausePhase.WAIT, verdict = "WAIT", revoteDeadline = 9_000L),
      ),
    )
  }

  @Test
  fun t17ContradictoryShapesParseNull() {
    assertNull("a vote carrying a verdict is a contradiction",
      ManualPauseState.parse(fields(ManualPausePhase.VOTE, verdict = "WAIT")))
    assertNull("a wait without its WAIT verdict is a contradiction",
      ManualPauseState.parse(fields(ManualPausePhase.WAIT)))
    assertNull("a wait with a CONTINUE verdict is a contradiction",
      ManualPauseState.parse(fields(ManualPausePhase.WAIT, verdict = "CONTINUE")))
    assertNull("a negative deadline is a contradiction",
      ManualPauseState.parse(fields(ManualPausePhase.VOTE) + (ManualPauseState.DEADLINE_FIELD to -1L)))
    assertNull("more answers than humans is a contradiction",
      ManualPauseState.parse(fields(ManualPausePhase.VOTE) + (ManualPauseState.ANSWERED_FIELD to 5L)))
    assertNull("a revote bound on a ballot is a contradiction",
      ManualPauseState.parse(fields(ManualPausePhase.VOTE, revoteDeadline = 9_000L)))
  }

  @Test
  fun t17FieldsRoundTrip() {
    val state = ManualPauseState(
      phase = ManualPausePhase.WAIT,
      deadlineMillis = 9_000L,
      answeredCount = 3,
      verdict = DisconnectVoteStatus.WAIT,
    )
    assertEquals(state, ManualPauseState.parse(state.toFields()))
    assertTrue(state.toFields().keys.containsAll(
      listOf(ManualPauseState.PHASE_FIELD, ManualPauseState.DEADLINE_FIELD)))
  }
}
