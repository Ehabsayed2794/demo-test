package com.estemshan.functions

import kotlinx.coroutines.await

/**
 * Admin-SDK implementation of [RoomNamesDb] - two reads and no writes.
 *
 * The Admin SDK bypasses `firestore.rules`, which is exactly why this is the
 * only way a client can learn another seat's name: the rules keep
 * `players/{uid}` owner-read-only and deny `list`. The caller's identity still
 * comes from the verified callable request, never from a document, and
 * [roomNamesOnce] gates on the room's own roster before any profile is read.
 */
class AdminRoomNamesDb : RoomNamesDb {
  init { ensureDefaultAdminApp() }

  private val db = getFirestore()

  override suspend fun readRoom(roomId: String): Map<String, Any?>? {
    val snap = db.collection(COLLECTION_ROOMS).doc(roomId).get().await()
    if (!snap.exists) return null
    @Suppress("UNCHECKED_CAST")
    return dynamicToKotlin(snap.data()) as? Map<String, Any?>
  }

  override suspend fun readPlayer(uid: String): Map<String, Any?>? {
    val snap = db.collection(COLLECTION_PLAYERS).doc(uid).get().await()
    if (!snap.exists) return null
    @Suppress("UNCHECKED_CAST")
    return dynamicToKotlin(snap.data()) as? Map<String, Any?>
  }

  private companion object {
    const val COLLECTION_ROOMS = "rooms"
    const val COLLECTION_PLAYERS = "players"
  }
}
