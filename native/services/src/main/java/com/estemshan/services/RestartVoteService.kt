package com.estemshan.services

import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.RestartChoice
import com.estemshan.engine.RestartRound
import com.estemshan.engine.RestartStatus
import com.estemshan.engine.RestartVote
import com.estemshan.engine.canRequestRestart
import com.estemshan.engine.castRestartVote as engineCastVote
import com.estemshan.engine.eligibleRestartVoters
import com.estemshan.engine.openRestartVote as engineOpenVote
import com.estemshan.engine.resolveRestartVote
import com.estemshan.services.model.BiddingLogEntry
import com.estemshan.services.model.CardLogEntry
import com.estemshan.services.model.GameState
import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.Reasons.ALREADY_VOTED
import com.estemshan.services.model.Reasons.INVALID_ARGUMENT
import com.estemshan.services.model.Reasons.MATCH_ALREADY_COMPLETE
import com.estemshan.services.model.Reasons.MATCH_NOT_FOUND
import com.estemshan.services.model.Reasons.NOT_YET_EXPIRED
import com.estemshan.services.model.Reasons.PERMISSION_DENIED
import com.estemshan.services.model.Reasons.REMOVED_FROM_MATCH
import com.estemshan.services.model.Reasons.RESTART_ALREADY_REQUESTED_THIS_ROUND
import com.estemshan.services.model.Reasons.RESTART_INITIATOR_INELIGIBLE
import com.estemshan.services.model.Reasons.RESTART_ROUND_NOT_ACTIVE
import com.estemshan.services.model.Reasons.STALE_GAME_STATE
import com.estemshan.services.model.Reasons.UNAUTHENTICATED
import com.estemshan.services.model.Reasons.VOTE_ALREADY_OPEN
import com.estemshan.services.model.Reasons.VOTE_CLOSED
import com.estemshan.services.model.Reasons.VOTE_EXPIRED
import com.estemshan.services.model.Reasons.VOTE_LOCKED
import com.estemshan.services.model.Reasons.VOTE_NOT_FOUND
import com.estemshan.services.model.RestartVoteCastResult
import com.estemshan.services.model.RestartVoteDoc
import com.estemshan.services.model.RestartVoteOpenResult
import com.estemshan.services.model.ServiceException
import com.estemshan.services.model.VoteKickDoc
import com.estemshan.services.session.AuthPort
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Transaction

/**
 * Restart Round vote (owner ruling 2026-12-12; record:
 * docs/decisions/2026-12-12-restart-round-vote.md) writer. The ONE authority
 * for `matches/{matchId}/restartVote/current` plus the two parent fields
 * it owns (`restartRequestRounds` at open; the round-reset field set on a
 * PASSED vote). Standalone class — MatchService is untouched — following
 * VoteKickService's conventions verbatim: acting uid from [auth] never a
 * parameter, generic shape validation before any Firestore access, the
 * REAL engine decides before any write, idempotent no-ops RETURNED with a
 * reason.
 *
 * Rules (owner, 2026-12-12): any seated human, any point in the live round;
 * one request per player per round (recorded on the parent at open,
 * consumed whatever the outcome, allowance returns next round); a
 * 15-second window (`RestartRound.voteWindowSec`, deadline stored on the
 * vote document from this service's clock); unanimous YES of the eligible
 * humans (bot-held seats hold no slot); the initiator's YES is cast by the
 * open itself; no reason required; no Koz charge anywhere; and no new vote
 * while any other vote is still open (a restart vote, a Vote Kick, or a
 * disconnect ballot in VOTE/WAIT). Expiry settles on the next interaction
 * (cast / open / [resolveRestartVote]) — no cron is invented here.
 *
 * A PASSED vote executes the restart in the same transaction: the current
 * round starts over from the Dash Call step at the SAME round number —
 * the advanceToNextRound reset field set, minus the round/dealer/
 * multiplier advance, plus `gameState.dealtRound` rewound one round so the
 * ordinary dealRound redeals. Cumulative state (completedRound, scores in
 * archives, charges, cooldowns) is untouched; the discarded round's log
 * entries are dropped, never archived.
 *
 * No Android imports; the only SDK surface used is Firestore.
 */
