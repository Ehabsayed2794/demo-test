package com.estemshan.functions

import com.estemshan.engine.DisconnectVoteChoice
import com.estemshan.engine.ManualPauseState
import com.estemshan.engine.RestartRound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.promise

/**
 * Manual Pause vote (owner ruling 2026-12-13) — the I/O + orchestration
 * twin of `DisconnectVoteDb.kt`. The pure decision ([ManualPauseFlow])
 * decides; this file owns the reads, the one transaction per call, and the
 * response maps.
 *
 * **The zero-rules path, again.** `matches/{id}.manualPause` is written
 * here and named by no client-facing validator in `firestore.rules` (the
 * match update dispatch falls through to `false` for it, while the
 * whole-document `allow get` still lets every seat read the marker), and
 * `matches/{id}/manualPauseBallots/{uid}` has NO rules block at all, which
 * makes every ballot admin-only by construction. `firestore.rules` is
 * therefore unchanged for this flow.
 *
 * **One vote at a time.** Opening (and reopening during a pause) reads the
 * two sibling vote documents inside the same transaction — a Restart
 * Round vote inside its window (deadline derived from its server
 * `createdAt`, the stored shape) and any OPEN Vote Kick — and the pure
 * flow refuses while either holds the table, exactly as
 * [DisconnectVoteFlow] refuses to open a disconnect ballot over them.
 */

/** The reads/writes one manual-pause step needs. Injectable for the jsTests. */
interface ManualPauseDb {

  suspend fun readMatch(matchId: String): Map<String, Any?>?

  suspend fun <T> transact(block: suspend (Tx) -> T): T

  interface Tx {
    suspend fun readMatch(matchId: String): Map<String, Any?>?

    /** One ballot's committed fields, normalized, or null when absent. */
    suspend fun readBallot(matchId: String, uid: String): Map<String, Any?>?

    /**
     * True while a Restart Round vote is OPEN inside its stored window.
     * Default false keeps test fakes compiling; the Admin implementation
     * reads the document.
     */
    suspend fun readRestartVoteOpen(matchId: String, nowMillis: Long): Boolean = false

    /** True while a Vote Kick vote stands OPEN. Default false for test fakes. */
    suspend fun readVoteKickOpen(matchId: String): Boolean = false

    fun updateMatch(matchId: String, updates: Map<String, Any?>)

    /**
     * `matches/{matchId}/manualPauseBallots/{uid}` — the ballot, keyed by
     * VOTER like every sibling flow. A replacement write, never a merge.
     */
    fun writeBallot(matchId: String, uid: String, fields: Map<String, Any?>)

    /**
     * Removes a ballot the moment its vote ends (close, settle or a
     * reopen): the next ballot's answers start from empty.
     */
    fun deleteBallot(matchId: String, uid: String)
  }
}

// ── shared pre-checks ────────────────────────────────────────────────────

private fun dynamicMatchId(request: CallableRequest, callable: String): String {
  val data = dynamicToKotlin(request.data) as? Map<*, *>
  val matchId = data?.get("matchId") as? String
  if (matchId.isNullOrEmpty()) {
    throw HttpsError("invalid-argument", "$callable: matchId is required.")
  }
  return matchId
}

private suspend fun requirePlayer(db: ManualPauseDb, request: CallableRequest, matchId: String, callable: String): String {
  val uid = CallableAuth.requireUid(request)
  val fields = db.readMatch(matchId)
    ?: throw HttpsError("not-found", "$callable: match '$matchId' was not found.")
  val players = TimeoutResolution.parsePlayers(fields)
    ?: throw HttpsError(
      "failed-precondition",
      "$callable: match '$matchId' is not a match document.",
    )
  if (uid !in players) {
    throw HttpsError(
      "permission-denied",
      "$callable: you are not a player in match '$matchId'.",
    )
  }
  return uid
}

// ── opening (and reopening during a pause) ───────────────────────────────

/**
 * The gear "Pause" entry point — and, during a granted pause, its
 * continue-playing button (the same call reopens the ballot; the pause
 * stays in force until the reopened ballot settles). The seat a ballot is
 * about does not exist here; the caller's eligibility comes from the
 * document alone.
 */
