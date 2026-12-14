package com.estemshan.functions

import com.estemshan.engine.DisconnectVote
import com.estemshan.engine.DisconnectVoteChoice
import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.DisconnectVoteState
import com.estemshan.engine.DisconnectVoteStatus
import com.estemshan.engine.ManualPausePhase
import com.estemshan.engine.ManualPauseState
import com.estemshan.engine.ManualPauseVote
import com.estemshan.engine.MatchMode

/**
 * Manual Pause vote (owner ruling 2026-12-13; CANONICAL_RULES Amendment A9)
 * — the pure decision layer, exactly like [DisconnectVoteFlow]: this file
 * decides WHAT happens and WHAT is written; `ManualPauseDb.kt` owns the
 * reads and the transaction.
 *
 * **What it is.** Any seated human may open a pause vote at any time over
 * the live table (the gear "Pause" row's backend). The question is
 * «نوقف الماتش؟» — "Pause the match?" — put to every eligible human for 30
 * seconds, over a table that keeps playing while the ballot runs. Majority
 * is the disconnect-vote rule generalized to this electorate
 * ([ManualPauseVote.decide]): at least two answers on one side and strictly
 * more than the other. A winning WAIT pauses the match for the same bounded
 * 90 seconds as the disconnect flow; when the pause expires the ballot
 * REPEATS over the resumed table (owner confirmation 2026-12-14: play does
 * not stop for the repeat); and during the pause any eligible human may
 * reopen the ballot immediately (the pause stays in force until that ballot
 * settles — only a CONTINUE / NO_AGREEMENT win resumes play). Frequency is
 * unlimited.
 *
 * **The solo exception (owner ruling 2026-12-14).** The gear "Pause" row
 * exists in ROOM and Play vs AI. Where exactly one human is eligible there
 * is no ballot at all: opening pauses directly for 90 s, a WAIT/CONTINUE
 * choice applies immediately (extend / resume), and expiry simply resumes
 * play instead of repeating a question nobody else can answer. (Restart
 * Round already behaves this way solo: the initiator's auto-YES passes at
 * open.)
 *
 * **The mode gate.** ROOM and UNRANKED only, RANKED never — the same gate
 * the disconnect vote lives behind, and the reason the gear row renders
 * dimmed + disabled there. One vote at a time across mechanisms: opening
 * (or reopening) is refused while a disconnect ballot/pause, a Restart
 * Round vote, or a Vote Kick vote holds the table.
 *
 * **Continuing carries no bot.** Unlike the disconnect pause this vote has
 * no departed seat: nobody's seat changes hands here, and a CONTINUE win
 * simply resumes the match with the same humans in their seats.
 */
object ManualPauseFlow {

  /** Canonical refusal reasons. The seam maps these to the client's next action. */
  object Reason {
    const val NOT_APPLICABLE = "NOT_APPLICABLE"
    const val NOT_ELIGIBLE = "NOT_ELIGIBLE"
    const val NO_BALLOT = "NO_BALLOT"
    const val BALLOT_CLOSED = "BALLOT_CLOSED"
    const val ALREADY_OPEN = "ALREADY_OPEN"
    const val BUSY = "BUSY"
    const val NOT_YET_DUE = "NOT_YET_DUE"
  }

  /** The applied-step vocabulary, one name per transition. */
  object Action {
    const val OPENED = "OPENED"
    const val WAITED = "WAITED"
    const val CONTINUED = "CONTINUED"
    const val REVOTED = "REVOTED"
  }

  /** The resolver's retry floor, matching [DisconnectVoteFlow]'s. */
  const val MIN_RETRY_AFTER_MILLIS = 1_000L

  // ── the one mode gate ────────────────────────────────────────────────

  /**
   * ROOM and UNRANKED ask; RANKED never does; a mode the document does not
   * name fails closed. An absent field reads as ROOM, the same
   * no-migration default `MatchDoc` pins.
   */
  fun modeEligible(fields: Map<String, Any?>): Boolean {
    val modeName = fields["mode"] as? String ?: MatchMode.ROOM.name
    val mode = MatchMode.entries.firstOrNull { it.name == modeName } ?: return false
    return when (mode) {
      MatchMode.ROOM, MatchMode.UNRANKED -> true
      MatchMode.RANKED -> false
    }
  }

