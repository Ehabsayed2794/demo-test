package com.estemshan.services

import com.estemshan.engine.DisconnectVoteChoice
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.tasks.await

/**
 * The production [ManualPausePort] — a thin typed read over the three
 * manual-pause callables' response maps, [CallableDisconnectVote]'s
 * discipline exactly: every callable re-derives its own state on the
 * server's clock, so this layer adds no client-side guarding of its own.
 * Its job is the response → next-action mapping and the FAILURE-CODE →
 * terminal-vs-retryable split, so a poll never spins on a denial.
 */
class CallableManualPause(
  private val functions: FirebaseFunctions,
) : ManualPausePort {

  private val openCallable = functions.getHttpsCallable(OPEN_NAME)
  private val castCallable = functions.getHttpsCallable(CAST_NAME)
  private val resolveCallable = functions.getHttpsCallable(RESOLVE_NAME)

  override suspend fun open(matchId: String): ManualPausePort.Open {
    val data = try {
      openCallable.call(mapOf(MATCH_ID to matchId)).await().getData()
    } catch (e: FirebaseFunctionsException) {
      return ManualPauseResponse.forOpenCode(e.code)
    } catch (e: Exception) {
      return ManualPausePort.Open.Retryable
    }

    return ManualPauseResponse.forOpenData(data)
  }

  override suspend fun cast(
    matchId: String,
    choice: DisconnectVoteChoice,
  ): ManualPausePort.Cast {
    val data = try {
      castCallable.call(mapOf(MATCH_ID to matchId, CHOICE to choice.name)).await().getData()
    } catch (e: FirebaseFunctionsException) {
      return ManualPauseResponse.forCastCode(e.code)
    } catch (e: Exception) {
      return ManualPausePort.Cast.Retryable
    }

    return ManualPauseResponse.forCastData(data)
  }

  override suspend fun resolve(matchId: String): ManualPausePort.Resolve {
    val data = try {
      resolveCallable.call(mapOf(MATCH_ID to matchId)).await().getData()
    } catch (e: FirebaseFunctionsException) {
      return ManualPauseResponse.forResolveCode(e.code)
    } catch (e: Exception) {
      return ManualPausePort.Resolve.Retryable
    }

    return ManualPauseResponse.forResolveData(data)
  }

  private companion object {
    const val OPEN_NAME = "openManualPauseVote"
    const val CAST_NAME = "castManualPauseVote"
    const val RESOLVE_NAME = "resolveManualPauseVote"
    const val MATCH_ID = "matchId"
    const val CHOICE = "choice"
  }
}

/**
 * The manual-pause callables' response → port-outcome mappings, split out
 * so the contract is pinned in a hermetic JVM test. The wire vocabulary
 * (`opened`, `already`, `recorded`, `changed`, `reason`,
 * `retryAfterMillis`, `NOT_APPLICABLE`, `BALLOT_CLOSED`, `ALREADY_OPEN`)
 * is mirrored here as literals: `:services` cannot see `:functions`, and
 * the emulator suite catches a drifted copy. `action`/`message` are
 * dropped — the snapshot listener carries what actually changed.
 */
object ManualPauseResponse {

  fun forOpenCode(code: FirebaseFunctionsException.Code): ManualPausePort.Open =
    forOpenCodeName(code.name)

  fun forOpenCodeName(name: String): ManualPausePort.Open =
    if (name in RETRYABLE_CODES) ManualPausePort.Open.Retryable
    else ManualPausePort.Open.Denied

  fun forCastCode(code: FirebaseFunctionsException.Code): ManualPausePort.Cast =
    forCastCodeName(code.name)

  fun forCastCodeName(name: String): ManualPausePort.Cast =
    if (name in RETRYABLE_CODES) ManualPausePort.Cast.Retryable
    else ManualPausePort.Cast.Refused(name)

  fun forResolveCode(code: FirebaseFunctionsException.Code): ManualPausePort.Resolve =
    forResolveCodeName(code.name)

  fun forResolveCodeName(name: String): ManualPausePort.Resolve =
    if (name in RETRYABLE_CODES) ManualPausePort.Resolve.Retryable
    else ManualPausePort.Resolve.Denied

  /** The open response: `opened` is the answer; an idempotent repeat is
   *  [ManualPausePort.Open.AlreadyOpen]; every other refusal is terminal
   *  with the server's `reason` carried verbatim. */
  fun forOpenData(data: Any?): ManualPausePort.Open {
    val fields = data as? Map<*, *> ?: return ManualPausePort.Open.Retryable
    return when {
      fields[OPENED] == true -> ManualPausePort.Open.Opened
      fields[ALREADY] == true -> ManualPausePort.Open.AlreadyOpen
      else -> ManualPausePort.Open.Refused((fields[REASON] as? String) ?: UNKNOWN_REASON)
    }
  }

  /** The cast response: `recorded` is the answer, `already` the idempotent
   *  repeat, `BALLOT_CLOSED` its own outcome, everything else a terminal
   *  refusal. */
  fun forCastData(data: Any?): ManualPausePort.Cast {
    val fields = data as? Map<*, *> ?: return ManualPausePort.Cast.Retryable
    return when {
      fields[RECORDED] == true ->
        if (fields[ALREADY] == true) ManualPausePort.Cast.AlreadyRecorded
        else ManualPausePort.Cast.Recorded
      fields[REASON] == REASON_BALLOT_CLOSED -> ManualPausePort.Cast.BallotClosed
      else -> ManualPausePort.Cast.Refused((fields[REASON] as? String) ?: UNKNOWN_REASON)
    }
  }

  /** The resolver response: `NOT_APPLICABLE` (RANKED) wins over everything
   *  and is terminal; `changed` splits Advanced from Waiting; anything
   *  else is a denial rather than a guessed wait. */
  fun forResolveData(data: Any?): ManualPausePort.Resolve {
    val fields = data as? Map<*, *> ?: return ManualPausePort.Resolve.Retryable
    return when {
      fields[REASON] == REASON_NOT_APPLICABLE -> ManualPausePort.Resolve.NotApplicable
      fields[CHANGED] == true -> ManualPausePort.Resolve.Advanced(retryAfter(fields))
      fields[CHANGED] == false -> ManualPausePort.Resolve.Waiting(retryAfter(fields))
      else -> ManualPausePort.Resolve.Denied
    }
  }

  /** The server's own next-look instant, with the sibling flows' floor for
   *  version skew: a missing number waits one bot decision window. */
  private fun retryAfter(fields: Map<*, *>): Long =
    (fields[RETRY_AFTER] as? Number)?.toLong() ?: FALLBACK_RETRY_AFTER_MILLIS

  private val RETRYABLE_CODES = setOf("DEADLINE_EXCEEDED", "UNAVAILABLE", "INTERNAL")

  private const val OPENED = "opened"
  private const val RECORDED = "recorded"
  private const val ALREADY = "already"
  private const val CHANGED = "changed"
  private const val REASON = "reason"
  private const val RETRY_AFTER = "retryAfterMillis"

  private const val REASON_NOT_APPLICABLE = "NOT_APPLICABLE"
  private const val REASON_BALLOT_CLOSED = "BALLOT_CLOSED"
  private const val UNKNOWN_REASON = "UNKNOWN"

  private const val FALLBACK_RETRY_AFTER_MILLIS = DecisionWindow.BOT_DECISION_SECONDS * 1_000L
}