suspend fun openManualPauseOnce(
  db: ManualPauseDb,
  request: CallableRequest,
  clock: DecisionClock,
): Map<String, Any?> {
  val matchId = dynamicMatchId(request, "openManualPauseVote")
  val uid = requirePlayer(db, request, matchId, "openManualPauseVote")

  return db.transact { tx ->
    val fresh = tx.readMatch(matchId)
      ?: throw HttpsError("not-found", "openManualPauseVote: match '$matchId' was not found.")
    val now = clock.nowMillis()
    val restartVoteOpen = tx.readRestartVoteOpen(matchId, now)
    val voteKickOpen = tx.readVoteKickOpen(matchId)
    when (val open = ManualPauseFlow.open(fresh, uid, now, restartVoteOpen, voteKickOpen)) {
      is ManualPauseFlow.Open.NoWrite -> buildMap {
        put("ok", true)
        put("opened", false)
        put("reason", open.reason)
        put("message", open.message)
      }

      ManualPauseFlow.Open.AlreadyOpen -> buildMap {
        put("ok", true)
        put("opened", false)
        put("already", true)
        put("reason", ManualPauseFlow.Reason.ALREADY_OPEN)
      }

      is ManualPauseFlow.Open.Opened -> {
        val updates = LinkedHashMap<String, Any?>()
        updates[ManualPauseState.FIELD] = open.marker
        updates["version"] = ((fresh["version"] as? Number)?.toInt() ?: 0) + 1
        updates["updatedAt"] = FieldValue.serverTimestamp()
        tx.updateMatch(matchId, updates)
        for (voter in open.ballotDeletes) {
          tx.deleteBallot(matchId, voter)
        }
        buildMap {
          put("ok", true)
          put("opened", true)
          put("changed", true)
          put("matchId", matchId)
          put("action", open.action)
          put(
            "retryAfterMillis",
            (open.deadlineMillis - now).coerceAtLeast(ManualPauseFlow.MIN_RETRY_AFTER_MILLIS),
          )
        }
      }
    }
  }
}

// ── casting one ballot ───────────────────────────────────────────────────

/**
 * Records one eligible human's answer. First answer stands: a retried call
 * is `already` and rewrites nothing.
 */
