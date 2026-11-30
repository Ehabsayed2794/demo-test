package com.estemshan.services

import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.Reasons
import com.estemshan.services.model.ServiceException
import com.estemshan.services.model.VoteKickDoc
import com.estemshan.services.session.AuthPort
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** Read-only access to the current Vote Kick document for one match. */
interface VoteKickReadPort {
  suspend fun listenVoteKick(
    matchId: String,
    onUpdate: (VoteKickDoc?) -> Unit,
    onError: (ServiceException) -> Unit,
  ): () -> Unit
}

class VoteKickReadService internal constructor(
  private val auth: AuthPort,
  private val store: VoteKickReadStore,
) : VoteKickReadPort {

  override suspend fun listenVoteKick(
    matchId: String,
    onUpdate: (VoteKickDoc?) -> Unit,
    onError: (ServiceException) -> Unit,
  ): () -> Unit {
    require(matchId.isNotEmpty()) { "listenVoteKick: matchId is required." }
    val callingUid = auth.currentUid()
      ?: throw ServiceException(Reasons.UNAUTHENTICATED, "listenVoteKick: no signed-in user.")
    val match = try {
      store.loadMatch(matchId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      throw e.toServiceException()
    }
    readAccessError(match, matchId, callingUid)?.let { throw it }

    val lock = Any()
    var stopped = false
    var matchObserved = false
    var cancelMatch: (() -> Unit)? = null
    var cancelVote: (() -> Unit)? = null

    fun stop(error: ServiceException? = null) {
      val cancellations = synchronized(lock) {
        if (stopped) return
        stopped = true
        listOfNotNull(cancelMatch, cancelVote).also {
          cancelMatch = null
          cancelVote = null
        }
      }
      cancellations.forEach { it() }
      if (error != null) onError(error)
    }

    val matchRegistration = try {
      store.listenMatch(
        matchId = matchId,
        onUpdate = { currentMatch ->
          val denial = readAccessError(currentMatch, matchId, callingUid)
          if (denial != null) {
            stop(denial)
            return@listenMatch
          }
          val startVoteListener = synchronized(lock) {
            if (stopped || matchObserved) false else {
              matchObserved = true
              true
            }
          }
          if (!startVoteListener) return@listenMatch

          val voteRegistration = try {
            store.listenVoteKick(
              matchId = matchId,
              onUpdate = { vote ->
                synchronized(lock) {
                  if (!stopped) onUpdate(vote)
                }
              },
              onError = { stop(it) },
            )
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            stop(e.toServiceException())
            return@listenMatch
          }
          synchronized(lock) {
            if (stopped) voteRegistration() else cancelVote = voteRegistration
          }
        },
        onError = { stop(it) },
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      throw e.toServiceException()
    }
    synchronized(lock) {
      if (stopped) matchRegistration() else cancelMatch = matchRegistration
    }

    return { stop() }
  }

  private fun readAccessError(match: MatchDoc?, matchId: String, callingUid: String): ServiceException? =
    when {
      match == null -> ServiceException(
        Reasons.MATCH_NOT_FOUND,
        "listenVoteKick: match '$matchId' was not found.",
      )
      !match.isPlayer(callingUid) -> ServiceException(
        Reasons.PERMISSION_DENIED,
        "listenVoteKick: you are not a player in this match.",
      )
      match.isRemoved(callingUid) -> ServiceException(
        Reasons.REMOVED_FROM_MATCH,
        "listenVoteKick: you were removed from this match and cannot observe votes.",
      )
      else -> null
    }

  companion object {
    fun firestore(db: FirebaseFirestore, auth: AuthPort): VoteKickReadPort =
      VoteKickReadService(auth, FirestoreVoteKickReadStore(db))
  }
}

internal interface VoteKickReadStore {
  suspend fun loadMatch(matchId: String): MatchDoc?

  fun listenMatch(
    matchId: String,
    onUpdate: (MatchDoc?) -> Unit,
    onError: (ServiceException) -> Unit,
  ): () -> Unit

  fun listenVoteKick(
    matchId: String,
    onUpdate: (VoteKickDoc?) -> Unit,
    onError: (ServiceException) -> Unit,
  ): () -> Unit
}

private class FirestoreVoteKickReadStore(
  private val db: FirebaseFirestore,
) : VoteKickReadStore {

  private val matches get() = db.collection("matches")

  private fun voteRef(matchId: String) =
    matches.document(matchId).collection("voteKick").document(VoteKickDoc.CURRENT_DOC_ID)

  override suspend fun loadMatch(matchId: String): MatchDoc? {
    val snapshot = matches.document(matchId).get().await()
    return snapshot.takeIf { it.exists() }?.data?.let { MatchDoc.fromFields(it) }
  }

  override fun listenMatch(
    matchId: String,
    onUpdate: (MatchDoc?) -> Unit,
    onError: (ServiceException) -> Unit,
  ): () -> Unit {
    val registration = matches.document(matchId).addSnapshotListener { snapshot, error ->
      if (error != null) {
        onError(error.toServiceException())
        return@addSnapshotListener
      }
      onUpdate(snapshot?.takeIf { it.exists() }?.data?.let { MatchDoc.fromFields(it) })
    }
    return { registration.remove() }
  }

  override fun listenVoteKick(
    matchId: String,
    onUpdate: (VoteKickDoc?) -> Unit,
    onError: (ServiceException) -> Unit,
  ): () -> Unit {
    val registration = voteRef(matchId).addSnapshotListener { snapshot, error ->
      if (error != null) {
        onError(error.toServiceException())
        return@addSnapshotListener
      }
      onUpdate(snapshot?.takeIf { it.exists() }?.data?.let { VoteKickDoc.fromFields(it) })
    }
    return { registration.remove() }
  }
}
