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
 * the Firestore deletes and the claim write cannot double-charge anything.
 *
 * Scope: ONLY the caller's own top-level account documents plus the caller's
 * Auth identity. No room, match, match subcollection, audit ledger or other
 * player's document is ever deleted — those belong to other players or are
 * append-only evidence. The web-resource URL is an owner follow-up; this code
 * never invents one.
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

    // Firestore first: the Auth identity is deleted last, because deleting it
    // makes this callable unreachable for any retry.
    val removed = db.deleteOwnDocuments(uid)
    val authDeleted = db.deleteAuthIdentity(uid)
    db.writeClaim(
      uid,
      linkedMapOf(
        "schemaVersion" to 1,
        "removed" to removed.size,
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