  // ── the reads ────────────────────────────────────────────────────────

  private fun seatsOf(fields: Map<String, Any?>): Map<String, String> {
    val raw = fields["seats"] as? Map<*, *> ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    for ((key, value) in raw) {
      val seat = key as? String ?: continue
      val uid = value as? String ?: continue
      out[seat] = uid
    }
    return out
  }

  private fun stringSet(raw: Any?): Set<String> =
    ((raw as? List<*>)?.mapNotNull { it as? String }).orEmpty().toSet()

  /** S7: every uid whose participation has ended (the disconnect flow's union). */
  private fun terminatedUids(fields: Map<String, Any?>): Set<String> =
    stringSet(fields["removedUids"]) +
      stringSet(fields["timeoutRemovedUids"]) +
      TimeoutResolution.takeoverRemovedUids(fields)

  /**
   * The humans this vote asks: every seated uid except permanent bot seats
   * (Vote Kick's `botSeats`), terminated uids, explicit leavers, and seats
   * the disconnect flow currently holds (their owners are gone or borrowed
   * — a settled HOLD seat is bot-played, reclaimable, and not asked).
   * RD19-borrowed seats ARE asked, as in the disconnect flow: present but
   * ignoring is still the owner's to answer.
   */
  fun electorateUids(fields: Map<String, Any?>): List<String> {
    val seats = seatsOf(fields)
    val held = DisconnectVoteState.parseAll(fields[DisconnectVoteState.VOTE_FIELD]).keys
    val terminated = terminatedUids(fields)
    val botSeats = stringSet(fields["botSeats"])
    val left = stringSet(fields["leftUids"])
    return seats.entries
      .sortedBy { it.key }
      .mapNotNull { (seat, uid) ->
        when {
          seat in held -> null
          seat in botSeats -> null
          uid in terminated -> null
          uid in left -> null
          else -> uid
        }
      }
  }

  /** True when exactly one eligible human remains (Play vs AI): no ballot is held there. */
  fun isSoloElectorate(fields: Map<String, Any?>): Boolean = electorateUids(fields).size == 1

  /** The instant an open manual ballot closes: the VOTE bound, or a reopened WAIT ballot's. */
  fun ballotDeadlineOf(state: ManualPauseState): Long? = when (state.phase) {
    ManualPausePhase.VOTE -> state.deadlineMillis
    ManualPausePhase.WAIT -> state.revoteDeadlineMillis
  }

  /** True while a disconnect ballot or granted pause holds the table. */
  fun disconnectBallotOpen(fields: Map<String, Any?>): Boolean =
    DisconnectVoteState.parseAll(fields[DisconnectVoteState.VOTE_FIELD]).values.any {
      it.phase == DisconnectVotePhase.VOTE || it.phase == DisconnectVotePhase.WAIT
    }

  /** One ballot document's answer to the manual vote, or null when it answers something else. */
  fun ballotChoice(raw: Any?): DisconnectVoteChoice? {
    val map = raw as? Map<*, *> ?: return null
    if (map[ManualPauseState.BALLOT_SEAT_FIELD] != ManualPauseState.BALLOT_SEAT) return null
    val name = map[ManualPauseState.BALLOT_CHOICE_FIELD] as? String ?: return null
    return DisconnectVoteChoice.entries.firstOrNull { it.name == name }
  }

  // ── opening (and reopening during a pause) ───────────────────────────

  /** One open attempt's outcome. */
  sealed interface Open {
    data class NoWrite(val reason: String, val message: String) : Open
    data object AlreadyOpen : Open
    data class Opened(
      val action: String,
      val marker: Map<String, Any?>,
      val ballotDeletes: List<String>,
      val deadlineMillis: Long,
    ) : Open
  }

