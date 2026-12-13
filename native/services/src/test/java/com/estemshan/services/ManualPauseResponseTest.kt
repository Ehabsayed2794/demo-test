package com.estemshan.services

import com.estemshan.engine.DisconnectVoteChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Manual Pause vote (owner ruling 2026-12-13) — the callable response →
 * port-outcome mapping, pinned hermetically like
 * [DisconnectVoteResponseTest]: which transport codes revisit, what the
 * client is allowed to know, and that a refused answer is terminal with
 * the server's reason, never a retry.
 */
class ManualPauseResponseTest {

  private fun openOutcomeOf(data: Any?): ManualPausePort.Open =
    ManualPauseResponse.forOpenData(data)

  private fun castOutcomeOf(data: Any?): ManualPausePort.Cast =
    ManualPauseResponse.forCastData(data)

  private fun resolveOutcomeOf(data: Any?): ManualPausePort.Resolve =
    ManualPauseResponse.forResolveData(data)

  // ── open ─────────────────────────────────────────────────────────────

  @Test
  fun openMapsOpenedAlreadyAndRefused() {
    assertEquals(
      ManualPausePort.Open.Opened,
      openOutcomeOf(mapOf("ok" to true, "opened" to true, "action" to "OPENED")),
    )
    assertEquals(
      ManualPausePort.Open.AlreadyOpen,
      openOutcomeOf(mapOf("ok" to true, "opened" to false, "already" to true)),
    )
    assertEquals(
      ManualPausePort.Open.Refused("BUSY"),
      openOutcomeOf(mapOf("ok" to true, "opened" to false, "reason" to "BUSY")),
    )
    assertEquals(
      ManualPausePort.Open.Refused("NOT_APPLICABLE"),
      openOutcomeOf(mapOf("ok" to true, "opened" to false, "reason" to "NOT_APPLICABLE")),
    )
    assertEquals(
      ManualPausePort.Open.Retryable,
      openOutcomeOf("not a map"),
    )
  }

  // ── cast ─────────────────────────────────────────────────────────────

  @Test
  fun castMapsRecordedAlreadyClosedAndRefused() {
    assertEquals(
      ManualPausePort.Cast.Recorded,
      castOutcomeOf(mapOf("ok" to true, "recorded" to true)),
    )
    assertEquals(
      ManualPausePort.Cast.AlreadyRecorded,
      castOutcomeOf(mapOf("ok" to true, "recorded" to true, "already" to true)),
    )
    assertEquals(
      ManualPausePort.Cast.BallotClosed,
      castOutcomeOf(mapOf("ok" to true, "recorded" to false, "reason" to "BALLOT_CLOSED")),
    )
    assertEquals(
      ManualPausePort.Cast.Refused("NOT_ELIGIBLE"),
      castOutcomeOf(mapOf("ok" to true, "recorded" to false, "reason" to "NOT_ELIGIBLE")),
    )
    assertEquals(
      ManualPausePort.Cast.Refused("UNKNOWN"),
      castOutcomeOf(mapOf("ok" to true)),
    )
  }

  // ── resolve ──────────────────────────────────────────────────────────

  @Test
  fun resolveMapsAdvancedWaitingAndRankedTerminal() {
    val advanced = resolveOutcomeOf(
      mapOf("ok" to true, "changed" to true, "action" to "WAITED", "retryAfterMillis" to 42_000L),
    )
    assertTrue(advanced is ManualPausePort.Resolve.Advanced)
    assertEquals(42_000L, (advanced as ManualPausePort.Resolve.Advanced).retryAfterMillis)

    val waiting = resolveOutcomeOf(
      mapOf("ok" to true, "changed" to false, "reason" to "NOT_YET_DUE", "retryAfterMillis" to 5_000L),
    )
    assertTrue(waiting is ManualPausePort.Resolve.Waiting)
    assertEquals(5_000L, (waiting as ManualPausePort.Resolve.Waiting).retryAfterMillis)

    assertEquals(
      ManualPausePort.Resolve.NotApplicable,
      resolveOutcomeOf(mapOf("ok" to true, "changed" to false, "reason" to "NOT_APPLICABLE")),
    )
    // NOT_APPLICABLE wins even beside a changed flag (the RANKED canary).
    assertEquals(
      ManualPausePort.Resolve.NotApplicable,
      resolveOutcomeOf(mapOf("changed" to true, "reason" to "NOT_APPLICABLE")),
    )
    assertEquals(
      ManualPausePort.Resolve.Denied,
      resolveOutcomeOf(mapOf("ok" to true)),
    )
    assertEquals(ManualPausePort.Resolve.Retryable, resolveOutcomeOf(null))
  }

  // ── transport codes ──────────────────────────────────────────────────

  @Test
  fun retryableCodesAreTheSiblingFlowsSet() {
    for (name in listOf("DEADLINE_EXCEEDED", "UNAVAILABLE", "INTERNAL")) {
      assertEquals(ManualPausePort.Open.Retryable, ManualPauseResponse.forOpenCodeName(name))
      assertEquals(ManualPausePort.Cast.Retryable, ManualPauseResponse.forCastCodeName(name))
      assertEquals(ManualPausePort.Resolve.Retryable, ManualPauseResponse.forResolveCodeName(name))
    }
    assertEquals(ManualPausePort.Open.Denied, ManualPauseResponse.forOpenCodeName("PERMISSION_DENIED"))
    assertEquals(
      ManualPausePort.Cast.Refused("PERMISSION_DENIED"),
      ManualPauseResponse.forCastCodeName("PERMISSION_DENIED"),
    )
    assertEquals(ManualPausePort.Resolve.Denied, ManualPauseResponse.forResolveCodeName("NOT_FOUND"))
  }

  @Test
  fun theChoiceWireNamesAreTheDisconnectOnes() {
    // The manual ballot answers WAIT / CONTINUE on the same wire names.
    assertEquals("WAIT", DisconnectVoteChoice.WAIT.name)
    assertEquals("CONTINUE", DisconnectVoteChoice.CONTINUE.name)
  }
}
