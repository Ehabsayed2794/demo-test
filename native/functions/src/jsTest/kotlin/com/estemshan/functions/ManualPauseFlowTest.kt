package com.estemshan.functions

import com.estemshan.engine.DisconnectVoteChoice
import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.DisconnectVoteState
import com.estemshan.engine.DisconnectVoteStatus
import com.estemshan.engine.ManualPausePhase
import com.estemshan.engine.ManualPauseState
import kotlinx.coroutines.test.runTest
import kotlin.js.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Manual Pause vote (owner ruling 2026-12-13) — the flow end to end at the
 * decision layer: who is asked, the open/reopen refusals (one vote at a
 * time), the cast, the close at the ruled instants, the pause expiry
 * repeating the ballot, and the one-transaction writes. The clock is
 * injected; every window is arithmetic on [anchor].
 */
class ManualPauseFlowTest {

  private val seats: Map<String, String> =
    linkedMapOf("p1" to "u1", "p2" to "u2", "p3" to "u3", "p4" to "u4")
  private val players = listOf("u1", "u2", "u3", "u4")
  private val anchor = 1_000_000L

  private fun manualFields(
    phase: ManualPausePhase,
    deadline: Long = anchor + 30_000L,
    answered: Int = 0,
    verdict: DisconnectVoteStatus? = null,
    revoteDeadline: Long? = null,
  ): Map<String, Any?> = ManualPauseState(
    phase = phase,
    deadlineMillis = deadline,
    answeredCount = answered,
    verdict = verdict,
    revoteDeadlineMillis = revoteDeadline,
  ).toFields()

  private fun ballotState(): Map<String, Any?> = manualFields(ManualPausePhase.VOTE)

  private fun waitState(
    endsAt: Long = anchor + 120_000L,
    revoteDeadline: Long? = null,
  ): Map<String, Any?> = manualFields(
    ManualPausePhase.WAIT,
    deadline = endsAt,
    answered = 2,
    verdict = DisconnectVoteStatus.WAIT,
    revoteDeadline = revoteDeadline,
  )

  private fun disconnectVote(
    phase: DisconnectVotePhase,
    seat: String,
  ): Map<String, Any?> = DisconnectVoteState(
    seatId = seat,
    phase = phase,
    detectedAtMillis = anchor,
    deadlineMillis = if (phase == DisconnectVotePhase.HOLD) null else anchor + 30_000L,
    verdict = if (phase == DisconnectVotePhase.WAIT) DisconnectVoteStatus.WAIT else null,
  ).toFields()

  private fun matchFields(
    mode: String = "UNRANKED",
    manual: Map<String, Any?>? = null,
    disconnect: Map<String, Any?>? = null,
    botSeats: List<String> = emptyList(),
    removedUids: List<String> = emptyList(),
    leftUids: List<String> = emptyList(),
    version: Any? = 7,
  ): Map<String, Any?> = mutableMapOf<String, Any?>(
    "players" to players,
    "status" to "starting",
    "seats" to seats,
    "mode" to mode,
    "version" to version,
    "updatedAt" to anchor,
    "botSeats" to botSeats,
    "removedUids" to removedUids,
    "timeoutRemovedUids" to emptyList<String>(),
    "leftUids" to leftUids,
    "inactiveTakeovers" to emptyMap<String, Any?>(),
  ).apply {
    if (manual != null) put(ManualPauseState.FIELD, manual)
    if (disconnect != null) put(DisconnectVoteState.VOTE_FIELD, disconnect)
  }

  @Suppress("UNCHECKED_CAST")
  private fun markerOf(written: Map<String, Any?>?): Map<String, Any?>? =
    written?.get(ManualPauseState.FIELD) as? Map<String, Any?>

  // ── who is asked ─────────────────────────────────────────────────────

  @Test
  fun theBallotAsksEveryEligibleHumanOnly() {
    assertEquals(listOf("u1", "u2", "u3", "u4"), ManualPauseFlow.electorateUids(matchFields()))
    assertEquals(
      listOf("u1", "u2", "u4"),
      ManualPauseFlow.electorateUids(matchFields(botSeats = listOf("p3"))),
      "a permanent bot seat holds no ballot",
    )
    assertEquals(
      listOf("u1", "u4"),
      ManualPauseFlow.electorateUids(
        matchFields(botSeats = listOf("p3"), removedUids = listOf("u2")),
      ),
    )
    assertEquals(
      listOf("u1", "u2", "u3"),
      ManualPauseFlow.electorateUids(matchFields(leftUids = listOf("u4"))),
      "an explicit leaver is gone",
    )
    assertEquals(
      listOf("u1", "u3", "u4"),
      ManualPauseFlow.electorateUids(
        matchFields(disconnect = mapOf("p2" to disconnectVote(DisconnectVotePhase.HOLD, "p2"))),
      ),
      "a disconnect-held seat is not asked (its owner is gone or borrowed)",
    )
  }

