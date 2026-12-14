package com.estemshan.functions

import com.estemshan.engine.Card
import com.estemshan.engine.DisconnectVoteChoice
import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.DisconnectVoteState
import com.estemshan.engine.DisconnectVoteStatus
import kotlinx.coroutines.test.runTest
import kotlin.js.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * S74 runtime — the disconnect flow end to end at the decision layer: the
 * heartbeat scan, the single-ballot queue, the close at the ruled instants,
 * the granted pause, the cast, the reconnect, the resolver's one-transaction
 * write, and the pause the decision machine obeys.
 *
 * The clock is injected and every window is driven by arithmetic on
 * [anchor] — CI cannot wait minutes, and the windows ARE the contract. What
 * the JVM engine tests cannot see lives here: who is asked, where the ballots
 * are deleted, what the replacement records, and that a Ranked document costs
 * no heartbeat read at all.
 *
 * The mode gate is exercised on EVERY front door (resolve, cast, the pacing
 * reads, the pause) because DEC-DISC-01's "in RANKED the question is not asked
 * at all" is only as strong as its weakest entry — and the canary for that
 * lives in one function ([DisconnectVoteFlow.modeEligible]).
 */
class DisconnectVoteFlowTest {

  private val seats: Map<String, String> =
    linkedMapOf("p1" to "u1", "p2" to "u2", "p3" to "u3", "p4" to "u4")
  private val players = listOf("u1", "u2", "u3", "u4")

  /** The server clock's anchor, in epoch millis. */
  private val anchor = 1_000_000L

  private fun entry(
    phase: DisconnectVotePhase,
    seat: String,
    detectedAt: Long = anchor,
    deadline: Long? = null,
    answered: Int = 0,
    verdict: DisconnectVoteStatus? = null,
    revoteDeadline: Long? = null,
  ): Map<String, Any?> = DisconnectVoteState(
    seatId = seat,
    phase = phase,
    detectedAtMillis = detectedAt,
    deadlineMillis = deadline,
    answeredCount = answered,
    verdict = verdict,
    revoteDeadlineMillis = revoteDeadline,
  ).toFields()

  private fun held(seat: String, detectedAt: Long = anchor): Map<String, Any?> =
    entry(DisconnectVotePhase.HOLD, seat, detectedAt = detectedAt)

  private fun openVote(
    seat: String,
    closesAt: Long = anchor + 30_000L,
    detectedAt: Long = anchor,
    answered: Int = 0,
  ): Map<String, Any?> =
    entry(DisconnectVotePhase.VOTE, seat, detectedAt = detectedAt, deadline = closesAt, answered = answered)

  private fun grantedWait(seat: String, endsAt: Long = anchor + 120_000L): Map<String, Any?> =
    entry(
      DisconnectVotePhase.WAIT,
      seat,
      deadline = endsAt,
      answered = 2,
      verdict = DisconnectVoteStatus.WAIT,
    )

  private fun replacedEntry(seat: String, endedAt: Long = anchor + 30_000L): Map<String, Any?> =
    entry(
      DisconnectVotePhase.REPLACED,
      seat,
      deadline = endedAt,
      answered = 2,
      verdict = DisconnectVoteStatus.NO_AGREEMENT,
    )

  private fun ballot(seat: String, choice: DisconnectVoteChoice, castAt: Long = anchor): Map<String, Any?> =
    DisconnectVoteState.ballotFields(seat, choice, castAt)

  private fun matchFields(
    mode: String = "UNRANKED",
    vote: Map<String, Any?>? = null,
    replaced: List<String>? = null,
    episodes: Map<String, Int>? = null,
    manualPause: Map<String, Any?>? = null,
    version: Any? = 7,
    botSeats: List<String> = emptyList(),
    removedUids: List<String> = emptyList(),
    timeoutRemovedUids: List<String> = emptyList(),
    inactiveTakeovers: Map<String, Any?> = emptyMap(),
  ): Map<String, Any?> = mutableMapOf<String, Any?>(
    "players" to players,
    "status" to "starting",
    "seats" to seats,
    "mode" to mode,
    "version" to version,
    "updatedAt" to anchor,
    "botSeats" to botSeats,
    "removedUids" to removedUids,
    "timeoutRemovedUids" to timeoutRemovedUids,
    "inactiveTakeovers" to inactiveTakeovers,
  ).apply {
    if (vote != null) put(DisconnectVoteState.VOTE_FIELD, vote)
    if (replaced != null) put(DisconnectVoteState.REPLACED_UIDS_FIELD, replaced)
    if (episodes != null) put(DisconnectVoteState.EPISODES_FIELD, episodes)
    if (manualPause != null) put("manualPause", manualPause)
  }

  /** Every seated uid's heartbeat, fresh unless overridden. */
  private fun hearts(vararg overrides: Pair<String, Long?>): Map<String, Long?> {
    val out = linkedMapOf<String, Long?>()
    for (uid in players) out[uid] = anchor - 1_000L
    for ((uid, millis) in overrides) out[uid] = millis
    return out
  }

  @Suppress("UNCHECKED_CAST")
  private fun markerOf(written: Map<String, Any?>?): Map<String, Any?>? =
    written?.get(DisconnectVoteState.VOTE_FIELD) as? Map<String, Any?>

  @Suppress("UNCHECKED_CAST")
  private fun entryOf(marker: Map<String, Any?>, seatId: String): Map<String, Any?> =
    marker.getValue(seatId) as Map<String, Any?>

  // ── detection: the frozen heartbeat, and nothing else ────────────────

  @Test
  fun theFirstSilenceOpensTheBallotAndHoldsTheSeatFromThatInstant() {
    val fields = matchFields()
    val step = DisconnectVoteFlow.step(
      fields = fields,
      nowMillis = anchor,
      lastSeenByUid = hearts("u2" to anchor - 90_000L),
      ballotChoices = emptyMap(),
    )

    val applied = step as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.OPENED, applied.action)
    assertEquals("p2", applied.seatId)
    val entry = entryOf(applied.marker, "p2")
    assertEquals(DisconnectVotePhase.VOTE.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(anchor, entry[DisconnectVoteState.DETECTED_AT_FIELD])
    assertEquals(
      anchor + 30_000L,
      entry[DisconnectVoteState.DEADLINE_FIELD],
      "the window is the ruled 30 s, opened from the detection instant",
    )
    assertFalse(DisconnectVoteState.ANSWERED_FIELD in entry)
    assertEquals(30_000L, applied.retryAfterMillis, "the poll re-arms on the window's own close")
    assertEquals(
      mapOf("p2" to 1),
      applied.episodes,
      "every detection is one lifetime episode for the seat",
    )
  }

