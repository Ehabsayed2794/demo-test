package com.estemshan.services

import com.estemshan.engine.DisconnectVoteChoice

/**
 * Manual Pause vote (owner ruling 2026-12-13) — the seam over its three
 * callables: the gear entry point (open / reopen during a pause), one
 * ballot answer, and the resolver poll. [DisconnectVotePort]'s discipline
 * exactly: the server re-derives everything inside one transaction on the
 * server's clock, so this layer adds no client-side guarding of its own.
 *
 * Layering (docs/specs/02-engine-api.md §6):
 *   UI → ManualPausePort → (Cloud Functions) → Firestore
 *
 * The marker (`matches/{id}.manualPause`) and every ballot
 * (`matches/{id}/manualPauseBallots/{uid}`) are unwritable from any device
 * — the marker is named by no client-facing validator and the ballots'
 * subcollection has no rules block at all — so the callables are the only
 * door. In RANKED the question is never asked: [Resolve.NotApplicable] is
 * terminal there and the poll must stop.
 */
interface ManualPausePort {

  /**
   * Open the pause vote — or, during a granted pause, reopen its ballot
   * immediately (the continue-playing button; the pause stays in force
   * until the reopened ballot settles). Refused while a disconnect
   * ballot/pause, a Restart Round vote, or a Vote Kick vote holds the
   * table. Idempotent: a ballot already open answers [Open.AlreadyOpen].
   */
  suspend fun open(matchId: String): Open

  /** The caller's answer to the open ballot. First answer stands. */
  suspend fun cast(matchId: String, choice: DisconnectVoteChoice): Cast

  /**
   * One resolver pass: closes a due ballot (WAIT grants the bounded 90 s
   * pause from its close; anything else clears the marker) and repeats the
   * ballot when a granted pause expires.
   */
  suspend fun resolve(matchId: String): Resolve

  /** One open attempt's outcome. */
  sealed interface Open {
    /** The ballot is open (or was reopened during the pause). */
    data object Opened : Open

    /** A ballot was already open (or already reopened): nothing rewritten. */
    data object AlreadyOpen : Open

    /** RANKED, not eligible, or another vote holds the table — with the server's reason. */
    data class Refused(val reason: String) : Open

    /** The callable refused the call outright. Terminal. */
    data object Denied : Open

    /** A transient failure. Back off and retry. */
    data object Retryable : Open
  }

  /** One cast attempt's outcome. Every variant but [Retryable] is terminal. */
  sealed interface Cast {
    /** The answer is on record. */
    data object Recorded : Cast

    /** The answer was already on record; nothing was rewritten. */
    data object AlreadyRecorded : Cast

    /** The 30 s window passed before the answer landed. */
    data object BallotClosed : Cast

    /** The ballot does not ask the caller, with the server's reason. Terminal. */
    data class Refused(val reason: String) : Cast

    /** A transient failure. */
    data object Retryable : Cast
  }

  /** The resolver's outcomes, split by what the poll does next. */
  sealed interface Resolve {
    /** A transition was committed. Re-arm on [retryAfterMillis]. */
    data class Advanced(val retryAfterMillis: Long) : Resolve

    /** Nothing was due. [retryAfterMillis] is the server's next-look instant. */
    data class Waiting(val retryAfterMillis: Long) : Resolve

    /** RANKED — terminal. The poll must stop. */
    data object NotApplicable : Resolve

    /** The callable refused the call. Terminal. */
    data object Denied : Resolve

    /** A transient failure. Back off and try again. */
    data object Retryable : Resolve
  }
}