  // ── opening ──────────────────────────────────────────────────────────

  @Test
  fun openingCreatesTheBallotAndASecondOpenConverges() {
    val opened = ManualPauseFlow.open(matchFields(), "u1", anchor) as ManualPauseFlow.Open.Opened
    assertEquals(ManualPauseFlow.Action.OPENED, opened.action)
    assertEquals(anchor + 30_000L, opened.deadlineMillis)
    assertEquals("VOTE", opened.marker[ManualPauseState.PHASE_FIELD])
    assertEquals(anchor + 30_000L, opened.marker[ManualPauseState.DEADLINE_FIELD])

    val again = ManualPauseFlow.open(
      matchFields(manual = ballotState()), "u2", anchor + 1_000L,
    )
    assertEquals(ManualPauseFlow.Open.AlreadyOpen, again)
  }

  @Test
  fun openingIsRefusedWhileAnotherVoteHoldsTheTable() {
    fun refusal(
      fields: Map<String, Any?>,
      restart: Boolean = false,
      kick: Boolean = false,
    ): String =
      (ManualPauseFlow.open(fields, "u1", anchor, restart, kick) as ManualPauseFlow.Open.NoWrite).reason

    assertEquals(ManualPauseFlow.Reason.BUSY, refusal(matchFields(), restart = true))
    assertEquals(ManualPauseFlow.Reason.BUSY, refusal(matchFields(), kick = true))
    assertEquals(
      ManualPauseFlow.Reason.BUSY,
      refusal(matchFields(disconnect = mapOf("p2" to disconnectVote(DisconnectVotePhase.VOTE, "p2")))),
      "a live disconnect ballot holds the table",
    )
    assertEquals(
      ManualPauseFlow.Reason.BUSY,
      refusal(matchFields(disconnect = mapOf("p2" to disconnectVote(DisconnectVotePhase.WAIT, "p2")))),
      "a granted disconnect pause holds the table",
    )
    assertEquals(
      ManualPauseFlow.Reason.NOT_ELIGIBLE,
      (ManualPauseFlow.open(matchFields(botSeats = listOf("p1")), "u1", anchor)
        as ManualPauseFlow.Open.NoWrite).reason,
      "a bot-driven seat cannot open the vote",
    )
  }

  @Test
  fun rankedNeverAsks() {
    val ranked = matchFields(mode = "RANKED")
    assertEquals(
      ManualPauseFlow.Reason.NOT_APPLICABLE,
      (ManualPauseFlow.open(ranked, "u1", anchor) as ManualPauseFlow.Open.NoWrite).reason,
    )
    val step = ManualPauseFlow.step(ranked, anchor, emptyMap()) as ManualPauseFlow.Step.NoWrite
    assertEquals(ManualPauseFlow.Reason.NOT_APPLICABLE, step.reason)
    assertNull(step.retryAfterMillis, "not applicable is terminal — no poll interval")
  }

  // ── casting ──────────────────────────────────────────────────────────

  @Test
  fun castingCountsOncePerHuman() {
    val fields = matchFields(manual = ballotState())
    val first = ManualPauseFlow.cast(
      fields, "u3", DisconnectVoteChoice.WAIT, anchor + 1_000L, hasExistingBallot = false,
    ) as ManualPauseFlow.Cast.Recorded
    assertEquals(
      1,
      first.marker[ManualPauseState.ANSWERED_FIELD],
    )
    assertEquals(
      ManualPauseFlow.Cast.AlreadyRecorded,
      ManualPauseFlow.cast(fields, "u3", DisconnectVoteChoice.CONTINUE, anchor + 2_000L, true),
    )
    assertEquals(
      ManualPauseFlow.Reason.BALLOT_CLOSED,
      (ManualPauseFlow.cast(fields, "u1", DisconnectVoteChoice.WAIT, anchor + 30_000L, false)
        as ManualPauseFlow.Cast.NoWrite).reason,
    )
    assertEquals(
      ManualPauseFlow.Reason.NO_BALLOT,
      (ManualPauseFlow.cast(matchFields(), "u1", DisconnectVoteChoice.WAIT, anchor, false)
        as ManualPauseFlow.Cast.NoWrite).reason,
    )
  }

