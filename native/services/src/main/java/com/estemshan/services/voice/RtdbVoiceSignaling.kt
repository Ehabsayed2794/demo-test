package com.estemshan.services.voice

import android.util.Log
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.tasks.await

/**
 * Realtime Database implementation of [VoiceSignalingPort] (ADR 0004).
 *
 * Writes under `voice/$roomId/peers/$uid` only. Firestore is never touched —
 * its rules are frozen and its free reads belong to login and the game.
 */
class RtdbVoiceSignaling(private val database: FirebaseDatabase) :
  VoiceSignalingPort,
  DirectVoiceSignalingPort {
  companion object {
    private const val TAG = "RtdbVoiceSignaling"
  }


  override suspend fun publish(roomId: String, uid: String, signal: VoiceSignal) {
    require(signal.isPublishable()) {
      "voice signal needs an sdp and a non-zero updatedAt"
    }
    // Merge, never replace: the same peer node also carries the free-tier
    // displayName child written by RoomNameBoardPort, and a voice publish must
    // not erase another seat's name while a call is starting. No JVM test can
    // assert this here — the repo ships no Firebase SDK fake by design — so
    // RtdbVoiceSignalingDeviceTest is the authoritative preservation check.
    database.getReference(VoiceSignalingPaths.peer(roomId, uid))
      .updateChildren(signalMap(signal))
      .await()
  }

  override suspend fun remove(roomId: String, uid: String) {
    database.getReference(VoiceSignalingPaths.peer(roomId, uid))
      .removeValue()
      .await()
  }

  override suspend fun removeOnDisconnect(roomId: String, uid: String) {
    database.getReference(VoiceSignalingPaths.peer(roomId, uid))
      .onDisconnect()
      .removeValue()
      .await()
  }

  override fun observe(
    roomId: String,
    peerUid: String,
    onChange: (VoiceSignal?) -> Unit,
  ): AutoCloseable {
    val ref = database.getReference(VoiceSignalingPaths.peer(roomId, peerUid))
    val listener = object : ValueEventListener {
      override fun onDataChange(snapshot: DataSnapshot) {
        onChange(signalFrom(snapshot))
      }

      override fun onCancelled(error: DatabaseError) {
        // A denied read (rules) or a lost connection is "no signal", not a
        // crash: the caller can keep listening and retry on the next event.
        Log.w(TAG, "voice read cancelled at $roomId/$peerUid: ${error.message}")
        onChange(null)
      }
    }
    ref.addValueEventListener(listener)
    return AutoCloseable { ref.removeEventListener(listener) }
  }

  override suspend fun publishTo(
    roomId: String,
    fromUid: String,
    toUid: String,
    signal: VoiceSignal,
  ) {
    require(signal.isPublishable()) {
      "voice signal needs an sdp and a non-zero updatedAt"
    }
    database.getReference(VoiceSignalingPaths.signal(roomId, fromUid, toUid))
      .setValue(signalMap(signal))
      .await()
  }

  override fun observeFrom(
    roomId: String,
    fromUid: String,
    toUid: String,
    onChange: (VoiceSignal?) -> Unit,
  ): AutoCloseable {
    val ref = database.getReference(VoiceSignalingPaths.signal(roomId, fromUid, toUid))
    val listener = object : ValueEventListener {
      override fun onDataChange(snapshot: DataSnapshot) = onChange(signalFrom(snapshot))

      override fun onCancelled(error: DatabaseError) {
        Log.w(TAG, "voice read cancelled at $roomId/$fromUid/to/$toUid: ${error.message}")
        onChange(null)
      }
    }
    ref.addValueEventListener(listener)
    return AutoCloseable { ref.removeEventListener(listener) }
  }

  override suspend fun publishMicState(roomId: String, uid: String, micOn: Boolean) {
    // Leaf only, never the peer node: a mic write cannot erase the displayName
    // or SDP fields that share this node.
    database.getReference(VoiceSignalingPaths.micOnPath(roomId, uid))
      .setValue(micOn)
      .await()
  }

  override fun observeMicStates(
    roomId: String,
    peerUids: List<String>,
    onChange: (Map<String, Boolean>) -> Unit,
  ): AutoCloseable {
    if (peerUids.isEmpty()) return AutoCloseable { }

    // One listener per seat, all feeding one immutable snapshot — the same
    // pattern as RtdbRoomNames.observe. Self is included when passed;
    // filtering it out is the caller's job.
    val current = LinkedHashMap<String, Boolean>()
    val cleanups = mutableListOf<() -> Unit>()
    peerUids.distinct().forEach { uid ->
      val path = runCatching { VoiceSignalingPaths.micOnPath(roomId, uid) }.getOrNull()
        ?: return@forEach
      val ref = database.getReference(path)
      val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
          val micOn = runCatching { snapshot.getValue(Boolean::class.java) }.getOrNull()
          if (micOn == null) current.remove(uid) else current[uid] = micOn
          onChange(current.toMap())
        }

        override fun onCancelled(error: DatabaseError) {
          // A denied read is "no mic state", never a crash or a stale value.
          Log.w(TAG, "mic state read cancelled at $roomId/$uid: ${error.message}")
          current.remove(uid)
          onChange(current.toMap())
        }
      }
      ref.addValueEventListener(listener)
      cleanups += { ref.removeEventListener(listener) }
    }
    if (cleanups.isEmpty()) return AutoCloseable { }
    return AutoCloseable { cleanups.forEach { cancel -> cancel() } }
  }

  private fun signalMap(signal: VoiceSignal): Map<String, Any?> {
    val value = mutableMapOf<String, Any?>(
      "sdp" to signal.sdp,
      "updatedAt" to signal.updatedAt,
    )
    signal.candidates?.let { value["candidates"] = it }
    return value
  }

  /**
   * Read known fields explicitly: bean deserialization is stricter than needed
   * here and is confused by `isPublishable()`. A malformed node is "no signal",
   * never a main-thread crash.
   */
  private fun signalFrom(snapshot: DataSnapshot): VoiceSignal? {
    val sdp = runCatching { snapshot.child("sdp").getValue(String::class.java) }.getOrNull()
    if (sdp.isNullOrBlank()) return null
    val candidates = mutableMapOf<String, String>()
    snapshot.child("candidates").children.forEach { child ->
      val key = child.key
      val value = runCatching { child.getValue(String::class.java) }.getOrNull()
      if (key != null && value != null) candidates[key] = value
    }
    val updatedAt = runCatching {
      snapshot.child("updatedAt").getValue(Long::class.javaObjectType)
    }.getOrNull() ?: 0L
    return VoiceSignal().apply {
      this.sdp = sdp
      this.candidates = candidates
      this.updatedAt = updatedAt
    }
  }
}
