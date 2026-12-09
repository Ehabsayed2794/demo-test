package com.estemshan.game.data

import com.estemshan.game.ui.profile.PROFILE_NAME_MAX_LENGTH
import com.estemshan.services.model.normalizeRoomCode
import com.estemshan.services.voice.VoiceSignalingPaths
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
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

  /** The same limit as the Profile field, enforced at the write boundary. */
  fun publishableName(name: String): String? {
    val trimmed = name.trim()
    return trimmed.takeIf {
      it.isNotEmpty() && it.length <= PROFILE_NAME_MAX_LENGTH
    }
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
    // An unvalidated provider label must never reach the shared board just
    // because it is not blank; the Profile field's limit applies here too.
    val trimmed = RoomNameBoard.publishableName(name) ?: return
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

  override fun observe(
    roomCode: String,
    uids: List<String>,
    onChange: (Map<String, String>) -> Unit,
  ): AutoCloseable {
    val code = normalizeRoomCode(roomCode)
    if (code.isEmpty() || uids.isEmpty()) return AutoCloseable { }

    // One listener per seat, all feeding one immutable snapshot. RTDB fires
    // each listener immediately with the current value, so the first emission
    // is the initial board; later edits propagate without a poll tick.
    val current = LinkedHashMap<String, String>()
    val cleanups = mutableListOf<() -> Unit>()
    uids.distinct().forEach { uid ->
      val path = RoomNameBoard.childPath(code, uid) ?: return@forEach
      val ref = database.getReference(path)
      val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
          val name = RoomNameBoard.usableName(
            snapshot.getValue(String::class.java),
            uid,
          )
          if (name == null) current.remove(uid) else current[uid] = name
          onChange(current.toMap())
        }

        override fun onCancelled(error: DatabaseError) {
          // A denied read is "no name", never a crash or a stale value.
          current.remove(uid)
          onChange(current.toMap())
        }
      }
      ref.addValueEventListener(listener)
      cleanups += { ref.removeEventListener(listener) }
    }
    return AutoCloseable { cleanups.forEach { cancel -> cancel() } }
  }
}