  /**
   * Open the vote (no manual state yet), or reopen it during a granted
   * pause (the continue-playing button: the pause stays in force until the
   * reopened ballot settles). Refused while another vote holds the table.
   */
  fun open(
    fields: Map<String, Any?>,
    uid: String,
    nowMillis: Long,
    restartVoteOpen: Boolean = false,
    voteKickOpen: Boolean = false,
  ): Open {
    if (!modeEligible(fields)) {
      return Open.NoWrite(Reason.NOT_APPLICABLE, "openManualPauseVote: this mode never asks the question.")
    }
    val state = ManualPauseState.parse(fields[ManualPauseState.FIELD])
    if (state?.phase == ManualPausePhase.VOTE) return Open.AlreadyOpen
    val electorate = electorateUids(fields)
    if (uid !in electorate) {
      return Open.NoWrite(Reason.NOT_ELIGIBLE, "openManualPauseVote: this vote does not ask you.")
    }
    if (restartVoteOpen || voteKickOpen || disconnectBallotOpen(fields)) {
      return Open.NoWrite(Reason.BUSY, "openManualPauseVote: another vote holds the table.")
    }
    // Solo (owner ruling 2026-12-14): one eligible human, no ballot — the
    // press pauses directly for a bounded 90 s. A press during a running
    // pause is already open (the pause screen's own choices apply through
    // `cast`); a press on an expired marker is a fresh direct pause.
    if (electorate.size == 1) {
      val activePause = state?.phase == ManualPausePhase.WAIT &&
        state.revoteDeadlineMillis == null && nowMillis < state.deadlineMillis
      val activeRevote = state?.phase == ManualPausePhase.WAIT &&
        state.revoteDeadlineMillis?.let { nowMillis < it } == true
      if (activePause || activeRevote) return Open.AlreadyOpen
      val pauseEnd = nowMillis + ManualPauseVote.waitWindowSec * 1_000L
      return Open.Opened(
        action = Action.WAITED,
        marker = ManualPauseState(
          phase = ManualPausePhase.WAIT,
          deadlineMillis = pauseEnd,
          answeredCount = 1,
          verdict = DisconnectVoteStatus.WAIT,
        ).toFields(),
        ballotDeletes = electorate,
        deadlineMillis = pauseEnd,
      )
    }
    val deadline = nowMillis + ManualPauseVote.voteWindowSec * 1_000L
    return if (state?.phase == ManualPausePhase.WAIT) {
      state.revoteDeadlineMillis?.let { openDeadline ->
        return if (nowMillis < openDeadline) {
          Open.NoWrite(Reason.ALREADY_OPEN, "openManualPauseVote: the ballot is already reopened.")
        } else {
          Open.NoWrite(Reason.BALLOT_CLOSED, "openManualPauseVote: the reopened ballot's window has passed.")
        }
      }
      // A WAIT whose own bound has passed is no longer a running pause: the
      // resolver owes its ballot repeat, and a late press must not reopen (and
      // so extend) a pause the table has already resumed from.
      if (nowMillis >= state.deadlineMillis) {
        return Open.NoWrite(
          Reason.NO_BALLOT,
          "openManualPauseVote: the pause has ended; the resolver repeats the ballot.",
        )
      }
      Open.Opened(
        action = Action.REVOTED,
        marker = state.copy(answeredCount = 0, revoteDeadlineMillis = deadline).toFields(),
        ballotDeletes = electorate,
        deadlineMillis = deadline,
      )
    } else {
      Open.Opened(
        action = Action.OPENED,
        marker = ManualPauseState(
          phase = ManualPausePhase.VOTE,
          deadlineMillis = deadline,
        ).toFields(),
        ballotDeletes = electorate,
        deadlineMillis = deadline,
      )
    }
  }

  // ── casting one ballot ───────────────────────────────────────────────

  /** One cast attempt's outcome. */
  sealed interface Cast {
    data class NoWrite(val reason: String, val message: String) : Cast
    data object AlreadyRecorded : Cast
    data class Recorded(
      val marker: Map<String, Any?>,
      val castAtMillis: Long,
    ) : Cast

    /** Solo direct choice (owner ruling 2026-12-14): WAIT pauses/extends now, no ballot stored. */
    data class Paused(
      val marker: Map<String, Any?>,
      val castAtMillis: Long,
    ) : Cast

    /** Solo direct choice (owner ruling 2026-12-14): CONTINUE resumes now, marker cleared. */
    data class Resumed(val castAtMillis: Long) : Cast
  }