  // ── the close ────────────────────────────────────────────────────────

  @Test
  fun aWaitWinGrantsThePauseFromTheBallotsOwnClose() {
    val closesAt = anchor + 30_000L
    val fields = matchFields(manual = ballotState())
    val step = ManualPauseFlow.step(
      fields,
      closesAt,
      mapOf("u1" to DisconnectVoteChoice.WAIT, "u3" to DisconnectVoteChoice.WAIT),
    ) as ManualPauseFlow.Step.Applied

    assertEquals(ManualPauseFlow.Action.WAITED, step.action)
    assertFalse(step.clearMarker)
    val marker = step.marker!!
    assertEquals("WAIT", marker[ManualPauseState.PHASE_FIELD])
    assertEquals(closesAt + 90_000L, marker[ManualPauseState.DEADLINE_FIELD])
    assertEquals(90_000L, step.retryAfterMillis)
    assertEquals(listOf("u1", "u2", "u3", "u4"), step.ballotDeletes)
  }

  @Test
  fun aContinueWinClearsTheMarkerAndPlaySimplyContinues() {
    val closesAt = anchor + 30_000L
    for (choices in listOf(
      mapOf("u1" to DisconnectVoteChoice.CONTINUE, "u3" to DisconnectVoteChoice.CONTINUE),
      mapOf("u1" to DisconnectVoteChoice.WAIT),
      emptyMap<String, DisconnectVoteChoice>(),
    )) {
      val step = ManualPauseFlow.step(
        matchFields(manual = ballotState()), closesAt, choices,
      ) as ManualPauseFlow.Step.Applied
      assertEquals(ManualPauseFlow.Action.CONTINUED, step.action)
      assertTrue(step.clearMarker, "no pause survives a non-WAIT close")
      assertNull(step.marker)
    }
  }

  @Test
  fun aTwoTwoSplitIsNoAgreementAndClears() {
    val step = ManualPauseFlow.step(
      matchFields(manual = ballotState()),
      anchor + 30_000L,
      mapOf(
        "u1" to DisconnectVoteChoice.WAIT,
        "u2" to DisconnectVoteChoice.CONTINUE,
        "u3" to DisconnectVoteChoice.WAIT,
        "u4" to DisconnectVoteChoice.CONTINUE,
      ),
    ) as ManualPauseFlow.Step.Applied
    assertEquals(ManualPauseFlow.Action.CONTINUED, step.action)
    assertTrue(step.clearMarker)
  }

  @Test
  fun anElapsedPauseRepeatsTheBallot() {
    val endsAt = anchor + 120_000L
    val step = ManualPauseFlow.step(
      matchFields(manual = waitState(endsAt = endsAt)),
      endsAt,
      emptyMap(),
    ) as ManualPauseFlow.Step.Applied
    assertEquals(ManualPauseFlow.Action.REVOTED, step.action)
    val marker = step.marker!!
    assertEquals("VOTE", marker[ManualPauseState.PHASE_FIELD])
    assertEquals(endsAt + 30_000L, marker[ManualPauseState.DEADLINE_FIELD])
    assertEquals(30_000L, step.retryAfterMillis)
  }

  @Test
  fun reopeningDuringThePauseKeepsThePauseAndRunsABallotInsideIt() {
    val fields = matchFields(manual = waitState())
    val reopened = ManualPauseFlow.open(fields, "u2", anchor + 10_000L)
      as ManualPauseFlow.Open.Opened
    assertEquals(ManualPauseFlow.Action.REVOTED, reopened.action)
    assertEquals(anchor + 40_000L, reopened.deadlineMillis)
    assertEquals("WAIT", reopened.marker[ManualPauseState.PHASE_FIELD], "the pause itself stands")
    assertEquals(anchor + 120_000L, reopened.marker[ManualPauseState.DEADLINE_FIELD])
    assertEquals(anchor + 40_000L, reopened.marker[ManualPauseState.REVOTE_DEADLINE_FIELD])

    // A CONTINUE win inside the pause clears everything and resumes play.
    val resumed = ManualPauseFlow.step(
      matchFields(manual = reopened.marker),
      anchor + 40_000L,
      mapOf("u1" to DisconnectVoteChoice.CONTINUE, "u3" to DisconnectVoteChoice.CONTINUE),
    ) as ManualPauseFlow.Step.Applied
    assertEquals(ManualPauseFlow.Action.CONTINUED, resumed.action)
    assertTrue(resumed.clearMarker)
  }

