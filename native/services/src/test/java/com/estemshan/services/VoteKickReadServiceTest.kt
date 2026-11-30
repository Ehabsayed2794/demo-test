package com.estemshan.services

import com.estemshan.services.model.GameState
import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.Reasons
import com.estemshan.services.model.ServiceException
import com.estemshan.services.model.VoteKickDoc
import com.estemshan.services.session.AuthPort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VoteKickReadServiceTest {

  @Test
  fun absentVoteEmitsNullThenOpenVoteExposesLiveTallyAndVotedSeats() = runBlocking {
    val store = InMemoryVoteKickReadStore(match)
    val updates = mutableListOf<VoteKickDoc?>()
    val errors = mutableListOf<ServiceException>()
    val unsubscribe = service(store).listenVoteKick("m1", updates::add, errors::add)
    try {
      assertEquals(listOf<VoteKickDoc?>(null), updates)

      val open = vote()
      store.emit(open)

      assertEquals(listOf<VoteKickDoc?>(null, open), updates)
      assertEquals("p4", updates.last()!!.targetSeat)
      assertEquals(setOf("p1", "p2", "p3"), updates.last()!!.votes.keys)
      assertEquals(setOf("p1", "p2"), updates.last()!!.votedSeats())
      assertEquals(1, updates.last()!!.yesCount())
      assertEquals(1, updates.last()!!.noCount())
      assertTrue(errors.isEmpty())
    } finally {
      unsubscribe()
    }
    assertEquals(0, store.activeListenerCount())
  }

  @Test
  fun terminalVotesAreDeliveredWithoutFiltering() = runBlocking {
    for (status in listOf(
      VoteKickDoc.STATUS_PASSED,
      VoteKickDoc.STATUS_FAILED_NO,
      VoteKickDoc.STATUS_FAILED_TIMEOUT,
    )) {
      val store = InMemoryVoteKickReadStore(match).apply { this.vote = vote(status) }
      val updates = mutableListOf<VoteKickDoc?>()
      val unsubscribe = service(store).listenVoteKick("m1", updates::add) { fail(it.message) }
      try {
        assertEquals(listOf(store.vote), updates)
        assertTrue(updates.single()!!.isTerminal())
      } finally {
        unsubscribe()
      }
      assertEquals(0, store.activeListenerCount())
    }
  }

  @Test
  fun openVoteFollowedByCompletionSweepIsObserved() = runBlocking {
    val store = InMemoryVoteKickReadStore(match).apply { this.vote = vote() }
    val updates = mutableListOf<VoteKickDoc?>()
    val unsubscribe = service(store).listenVoteKick("m1", updates::add) { fail(it.message) }
    try {
      store.completeMatchAndSweepOpenVote()

      assertEquals(
        listOf(VoteKickDoc.STATUS_OPEN, VoteKickDoc.STATUS_FAILED_TIMEOUT),
        updates.map { it?.status },
      )
      assertEquals(3, updates.first()!!.version)
      assertEquals(4, updates.last()!!.version)
      assertEquals(updates.first()!!.votes, updates.last()!!.votes)
    } finally {
      unsubscribe()
    }
    assertEquals(0, store.activeListenerCount())
  }

  @Test
  fun nonPlayerIsRefusedWithPermissionDeniedBeforeListening() = runBlocking {
    val store = InMemoryVoteKickReadStore(match).apply {
      match = match!!.copy(players = listOf("u2", "u3", "u4"))
    }

    expectReason(Reasons.PERMISSION_DENIED) {
      service(store).listenVoteKick("m1", {}) { fail(it.message) }
    }
    assertEquals(0, store.matchListenCalls)
    assertEquals(0, store.listenCalls)
  }

  @Test
  fun removedCallerIsRefusedForEveryRemovalProvenance() = runBlocking {
    val removals = listOf(
      match.copy(removedUids = listOf("u1")),
      match.copy(timeoutRemovedUids = listOf("u1")),
      match.copy(takeoverRemovedUids = listOf("u1")),
    )
    for (removedMatch in removals) {
      val store = InMemoryVoteKickReadStore(match).apply { match = removedMatch }

      expectReason(Reasons.REMOVED_FROM_MATCH) {
        service(store).listenVoteKick("m1", {}) { fail(it.message) }
      }
      assertEquals(0, store.matchListenCalls)
      assertEquals(0, store.listenCalls)
    }
  }

  @Test
  fun removalAfterSubscriptionStopsVoteUpdatesAndReportsRemoval() = runBlocking {
    val open = vote()
    val store = InMemoryVoteKickReadStore(match).apply { this.vote = open }
    val updates = mutableListOf<VoteKickDoc?>()
    val errors = mutableListOf<ServiceException>()
    val unsubscribe = service(store).listenVoteKick("m1", updates::add, errors::add)

    store.emitMatch(store.match!!.copy(takeoverRemovedUids = listOf("u1")))
    store.emit(vote(VoteKickDoc.STATUS_PASSED))
    unsubscribe()

    assertEquals(listOf(open), updates)
    assertEquals(listOf(Reasons.REMOVED_FROM_MATCH), errors.map { it.reason })
    assertEquals(2, store.cancelCalls)
    assertEquals(0, store.activeListenerCount())
  }

  @Test
  fun unauthenticatedCallerIsRefusedBeforeReadingMatch() = runBlocking {
    val store = InMemoryVoteKickReadStore(match)

    expectReason(Reasons.UNAUTHENTICATED) {
      service(store, uid = null).listenVoteKick("m1", {}) { fail(it.message) }
    }
    assertEquals(0, store.loadCalls)
    assertEquals(0, store.matchListenCalls)
    assertEquals(0, store.listenCalls)
  }

  @Test
  fun missingMatchIsRefusedBeforeListening() = runBlocking {
    val store = InMemoryVoteKickReadStore(match).apply { match = null }

    expectReason(Reasons.MATCH_NOT_FOUND) {
      service(store).listenVoteKick("m1", {}) { fail(it.message) }
    }
    assertEquals(0, store.matchListenCalls)
    assertEquals(0, store.listenCalls)
  }

  @Test
  fun unsubscribeStopsUpdatesAndCancelsRegistrationExactlyOnce() = runBlocking {
    val open = vote()
    val store = InMemoryVoteKickReadStore(match).apply { this.vote = open }
    val updates = mutableListOf<VoteKickDoc?>()
    val unsubscribe = service(store).listenVoteKick("m1", updates::add) { fail(it.message) }
    assertEquals(2, store.activeListenerCount())

    unsubscribe()
    unsubscribe()
    store.emit(vote(VoteKickDoc.STATUS_PASSED))

    assertEquals(listOf(open), updates)
    assertEquals(2, store.cancelCalls)
    assertEquals(0, store.activeListenerCount())
  }

  @Test
  fun listenerFailureIsDeliveredAsServiceExceptionAndCanBeUnsubscribed() = runBlocking {
    val store = InMemoryVoteKickReadStore(match)
    val errors = mutableListOf<ServiceException>()
    val unsubscribe = service(store).listenVoteKick("m1", {}) { errors.add(it) }
    val denial = ServiceException(Reasons.PERMISSION_DENIED, "listen denied")

    store.fail(denial)
    unsubscribe()

    assertEquals(listOf(denial), errors)
    assertEquals(0, store.activeListenerCount())
  }

  @Test
  fun matchReadTransportFailureBecomesUnavailable() = runBlocking {
    val store = InMemoryVoteKickReadStore(match).apply {
      loadFailure = IllegalStateException("offline")
    }

    expectReason(Reasons.UNAVAILABLE) {
      service(store).listenVoteKick("m1", {}) { fail(it.message) }
    }
    assertEquals(0, store.matchListenCalls)
    assertEquals(0, store.listenCalls)
  }

  private fun service(store: InMemoryVoteKickReadStore, uid: String? = "u1") =
    VoteKickReadService(object : AuthPort {
      override fun currentUid(): String? = uid
    }, store)

  private suspend fun expectReason(reason: String, block: suspend () -> Unit) {
    try {
      block()
      fail("expected ServiceException($reason)")
    } catch (e: ServiceException) {
      assertEquals(reason, e.reason)
    }
  }

  private fun vote(status: String = VoteKickDoc.STATUS_OPEN) = VoteKickDoc(
    matchId = "m1",
    targetSeat = "p4",
    initiatorSeat = "p1",
    reason = "griefing",
    votes = linkedMapOf("p1" to "YES", "p2" to "NO", "p3" to null),
    status = status,
    roundOpened = 8,
    version = 3,
  )

  private val match = MatchDoc(
    roomId = "room",
    players = listOf("u1", "u2", "u3", "u4"),
    status = MatchDoc.STATUS_STARTING,
    currentRound = 8,
    maxRounds = 18,
    extendedRounds = emptyList(),
    dealer = "u1",
    turn = null,
    seats = mapOf("p1" to "u1", "p2" to "u2", "p3" to "u3", "p4" to "u4"),
    version = 1,
    biddingOpen = false,
    bids = emptyMap(),
    lastBidSeat = null,
    cardLog = emptyList(),
    lastCardSeat = null,
    cardPhase = null,
    biddingLog = emptyList(),
    gameState = GameState.NOT_DEALT,
  )

  private class InMemoryVoteKickReadStore(initialMatch: MatchDoc?) : VoteKickReadStore {
    var match: MatchDoc? = initialMatch
    var vote: VoteKickDoc? = null
    var loadFailure: Throwable? = null
    var loadCalls = 0
    var matchListenCalls = 0
    var listenCalls = 0
    var cancelCalls = 0
    private val matchRegistrations = mutableListOf<MatchRegistration>()
    private val voteRegistrations = mutableListOf<Registration>()

    override suspend fun loadMatch(matchId: String): MatchDoc? {
      loadCalls++
      loadFailure?.let { throw it }
      return match
    }

    override fun listenMatch(
      matchId: String,
      onUpdate: (MatchDoc?) -> Unit,
      onError: (ServiceException) -> Unit,
    ): () -> Unit {
      matchListenCalls++
      val registration = MatchRegistration(onUpdate, onError)
      matchRegistrations.add(registration)
      onUpdate(match)
      return {
        cancelCalls++
        matchRegistrations.remove(registration)
      }
    }

    override fun listenVoteKick(
      matchId: String,
      onUpdate: (VoteKickDoc?) -> Unit,
      onError: (ServiceException) -> Unit,
    ): () -> Unit {
      listenCalls++
      val registration = Registration(onUpdate, onError)
      voteRegistrations.add(registration)
      onUpdate(vote)
      return {
        cancelCalls++
        voteRegistrations.remove(registration)
      }
    }

    fun emitMatch(next: MatchDoc?) {
      match = next
      matchRegistrations.toList().forEach { it.onUpdate(next) }
    }

    fun emit(next: VoteKickDoc?) {
      vote = next
      voteRegistrations.toList().forEach { it.onUpdate(next) }
    }

    fun fail(error: ServiceException) {
      voteRegistrations.toList().forEach { it.onError(error) }
    }

    fun completeMatchAndSweepOpenVote() {
      emitMatch(match!!.copy(status = MatchDoc.STATUS_COMPLETE))
      emit(vote!!.copy(
        status = VoteKickDoc.STATUS_FAILED_TIMEOUT,
        version = vote!!.version + 1,
      ))
    }

    fun activeListenerCount(): Int = matchRegistrations.size + voteRegistrations.size

    private class MatchRegistration(
      val onUpdate: (MatchDoc?) -> Unit,
      val onError: (ServiceException) -> Unit,
    )

    private class Registration(
      val onUpdate: (VoteKickDoc?) -> Unit,
      val onError: (ServiceException) -> Unit,
    )
  }
}
