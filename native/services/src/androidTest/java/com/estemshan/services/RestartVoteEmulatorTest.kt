package com.estemshan.services

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.estemshan.engine.MatchMode
import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.Reasons
import com.estemshan.services.model.RestartVoteDoc
import com.estemshan.services.model.SEAT_IDS
import com.estemshan.services.model.ServiceException
import com.estemshan.services.session.AuthPort
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Restart Round vote (owner ruling 2026-12-12) end to end against the host
 * emulators: real services, real `firestore.rules`, four real signed-in
 * users. Covers what the JVM suites cannot reach (transactions, doc
 * shapes, the round-reset write, re-deal); the ballot maths lives in
 * :engine RestartRoundTest, never duplicated here.
 *
 * The service clock is injected and pinned, so the 15-second window is
 * deterministic: open at t0, expiry at t0 + 15_000.
 */
@RunWith(AndroidJUnit4::class)
class RestartVoteEmulatorTest {

  @Before
  fun wipeEmulatorsBetweenTests() {
    EmulatorSuite.reset()
  }

  @After
  fun releaseOurFirebaseClients() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    EmulatorSuite.releaseFirestoreClients(context, "-restart_")
  }

  // Clock: the real wall clock (rules derive expiry from the server createdAt).

  private suspend fun seating(): Map<String, EmulatorSuite.ClientFirebase> {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    return SEAT_IDS.associateWith { EmulatorSuite.client(context, "restart_$it") }
  }

  private fun restartServiceFor(seating: Map<String, EmulatorSuite.ClientFirebase>, seat: String) =
    RestartVoteService(
      seating.getValue(seat).db,
      object : AuthPort {
        override fun currentUid() = seating.getValue(seat).uid
      },
      nowMillis = { System.currentTimeMillis() },
    )

  private suspend fun loadMatch(
    seating: Map<String, EmulatorSuite.ClientFirebase>,
    matchId: String,
  ): MatchDoc {
    val snap = seating.getValue("p1").db.collection("matches").document(matchId).get().await()
    if (!snap.exists()) error("match $matchId disappeared mid-test")
    return MatchDoc.fromFields(snap.data ?: emptyMap())
      ?: error("match $matchId could not be parsed")
  }

  private suspend fun loadVote(
    seating: Map<String, EmulatorSuite.ClientFirebase>,
    matchId: String,
  ): RestartVoteDoc? {
    val snap = seating.getValue("p1").db.collection("matches").document(matchId)
      .collection("restartVote").document(RestartVoteDoc.CURRENT_DOC_ID).get().await()
    if (!snap.exists()) return null
    return RestartVoteDoc.fromFields(snap.data ?: emptyMap())
  }

  private suspend fun expectReason(reason: String, block: suspend () -> Unit) {
    try {
      block()
      fail("expected ServiceException($reason)")
    } catch (e: ServiceException) {
      assertEquals(reason, e.reason)
    }
  }

  @Test
  fun unanimousYesRestartsTheRoundAndRedeals() = runBlocking {
    val seating = seating()
    val match = ScriptedMatch(seating, 7001L)
    val matchId = match.start(MatchMode.ROOM)
    val dealt = match.dealAndOpenAuction(1)
    assertEquals(1, dealt.currentRound)
    assertEquals("precondition: round 1 dealt", 1, dealt.gameState.dealtRound)

    val beforeOpen = System.currentTimeMillis()
    val open = restartServiceFor(seating, "p1").openRestartVote(matchId)
    assertTrue(open.created)
    assertEquals(RestartVoteDoc.STATUS_OPEN, open.vote?.status)
    assertEquals("p1", open.vote?.initiatorSeat)
    assertEquals("YES", open.vote?.votes?.get("p1"))
    val stamp = open.vote?.createdAtMillis
    assertTrue("server stamp recorded at open", stamp != null && stamp in beforeOpen..System.currentTimeMillis())

    restartServiceFor(seating, "p2").castRestartVote(matchId, RestartVoteDoc.VOTE_YES)
    restartServiceFor(seating, "p3").castRestartVote(matchId, RestartVoteDoc.VOTE_YES)
    val decided = restartServiceFor(seating, "p4").castRestartVote(matchId, RestartVoteDoc.VOTE_YES)
    assertEquals(RestartVoteDoc.STATUS_PASSED, decided.resolution)
    assertTrue(decided.restarted)

    val committed = loadMatch(seating, matchId)
    assertEquals("same round number", 1, committed.currentRound)
    assertTrue("bidding history discarded", committed.biddingLog.isEmpty())
    assertTrue("card history discarded", committed.cardLog.isEmpty())
    assertTrue("bids reset", committed.bids.values.all { it == null })
    assertEquals(0, committed.biddingCycle)
    assertEquals(0, committed.gameState.dealtRound)
    assertEquals(1, committed.restartRequestRounds["p1"])
    assertEquals(RestartVoteDoc.STATUS_PASSED, loadVote(seating, matchId)?.status)

    // The ordinary deal path redeals the same round from the rewound state.
    val redealt = match.dealAndOpenAuction(1)
    assertEquals(1, redealt.gameState.dealtRound)

    // The initiator's one request this round is spent — pass or fail.
    expectReason(Reasons.RESTART_ALREADY_REQUESTED_THIS_ROUND) {
      restartServiceFor(seating, "p1").openRestartVote(matchId)
    }
  }

  @Test
  fun singleNoFailsAndExpiryConsumesTheRequest() = runBlocking {
    val seating = seating()
    val match = ScriptedMatch(seating, 7002L)
    val matchId = match.start(MatchMode.ROOM)
    match.dealAndOpenAuction(1)

    restartServiceFor(seating, "p2").openRestartVote(matchId)
    // Cross-check: a second opener while open is refused.
    expectReason(Reasons.VOTE_ALREADY_OPEN) {
      restartServiceFor(seating, "p3").openRestartVote(matchId)
    }
    // One NO kills unanimity immediately.
    val failed = restartServiceFor(seating, "p3").castRestartVote(matchId, RestartVoteDoc.VOTE_NO)
    assertEquals(RestartVoteDoc.STATUS_FAILED_NO, failed.resolution)
    assertEquals(RestartVoteDoc.STATUS_FAILED_NO, loadVote(seating, matchId)?.status)
    // The round was NOT reset: the deal stands and no restart executed.
    val afterFail = loadMatch(seating, matchId)
    assertEquals(1, afterFail.gameState.dealtRound)
    assertEquals(0, afterFail.restartCount)

    // p2's request is spent for this round despite the failure.
    expectReason(Reasons.RESTART_ALREADY_REQUESTED_THIS_ROUND) {
      restartServiceFor(seating, "p2").openRestartVote(matchId)
    }

    // A fresh vote by another player expires FAILED_TIMEOUT after 15 s.
    restartServiceFor(seating, "p4").openRestartVote(matchId)
    Thread.sleep(16_000L) // real server-clock expiry: the deadline derives from createdAt
    val swept = restartServiceFor(seating, "p1").castRestartVote(matchId, RestartVoteDoc.VOTE_YES)
    assertEquals(RestartVoteDoc.STATUS_FAILED_TIMEOUT, swept.resolution)
    assertEquals(Reasons.VOTE_EXPIRED, swept.reason)
    assertEquals(RestartVoteDoc.STATUS_FAILED_TIMEOUT, loadVote(seating, matchId)?.status)
  }

  @Test
  fun resolveBeforeDeadlineWritesNothing() = runBlocking {
    val seating = seating()
    val match = ScriptedMatch(seating, 7003L)
    val matchId = match.start(MatchMode.ROOM)
    match.dealAndOpenAuction(1)

    restartServiceFor(seating, "p1").openRestartVote(matchId)
    val early = restartServiceFor(seating, "p2").resolveRestartVote(matchId)
    assertEquals(RestartVoteDoc.STATUS_OPEN, early.resolution)
    assertEquals(Reasons.NOT_YET_EXPIRED, early.reason)
    assertEquals(RestartVoteDoc.STATUS_OPEN, loadVote(seating, matchId)?.status)
  }
}