  @Test
  fun aReopenAfterThePauseExpiredIsRefused() {
    val endsAt = anchor + 120_000L
    val fields = matchFields(manual = waitState(endsAt = endsAt))
    val stillRunning = ManualPauseFlow.open(fields, "u2", endsAt - 1L)
      as ManualPauseFlow.Open.Opened
    assertEquals(endsAt - 1L + 30_000L, stillRunning.deadlineMillis)

    val expired = ManualPauseFlow.open(fields, "u2", endsAt)
      as ManualPauseFlow.Open.NoWrite
    assertEquals(
      ManualPauseFlow.Reason.NO_BALLOT,
      expired.reason,
      "the resolver owns the repeat; a late press cannot re-pause the table",
    )
  }

  // ── the solo electorate: no ballot at all (owner ruling 2026-12-14) ──

  private val soloBotSeats = listOf("p2", "p3", "p4")

  @Test
  fun aSoloHumanPausesDirectlyWithoutABallot() {
    val opened = ManualPauseFlow.open(
      matchFields(botSeats = soloBotSeats), "u1", anchor,
    ) as ManualPauseFlow.Open.Opened
    assertEquals(ManualPauseFlow.Action.WAITED, opened.action)
    assertEquals("WAIT", opened.marker[ManualPauseState.PHASE_FIELD])
    assertEquals(anchor + 90_000L, opened.marker[ManualPauseState.DEADLINE_FIELD])
    assertEquals("WAIT", opened.marker[ManualPauseState.VERDICT_FIELD])
    assertEquals(1, opened.marker[ManualPauseState.ANSWERED_FIELD])
    assertEquals(anchor + 90_000L, opened.deadlineMillis)

    val endsAt = anchor + 90_000L
    val during = ManualPauseFlow.open(
      matchFields(manual = waitState(endsAt = endsAt), botSeats = soloBotSeats),
      "u1", anchor + 10_000L,
    )
    assertEquals(ManualPauseFlow.Open.AlreadyOpen, during)

    val afterExpiry = ManualPauseFlow.open(
      matchFields(manual = waitState(endsAt = endsAt), botSeats = soloBotSeats),
      "u1", endsAt,
    ) as ManualPauseFlow.Open.Opened
    assertEquals(ManualPauseFlow.Action.WAITED, afterExpiry.action)
    assertEquals(endsAt + 90_000L, afterExpiry.marker[ManualPauseState.DEADLINE_FIELD])
  }

  @Test
  fun aSoloChoiceAppliesImmediatelyWithoutABallot() {
    val solo = matchFields(botSeats = soloBotSeats)
    val paused = ManualPauseFlow.cast(
      solo, "u1", DisconnectVoteChoice.WAIT, anchor, hasExistingBallot = false,
    ) as ManualPauseFlow.Cast.Paused
    assertEquals(anchor + 90_000L, paused.marker[ManualPauseState.DEADLINE_FIELD])

    val resumed = ManualPauseFlow.cast(
      matchFields(manual = waitState(), botSeats = soloBotSeats),
      "u1", DisconnectVoteChoice.CONTINUE, anchor + 10_000L, hasExistingBallot = false,
    ) as ManualPauseFlow.Cast.Resumed
    assertEquals(anchor + 10_000L, resumed.castAtMillis)

    val wrongSeat = ManualPauseFlow.cast(
      solo, "u2", DisconnectVoteChoice.WAIT, anchor, hasExistingBallot = false,
    ) as ManualPauseFlow.Cast.NoWrite
    assertEquals(ManualPauseFlow.Reason.NOT_ELIGIBLE, wrongSeat.reason)

    val resumeNothing = ManualPauseFlow.cast(
      solo, "u1", DisconnectVoteChoice.CONTINUE, anchor, hasExistingBallot = false,
    ) as ManualPauseFlow.Cast.NoWrite
    assertEquals(ManualPauseFlow.Reason.NO_BALLOT, resumeNothing.reason)
  }

