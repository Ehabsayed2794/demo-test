package com.estemshan.functions

/**
 * V1 account deletion (owner ruling 2026-12-01 §6) — the firebase-free core
 * behind the [deleteAccount] callable. The callable verifies the caller's
 * identity at the boundary; this object never trusts a client-supplied uid:
 * [CallableAuth.decide] resolves the uid from the verified request and only
 * uses a body uid to assert ownership (a mismatch is permission-denied).
 *
 * Exactly-once: a claim document keyed by the verified uid is read before
 * anything is deleted. A retry replays the recorded outcome without another
 * delete; every individual deletion is itself idempotent, so a crash between
 * the deletes and the claim write cannot double-charge anything.
 *
 * Scope: ONLY the caller's own top-level account documents, the caller's own
 * voice signaling peer nodes (`voice/{roomId}/peers/{uid}` in Realtime
 * Database, ADR 0004) and the caller's Auth identity. No room, match, match
 * subcollection, audit ledger, voice room root or other player's document or
 * node is ever deleted — those belong to other players or are append-only
 * evidence. The web-resource URL is an owner follow-up; this code never
 * invents one.
 *
 * Deletion order is deliberate: Firestore own-documents, then voice
 * signaling, then the Auth identity, then the claim. The Auth identity is
 * deleted last because deleting it makes the callable unreachable for a
 * retry; a failure in any earlier step leaves the identity intact and throws
 * [AuthorityError] (fail closed) with the claim unwritten, so a retry can
 * finish the job.
 */
object AccountDeletion {

  /** The claim namespace is admin-only by construction (no rules entry). */
  const val CLAIM_COLLECTION = "accountDeletions"

  /** Caller-owned top-level documents. Design-only collections are harmless if absent. */
  val OWN_DOCUMENTS: List<String> = listOf(
    "players", "inventory", "rankedSearches", "dailyRewards",
  )

  interface Db {
    suspend fun readClaim(uid: String): Map<String, Any?>?
    /** Deletes exactly the caller-owned documents; returns their collection names. */
    suspend fun deleteOwnDocuments(uid: String): List<String>
    /**
     * Removes ONLY [uid]'s voice signaling peer nodes
     * (`voice/{roomId}/peers/{uid}`) across every voice room; returns how
     * many nodes were actually removed. Idempotent: a second call removes
     * nothing and returns 0. Never removes a room root or another uid's node.
     */
    suspend fun deleteVoiceSignals(uid: String): Int
    /** True when an identity existed and was deleted; false when already absent. */
    suspend fun deleteAuthIdentity(uid: String): Boolean
    suspend fun writeClaim(uid: String, record: Map<String, Any?>)
  }

  /**
   * The claimed uid is OPTIONAL: when absent, the verified identity alone
   * determines what is deleted. A present non-string or blank uid is corrupt
   * input and fails closed before any read or write.
   */
  private fun claimedUidOf(request: CallableRequest): String? {
    val fields = dynamicToKotlin(request.data) as? Map<*, *> ?: return null
    return when (val raw = fields["uid"]) {
      null -> null
      is String -> raw.takeIf { it.isNotBlank() }
        ?: throw AuthorityError("invalid-argument", "deleteAccount: uid must not be blank.")
      else -> throw AuthorityError("invalid-argument", "deleteAccount: uid must be a string.")
    }
  }

  suspend fun deleteOnce(db: Db, request: CallableRequest): Map<String, Any?> {
    val decision = CallableAuth.decide(request, claimedUidOf(request))
    val uid = when (decision) {
      is CallableAuth.Decision.Allowed -> decision.uid
      is CallableAuth.Decision.Denied ->
        throw AuthorityError(decision.code, decision.message)
    }

    val existing = db.readClaim(uid)
    if (existing != null) {
      return linkedMapOf(
        "ok" to true,
        "deleted" to true,
        "replayed" to true,
        "removed" to ((existing["removed"] as? Number)?.toInt() ?: 0),
      )
    }

    // Firestore first, then voice signaling, then the Auth identity: deleting
    // the identity makes this callable unreachable for any retry, so every
    // other deletion (and the claim below) must already be done. A throw from
    // any step leaves the identity intact and the claim unwritten.
    val removed = db.deleteOwnDocuments(uid)
    val voiceSignalsRemoved = db.deleteVoiceSignals(uid)
    val authDeleted = db.deleteAuthIdentity(uid)
    db.writeClaim(
      uid,
      linkedMapOf(
        "schemaVersion" to 1,
        "removed" to removed.size,
        "voiceSignalsRemoved" to voiceSignalsRemoved,
        "authDeleted" to authDeleted,
      ),
    )
    return linkedMapOf(
      "ok" to true,
      "deleted" to true,
      "replayed" to false,
      "removed" to removed.size,
    )
  }
}
