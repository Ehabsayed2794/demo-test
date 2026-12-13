package com.estemshan.engine

import kotlin.math.floor

/**
 * Manual Pause vote (owner ruling 2026-12-13; design-ahead — no manual
 * pause trigger existed in shipped code, only the disconnect vote's WAIT
 * outcome): any seated human may open a pause vote over the live table;
 * a winning WAIT pauses the match for the same bounded 90 seconds as the
 * disconnect flow, the wait/continue vote repeats when the pause expires,
 * and a Continue-with-bot vote during the pause resumes immediately with
 * the configured bot chosen at Create Game.
 *
 * Pure shape + decision only, exactly like [DisconnectVoteState]: the
 * persisted marker lives on the match document (`manualPause`), ballots
 * are private documents keyed by voter (`manualPauseBallots/{uid}`), and
 * the resolver step that drives the lifecycle lives with its owner in
 * `:functions`. Windows reuse [DisconnectVote]'s constants (30 s ballot,
 * 90 s pause) so the two flows can never drift apart on duration.
 *
 * Majority (owner ruling: the disconnect-vote rule, generalized to a
 * four-human electorate): WAIT wins with at least two WAIT ballots AND
 * more WAIT than CONTINUE ballots; CONTINUE wins symmetrically; anything
 * else at close is NO_AGREEMENT and play simply continues unpaused.
 */
object ManualPauseVote {

  /** The ballot window and pause bound are the disconnect flow's own constants. */
  const val voteWindowSec: Int = DisconnectVote.voteWindowSec
  const val waitWindowSec: Int = DisconnectVote.waitWindowSec

  /** Settled outcome of one closed manual-pause ballot. */
  fun decide(ballots: List<DisconnectVoteChoice>): DisconnectVoteStatus {
    val wait = ballots.count { it == DisconnectVoteChoice.WAIT }
    val cont = ballots.count { it == DisconnectVoteChoice.CONTINUE }
    return when {
      wait >= 2 && wait > cont -> DisconnectVoteStatus.WAIT
      cont >= 2 && cont > wait -> DisconnectVoteStatus.CONTINUE
      else -> DisconnectVoteStatus.NO_AGREEMENT
    }
  }
}

/** The phases of the one manual-pause entry, in lifecycle order. */
enum class ManualPausePhase { VOTE, WAIT }

/**
 * The persisted manual-pause state: one entry on the match document
 * (`manualPause`), mirroring [DisconnectVoteState]'s discipline — fail-
 * closed parsing (a contradictory entry reads as "no pause", never a
 * half-applied one), the phase's single server-clock bound, and the
 * closed ballot's verdict kept while the pause runs.
 */
data class ManualPauseState(
  val phase: ManualPausePhase,
  /** Server-clock millis: the ballot's close while [ManualPausePhase.VOTE],
   *  the pause's end while [ManualPausePhase.WAIT]. */
  val deadlineMillis: Long,
  /** Ballots recorded so far while the ballot is open; the public "n of N". */
  val answeredCount: Int = 0,
  /** The closed ballot's verdict; present from the close on, WAIT while paused. */
  val verdict: DisconnectVoteStatus? = null,
  /**
   * While the pause runs, the close of a reopened ballot pressed during the
   * pause (continue playing): the pause stays in force until this ballot
   * settles. Present only in [ManualPausePhase.WAIT].
   */
  val revoteDeadlineMillis: Long? = null,
) {

  fun toFields(): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
    put(PHASE_FIELD, phase.name)
    put(DEADLINE_FIELD, deadlineMillis)
    if (answeredCount != 0) put(ANSWERED_FIELD, answeredCount)
    if (verdict != null) put(VERDICT_FIELD, verdict.name)
    if (revoteDeadlineMillis != null) put(REVOTE_DEADLINE_FIELD, revoteDeadlineMillis)
  }

  companion object {

    /** `matches/{matchId}.manualPause` — the one public marker field. */
    const val FIELD: String = "manualPause"

    /** `matches/{matchId}/manualPauseBallots/{uid}` — private ballots, keyed by voter. */
    const val BALLOT_COLLECTION: String = "manualPauseBallots"

    /** The ballot seat sentinel: a manual pause has no departed seat. */
    const val BALLOT_SEAT: String = "__manual_pause"

    const val PHASE_FIELD: String = "phase"
    const val DEADLINE_FIELD: String = "deadlineMillis"
    const val REVOTE_DEADLINE_FIELD: String = "revoteDeadlineMillis"
    const val ANSWERED_FIELD: String = "answeredCount"
    const val VERDICT_FIELD: String = "verdict"

    /** The ballot document's fields — the disconnect ballot's own names. */
    const val BALLOT_SEAT_FIELD: String = "seatId"
    const val BALLOT_CHOICE_FIELD: String = "choice"
    const val BALLOT_CAST_AT_FIELD: String = "castAtMillis"

    /** One ballot document's payload (the sentinel seat: no departed seat). */
    fun ballotFields(
      choice: DisconnectVoteChoice,
      castAtMillis: Long,
    ): Map<String, Any?> = linkedMapOf(
      BALLOT_SEAT_FIELD to BALLOT_SEAT,
      BALLOT_CHOICE_FIELD to choice.name,
      BALLOT_CAST_AT_FIELD to castAtMillis,
    )

    /** One trusted entry, or null when absent OR untrustworthy (fail-closed). */
    fun parse(raw: Any?): ManualPauseState? {
      val entry = raw as? Map<*, *> ?: return null
      val phaseName = entry[PHASE_FIELD] as? String ?: return null
      val phase = ManualPausePhase.entries.firstOrNull { it.name == phaseName } ?: return null
      val deadline = asWholeLong(entry[DEADLINE_FIELD]) ?: return null
      if (deadline < 0L) return null
      val revoteDeadline = asWholeLong(entry[REVOTE_DEADLINE_FIELD])
      if (revoteDeadline != null && revoteDeadline < 0L) return null
      val answered = asWholeLong(entry[ANSWERED_FIELD]) ?: 0L
      if (answered < 0L || answered > 4L) return null
      val verdictName = entry[VERDICT_FIELD] as? String
      val verdict = verdictName?.let { name ->
        DisconnectVoteStatus.entries.firstOrNull { it.name == name }
      }
      if (verdictName != null && verdict == null) return null
      when (phase) {
        ManualPausePhase.VOTE ->
          if (verdict != null || revoteDeadline != null) return null
        ManualPausePhase.WAIT ->
          if (verdict != DisconnectVoteStatus.WAIT) return null
      }
      return ManualPauseState(
        phase = phase,
        deadlineMillis = deadline,
        answeredCount = answered.toInt(),
        verdict = verdict,
        revoteDeadlineMillis = revoteDeadline,
      )
    }

    private fun asWholeLong(raw: Any?): Long? {
      if (raw == null) return null
      val number = raw as? Number ?: return null
      val value = number.toDouble()
      if (value.isNaN() || value.isInfinite()) return null
      if (value != floor(value)) return null
      return number.toLong()
    }
  }
}