  @Test
  fun aSoloExpiredPauseResumesInsteadOfRepeatingTheBallot() {
    val endsAt = anchor + 120_000L
    val step = ManualPauseFlow.step(
      matchFields(manual = waitState(endsAt = endsAt), botSeats = soloBotSeats),
      endsAt,
      emptyMap(),
    ) as ManualPauseFlow.Step.Applied
    assertEquals(ManualPauseFlow.Action.CONTINUED, step.action)
    assertTrue(step.clearMarker)
    assertNull(step.marker)
  }

  // ── the one-transaction writes ───────────────────────────────────────

  private class FakeDb(
    private val doc: Map<String, Any?>?,
    private val ballots: Map<String, Map<String, Any?>> = emptyMap(),
    private val restartOpen: Boolean = false,
    private val voteKickOpen: Boolean = false,
  ) : ManualPauseDb {
    var written: Map<String, Any?>? = null
      private set
    val writtenBallots: MutableMap<String, Map<String, Any?>> = mutableMapOf()
    val deletedBallots: MutableList<String> = mutableListOf()

    override suspend fun readMatch(matchId: String): Map<String, Any?>? = doc

    override suspend fun <T> transact(block: suspend (ManualPauseDb.Tx) -> T): T =
      block(object : ManualPauseDb.Tx {
        override suspend fun readMatch(matchId: String): Map<String, Any?>? = doc
        override suspend fun readBallot(matchId: String, uid: String): Map<String, Any?>? = ballots[uid]
        override suspend fun readRestartVoteOpen(matchId: String, nowMillis: Long): Boolean = restartOpen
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

  private fun fakeRequest(uid: String?, matchId: String = "m1", choice: String? = null): CallableRequest =
    object : CallableRequest {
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
  fun openWritesTheMarkerInOneTransaction() = runTest {
    val db = FakeDb(doc = matchFields(version = 4))

    val response = openManualPauseOnce(db, fakeRequest("u1"), clockAtAnchor)

    assertEquals(true, response["opened"])
    assertEquals(ManualPauseFlow.Action.OPENED, response["action"])
    assertEquals(30_000L, response["retryAfterMillis"])
    assertEquals(5, db.written!!["version"])
    assertEquals("VOTE", markerOf(db.written)!![ManualPauseState.PHASE_FIELD])
    assertEquals(listOf("u1", "u2", "u3", "u4"), db.deletedBallots, "stale ballots clear at the open")

    val busy = FakeDb(doc = matchFields(version = 4), restartOpen = true)
    val refused = openManualPauseOnce(busy, fakeRequest("u1"), clockAtAnchor)
    assertEquals(false, refused["opened"])
    assertEquals(ManualPauseFlow.Reason.BUSY, refused["reason"])
    assertNull(busy.written)
  }

  @Test
  fun aReopenAfterThePauseExpiredWritesNothing() = runTest {
    val endsAt = anchor + 120_000L
    val db = FakeDb(doc = matchFields(manual = waitState(endsAt = endsAt), version = 4))

    val response = openManualPauseOnce(db, fakeRequest("u1"), DecisionClock { endsAt })

    assertEquals(false, response["opened"])
    assertEquals(ManualPauseFlow.Reason.NO_BALLOT, response["reason"])
    assertNull(db.written, "a stale reopen cannot extend the pause the table just left")
    assertTrue(db.deletedBallots.isEmpty())
  }

  @Test
  fun aSoloOpenWritesADirectPauseInOneTransaction() = runTest {
    val db = FakeDb(doc = matchFields(botSeats = soloBotSeats, version = 4))

    val response = openManualPauseOnce(db, fakeRequest("u1"), clockAtAnchor)

    assertEquals(true, response["opened"])
    assertEquals(ManualPauseFlow.Action.WAITED, response["action"])
    assertEquals(90_000L, response["retryAfterMillis"])
    assertEquals(5, db.written!!["version"])
    assertEquals("WAIT", markerOf(db.written)!![ManualPauseState.PHASE_FIELD])
    assertEquals(anchor + 90_000L, markerOf(db.written)!![ManualPauseState.DEADLINE_FIELD])
    assertEquals(listOf("u1"), db.deletedBallots)
    assertTrue(db.writtenBallots.isEmpty(), "no ballot document exists in the solo electorate")
  }

  @Test
  fun aSoloChoiceAppliesInOneTransactionWithoutABallotDocument() = runTest {
    val pauser = FakeDb(doc = matchFields(botSeats = soloBotSeats, version = 2))
    val paused = castManualPauseOnce(pauser, fakeRequest("u1", choice = "WAIT"), clockAtAnchor)
    assertEquals(true, paused["recorded"])
    assertEquals(ManualPauseFlow.Action.WAITED, paused["action"])
    assertEquals(anchor + 90_000L, markerOf(pauser.written)!![ManualPauseState.DEADLINE_FIELD])
    assertTrue(pauser.writtenBallots.isEmpty(), "a direct pause writes no ballot")
    assertEquals(listOf("u1"), pauser.deletedBallots)

    val resumer = FakeDb(
      doc = matchFields(manual = waitState(), botSeats = soloBotSeats, version = 2),
    )
    val resumed = castManualPauseOnce(
      resumer, fakeRequest("u1", choice = "CONTINUE"), DecisionClock { anchor + 10_000L },
    )
    assertEquals(true, resumed["recorded"])
    assertEquals(ManualPauseFlow.Action.CONTINUED, resumed["action"])
    assertTrue(resumer.written!!.containsKey(ManualPauseState.FIELD), "the marker is deleted")
    assertNull(
      resumer.written!![ManualPauseState.FIELD] as? Map<*, *>,
      "a solo resume deletes the field (FieldValue.delete), never an empty marker",
    )
    assertTrue(resumer.writtenBallots.isEmpty(), "a direct resume writes no ballot")
    assertEquals(listOf("u1"), resumer.deletedBallots)
  }

  @Test
  fun castWritesTheBallotAndTheCountTogether() = runTest {
    val db = FakeDb(doc = matchFields(manual = ballotState()))

    val response = castManualPauseOnce(db, fakeRequest("u3", choice = "WAIT"), clockAtAnchor)

    assertEquals(true, response["recorded"])
    assertEquals(
      ManualPauseState.ballotFields(DisconnectVoteChoice.WAIT, anchor),
      db.writtenBallots["u3"],
    )
    assertEquals(1, markerOf(db.written)!![ManualPauseState.ANSWERED_FIELD])

    val again = FakeDb(
      doc = matchFields(manual = manualFields(ManualPausePhase.VOTE, answered = 1)),
      ballots = mapOf("u3" to ManualPauseState.ballotFields(DisconnectVoteChoice.WAIT, anchor)),
    )
    val already = castManualPauseOnce(again, fakeRequest("u3", choice = "CONTINUE"), clockAtAnchor)
    assertEquals(true, already["recorded"])
    assertEquals(true, already["already"])
    assertNull(again.written)
  }

  @Test
  fun resolveGrantsThePauseAndClearsOnContinue() = runTest {
    val closesAt = anchor + 30_000L
    val ballots = mapOf(
      "u1" to ManualPauseState.ballotFields(DisconnectVoteChoice.WAIT, anchor),
      "u2" to ManualPauseState.ballotFields(DisconnectVoteChoice.WAIT, anchor),
    )
    val db = FakeDb(doc = matchFields(manual = ballotState(), version = 2), ballots = ballots)
    val granted = resolveManualPauseOnce(db, fakeRequest("u4"), DecisionClock { closesAt })
    assertEquals(true, granted["changed"])
    assertEquals(ManualPauseFlow.Action.WAITED, granted["action"])
    assertEquals(closesAt + 90_000L, markerOf(db.written)!![ManualPauseState.DEADLINE_FIELD])
    assertEquals(3, db.written!!["version"])

    val clearer = FakeDb(
      doc = matchFields(manual = ballotState(), version = 2),
      ballots = mapOf(
        "u1" to ManualPauseState.ballotFields(DisconnectVoteChoice.CONTINUE, anchor),
        "u2" to ManualPauseState.ballotFields(DisconnectVoteChoice.CONTINUE, anchor),
      ),
    )
    val cleared = resolveManualPauseOnce(clearer, fakeRequest("u4"), DecisionClock { closesAt })
    assertEquals(ManualPauseFlow.Action.CONTINUED, cleared["action"])
    assertTrue(clearer.written!!.containsKey(ManualPauseState.FIELD), "the marker is deleted")
    assertNull(
      clearer.written!![ManualPauseState.FIELD] as? Map<*, *>,
      "a continue close deletes the field (FieldValue.delete), never an empty marker",
    )
  }
}