suspend fun castManualPauseOnce(
  db: ManualPauseDb,
  request: CallableRequest,
  clock: DecisionClock,
): Map<String, Any?> {
  val matchId = dynamicMatchId(request, "castManualPauseVote")
  val data = dynamicToKotlin(request.data) as? Map<*, *>
  val choiceName = data?.get("choice") as? String
  val choice = DisconnectVoteChoice.entries.firstOrNull { it.name == choiceName }
    ?: throw HttpsError(
      "invalid-argument",
      "castManualPauseVote: choice must be ${DisconnectVoteChoice.entries.joinToString(" or ") { it.name }}.",
    )
  val uid = requirePlayer(db, request, matchId, "castManualPauseVote")

  return db.transact { tx ->
    val fresh = tx.readMatch(matchId)
      ?: throw HttpsError("not-found", "castManualPauseVote: match '$matchId' was not found.")
    val now = clock.nowMillis()

    val state = ManualPauseState.parse(fresh[ManualPauseState.FIELD])
    val ballotOpen = state != null && ManualPauseFlow.ballotDeadlineOf(state) != null
    val existing = if (ballotOpen) tx.readBallot(matchId, uid) else null
    val hasExistingBallot = ballotOpen && ManualPauseFlow.ballotChoice(existing) != null

    when (val cast = ManualPauseFlow.cast(fresh, uid, choice, now, hasExistingBallot)) {
      is ManualPauseFlow.Cast.NoWrite -> buildMap {
        put("ok", true)
        put("recorded", false)
        put("reason", cast.reason)
        put("message", cast.message)
      }

      ManualPauseFlow.Cast.AlreadyRecorded -> buildMap {
        put("ok", true)
        put("recorded", true)
        put("already", true)
      }

      is ManualPauseFlow.Cast.Paused -> {
        // Solo direct choice (owner ruling 2026-12-14): no ballot document
        // is written — the pause marker itself is the applied choice.
        val updates = LinkedHashMap<String, Any?>()
        updates[ManualPauseState.FIELD] = cast.marker
        updates["version"] = ((fresh["version"] as? Number)?.toInt() ?: 0) + 1
        updates["updatedAt"] = FieldValue.serverTimestamp()
        tx.updateMatch(matchId, updates)
        for (voter in ManualPauseFlow.electorateUids(fresh)) {
          tx.deleteBallot(matchId, voter)
        }
        buildMap {
          put("ok", true)
          put("recorded", true)
          put("action", ManualPauseFlow.Action.WAITED)
        }
      }

      is ManualPauseFlow.Cast.Resumed -> {
        // Solo direct choice (owner ruling 2026-12-14): resume now — the
        // marker is deleted in this transaction, no ballot is settled.
        val updates = LinkedHashMap<String, Any?>()
        updates[ManualPauseState.FIELD] = FieldValue.delete()
        updates["version"] = ((fresh["version"] as? Number)?.toInt() ?: 0) + 1
        updates["updatedAt"] = FieldValue.serverTimestamp()
        tx.updateMatch(matchId, updates)
        for (voter in ManualPauseFlow.electorateUids(fresh)) {
          tx.deleteBallot(matchId, voter)
        }
        buildMap {
          put("ok", true)
          put("recorded", true)
          put("action", ManualPauseFlow.Action.CONTINUED)
        }
      }

      is ManualPauseFlow.Cast.Recorded -> {
        tx.writeBallot(matchId, uid, ManualPauseState.ballotFields(choice, cast.castAtMillis))
        val updates = LinkedHashMap<String, Any?>()
        updates[ManualPauseState.FIELD] = cast.marker
        updates["version"] = ((fresh["version"] as? Number)?.toInt() ?: 0) + 1
        updates["updatedAt"] = FieldValue.serverTimestamp()
        tx.updateMatch(matchId, updates)
        buildMap {
          put("ok", true)
          put("recorded", true)
        }
      }
    }
  }
}

// ── the resolver poll ────────────────────────────────────────────────────

/**
 * One resolver pass any seated client may drive: closes a due ballot
 * (WAIT grants the 90 s pause from its close; anything else clears the
 * marker) and repeats the ballot when a granted pause expires.
 */
suspend fun resolveManualPauseOnce(
  db: ManualPauseDb,
  request: CallableRequest,
  clock: DecisionClock,
): Map<String, Any?> {
  val matchId = dynamicMatchId(request, "resolveManualPauseVote")
  requirePlayer(db, request, matchId, "resolveManualPauseVote")

  return db.transact { tx ->
    val fresh = tx.readMatch(matchId)
      ?: throw HttpsError("not-found", "resolveManualPauseVote: match '$matchId' was not found.")
    val now = clock.nowMillis()

    val state = ManualPauseState.parse(fresh[ManualPauseState.FIELD])
    val dueDeadline = state?.let { ManualPauseFlow.ballotDeadlineOf(it) }
    val choices = LinkedHashMap<String, DisconnectVoteChoice>()
    if (state != null && dueDeadline != null && now >= dueDeadline) {
      for (voter in ManualPauseFlow.electorateUids(fresh)) {
        val ballot = tx.readBallot(matchId, voter) ?: continue
        ManualPauseFlow.ballotChoice(ballot)?.let { choices[voter] = it }
      }
    }

    val restartVoteOpen = tx.readRestartVoteOpen(matchId, now)
    when (val step = ManualPauseFlow.step(fresh, now, choices, restartVoteOpen)) {
      is ManualPauseFlow.Step.NoWrite -> buildMap {
        put("ok", true)
        put("changed", false)
        put("reason", step.reason)
        put("message", step.message)
        if (step.retryAfterMillis != null) put("retryAfterMillis", step.retryAfterMillis)
      }

      is ManualPauseFlow.Step.Applied -> {
        val updates = LinkedHashMap<String, Any?>()
        if (step.clearMarker) {
          updates[ManualPauseState.FIELD] = FieldValue.delete()
        } else {
          updates[ManualPauseState.FIELD] = step.marker
        }
        updates["version"] = ((fresh["version"] as? Number)?.toInt() ?: 0) + 1
        updates["updatedAt"] = FieldValue.serverTimestamp()
        tx.updateMatch(matchId, updates)
        for (voter in step.ballotDeletes) {
          tx.deleteBallot(matchId, voter)
        }
        buildMap {
          put("ok", true)
          put("changed", true)
          put("matchId", matchId)
          put("action", step.action)
          put("retryAfterMillis", step.retryAfterMillis)
        }
      }
    }
  }
}