  /**
   * One eligible human's answer. First answer stands, exactly like the
   * disconnect cast; nothing here settles the ballot — the majority is the
   * resolver's close. In the solo electorate (owner ruling 2026-12-14) the
   * choice is not a ballot at all: WAIT pauses/extends for a fresh bounded
   * 90 s and CONTINUE resumes immediately, applied by this call itself.
   */
  fun cast(
    fields: Map<String, Any?>,
    uid: String,
    choice: DisconnectVoteChoice,
    nowMillis: Long,
    hasExistingBallot: Boolean,
  ): Cast {
    if (!modeEligible(fields)) {
      return Cast.NoWrite(Reason.NOT_APPLICABLE, "castManualPauseVote: this mode never asks the question.")
    }
    val electorate = electorateUids(fields)
    if (electorate.size == 1) {
      if (uid != electorate[0]) {
        return Cast.NoWrite(Reason.NOT_ELIGIBLE, "castManualPauseVote: this vote does not ask you.")
      }
      val stateNow = ManualPauseState.parse(fields[ManualPauseState.FIELD])
      return when (choice) {
        DisconnectVoteChoice.WAIT -> Cast.Paused(
          marker = ManualPauseState(
            phase = ManualPausePhase.WAIT,
            deadlineMillis = nowMillis + ManualPauseVote.waitWindowSec * 1_000L,
            answeredCount = 1,
            verdict = DisconnectVoteStatus.WAIT,
          ).toFields(),
          castAtMillis = nowMillis,
        )
        DisconnectVoteChoice.CONTINUE -> if (stateNow == null) {
          Cast.NoWrite(Reason.NO_BALLOT, "castManualPauseVote: no pause is running.")
        } else {
          Cast.Resumed(castAtMillis = nowMillis)
        }
      }
    }
    val state = ManualPauseState.parse(fields[ManualPauseState.FIELD])
      ?: return Cast.NoWrite(Reason.NO_BALLOT, "castManualPauseVote: no ballot is open.")
    val deadline = ballotDeadlineOf(state)
      ?: return Cast.NoWrite(Reason.NO_BALLOT, "castManualPauseVote: no ballot is open.")
    if (nowMillis >= deadline) {
      return Cast.NoWrite(Reason.BALLOT_CLOSED, "castManualPauseVote: the ballot's window has passed.")
    }
    if (uid !in electorateUids(fields)) {
      return Cast.NoWrite(Reason.NOT_ELIGIBLE, "castManualPauseVote: this vote does not ask you.")
    }
    if (hasExistingBallot) return Cast.AlreadyRecorded
    return Cast.Recorded(
      marker = state.copy(answeredCount = state.answeredCount + 1).toFields(),
      castAtMillis = nowMillis,
    )
  }

  // ── the resolver's one step ──────────────────────────────────────────

  /** One resolver pass's outcome. */
  sealed interface Step {
    data class NoWrite(
      val reason: String,
      val message: String,
      val retryAfterMillis: Long?,
    ) : Step

    /**
     * A transition to write: [marker] replaces the whole `manualPause`
     * field, or [clearMarker] deletes it (a CONTINUE / NO_AGREEMENT close —
     * no pause state remains), and [ballotDeletes] are the voter uids whose
     * ballots end with this transition.
     */
    data class Applied(
      val action: String,
      val marker: Map<String, Any?>?,
      val clearMarker: Boolean,
      val ballotDeletes: List<String>,
      val retryAfterMillis: Long,
    ) : Step
  }

