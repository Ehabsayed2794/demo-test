package com.estemshan.game.data

import com.estemshan.services.model.normalizeRoomCode
import com.estemshan.services.voice.VoiceSignalingPaths
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.tasks.await

/**
 * Free-tier room name board over Realtime Database.
 *
 * `database.rules.json` already gives `voice/$roomId/peers/$uid` to every
 * signed-in reader and to its own uid for writes. No Cloud Function, no Blaze,
 * no rules change and no room-schema change are needed: a player writes only
 * their own `displayName` child, and the whole roster can read those children.
 *
 * The voice signaling layer shares the same peer node; [RtdbVoiceSignaling]
 * merges its SDP fields instead of replacing the node, so publishing a call
 * cannot erase a name.
 */
object RoomNameBoard {
  const val NAME_CHILD = "displayName"

  /** `voice/{code}/peers/{uid}/displayName`, or null for an unusable input. */
  fun childPath(roomCode: String, uid: String): String? {
    val code = normalizeRoomCode(roomCode)
    val who = uid.trim()
    if (code.isEmpty() || who.isEmpty()) return null
    return runCatching { "${VoiceSignalingPaths.peer(code, who)}/$NAME_CHILD" }.getOrNull()
  }

  /** A trimmed name is usable only when it is non-blank and is not the uid. */
  fun usableName(raw: Any?, uid: String): String? {
    val name = (raw as? String)?.trim() ?: return null
    return name.takeIf { it.isNotEmpty() && it != uid }
  }

  /** Parse a peers snapshot into uid -> usable name. Bad entries are omitted. */
  fun parsePeers(peers: Map<String, Any?>): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    peers.forEach { (uid, value) ->
      val fields = value as? Map<*, *> ?: return@forEach
      usableName(fields[NAME_CHILD], uid)?.let { out[uid] = it }
    }
    return out
  }
}

/**
 * Production [RoomNamesPort] using the existing Realtime Database root.
 * Every public method fails open: no name is an empty map, and a failed write
 * simply leaves whatever the board already held for that seat.
 */
class RtdbRoomNames(
  private val database: FirebaseDatabase,
) : RoomNamesPort {

  override suspend fun publish(roomCode: String, uid: String, name: String) {
    val path = RoomNameBoard.childPath(roomCode, uid) ?: return
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return
    runCatching { database.getReference(path).setValue(trimmed).await() }
  }

  override suspend fun names(roomId: String): Map<String, String?> {
    val code = normalizeRoomCode(roomId)
    if (code.isEmpty()) return emptyMap()
    val root = runCatching { VoiceSignalingPaths.peers(code) }.getOrNull() ?: return emptyMap()
    return runCatching {
      val snapshot: DataSnapshot = database.getReference(root).get().await()
      val peers = LinkedHashMap<String, Any?>()
      snapshot.children.forEach { child ->
        val uid = child.key ?: return@forEach
        peers[uid] = runCatching {
          child.child(RoomNameBoard.NAME_CHILD).getValue(String::class.java)
        }.getOrNull()
      }
      RoomNameBoard.parsePeers(peers)
    }.getOrDefault(emptyMap())
  }
}
