package com.estemshan.functions

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.promise

/**
 * Admin-SDK implementation of [AccountDeletion.Db]. Every Firestore
 * collection it touches is either keyed by the VERIFIED uid or is the
 * deletion claim itself (also keyed by that uid), and the only Realtime
 * Database node it removes is that same uid's `voice/{roomId}/peers/{uid}` —
 * no room, match, ledger or other player document or node is in scope. The
 * Admin path needs no rules change: clients are denied by the catch-all rule
 * and this code bypasses rules by design.
 */
class AdminAccountDeletionDb : AccountDeletion.Db {

  init {
    ensureDefaultAdminApp()
  }

  private val db = getFirestore()
  private val auth = getAuth()
  private val rtdb = getDatabase()

  private fun claimRef(uid: String): DocRef =
    db.collection(AccountDeletion.CLAIM_COLLECTION).doc(uid)

  override suspend fun readClaim(uid: String): Map<String, Any?>? {
    val snap = claimRef(uid).get().await()
    if (!snap.exists) return null
    @Suppress("UNCHECKED_CAST")
    return dynamicToKotlin(snap.data()) as? Map<String, Any?>
      ?: throw AuthorityError(
        "failed-precondition",
        "deleteAccount: deletion record for this player is malformed.",
      )
  }

  override suspend fun deleteOwnDocuments(uid: String): List<String> {
    val refs = AccountDeletion.OWN_DOCUMENTS.map { collection ->
      collection to db.collection(collection).doc(uid)
    }
    db.runTransaction { tx ->
      TxScope.promise {
        // Deletes are idempotent: a retried call after a crash simply deletes
        // nothing. All of them commit together with no interleaved read.
        refs.forEach { (_, ref) -> tx.delete(ref) }
      }
    }.await()
    return refs.map { (collection, _) -> collection }
  }

  /**
   * V1 voice signaling cleanup (ADR 0004): enumerates `voice` rooms and, for
   * each one, removes ONLY `voice/{roomId}/peers/{uid}` for the verified uid.
   * Never removes a room root, another uid's peer node, or any match/ledger
   * data. Idempotent: an absent node is counted as 0 and a second call
   * removes nothing new. Any Realtime Database error fails closed as an
   * [AuthorityError] BEFORE the Auth identity is deleted (the caller runs
   * this first), so a retry can still reach the callable.
   */
  override suspend fun deleteVoiceSignals(uid: String): Int {
    // A uid is a Firebase key, but this is the one path-building input: a
    // separator would silently address a different node than the rules
    // authorize. Fail closed rather than delete the wrong subtree.
    if (!isValidRtdbKey(uid)) {
      throw AuthorityError(
        "invalid-argument",
        "deleteAccount: the player id is not a usable voice signaling key.",
      )
    }
    return try {
      val rooms = ArrayList<String>()
      rtdb.ref(VOICE_ROOT).once("value").await().forEach { room ->
        room.key?.let { rooms += it }
        false
      }
      var removed = 0
      for (roomId in rooms) {
        val peer = rtdb.ref(VOICE_ROOT).child(roomId).child(PEERS).child(uid)
        if (peer.once("value").await().exists()) {
          peer.remove().await()
          removed++
        }
      }
      removed
    } catch (e: dynamic) {
      throw AuthorityError(
        "internal",
        "deleteAccount: the voice signaling store rejected the deletion.",
      )
    }
  }

  override suspend fun deleteAuthIdentity(uid: String): Boolean = try {
    auth.deleteUser(uid).await()
    true
  } catch (e: dynamic) {
    // A retry after the identity was already removed is a success, not a
    // failure: the Firestore claim and deletes have already committed.
    if ((e?.code as? String) == "auth/user-not-found") {
      false
    } else {
      throw AuthorityError("internal", "deleteAccount: the identity store rejected the deletion.")
    }
  }

  override suspend fun writeClaim(uid: String, record: Map<String, Any?>) {
    val plain = toPlain(record)
    db.runTransaction { tx ->
      TxScope.promise { tx.set(claimRef(uid), plain) }
    }.await()
  }

  private companion object {
    val TxScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The voice signaling root ADR 0004 defines: `voice/{roomId}/peers/{uid}`. */
    const val VOICE_ROOT = "voice"
    const val PEERS = "peers"

    /** Firebase keys cannot contain these; a uid containing one is refused. */
    val FORBIDDEN_KEY_CHARS = charArrayOf('.', '#', '$', '[', ']', '/')

    fun isValidRtdbKey(value: String): Boolean =
      value.isNotEmpty() && value.none { it in FORBIDDEN_KEY_CHARS }
  }
}