class RestartVoteService(
  private val db: FirebaseFirestore,
  private val auth: AuthPort,
  private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {

  private val matches get() = db.collection("matches")

  private fun voteRef(matchId: String) =
    matches.document(matchId).collection("restartVote").document(RestartVoteDoc.CURRENT_DOC_ID)

  private fun voteKickRef(matchId: String) =
    matches.document(matchId).collection("voteKick").document(VoteKickDoc.CURRENT_DOC_ID)

  // ── 1. openRestartVote ────────────────────────────────────────────

  /**
   * Opens a Restart Round vote for the live round. One open vote per
   * match: the initiator's own still-open vote converges (returned, not
   * rewritten); anyone else's open vote — restart, Vote Kick, or a
   * disconnect ballot in VOTE/WAIT — refuses (VOTE_ALREADY_OPEN). An
   * expired open vote is swept to its settlement first, in this same
   * transaction.
   */
  suspend fun openRestartVote(matchId: String): RestartVoteOpenResult {
    require(matchId.isNotEmpty()) { "openRestartVote: matchId is required." }
    val callingUid = auth.currentUid()
      ?: throw ServiceException(UNAUTHENTICATED, "openRestartVote: no signed-in user.")
    val matchRef = matches.document(matchId)
    return runTx(db) { tx ->
      val match = readMatch(tx, matchRef)
        ?: return@runTx TxOutcome.Err(ServiceException(MATCH_NOT_FOUND,
          "openRestartVote: match '$matchId' was not found."))
      if (!match.isPlayer(callingUid)) {
        return@runTx TxOutcome.Err(ServiceException(PERMISSION_DENIED,
          "openRestartVote: you are not a player in this match."))
      }
      if (match.isRemoved(callingUid)) {
        return@runTx TxOutcome.Err(ServiceException(REMOVED_FROM_MATCH,
          "openRestartVote: you were removed from this match and cannot vote."))
      }
      val now = nowMillis()
      var existing = readVote(tx, matchId)
      if (match.isComplete) {
        if (existing != null && existing.status == RestartVoteDoc.STATUS_OPEN) {
          settleExpired(tx, matchRef, matchId, match, existing)
        }
        return@runTx TxOutcome.Err(ServiceException(MATCH_ALREADY_COMPLETE,
          "openRestartVote: match '$matchId' has already completed."))
      }
      if (existing != null && existing.status == RestartVoteDoc.STATUS_OPEN && isExpired(existing, now)) {
        // No re-read after the write (Firestore transactions forbid it):
        // the settled result carries the committed document.
        existing = settleExpired(tx, matchRef, matchId, match, existing).vote
      }
      val initiatorSeat = match.uidToSeat(callingUid)
      if (existing != null && existing.status == RestartVoteDoc.STATUS_OPEN) {
        if (existing.initiatorSeat == initiatorSeat) {
          return@runTx TxOutcome.Ok(
            RestartVoteOpenResult(created = false, matchId = matchId, vote = existing),
          )
        }
        return@runTx TxOutcome.Err(ServiceException(VOTE_ALREADY_OPEN,
          "openRestartVote: a restart vote is already open."))
      }
      if (!isRoundActive(match)) {
        return@runTx TxOutcome.Err(ServiceException(RESTART_ROUND_NOT_ACTIVE,
          "openRestartVote: round ${match.currentRound} is not live."))
      }
      if (readVoteKickOpen(tx, matchId) || hasLiveDisconnectBallot(match)) {
        return@runTx TxOutcome.Err(ServiceException(VOTE_ALREADY_OPEN,
          "openRestartVote: another vote is already open in this match."))
      }
      val initiator = initiatorSeat ?: throw ServiceException(RESTART_INITIATOR_INELIGIBLE,
        "openRestartVote: you do not own a seat in this match.")
      val eligible = eligibleRestartVoters(match.seats.keys, match.botControlledSeats())
      if (initiator !in eligible) {
        return@runTx TxOutcome.Err(ServiceException(RESTART_INITIATOR_INELIGIBLE,
          "openRestartVote: only an eligible human voter can open a restart vote."))
      }
      if (!canRequestRestart(match.restartRequestRounds, initiator, match.currentRound)) {
        return@runTx TxOutcome.Err(ServiceException(RESTART_ALREADY_REQUESTED_THIS_ROUND,
          "openRestartVote: seat '$initiator' already requested a restart this round."))
      }
      val engineVote = engineOpenVote(
        initiatorSeat = initiator,
        eligible = eligible,
        roundOpened = match.currentRound,
      )
      val resolution = resolveRestartVote(engineVote, matchComplete = false)
      val doc = RestartVoteDoc(
        matchId = matchId,
        initiatorSeat = initiator,
        votes = engineVote.votes.mapValues { (_, v) -> v?.let { RestartVoteDoc.choiceName(it) } },
        status = restartStatusName(resolution),
        roundOpened = match.currentRound,
        createdAtMillis = now,
        createdAt = FieldValue.serverTimestamp(),
        version = 1,
      )
      tx.set(voteRef(matchId), doc.toFields())
      val parent = mutableMapOf<String, Any?>(
        "restartRequestRounds" to (match.restartRequestRounds + (initiator to match.currentRound)),
      )
      var restarted = false
      if (resolution == RestartStatus.PASSED) {
        parent.putAll(roundResetFields(match))
        restarted = true
      }
      parent["version"] = match.version + 1
      parent["updatedAt"] = FieldValue.serverTimestamp()
      tx.update(matchRef, parent)
      TxOutcome.Ok(
        RestartVoteOpenResult(created = true, matchId = matchId, vote = doc, restarted = restarted),
      )
    }
  }

  // ── 2. castRestartVote ────────────────────────────────────────────

  /**
   * Casts the caller's YES/NO. Tally resolves in this same write (PASSED →
   * the round reset executes; FAILED_* → terminal write only). A ballot
   * left OPEN past its deadline is expired-settled first — the only timeout
   * path, with no invented duration beyond the stored deadline. Terminal
   * votes converge (VOTE_CLOSED, no write); same-value re-votes converge
   * (ALREADY_VOTED, no write); conflicting re-votes are VOTE_LOCKED.
   */
  suspend fun castRestartVote(matchId: String, choice: String): RestartVoteCastResult {
    require(matchId.isNotEmpty()) { "castRestartVote: matchId is required." }
    if (choice != RestartVoteDoc.VOTE_YES && choice != RestartVoteDoc.VOTE_NO) {
      throw ServiceException(INVALID_ARGUMENT,
        "castRestartVote: choice must be one of ${RestartVoteDoc.VOTE_YES}/${RestartVoteDoc.VOTE_NO}.")
    }
    val callingUid = auth.currentUid()
      ?: throw ServiceException(UNAUTHENTICATED, "castRestartVote: no signed-in user.")
    val matchRef = matches.document(matchId)
    return runTx(db) { tx ->
      val match = readMatch(tx, matchRef)
        ?: return@runTx TxOutcome.Err(ServiceException(MATCH_NOT_FOUND,
          "castRestartVote: match '$matchId' was not found."))
      if (!match.isPlayer(callingUid)) {
        return@runTx TxOutcome.Err(ServiceException(PERMISSION_DENIED,
          "castRestartVote: you are not a player in this match."))
      }
      if (match.isRemoved(callingUid)) {
        return@runTx TxOutcome.Err(ServiceException(REMOVED_FROM_MATCH,
          "castRestartVote: you were removed from this match and cannot vote."))
      }
      var vote = readVote(tx, matchId)
        ?: return@runTx TxOutcome.Err(ServiceException(VOTE_NOT_FOUND,
          "castRestartVote: no vote exists for match '$matchId'."))
      val now = nowMillis()
      if (vote.status == RestartVoteDoc.STATUS_OPEN && (match.isComplete || isExpired(vote, now))) {
        val settled = settleExpired(tx, matchRef, matchId, match, vote)
        return@runTx TxOutcome.Ok(
          settled.copy(reason = if (settled.restarted) null else VOTE_EXPIRED),
        )
      }
      if (vote.status != RestartVoteDoc.STATUS_OPEN) {
        return@runTx TxOutcome.Ok(castResult(matchId, vote, match, reason = VOTE_CLOSED))
      }
      val seat = match.uidToSeat(callingUid)
        ?: return@runTx TxOutcome.Err(ServiceException(PERMISSION_DENIED,
          "castRestartVote: you do not own a seat in this match."))
      if (seat !in vote.votes) {
        return@runTx TxOutcome.Err(ServiceException(PERMISSION_DENIED,
          "castRestartVote: seat '$seat' is not an eligible voter in this vote."))
      }
      val existing = vote.votes[seat]
      if (existing != null) {
        if (existing == choice) {
          return@runTx TxOutcome.Ok(castResult(matchId, vote, match, reason = ALREADY_VOTED))
        }
        throw ServiceException(VOTE_LOCKED,
          "castRestartVote: seat '$seat' already voted — votes are immutable.")
      }
      val updated = engineCastVote(
        toEngine(vote),
        seat,
        if (choice == RestartVoteDoc.VOTE_YES) RestartChoice.YES else RestartChoice.NO,
      ) ?: throw ServiceException(STALE_GAME_STATE,
        "castRestartVote: the vote changed under you — re-fetch and retry.")
      val resolution = resolveRestartVote(updated, matchComplete = false)
      TxOutcome.Ok(applyResolution(tx, matchRef, matchId, match, vote, updated, resolution))
    }
  }

  // ── 3. resolveRestartVote ─────────────────────────────────────────

  /**
   * The expiry sweep any seated player may poke after the deadline: an
   * OPEN vote past its window settles by the engine's current-electorate
   * read (a unanimous electorate still passes and executes; anything else
   * is FAILED_TIMEOUT — expired = no). Before the deadline this is a pure
   * read (NOT_YET_EXPIRED, no writes).
   */
  suspend fun resolveRestartVote(matchId: String): RestartVoteCastResult {
    require(matchId.isNotEmpty()) { "resolveRestartVote: matchId is required." }
    val callingUid = auth.currentUid()
      ?: throw ServiceException(UNAUTHENTICATED, "resolveRestartVote: no signed-in user.")
    val matchRef = matches.document(matchId)
    return runTx(db) { tx ->
      val match = readMatch(tx, matchRef)
        ?: return@runTx TxOutcome.Err(ServiceException(MATCH_NOT_FOUND,
          "resolveRestartVote: match '$matchId' was not found."))
      if (!match.isPlayer(callingUid)) {
        return@runTx TxOutcome.Err(ServiceException(PERMISSION_DENIED,
          "resolveRestartVote: you are not a player in this match."))
      }
      if (match.isRemoved(callingUid)) {
        return@runTx TxOutcome.Err(ServiceException(REMOVED_FROM_MATCH,
          "resolveRestartVote: you were removed from this match and cannot vote."))
      }
      val vote = readVote(tx, matchId)
        ?: return@runTx TxOutcome.Err(ServiceException(VOTE_NOT_FOUND,
          "resolveRestartVote: no vote exists for match '$matchId'."))
      if (vote.status != RestartVoteDoc.STATUS_OPEN) {
        return@runTx TxOutcome.Ok(castResult(matchId, vote, match, reason = VOTE_CLOSED))
      }
      val now = nowMillis()
      if (!isExpired(vote, now) && !match.isComplete) {
        return@runTx TxOutcome.Ok(castResult(matchId, vote, match, reason = NOT_YET_EXPIRED))
      }
      TxOutcome.Ok(settleExpired(tx, matchRef, matchId, match, vote))
    }
  }

  // ── helpers ───────────────────────────────────────────────────────

  /** A round is live while it has started and not yet completed. */
  private fun isRoundActive(match: MatchDoc): Boolean =
    match.currentRound >= 1 && (match.completedRound ?: 0) < match.currentRound

  private fun hasLiveDisconnectBallot(match: MatchDoc): Boolean =
    match.disconnectVote.values.any {
      it.phase == DisconnectVotePhase.VOTE || it.phase == DisconnectVotePhase.WAIT
    } || match.manualPause != null

  /**
   * Expired-ballot settlement: resolve against the CURRENT electorate —
   * a unanimous ballot that landed before the deadline still executes the
   * restart; anything else still OPEN at expiry is FAILED_TIMEOUT.
   */
  private fun settleExpired(
    tx: Transaction,
    matchRef: com.google.firebase.firestore.DocumentReference,
    matchId: String,
    match: MatchDoc,
    vote: RestartVoteDoc,
  ): RestartVoteCastResult {
    val engineVote = toEngine(vote)
    val resolved = resolveRestartVote(engineVote, matchComplete = match.isComplete)
    val resolution = if (resolved == RestartStatus.OPEN) RestartStatus.FAILED_TIMEOUT else resolved
    return applyResolution(tx, matchRef, matchId, match, vote, engineVote, resolution)
  }

  /**
   * Writes one resolution: terminal status + ballots on the vote doc, and
   * on PASSED the round-reset field set on the parent (same round number,
   * same dealer, same multiplier — the round simply starts over). Returns
   * the committed result; [RestartVoteCastResult.restarted] marks the
   * execution write.
   */
  private fun applyResolution(
    tx: Transaction,
    matchRef: com.google.firebase.firestore.DocumentReference,
    matchId: String,
    match: MatchDoc,
    vote: RestartVoteDoc,
    updated: RestartVote,
    resolution: RestartStatus,
  ): RestartVoteCastResult {
    val nextVersion = vote.version + 1
    var restarted = false
    if (resolution == RestartStatus.PASSED) {
      val parent = roundResetFields(match).toMutableMap()
      parent["version"] = match.version + 1
      parent["updatedAt"] = FieldValue.serverTimestamp()
      tx.update(matchRef, parent)
      restarted = true
    }
    val mappedVotes = updated.votes.mapValues { (_, v) -> v?.let { RestartVoteDoc.choiceName(it) } }
    tx.update(voteRef(matchId), mapOf(
      "votes" to mappedVotes,
      "status" to restartStatusName(resolution),
      "version" to nextVersion,
    ))
    val committed = vote.copy(
      votes = mappedVotes,
      status = restartStatusName(resolution),
      version = nextVersion,
    )
    return castResult(matchId, committed, match, restarted = restarted)
  }

  /**
   * The current round's reset field set — advanceToNextRound's reset minus
   * the round/dealer/multiplier advance, plus dealtRound rewound so the
   * ordinary dealRound redeals this same round. Cumulative totals,
   * archives, charges and cooldowns are untouched.
   */
  private fun roundResetFields(match: MatchDoc): Map<String, Any?> = mapOf(
    "biddingOpen" to true,
    "bids" to match.seats.keys.associateWith { null },
    "lastBidSeat" to null,
    "biddingCycle" to 0,
    "turn" to MatchDoc.ROUND_RESET_TURN,
    "cardPhase" to MatchDoc.ROUND_RESET_CARD_PHASE,
    "cardLog" to emptyList<CardLogEntry>(),
    "biddingLog" to emptyList<BiddingLogEntry>(),
    "gameState" to GameState(initialized = true, dealtRound = match.currentRound - 1).toFields(),
    "restartCount" to (match.restartCount + 1),
  )

  /** The stored ballot's deadline (server createdAt + the 15 s window), or null while the server timestamp is still pending locally — never guessed. */
  private fun deadlineMillisOf(vote: RestartVoteDoc): Long? =
    vote.createdAtMillis?.plus(RestartRound.voteWindowSec * 1_000L)

  private fun isExpired(vote: RestartVoteDoc, now: Long): Boolean =
    deadlineMillisOf(vote)?.let { now >= it } == true

  private fun readMatch(
    tx: Transaction,
    matchRef: com.google.firebase.firestore.DocumentReference,
  ): MatchDoc? {
    val snap = tx.getBlocking(matchRef)
    if (!snap.exists()) return null
    return MatchDoc.fromFields(snap.data ?: emptyMap())
  }

  private fun readVote(
    tx: Transaction,
    matchId: String,
  ): RestartVoteDoc? {
    val snap = tx.getBlocking(voteRef(matchId))
    if (!snap.exists()) return null
    return RestartVoteDoc.fromFields(snap.data ?: emptyMap())
  }

  private fun readVoteKickOpen(
    tx: Transaction,
    matchId: String,
  ): Boolean {
    val snap = tx.getBlocking(voteKickRef(matchId))
    if (!snap.exists()) return false
    val doc = VoteKickDoc.fromFields(snap.data ?: emptyMap()) ?: return false
    return doc.status == VoteKickDoc.STATUS_OPEN
  }

  private fun toEngine(vote: RestartVoteDoc): RestartVote = RestartVote(
    initiatorSeat = vote.initiatorSeat,
    votes = vote.votes.mapValues { (_, v) -> v?.let { RestartVoteDoc.choiceOf(it) } },
    status = when (vote.status) {
      RestartVoteDoc.STATUS_PASSED -> RestartStatus.PASSED
      RestartVoteDoc.STATUS_FAILED_NO -> RestartStatus.FAILED_NO
      RestartVoteDoc.STATUS_FAILED_TIMEOUT -> RestartStatus.FAILED_TIMEOUT
      else -> RestartStatus.OPEN
    },
    roundOpened = vote.roundOpened,
  )

  private fun restartStatusName(status: RestartStatus): String = when (status) {
    RestartStatus.OPEN -> RestartVoteDoc.STATUS_OPEN
    RestartStatus.PASSED -> RestartVoteDoc.STATUS_PASSED
    RestartStatus.FAILED_NO -> RestartVoteDoc.STATUS_FAILED_NO
    RestartStatus.FAILED_TIMEOUT -> RestartVoteDoc.STATUS_FAILED_TIMEOUT
  }

  private fun castResult(
    matchId: String,
    vote: RestartVoteDoc,
    match: MatchDoc,
    reason: String? = null,
    restarted: Boolean = false,
  ): RestartVoteCastResult {
    val engineVotes = vote.votes.mapValues { (_, v) -> v?.let { RestartVoteDoc.choiceOf(it) } }
    return RestartVoteCastResult(
      matchId = matchId,
      vote = vote,
      resolution = vote.status,
      yesCount = engineVotes.count { (_, v) -> v == RestartChoice.YES },
      eligibleCount = vote.votes.size,
      reason = reason,
      restarted = restarted,
    )
  }
}