/** Admin-SDK implementation. Reads normalize through dynamicToKotlin;
 *  writes normalize through toPlain. */
class AdminManualPauseDb : ManualPauseDb {
  // Before getFirestore() resolves the default app — see ensureDefaultAdminApp.
  init { ensureDefaultAdminApp() }

  private val db = getFirestore()

  private fun matchRef(matchId: String): DocRef = db.collection("matches").doc(matchId)

  /**
   * `matches/{matchId}/manualPauseBallots/{uid}` — NO rules block, hence
   * admin-only by construction (the disconnect ballots' shape).
   */
  private fun ballotRef(matchId: String, uid: String): DocRef =
    matchRef(matchId).collection(ManualPauseState.BALLOT_COLLECTION).doc(uid)

  override suspend fun readMatch(matchId: String): Map<String, Any?>? {
    val snap = matchRef(matchId).get().await()
    if (!snap.exists) return null
    @Suppress("UNCHECKED_CAST")
    return dynamicToKotlin(snap.data()) as? Map<String, Any?>
  }

  override suspend fun <T> transact(block: suspend (ManualPauseDb.Tx) -> T): T {
    val outcome = db.runTransaction { tx ->
      TxScope.promise { block(AdminTx(tx)) }
    }.await()
    @Suppress("UNCHECKED_CAST")
    return outcome as T
  }

  private inner class AdminTx(private val tx: Transaction) : ManualPauseDb.Tx {
    override suspend fun readMatch(matchId: String): Map<String, Any?>? {
      val snap = tx.get(matchRef(matchId)).await()
      if (!snap.exists) return null
      @Suppress("UNCHECKED_CAST")
      return dynamicToKotlin(snap.data()) as? Map<String, Any?>
    }

    override suspend fun readBallot(matchId: String, uid: String): Map<String, Any?>? {
      val snap = tx.get(ballotRef(matchId, uid)).await()
      if (!snap.exists) return null
      @Suppress("UNCHECKED_CAST")
      return dynamicToKotlin(snap.data()) as? Map<String, Any?>
    }

    override suspend fun readRestartVoteOpen(matchId: String, nowMillis: Long): Boolean {
      val ref = matchRef(matchId).collection("restartVote").doc("current")
      val snap = tx.get(ref).await()
      if (!snap.exists) return false
      @Suppress("UNCHECKED_CAST")
      val fields = dynamicToKotlin(snap.data()) as? Map<String, Any?> ?: return false
      if (fields["status"] != "OPEN") return false
      val createdAt = timestampToMillis(fields["createdAt"]) ?: return false
      return nowMillis < createdAt + RestartRound.voteWindowSec * 1_000L
    }

    override suspend fun readVoteKickOpen(matchId: String): Boolean {
      val ref = matchRef(matchId).collection("voteKick").doc("current")
      val snap = tx.get(ref).await()
      if (!snap.exists) return false
      @Suppress("UNCHECKED_CAST")
      val fields = dynamicToKotlin(snap.data()) as? Map<String, Any?> ?: return false
      return fields["status"] == "OPEN"
    }

    override fun updateMatch(matchId: String, updates: Map<String, Any?>) {
      tx.update(matchRef(matchId), toPlain(updates))
    }

    override fun writeBallot(matchId: String, uid: String, fields: Map<String, Any?>) {
      tx.set(ballotRef(matchId, uid), toPlain(fields))
    }

    override fun deleteBallot(matchId: String, uid: String) {
      tx.delete(ballotRef(matchId, uid))
    }
  }

  companion object {
    private val TxScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  }
}
