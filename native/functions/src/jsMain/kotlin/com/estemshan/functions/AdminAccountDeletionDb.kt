package com.estemshan.functions

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.promise

/**
 * Admin-SDK implementation of [AccountDeletion.Db]. Every collection it
 * touches is either keyed by the VERIFIED uid or is the deletion claim itself
 * (also keyed by that uid) — no room, match, ledger or other player document
 * is in scope. The Admin path needs no rules change: clients are denied by
 * the catch-all rule and this code bypasses rules by design.
 */
class AdminAccountDeletionDb : AccountDeletion.Db {

  init {
    ensureDefaultAdminApp()
  }

  private val db = getFirestore()
  private val auth = getAuth()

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
  }
}
