package com.estemshan.services.model

import com.estemshan.engine.RestartChoice

/**
 * Restart Round vote (owner ruling 2026-12-12) document model.
 *
 * One vote at a time per match at `matches/{matchId}/restartVote/current`
 * (the Vote Kick single-doc pattern): the initiator's ballot is YES from
 * the open, bot-held seats hold no slot, the 15-second deadline is stored
 * on the document at open (`deadlineMillis`, computed from the opening
 * call's clock — the settlement paths re-derive expiry from it, never from
 * a second client clock), and terminal statuses are immutable. A PASSED
 * record is the match's authority for the round reset RestartVoteService
 * executed in the same transaction; nothing here fabricates scores.
 */
data class RestartVoteDoc(
  val matchId: String,
  val initiatorSeat: String,
  val votes: Map<String, String?>,
  val status: String,
  val roundOpened: Int,
  val deadlineMillis: Long,
  val version: Int,
) {

  /** Seats that have cast (non-null slots only). */
  fun votedSeats(): Set<String> = votes.filterValues { it != null }.keys

  fun yesCount(): Int = votes.count { it.value == VOTE_YES }

  fun noCount(): Int = votes.count { it.value == VOTE_NO }

  fun isTerminal(): Boolean = status != STATUS_OPEN

  fun toFields(): Map<String, Any?> = mapOf(
    "matchId" to matchId,
    "initiatorSeat" to initiatorSeat,
    "votes" to votes.toMap(),
    "status" to status,
    "roundOpened" to roundOpened,
    "deadlineMillis" to deadlineMillis,
    "version" to version,
  )

  companion object {
    const val STATUS_OPEN = "OPEN"
    const val STATUS_PASSED = "PASSED"
    const val STATUS_FAILED_NO = "FAILED_NO"
    const val STATUS_FAILED_TIMEOUT = "FAILED_TIMEOUT"

    const val VOTE_YES = "YES"
    const val VOTE_NO = "NO"

    /** The single vote slot per match (one open vote at a time). */
    const val CURRENT_DOC_ID = "current"

    fun choiceOf(value: String?): RestartChoice? = when (value) {
      VOTE_YES -> RestartChoice.YES
      VOTE_NO -> RestartChoice.NO
      else -> null
    }

    fun choiceName(choice: RestartChoice): String = when (choice) {
      RestartChoice.YES -> VOTE_YES
      RestartChoice.NO -> VOTE_NO
    }

    @Suppress("UNCHECKED_CAST")
    fun fromFields(fields: Map<String, Any?>): RestartVoteDoc? {
      val matchId = fields["matchId"] as? String ?: return null
      val initiatorSeat = fields["initiatorSeat"] as? String ?: return null
      val votes = (fields["votes"] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
        val key = k as? String ?: return@mapNotNull null
        key to (v as? String)
      }?.toMap() ?: return null
      val status = fields["status"] as? String ?: STATUS_OPEN
      if (status != STATUS_OPEN && status != STATUS_PASSED &&
        status != STATUS_FAILED_NO && status != STATUS_FAILED_TIMEOUT
      ) {
        return null
      }
      val roundOpened = (fields["roundOpened"] as? Long)?.toInt() ?: return null
      val deadlineMillis = fields["deadlineMillis"] as? Long ?: return null
      val version = (fields["version"] as? Long)?.toInt() ?: 0
      return RestartVoteDoc(
        matchId = matchId,
        initiatorSeat = initiatorSeat,
        votes = votes,
        status = status,
        roundOpened = roundOpened,
        deadlineMillis = deadlineMillis,
        version = version,
      )
    }
  }
}

/** openRestartVote result — created converges, refusals throw. */
data class RestartVoteOpenResult(
  val created: Boolean,
  val matchId: String,
  val vote: RestartVoteDoc?,
  /** True when the opening write itself settled PASSED (solo-human electorate). */
  val restarted: Boolean = false,
)

/**
 * castRestartVote / resolveRestartVote result. [resolution] is the vote's
 * status after this write (possibly still OPEN); the tally pair is what the
 * future UI binds: live YES count over the current eligible electorate
 * (unanimity — every eligible ballot must be YES).
 */
data class RestartVoteCastResult(
  val matchId: String,
  val vote: RestartVoteDoc,
  val resolution: String,
  val yesCount: Int,
  val eligibleCount: Int,
  /** Convergent-read reason (ALREADY_VOTED / VOTE_CLOSED / VOTE_EXPIRED / NOT_YET_EXPIRED), null on a live cast. */
  val reason: String? = null,
  /** True when this write executed the round restart (PASSED). */
  val restarted: Boolean = false,
)