  @Test
  fun theFirstMissedBeatDetectsWithoutTheOldGrace() {
    // Owner ruling 2026-12-14: no 90 s detection grace. One missed S19 beat
    // (30 s interval + 5 s landing margin = 35 s of silence) already holds
    // the seat and opens the ballot in the same pass.
    val detected = DisconnectVoteFlow.step(
      matchFields(),
      anchor,
      hearts("u2" to anchor - 35_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.OPENED, detected.action)
    assertEquals(
      DisconnectVotePhase.VOTE.name,
      entryOf(detected.marker, "p2")[DisconnectVoteState.PHASE_FIELD],
    )

    val insideMargin = DisconnectVoteFlow.step(
      matchFields(),
      anchor,
      hearts("u2" to anchor - 34_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.NOT_DETECTED, insideMargin.reason)
  }

  @Test
  fun freshHeartbeatsAndMissingOnesNeverOpenAnything() {
    val fresh = DisconnectVoteFlow.step(
      matchFields(),
      anchor,
      hearts(),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.NOT_DETECTED, fresh.reason)
    assertEquals(
      34_000L,
      fresh.retryAfterMillis,
      "the server hands back the earliest heartbeat that would go stale",
    )

    // A missing heartbeat never detects — absence of evidence is not
    // evidence of absence — and it never shortens the poll either.
    val missing = DisconnectVoteFlow.step(
      matchFields(),
      anchor,
      hearts("u2" to null),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.NOT_DETECTED, missing.reason)
    assertEquals(34_000L, missing.retryAfterMillis)
  }

  @Test
  fun aSeatAlreadyUnderAnotherMechanismIsNeverDetected() {
    // Vote-kicked and timeout-removed seats have no human to be absent.
    val step = DisconnectVoteFlow.step(
      matchFields(botSeats = listOf("p2"), removedUids = listOf("u3"), timeoutRemovedUids = listOf("u4")),
      anchor,
      hearts(
        "u2" to anchor - 200_000L,
        "u3" to anchor - 200_000L,
        "u4" to anchor - 200_000L,
      ),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.NOT_DETECTED, step.reason)
  }

  // ── the mode gate: RANKED never asks ─────────────────────────────────

  @Test
  fun rankedNeverAsksAndNeverHolds() {
    val ranked = matchFields(mode = "RANKED")

    val step = DisconnectVoteFlow.step(
      ranked,
      anchor,
      hearts("u2" to anchor - 200_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.NOT_APPLICABLE, step.reason)
    assertNull(step.retryAfterMillis, "not applicable is terminal — no poll interval")

    // The pacing reads are gated too: even a marker that somehow sits on a
    // Ranked document changes no seat's pace and stops no decision.
    val poisoned = matchFields(
      mode = "RANKED",
      vote = mapOf("p2" to held("p2")),
    )
    assertTrue(TimeoutResolution.disconnectHeldSeats(poisoned).isEmpty())
    val poisonedWait = matchFields(mode = "RANKED", vote = mapOf("p2" to grantedWait("p2")))
    assertNull(TimeoutResolution.disconnectPauseRemaining(poisonedWait, anchor))
  }

  // ── the single-ballot queue ──────────────────────────────────────────

  @Test
  fun aSecondDroppedSeatIsHeldButQueuesBehindTheLiveBallot() {
    val fields = matchFields(vote = mapOf("p2" to openVote("p2")))

    val step = DisconnectVoteFlow.step(
      fields,
      anchor,
      hearts("u2" to anchor - 90_000L, "u3" to anchor - 90_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.Applied

    assertEquals(DisconnectVoteFlow.Action.HELD, step.action)
    assertEquals("p3", step.seatId)
    assertEquals(openVote("p2"), entryOf(step.marker, "p2"), "the live ballot is carried over verbatim")
    assertEquals(DisconnectVotePhase.HOLD.name, entryOf(step.marker, "p3")[DisconnectVoteState.PHASE_FIELD])
    assertEquals(30_000L, step.retryAfterMillis, "the poll still re-arms on the live window's close")
  }

  // ── the close: at the ruled instants, from the ruled answers ─────────

  @Test
  fun twoOfThreeEndsTheWaitingAtTheBallotsOwnClose() {
    val closesAt = anchor + 30_000L
    val fields = matchFields(vote = mapOf("p2" to openVote("p2", closesAt = closesAt)))

    val step = DisconnectVoteFlow.step(
      fields,
      closesAt,
      hearts("u2" to anchor - 90_000L),
      mapOf("u1" to DisconnectVoteChoice.CONTINUE, "u3" to DisconnectVoteChoice.CONTINUE),
    ) as DisconnectVoteFlow.Step.Applied

    // 2026-12-13: CONTINUE no longer replaces — the seat settles in HOLD
    // with its verdict recorded, bot playing, owner still reclaimable.
    assertEquals(DisconnectVoteFlow.Action.CONTINUED, step.action)
    assertTrue(step.replacedUids.isEmpty(), "a disconnect alone never replaces permanently")
    assertEquals(listOf("u1", "u3", "u4"), step.ballotDeletes, "every ballot of this vote ends with it")
    val entry = entryOf(step.marker, "p2")
    assertEquals(DisconnectVotePhase.HOLD.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(DisconnectVoteStatus.CONTINUE.name, entry[DisconnectVoteState.VERDICT_FIELD])
    assertFalse(
      DisconnectVoteState.DEADLINE_FIELD in entry,
      "a settled HOLD has no clock — the bot plays on until the owner reclaims",
    )
  }

  @Test
  fun noAgreementAndDisagreeingTablesContinueWithTheConfiguredBot() {
    val closesAt = anchor + 30_000L
    val fields = matchFields(vote = mapOf("p2" to openVote("p2", closesAt = closesAt)))
    val ballots = listOf(
      emptyMap(),
      mapOf("u1" to DisconnectVoteChoice.CONTINUE),
      mapOf("u1" to DisconnectVoteChoice.CONTINUE, "u3" to DisconnectVoteChoice.WAIT),
    )

    for (choices in ballots) {
      val step = DisconnectVoteFlow.step(fields, closesAt, hearts("u2" to anchor - 90_000L), choices)
        as DisconnectVoteFlow.Step.Applied
      assertEquals(DisconnectVoteFlow.Action.CONTINUED, step.action)
      val entry = entryOf(step.marker, "p2")
      assertEquals(DisconnectVotePhase.HOLD.name, entry[DisconnectVoteState.PHASE_FIELD])
      assertEquals(
        DisconnectVoteStatus.NO_AGREEMENT.name,
        entry[DisconnectVoteState.VERDICT_FIELD],
        "no agreement is a ruled outcome, not an error",
      )
      assertTrue(step.replacedUids.isEmpty(), "no agreement continues with the bot — reclaimably")
    }
  }

  @Test
  fun aWaitVerdictGrantsTheRuledPauseAndItsExpiryRepeatsBallot() {
    val closesAt = anchor + 30_000L
    val fields = matchFields(vote = mapOf("p2" to openVote("p2", closesAt = closesAt)))
    val choices = mapOf("u1" to DisconnectVoteChoice.WAIT, "u3" to DisconnectVoteChoice.WAIT)

    val waited = DisconnectVoteFlow.step(fields, closesAt, hearts("u2" to anchor - 90_000L), choices)
      as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.WAITED, waited.action)
    assertTrue(waited.replacedUids.isEmpty(), "a granted pause replaces nobody yet")
    val waitEntry = entryOf(waited.marker, "p2")
    assertEquals(DisconnectVotePhase.WAIT.name, waitEntry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(
      closesAt + 90_000L,
      waitEntry[DisconnectVoteState.DEADLINE_FIELD],
      "the pause begins AFTER the verdict and is the ruled 90 s",
    )

    // The next poll finds the pause expired: the ballot REPEATS (2026-12-13)
    // with a fresh 30 s window from that poll — never a replacement.
    val ended = DisconnectVoteFlow.step(
      matchFields(vote = mapOf("p2" to waitEntry)),
      closesAt + 90_000L,
      hearts("u2" to anchor - 90_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.REVOTED, ended.action)
    assertTrue(ended.replacedUids.isEmpty(), "expiry repeats the question; it never replaces")
    val repeated = entryOf(ended.marker, "p2")
    assertEquals(DisconnectVotePhase.VOTE.name, repeated[DisconnectVoteState.PHASE_FIELD])
    assertEquals(
      closesAt + 90_000L + 30_000L,
      repeated[DisconnectVoteState.DEADLINE_FIELD],
      "the repeated ballot gets its own ruled 30 s",
    )
    assertFalse(DisconnectVoteState.VERDICT_FIELD in repeated)
  }

  @Test
  fun aPauseWhoseBoundAlreadyElapsedRepeatsTheBallotFromNow() {
    // Nobody polled for over two minutes: the pause the table would have
    // served is already over, so the ballot repeats from this poll instead
    // of granting served time — and never replaces (2026-12-13).
    val closesAt = anchor + 30_000L
    val late = closesAt + 90_000L + 5_000L
    val fields = matchFields(vote = mapOf("p2" to openVote("p2", closesAt = closesAt)))

    val step = DisconnectVoteFlow.step(
      fields,
      late,
      hearts("u2" to anchor - 90_000L),
      mapOf("u1" to DisconnectVoteChoice.WAIT, "u3" to DisconnectVoteChoice.WAIT),
    ) as DisconnectVoteFlow.Step.Applied

    assertEquals(DisconnectVoteFlow.Action.REVOTED, step.action)
    assertTrue(step.replacedUids.isEmpty())
    val entry = entryOf(step.marker, "p2")
    assertEquals(DisconnectVotePhase.VOTE.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertFalse(DisconnectVoteState.VERDICT_FIELD in entry)
    assertEquals(
      late + 30_000L,
      entry[DisconnectVoteState.DEADLINE_FIELD],
      "the repeated ballot runs its ruled 30 s from this poll",
    )
  }

  @Test
  fun aReplacedSeatNeverQueuesAgain() {
    // "Fresh" is relative to the clock being asked about: the seated humans
    // are beating normally at THIS poll, and the replaced seat's own frozen
    // heartbeat still opens nothing — its entry excludes it from the scan.
    val now = anchor + 200_000L
    val fields = matchFields(vote = mapOf("p2" to replacedEntry("p2")))
    val step = DisconnectVoteFlow.step(
      fields,
      now,
      mapOf(
        "u1" to now - 1_000L,
        "u2" to anchor - 300_000L,
        "u3" to now - 1_000L,
        "u4" to now - 1_000L,
      ),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.NOT_YET_DUE, step.reason)
  }

  @Test
  fun theEighthDetectionReplacesPermanentlyAndTheSeventhDoesNot() {
    // Episode 7: an ordinary borrowal — detected, held, ballot opened.
    val seventh = DisconnectVoteFlow.step(
      matchFields(episodes = mapOf("p2" to 6)),
      anchor,
      hearts("u2" to anchor - 90_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.Applied
    assertEquals(mapOf("p2" to 7), seventh.episodes)
    assertTrue(seventh.replacedUids.isEmpty())
    assertEquals(
      DisconnectVotePhase.VOTE.name,
      entryOf(seventh.marker, "p2")[DisconnectVoteState.PHASE_FIELD],
    )

    // Episode 8 (left and re-entered past seven times): permanent at once —
    // no ballot, no verdict, recorded on the flow's own provenance list.
    val eighth = DisconnectVoteFlow.step(
      matchFields(episodes = mapOf("p2" to 7)),
      anchor,
      hearts("u2" to anchor - 90_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.REPLACED, eighth.action)
    assertEquals(listOf("u2"), eighth.replacedUids)
    assertEquals(mapOf("p2" to 8), eighth.episodes)
    val entry = entryOf(eighth.marker, "p2")
    assertEquals(DisconnectVotePhase.REPLACED.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(anchor, entry[DisconnectVoteState.DEADLINE_FIELD])
    assertFalse(DisconnectVoteState.VERDICT_FIELD in entry, "the exclusion has no ballot to verdict")
  }

  @Test
  fun aFreshHeartbeatSweepsASettledHoldInsideTheSamePass() {
    // After a CONTINUE close the seat sits in HOLD, reclaimable. If the
    // owner's heartbeat is fresh again the resolver itself ends the
    // borrowal — no restore call needed, and the episode count stands.
    val settled = entry(
      DisconnectVotePhase.HOLD, "p2",
      verdict = DisconnectVoteStatus.CONTINUE,
    )
    val step = DisconnectVoteFlow.step(
      matchFields(vote = mapOf("p2" to settled), episodes = mapOf("p2" to 3)),
      anchor,
      hearts(),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.RESTORED, step.action)
    assertFalse("p2" in step.marker)
    assertTrue(step.episodes.isEmpty(), "a sweep detects nothing — the counters are untouched")
  }

  @Test
  fun aSettledHoldStillRestoresThroughTheOwnerCall() {
    val settled = entry(
      DisconnectVotePhase.HOLD, "p2",
      verdict = DisconnectVoteStatus.NO_AGREEMENT,
    )
    val restored = DisconnectVoteFlow.restore(
      matchFields(vote = mapOf("p2" to settled)), "u2",
    ) as DisconnectVoteFlow.Restore.Restored
    assertEquals("p2", restored.seatId)
    assertFalse("p2" in restored.marker)
  }

  @Test
  fun revoteDuringThePauseReopensTheBallotAndKeepsThePause() {
    val fields = matchFields(vote = mapOf("p2" to grantedWait("p2")))
    val reopened = DisconnectVoteFlow.revote(fields, "u1", anchor + 10_000L)
      as DisconnectVoteFlow.Revote.Reopened
    assertEquals("p2", reopened.seatId)
    assertEquals(anchor + 40_000L, reopened.deadlineMillis)
    assertEquals(listOf("u1", "u3", "u4"), reopened.ballotDeletes)
    val entry = entryOf(reopened.marker, "p2")
    assertEquals(
      DisconnectVotePhase.WAIT.name,
      entry[DisconnectVoteState.PHASE_FIELD],
      "the entry stays in WAIT — the pause holds while the ballot runs",
    )
    assertEquals(anchor + 120_000L, entry[DisconnectVoteState.DEADLINE_FIELD])
    assertEquals(anchor + 40_000L, entry[DisconnectVoteState.REVOTE_DEADLINE_FIELD])

    // The subject cannot reopen its own ballot; a second press while the
    // reopened ballot runs answers ALREADY_OPEN and rewrites nothing.
    val subjectPress = DisconnectVoteFlow.revote(fields, "u2", anchor + 10_000L)
      as DisconnectVoteFlow.Revote.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.NOT_ELIGIBLE, subjectPress.reason)
    val againPress = DisconnectVoteFlow.revote(
      matchFields(vote = mapOf("p2" to entry)), "u3", anchor + 11_000L,
    ) as DisconnectVoteFlow.Revote.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.ALREADY_OPEN, againPress.reason)
  }

  @Test
  fun castingCountsInsideAReopenedPauseBallot() {
    val waiting = grantedWait("p2").toMutableMap().apply {
      put(DisconnectVoteState.REVOTE_DEADLINE_FIELD, anchor + 10_000L)
    }
    val recorded = DisconnectVoteFlow.cast(
      matchFields(vote = mapOf("p2" to waiting)),
      "u3", DisconnectVoteChoice.CONTINUE, anchor + 5_000L, hasExistingBallot = false,
    ) as DisconnectVoteFlow.Cast.Recorded
    assertEquals(
      3,
      entryOf(recorded.marker, "p2")[DisconnectVoteState.ANSWERED_FIELD],
      "the reopened ballot counts like any ballot (2 granted + this one)",
    )
  }

  @Test
  fun aReopenedBallotExtendsThePauseUntilItSettles() {
    val waiting = entry(
      DisconnectVotePhase.WAIT, "p2",
      deadline = anchor + 90_000L,
      verdict = DisconnectVoteStatus.WAIT,
      revoteDeadline = anchor + 100_000L,
    )
    val fields = matchFields(vote = mapOf("p2" to waiting))
    assertEquals(
      5_000L,
      TimeoutResolution.disconnectPauseRemaining(fields, anchor + 95_000L),
      "past the pause's own bound the reopened ballot still holds the table",
    )
    assertNull(TimeoutResolution.disconnectPauseRemaining(fields, anchor + 100_000L))
  }

  @Test
  fun aManualPauseHoldsTheDisconnectBallotQueued() {
    val manual = mapOf<String, Any?>(
      "phase" to "VOTE",
      "deadlineMillis" to anchor + 30_000L,
    )
    val step = DisconnectVoteFlow.step(
      matchFields(manualPause = manual),
      anchor,
      hearts("u2" to anchor - 90_000L),
      emptyMap(),
    ) as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.HELD, step.action)
    assertEquals(
      DisconnectVotePhase.HOLD.name,
      entryOf(step.marker, "p2")[DisconnectVoteState.PHASE_FIELD],
      "detected and queued — but no ballot opens over a Manual Pause vote",
    )
  }

  @Test
  fun aVoteKickHoldsTheDisconnectBallotQueued() {
    val step = DisconnectVoteFlow.step(
      matchFields(),
      anchor,
      hearts("u2" to anchor - 90_000L),
      emptyMap(),
      voteKickOpen = true,
    ) as DisconnectVoteFlow.Step.Applied
    assertEquals(DisconnectVoteFlow.Action.HELD, step.action)
    assertEquals(
      DisconnectVotePhase.HOLD.name,
      entryOf(step.marker, "p2")[DisconnectVoteState.PHASE_FIELD],
      "detected and queued — but no ballot opens over a Vote Kick vote",
    )
  }

  @Test
  fun aVoteKickRefusesTheDuringPauseReopen() {
    val fields = matchFields(vote = mapOf("p2" to grantedWait("p2")))
    val refused = DisconnectVoteFlow.revote(
      fields,
      "u1",
      anchor + 10_000L,
      voteKickOpen = true,
    ) as DisconnectVoteFlow.Revote.NoWrite
    assertEquals(DisconnectVoteFlow.Reason.BUSY, refused.reason)
  }

  @Test
  fun aReopenAfterThePauseExpiredIsRefused() {
    val endsAt = anchor + 90_000L
    val fields = matchFields(
      vote = mapOf("p2" to grantedWait("p2", endsAt = endsAt)),
    )
    val stillRunning = DisconnectVoteFlow.revote(fields, "u1", endsAt - 1L)
      as DisconnectVoteFlow.Revote.Reopened
    assertEquals(endsAt - 1L + 30_000L, stillRunning.deadlineMillis)

    val expired = DisconnectVoteFlow.revote(fields, "u1", endsAt)
      as DisconnectVoteFlow.Revote.NoWrite
    assertEquals(
      DisconnectVoteFlow.Reason.NO_BALLOT,
      expired.reason,
      "the resolver owns the repeat; a late press cannot re-pause the table",
    )
  }

  // ── who is asked ─────────────────────────────────────────────────────

  @Test
  fun theBallotAsksTheRemainingEligibleHumansOnly() {
    fun electorate(
      vote: Map<String, Any?>? = mapOf("p2" to held("p2")),
      botSeats: List<String> = emptyList(),
      removedUids: List<String> = emptyList(),
      timeoutRemovedUids: List<String> = emptyList(),
      inactiveTakeovers: Map<String, Any?> = emptyMap(),
    ): List<String> = DisconnectVoteFlow.electorateUids(
      matchFields(
        vote = vote,
        botSeats = botSeats,
        removedUids = removedUids,
        timeoutRemovedUids = timeoutRemovedUids,
        inactiveTakeovers = inactiveTakeovers,
      ),
      departedSeatId = "p2",
    )

    assertEquals(listOf("u1", "u3", "u4"), electorate())
    assertEquals(listOf("u1", "u4"), electorate(botSeats = listOf("p3")), "a kicked seat is bot-driven, not a voter")
    assertEquals(listOf("u1", "u3"), electorate(removedUids = listOf("u4")), "a kick-removed uid is gone")
    assertEquals(
      listOf("u1", "u4"),
      electorate(timeoutRemovedUids = listOf("u3")),
      "a timeout-removed uid is gone",
    )
    assertEquals(
      listOf("u1", "u4"),
      electorate(vote = mapOf("p2" to held("p2"), "p3" to held("p3"))),
      "a seat this flow already holds is not asked",
    )
    assertEquals(
      listOf("u1", "u3", "u4"),
      electorate(
        inactiveTakeovers = mapOf(
          "p3" to mapOf(
            "takenOverAtMillis" to 5_000L,
            "roundAtTakeover" to 1L,
            "trickAtTakeover" to 0L,
          ),
        ),
      ),
      "an RD19-borrowed seat is still its owner's and still answers",
    )
  }

  // ── casting ──────────────────────────────────────────────────────────

  @Test
  fun castingCountsOneAnswerPerHumanAndAnswersAlreadyAfterThat() {
    val fields = matchFields(vote = mapOf("p2" to openVote("p2", answered = 1)))

    val first = DisconnectVoteFlow.cast(
      fields, "u3", DisconnectVoteChoice.WAIT, anchor + 1_000L, hasExistingBallot = false,
    ) as DisconnectVoteFlow.Cast.Recorded
    assertEquals("p2", first.seatId)
    assertEquals(
      2,
      entryOf(first.marker, "p2")[DisconnectVoteState.ANSWERED_FIELD],
      "the public count is what the table already knows: n of 3",
    )

    val second = DisconnectVoteFlow.cast(
      fields, "u3", DisconnectVoteChoice.CONTINUE, anchor + 2_000L, hasExistingBallot = true,
    )
    assertEquals(DisconnectVoteFlow.Cast.AlreadyRecorded("p2"), second)
  }

  @Test
  fun castingRefusesEveryoneTheBallotDoesNotAsk() {
    val fields = matchFields(vote = mapOf("p2" to openVote("p2")))
    fun refusal(uid: String, at: Long = anchor + 1_000L): String? =
      (DisconnectVoteFlow.cast(fields, uid, DisconnectVoteChoice.WAIT, at, false)
        as DisconnectVoteFlow.Cast.NoWrite).reason

    assertEquals(DisconnectVoteFlow.Reason.NOT_ELIGIBLE, refusal("u2")) // the subject
    assertEquals(DisconnectVoteFlow.Reason.BALLOT_CLOSED, refusal("u1", anchor + 30_000L))
    assertEquals(
      DisconnectVoteFlow.Reason.NO_BALLOT,
      (DisconnectVoteFlow.cast(matchFields(), "u1", DisconnectVoteChoice.WAIT, anchor, false)
        as DisconnectVoteFlow.Cast.NoWrite).reason,
    )
    assertEquals(
      DisconnectVoteFlow.Reason.NOT_APPLICABLE,
      (DisconnectVoteFlow.cast(
        matchFields(mode = "RANKED", vote = mapOf("p2" to openVote("p2"))),
        "u1",
        DisconnectVoteChoice.WAIT,
        anchor,
        false,
      ) as DisconnectVoteFlow.Cast.NoWrite).reason,
    )

    val kicked = matchFields(
      vote = mapOf("p2" to openVote("p2")),
      botSeats = listOf("p4"),
    )
    assertEquals(
      DisconnectVoteFlow.Reason.NOT_ELIGIBLE,
      (DisconnectVoteFlow.cast(kicked, "u4", DisconnectVoteChoice.WAIT, anchor, false)
        as DisconnectVoteFlow.Cast.NoWrite).reason,
    )
  }

  // ── the reconnect ────────────────────────────────────────────────────

  @Test
  fun aReconnectReturnsTheSeatThroughEveryWaitingPhase() {
    for (phase in listOf(DisconnectVotePhase.HOLD, DisconnectVotePhase.VOTE, DisconnectVotePhase.WAIT)) {
      val fields = matchFields(
        vote = mapOf(
          "p2" to when (phase) {
            DisconnectVotePhase.HOLD -> held("p2")
            DisconnectVotePhase.VOTE -> openVote("p2")
            else -> grantedWait("p2")
          },
          "p1" to replacedEntry("p1"),
        ),
      )

      val restored = DisconnectVoteFlow.restore(fields, "u2") as DisconnectVoteFlow.Restore.Restored
      assertEquals("p2", restored.seatId)
      assertFalse("p2" in restored.marker, "the seat's own entry is gone")
      assertEquals(
        replacedEntry("p1"),
        restored.marker["p1"],
        "another seat's flow is carried over verbatim",
      )
      if (phase == DisconnectVotePhase.VOTE) {
        assertEquals(
          listOf("u3", "u4"),
          restored.ballotDeletes,
          "p1's own replaced flow is not asked either — the electorate is u3 and u4",
        )
      } else {
        assertTrue(restored.ballotDeletes.isEmpty(), "no ballots exist outside the vote phase")
      }
    }
  }

  @Test
  fun aReconnectAfterTheWaitingEndedIsRefusedAsReplaced() {
    val fields = matchFields(vote = mapOf("p2" to replacedEntry("p2")))
    assertEquals(DisconnectVoteFlow.Restore.Replaced("p2"), DisconnectVoteFlow.restore(fields, "u2"))

    assertEquals(
      DisconnectVoteFlow.Restore.NothingHeld,
      DisconnectVoteFlow.restore(fields, "u9"),
      "a caller who holds no seat has nothing to return",
    )
    assertEquals(
      DisconnectVoteFlow.Restore.NothingHeld,
      DisconnectVoteFlow.restore(matchFields(mode = "RANKED", vote = mapOf("p2" to held("p2"))), "u2"),
      "a Ranked document can never owe a seat return",
    )
  }

  // ── S7 (A7.3 / A8.2): the takeover-removed uid and the CANCELLED flow ──

  @Test
  fun aTakeoverRemovedUidIsNeverAskedAndNeverDetected() {
    // A uid the 7th takeover removed has ended its participation, exactly as
    // a kick-removed or timeout-removed one: never in an electorate, never a
    // detection candidate again.
    val asked = matchFields(vote = mapOf("p2" to held("p2")))
      .toMutableMap()
      .apply { put(TimeoutResolution.TAKEOVER_REMOVED_UIDS_FIELD, listOf("u3")) }
    assertEquals(
      listOf("u1", "u4"),
      DisconnectVoteFlow.electorateUids(asked, departedSeatId = "p2"),
      "a 7th-takeover-removed uid is gone from the electorate",
    )

    val detected = matchFields().toMutableMap()
      .apply { put(TimeoutResolution.TAKEOVER_REMOVED_UIDS_FIELD, listOf("u1")) }
    assertEquals(
      listOf("p2", "p3", "p4"),
      DisconnectVoteFlow.candidates(detected).map { it.seatId },
      "a takeover-removed seat is never re-detected",
    )
  }

  @Test
  fun aCancelledEntryRestoresNothingAndIsNeverResurrected() {
    val cancelled = mapOf(
      "p2" to DisconnectVoteState(
        seatId = "p2",
        phase = DisconnectVotePhase.CANCELLED,
        detectedAtMillis = anchor,
      ).toFields(),
    )

    assertEquals(
      DisconnectVoteFlow.Restore.NothingHeld,
      DisconnectVoteFlow.restore(matchFields(vote = cancelled), "u2"),
      "a cancelled ballot is a dead flow — no seat to return (A8.2 / Q36)",
    )
    // Nothing about a dead flow is ever due again: no deadline runs, the
    // entry keeps the seat out of re-detection, and the resolver's step
    // cannot move it back into any live phase.
    val step = DisconnectVoteFlow.step(
      matchFields(vote = cancelled),
      anchor + 1_000L,
      hearts(),
      emptyMap(),
    )
    assertTrue(step is DisconnectVoteFlow.Step.NoWrite, "a cancelled flow is never re-opened: $step")
  }

  // ── the resolver's one transaction ───────────────────────────────────

  /** The seam: reads and writes recorded, the doc swappable between passes. */
  private class FakeDb(
    private val doc: Map<String, Any?>?,
    private val inTxDoc: Map<String, Any?>? = null,
    private val hearts: Map<String, Long?> = emptyMap(),
    private val ballots: Map<String, Map<String, Any?>> = emptyMap(),
    private val voteKickOpen: Boolean = false,
  ) : DisconnectVoteDb {
    var written: Map<String, Any?>? = null
      private set
    val writtenBallots: MutableMap<String, Map<String, Any?>> = mutableMapOf()
    val deletedBallots: MutableList<String> = mutableListOf()
    var heartbeatReads = 0
      private set
    var transitions = 0
      private set

    override suspend fun readMatch(matchId: String): Map<String, Any?>? = doc

    override suspend fun <T> transact(block: suspend (DisconnectVoteDb.Tx) -> T): T {
      transitions++
      val txDoc = inTxDoc ?: doc
      return block(object : DisconnectVoteDb.Tx {
        override suspend fun readMatch(matchId: String): Map<String, Any?>? = txDoc
        override suspend fun readLastSeenMillis(uid: String): Long? {
          heartbeatReads++
          return hearts[uid]
        }

        override suspend fun readBallot(matchId: String, uid: String): Map<String, Any?>? = ballots[uid]
        override suspend fun readVoteKickOpen(matchId: String): Boolean = voteKickOpen
        override fun updateMatch(matchId: String, updates: Map<String, Any?>) {
          written = updates
        }

        override fun writeBallot(matchId: String, uid: String, fields: Map<String, Any?>) {
          writtenBallots[uid] = fields
        }

        override fun deleteBallot(matchId: String, uid: String) {
          deletedBallots += uid
        }
      })
    }
  }

  private fun fakeRequest(uid: String?, matchId: String = "m1", choice: String? = null): CallableRequest =
    object : CallableRequest {
      // The runtime delivers data as a PLAIN JS OBJECT, never a Kotlin map.
      override val data: Any? = json("matchId" to matchId, "choice" to (choice ?: ""))
      override val auth: AuthData? = uid?.let {
        object : AuthData {
          override val uid: String = it
          override val token: AuthToken? = null
        }
      }
      override val instanceIdToken: String? = null
      override val rawRequest: Any? = null
      override val app: Any? = null
    }

  private val clockAtAnchor = DecisionClock { anchor }

  @Test
  fun theResolverWritesOneMarkerAndTicksTheVersion() = runTest {
    val db = FakeDb(
      doc = matchFields(version = 7),
      hearts = hearts("u2" to anchor - 90_000L),
    )

    val response = resolveDisconnectOnce(db, fakeRequest("u3"), clockAtAnchor)

    assertEquals(true, response["changed"])
    assertEquals(DisconnectVoteFlow.Action.OPENED, response["action"])
    assertEquals("p2", response["seatId"])
    assertEquals(30_000L, response["retryAfterMillis"])

    val written = db.written!!
    assertEquals(
      setOf(
        DisconnectVoteState.VOTE_FIELD,
        DisconnectVoteState.EPISODES_FIELD,
        "version",
        "updatedAt",
      ),
      written.keys,
    )
    assertEquals(
      mapOf("p2" to 1),
      written[DisconnectVoteState.EPISODES_FIELD],
      "the detection's episode is persisted with the marker",
    )
    assertEquals(8, written["version"])
    val entry = entryOf(markerOf(written)!!, "p2")
    assertEquals(DisconnectVotePhase.VOTE.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertFalse(
      DisconnectVoteState.REPLACED_UIDS_FIELD in written,
      "no replacement happened, so the provenance list is untouched",
    )
    assertEquals(1, db.transitions, "one transaction, one write")
  }

  @Test
  fun theCloseRidesOneWriteWithItsBallots() = runTest {
    val closesAt = anchor + 30_000L
    val db = FakeDb(
      doc = matchFields(vote = mapOf("p2" to openVote("p2", closesAt = closesAt)), version = 3),
      hearts = hearts("u2" to anchor - 90_000L),
      ballots = mapOf(
        "u1" to ballot("p2", DisconnectVoteChoice.WAIT),
        "u3" to ballot("p2", DisconnectVoteChoice.WAIT),
        "u4" to ballot("p2", DisconnectVoteChoice.CONTINUE),
      ),
    )

    val response = resolveDisconnectOnce(db, fakeRequest("u2"), DecisionClock { closesAt })

    assertEquals(DisconnectVoteFlow.Action.WAITED, response["action"])
    val entry = entryOf(markerOf(db.written!!)!!, "p2")
    assertEquals(DisconnectVotePhase.WAIT.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(closesAt + 90_000L, entry[DisconnectVoteState.DEADLINE_FIELD])
    assertEquals(4, db.written!!["version"])
    assertEquals(
      listOf("u1", "u3", "u4"),
      db.deletedBallots,
      "every ballot ends with the vote that owned it",
    )

    // The second pass — the pause expired — REPEATS the ballot and writes
    // no replacement: the provenance list is untouched (2026-12-13).
    val ended = FakeDb(
      doc = matchFields(vote = mapOf("p2" to entry), replaced = listOf("u0")),
      hearts = hearts("u2" to anchor - 90_000L),
    )
    val repeated = resolveDisconnectOnce(
      ended,
      fakeRequest("u2"),
      DecisionClock { closesAt + 90_000L },
    )
    assertEquals(DisconnectVoteFlow.Action.REVOTED, repeated["action"])
    assertFalse(
      DisconnectVoteState.REPLACED_UIDS_FIELD in ended.written!!,
      "expiry never replaces — the list keeps only what it already held",
    )
    val repeatedEntry = entryOf(markerOf(ended.written!!)!!, "p2")
    assertEquals(DisconnectVotePhase.VOTE.name, repeatedEntry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(closesAt + 90_000L + 30_000L, repeatedEntry[DisconnectVoteState.DEADLINE_FIELD])
    assertTrue(ended.deletedBallots.isEmpty())
  }

  @Test
  fun aRankedPollCostsNoHeartbeatReadAndWritesNothing() = runTest {
    val db = FakeDb(
      doc = matchFields(mode = "RANKED"),
      hearts = hearts("u2" to anchor - 300_000L),
    )

    val response = resolveDisconnectOnce(db, fakeRequest("u3"), clockAtAnchor)

    assertEquals(false, response["changed"])
    assertEquals(DisconnectVoteFlow.Reason.NOT_APPLICABLE, response["reason"])
    assertNull(response["retryAfterMillis"])
    assertEquals(0, db.heartbeatReads)
    assertNull(db.written)
  }

  /**
   * The HttpsError code a call throws, sampled exactly like SettlementTest's
   * unauthenticated case: constructing the error is JS interop, so the code
   * rides on the thrown object rather than on an `assertFailsWith`.
   */
  private suspend fun thrownCode(block: suspend () -> Any?): String {
    try {
      block()
    } catch (e: Throwable) {
      return codeOf(e) ?: throw AssertionError("no code on $e")
    }
    throw AssertionError("expected HttpsError")
  }

  /** The core throws [AuthorityError] (a Kotlin class — its `code` is not a
   * plain JS property, so `.asDynamic().code` is undefined); the Firebase path
   * throws the external [HttpsError]. Read both, preferring the core type. */
  private fun codeOf(error: Throwable): String? =
    (error as? AuthorityError)?.code ?: (error.asDynamic().code as? String)

  @Test
  fun theOuterGatesHold() = runTest {
    val db = FakeDb(doc = matchFields())

    assertEquals(
      "invalid-argument",
      thrownCode { resolveDisconnectOnce(db, fakeRequest("u3", matchId = ""), clockAtAnchor) },
    )
    assertEquals(
      "not-found",
      thrownCode { resolveDisconnectOnce(FakeDb(doc = null), fakeRequest("u3"), clockAtAnchor) },
    )
    assertEquals(
      "permission-denied",
      thrownCode { resolveDisconnectOnce(db, fakeRequest("u9"), clockAtAnchor) },
    )
    assertEquals(
      "permission-denied",
      thrownCode { castDisconnectOnce(db, fakeRequest("u9", choice = "WAIT"), clockAtAnchor) },
    )
    assertEquals(
      "permission-denied",
      thrownCode { restoreDisconnectOnce(db, fakeRequest("u9")) },
    )
  }

  @Test
  fun aCastWritesTheBallotAndTheCountInOneTransaction() = runTest {
    val db = FakeDb(
      doc = matchFields(vote = mapOf("p2" to openVote("p2"))),
      hearts = hearts(),
    )

    val response = castDisconnectOnce(db, fakeRequest("u3", choice = "WAIT"), clockAtAnchor)

    assertEquals(true, response["recorded"])
    assertEquals("p2", response["seatId"])
    assertEquals(
      ballot("p2", DisconnectVoteChoice.WAIT, castAt = anchor),
      db.writtenBallots["u3"],
    )
    assertEquals(1, entryOf(markerOf(db.written!!)!!, "p2")[DisconnectVoteState.ANSWERED_FIELD])

    // A second attempt is `already` and writes nothing new.
    val again = FakeDb(
      doc = matchFields(vote = mapOf("p2" to openVote("p2", answered = 1))),
      hearts = hearts(),
      ballots = mapOf("u3" to ballot("p2", DisconnectVoteChoice.WAIT)),
    )
    val already = castDisconnectOnce(again, fakeRequest("u3", choice = "CONTINUE"), clockAtAnchor)
    assertEquals(true, already["recorded"])
    assertEquals(true, already["already"])
    assertNull(again.written)
  }

  @Test
  fun aRestoreEndsTheBallotsAndChargesNothing() = runTest {
    val db = FakeDb(
      doc = matchFields(vote = mapOf("p2" to openVote("p2")), version = 5),
      hearts = hearts(),
      ballots = mapOf(
        "u1" to ballot("p2", DisconnectVoteChoice.WAIT),
        "u3" to ballot("p2", DisconnectVoteChoice.WAIT),
      ),
    )

    val response = restoreDisconnectOnce(db, fakeRequest("u2"))

    assertEquals(true, response["restored"])
    assertEquals("p2", response["seatId"])
    assertEquals(emptyMap<String, Any?>(), markerOf(db.written!!))
    assertEquals(6, db.written!!["version"])
    assertFalse(
      DisconnectVoteState.REPLACED_UIDS_FIELD in db.written!!,
      "a borrowal is not a departure — no provenance, no charge",
    )
    assertEquals(listOf("u1", "u3", "u4"), db.deletedBallots)
  }

  @Test
  fun aRevoteReopensTheBallotInsideThePauseInOneWrite() = runTest {
    val db = FakeDb(
      doc = matchFields(vote = mapOf("p2" to grantedWait("p2")), version = 9),
      hearts = hearts("u2" to anchor - 90_000L),
    )

    val response = revoteDisconnectOnce(db, fakeRequest("u1"), DecisionClock { anchor + 10_000L })

    assertEquals(true, response["changed"])
    assertEquals(DisconnectVoteFlow.Action.REVOTED, response["action"])
    assertEquals("p2", response["seatId"])
    assertEquals(30_000L, response["retryAfterMillis"])
    assertEquals(10, db.written!!["version"])
    val entry = entryOf(markerOf(db.written!!)!!, "p2")
    assertEquals(DisconnectVotePhase.WAIT.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(anchor + 40_000L, entry[DisconnectVoteState.REVOTE_DEADLINE_FIELD])
    assertEquals(listOf("u1", "u3", "u4"), db.deletedBallots)
  }

  @Test
  fun aRevoteIsRefusedWhileAVoteKickIsOpenAndWritesNothing() = runTest {
    val db = FakeDb(
      doc = matchFields(vote = mapOf("p2" to grantedWait("p2")), version = 9),
      hearts = hearts("u2" to anchor - 90_000L),
      voteKickOpen = true,
    )

    val response = revoteDisconnectOnce(db, fakeRequest("u1"), DecisionClock { anchor + 10_000L })

    assertEquals(false, response["changed"])
    assertEquals(DisconnectVoteFlow.Reason.BUSY, response["reason"])
    assertNull(db.written)
    assertTrue(db.deletedBallots.isEmpty())
  }

  @Test
  fun aRevoteAfterThePauseExpiredWritesNothing() = runTest {
    val endsAt = anchor + 90_000L
    val db = FakeDb(
      doc = matchFields(vote = mapOf("p2" to grantedWait("p2", endsAt = endsAt)), version = 9),
      hearts = hearts("u2" to anchor - 90_000L),
    )

    val response = revoteDisconnectOnce(db, fakeRequest("u1"), DecisionClock { endsAt })

    assertEquals(false, response["changed"])
    assertEquals(DisconnectVoteFlow.Reason.NO_BALLOT, response["reason"])
    assertNull(db.written, "a stale reopen cannot extend the pause the table just left")
    assertTrue(db.deletedBallots.isEmpty())
  }

  @Test
  fun aVoteKickOpenLeavesTheResolverQueueClosedButRecordsTheDetection() = runTest {
    val db = FakeDb(
      doc = matchFields(version = 3),
      hearts = hearts("u2" to anchor - 90_000L),
      voteKickOpen = true,
    )

    val response = resolveDisconnectOnce(db, fakeRequest("u3"), clockAtAnchor)

    assertEquals(true, response["changed"])
    assertEquals(DisconnectVoteFlow.Action.HELD, response["action"])
    val entry = entryOf(markerOf(db.written!!)!!, "p2")
    assertEquals(DisconnectVotePhase.HOLD.name, entry[DisconnectVoteState.PHASE_FIELD])
    assertEquals(
      null,
      entry[DisconnectVoteState.DEADLINE_FIELD],
      "no ballot opens over a Vote Kick vote",
    )
    assertEquals(mapOf("p2" to 1), db.written!![DisconnectVoteState.EPISODES_FIELD])
  }

  // ── the pause the decision machine obeys ─────────────────────────────

  @Test
  fun thePacingReadsSeeEveryPhaseAndThePauseKnowsItsBound() {
    for (phase in DisconnectVotePhase.entries) {
      val fields = matchFields(
        vote = mapOf(
          "p2" to when (phase) {
            DisconnectVotePhase.HOLD -> held("p2")
            DisconnectVotePhase.VOTE -> openVote("p2")
            DisconnectVotePhase.WAIT -> grantedWait("p2", endsAt = anchor + 90_000L)
            DisconnectVotePhase.REPLACED -> replacedEntry("p2")
            // S7 / A8.2: the cancelled entry is a dead flow — its seat is
            // paced by the 7th takeover's own removal list, not by a marker
            // the ballot-cancellation was supposed to erase.
            DisconnectVotePhase.CANCELLED ->
              DisconnectVoteState(
                seatId = "p2",
                phase = phase,
                detectedAtMillis = anchor,
              ).toFields()
          },
        ),
      )
      if (phase == DisconnectVotePhase.CANCELLED) {
        assertEquals(
          emptySet<String>(),
          TimeoutResolution.disconnectHeldSeats(fields),
          "a cancelled entry holds nobody (A8.2): the removal list paces that seat",
        )
        assertNull(TimeoutResolution.disconnectPauseRemaining(fields, anchor))
        continue
      }
      assertEquals(
        setOf("p2"),
        TimeoutResolution.disconnectHeldSeats(fields),
        "every phase is a bot-held seat from the instant of detection",
      )
      if (phase == DisconnectVotePhase.WAIT) {
        assertEquals(90_000L, TimeoutResolution.disconnectPauseRemaining(fields, anchor))
        assertNull(
          TimeoutResolution.disconnectPauseRemaining(fields, anchor + 90_000L),
          "the pause is bounded: at its own end it stops stopping time",
        )
        assertNull(TimeoutResolution.disconnectPauseRemaining(fields, anchor + 95_000L))
      } else {
        assertNull(TimeoutResolution.disconnectPauseRemaining(fields, anchor))
      }
    }

    // The Manual Pause pause is read the same way (2026-12-13): a granted
    // WAIT stops time, a ballot does not, and RANKED never pauses.
    val manualWait = mapOf<String, Any?>(
      "phase" to "WAIT",
      "deadlineMillis" to anchor + 90_000L,
      "verdict" to "WAIT",
    )
    val manualFields = matchFields(manualPause = manualWait)
    assertEquals(90_000L, TimeoutResolution.manualPauseRemaining(manualFields, anchor))
    assertEquals(90_000L, TimeoutResolution.pauseRemaining(manualFields, anchor))
    assertNull(TimeoutResolution.pauseRemaining(manualFields, anchor + 90_000L))
    val manualBallot = mapOf<String, Any?>(
      "phase" to "VOTE",
      "deadlineMillis" to anchor + 30_000L,
    )
    assertNull(
      TimeoutResolution.manualPauseRemaining(matchFields(manualPause = manualBallot), anchor),
      "a Manual Pause ballot runs over a live table — only its WAIT pauses",
    )
    assertNull(
      TimeoutResolution.manualPauseRemaining(
        matchFields(mode = "RANKED", manualPause = manualWait), anchor,
      ),
      "RANKED never pauses (the mode gate)",
    )
  }

  /**
   * A dealt round-14 fast round, mid-estimate, waiting on p1 — the same
   * document the S61/S73 suites resolve, plus an optional S74 pause.
   */
  private fun pendingDoc(pause: Map<String, Any?>?): Map<String, Any?> = mutableMapOf<String, Any?>(
    "roomId" to "room-1",
    "players" to players,
    "status" to "starting",
    "currentRound" to 14,
    "maxRounds" to 18,
    "extendedRounds" to emptyList<Int>(),
    "dealer" to "u1",
    "turn" to null,
    "seats" to seats,
    "version" to 1,
    "biddingOpen" to true,
    "bids" to linkedMapOf<String, Int?>("p1" to null, "p2" to null, "p3" to null, "p4" to null),
    "lastBidSeat" to null,
    "cardLog" to emptyList<Map<String, Any?>>(),
    "lastCardSeat" to null,
    "cardPhase" to null,
    "biddingLog" to emptyList<Map<String, Any?>>(),
    "gameState" to mapOf("initialized" to true, "dealtRound" to 14),
    "gameType" to "FULL",
    "scoringMode" to "NORMAL",
    "mode" to "UNRANKED",
    "botTier" to "MEDIUM",
    "botPersonality" to "BALANCED",
    "decisionTimerSeconds" to 15,
    "updatedAt" to anchor,
    "botSeats" to emptyList<String>(),
    "timeoutRemovedUids" to emptyList<String>(),
  ).apply {
    if (pause != null) put(DisconnectVoteState.VOTE_FIELD, mapOf("p2" to pause))
  }

  /**
   * The decision machine's seam. Since S7 (A7.3) the pause no longer stops the
   * resolver before its TRANSACTION — the 7th-takeover terminal condition must
   * be evaluated from the committed document plus the private inactivity doc
   * read under the same lock — but it still stops the DECISION machine: no
   * hand is ever read, no move is ever resolved, and until the terminal
   * condition actually holds the pause writes nothing (the two tests below
   * pin the only runtime-reachable state, where the condition is false).
   */
  private class PausedTimeoutDb(private val doc: Map<String, Any?>) : TimeoutDb {
    var written: Map<String, Any?>? = null
      private set
    var writtenInactivity = 0
      private set
    var inactivityReads = 0
      private set

    override suspend fun readMatch(matchId: String): Map<String, Any?>? = doc

    override suspend fun readHands(
      matchId: String,
      round: Int,
      seats: List<String>,
    ): Map<String, List<Card>> =
      error("a granted pause must stop the resolver before any hand is read")

    override suspend fun <T> transact(block: suspend (TimeoutDb.TimeoutTx) -> T): T =
      block(object : TimeoutDb.TimeoutTx {
        override suspend fun readMatch(matchId: String): Map<String, Any?>? = doc
        override fun updateMatch(matchId: String, updates: Map<String, Any?>) {
          written = updates
        }
        override suspend fun readTimeoutCount(matchId: String, uid: String): Any? = null
        override suspend fun timeoutCountExists(matchId: String, uid: String): Boolean = false
        override fun writeTimeoutCount(matchId: String, uid: String, count: Int) = Unit
        override suspend fun readInactivity(matchId: String, uid: String): Map<String, Any?>? {
          inactivityReads++
          return null
        }
        override fun writeInactivity(matchId: String, uid: String, fields: Map<String, Any?>) {
          writtenInactivity++
        }
      })
  }

  @Test
  fun aGrantedPauseStopsTheDecisionMachineBeforeItsHands() = runTest {
    // The pending estimate (20 s bid window) is LONG expired at this clock —
    // and the pause still owns the table: the resolver answers with the
    // pause's own remaining millis, reads no hands, resolves no decision, and
    // writes nothing (the S7 read-only evaluation happens inside the
    // transaction and finds nothing to remove).
    val doc = pendingDoc(pause = grantedWait("p2", endsAt = anchor + 60_000L))
    val db = PausedTimeoutDb(doc)

    val response = resolveTimeoutOnce(db, "u3", json("matchId" to "m1"), DecisionClock { anchor + 20_000L })

    assertEquals(TimeoutResolution.Reason.NOT_YET_EXPIRED, response["reason"])
    assertEquals(
      40_000L,
      response["retryAfterMillis"],
      "the number is the pause's, and it is the server's",
    )
    assertEquals(
      0,
      db.writtenInactivity,
      "the pause resolved no decision for any seat",
    )
    assertNull(db.written, "the pause wrote nothing")
    assertEquals(1, db.inactivityReads, "the S7 read-only look ran once")
  }

  @Test
  fun aWaitBorrowedSeatStillResolvesNothingInThePausedTable() = runTest {
    // The pause gates the WHOLE table, not just the seat it is about: the
    // pending decision belongs to p1 while p2's grant runs.
    val doc = pendingDoc(pause = grantedWait("p2", endsAt = anchor + 20_000L))
    val db = PausedTimeoutDb(doc)

    val response = resolveTimeoutOnce(db, "u1", json("matchId" to "m1"), DecisionClock { anchor + 19_000L })

    assertEquals(TimeoutResolution.Reason.NOT_YET_EXPIRED, response["reason"])
    assertEquals(1_000L, response["retryAfterMillis"])
    assertNull(db.written, "the pause resolved nothing and wrote nothing")
    assertEquals(0, db.writtenInactivity)
  }

  @Test
  fun anEndedGrantStopsStoppingTheTable() {
    val doc = pendingDoc(pause = grantedWait("p2", endsAt = anchor))
    assertNull(
      TimeoutResolution.disconnectPauseRemaining(doc, anchor),
      "the bound is the bound: at its end the pause is over even before the marker flips",
    )
  }
}