  /**
   * One resolver pass: close a due ballot (WAIT grants the 90 s pause from
   * its close, anything else clears the marker and play simply continues),
   * or repeat the ballot when a granted pause expires. A pause with a
   * reopened ballot holds until that ballot settles.
   */
  fun step(
    fields: Map<String, Any?>,
    nowMillis: Long,
    ballotChoices: Map<String, DisconnectVoteChoice>,
    restartVoteOpen: Boolean = false,
  ): Step {
    if (!modeEligible(fields)) {
      return Step.NoWrite(
        Reason.NOT_APPLICABLE,
        "resolveManualPauseVote: this mode never asks the question.",
        null,
      )
    }
    val retryIdle = ManualPauseVote.voteWindowSec * 1_000L
    val state = ManualPauseState.parse(fields[ManualPauseState.FIELD])
      ?: return Step.NoWrite(
        Reason.NOT_YET_DUE,
        "resolveManualPauseVote: no pause vote is open.",
        retryIdle,
      )
    val electorate = electorateUids(fields)

    fun freshBallot(atMillis: Long): Map<String, Any?> = ManualPauseState(
      phase = ManualPausePhase.VOTE,
      deadlineMillis = atMillis + ManualPauseVote.voteWindowSec * 1_000L,
    ).toFields()

    fun closeDueBallot(closedAt: Long): Step {
      val status = ManualPauseVote.decide(ballotChoices.values.toList())
      return if (status == DisconnectVoteStatus.WAIT) {
        val pauseEndsAt = closedAt + ManualPauseVote.waitWindowSec * 1_000L
        if (nowMillis < pauseEndsAt) {
          Step.Applied(
            action = Action.WAITED,
            marker = state.copy(
              phase = ManualPausePhase.WAIT,
              deadlineMillis = pauseEndsAt,
              verdict = DisconnectVoteStatus.WAIT,
              revoteDeadlineMillis = null,
            ).toFields(),
            clearMarker = false,
            ballotDeletes = electorate,
            retryAfterMillis = pauseEndsAt - nowMillis,
          )
        } else if (electorate.size == 1) {
          // Solo (owner ruling 2026-12-14): nobody else can be asked — the
          // elapsed pause simply ends and play resumes.
          Step.Applied(
            action = Action.CONTINUED,
            marker = null,
            clearMarker = true,
            ballotDeletes = electorate,
            retryAfterMillis = retryIdle,
          )
        } else {
          // Nobody polled while the pause ran: it already elapsed, so the
          // ballot repeats from now instead of granting served time.
          Step.Applied(
            action = Action.REVOTED,
            marker = freshBallot(nowMillis),
            clearMarker = false,
            ballotDeletes = electorate,
            retryAfterMillis = retryIdle,
          )
        }
      } else {
        Step.Applied(
          action = Action.CONTINUED,
          marker = null,
          clearMarker = true,
          ballotDeletes = electorate,
          retryAfterMillis = retryIdle,
        )
      }
    }

    return when (state.phase) {
      ManualPausePhase.VOTE -> {
        if (nowMillis < state.deadlineMillis) {
          Step.NoWrite(
            Reason.NOT_YET_DUE,
            "resolveManualPauseVote: the ballot is still open.",
            state.deadlineMillis - nowMillis,
          )
        } else {
          closeDueBallot(state.deadlineMillis)
        }
      }
      ManualPausePhase.WAIT -> {
        val revoteDeadline = state.revoteDeadlineMillis
        when {
          revoteDeadline != null && nowMillis < revoteDeadline -> Step.NoWrite(
            Reason.NOT_YET_DUE,
            "resolveManualPauseVote: the reopened ballot is still open.",
            revoteDeadline - nowMillis,
          )
          revoteDeadline != null -> closeDueBallot(revoteDeadline)
          nowMillis < state.deadlineMillis -> Step.NoWrite(
            Reason.NOT_YET_DUE,
            "resolveManualPauseVote: the pause is still running.",
            state.deadlineMillis - nowMillis,
          )
          restartVoteOpen -> Step.NoWrite(
            Reason.NOT_YET_DUE,
            "resolveManualPauseVote: a restart vote holds the table.",
            MIN_RETRY_AFTER_MILLIS,
          )
          electorate.size == 1 -> Step.Applied(
            // Solo (owner ruling 2026-12-14): no repeat ballot to ask —
            // the pause ends and play simply resumes.
            action = Action.CONTINUED,
            marker = null,
            clearMarker = true,
            ballotDeletes = electorate,
            retryAfterMillis = retryIdle,
          )
          else -> Step.Applied(
            action = Action.REVOTED,
            marker = freshBallot(nowMillis),
            clearMarker = false,
            ballotDeletes = electorate,
            retryAfterMillis = retryIdle,
          )
        }
      }
    }
  }
}
