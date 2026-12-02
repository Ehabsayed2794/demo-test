package com.estemshan.services.voice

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
class RtdbVoiceSignaling(private val database: FirebaseDatabase) : VoiceSignalingPort {

  override suspend fun publish(roomId: String, uid: String, signal: VoiceSignal) {
    require(signal.isPublishable()) {
      "voice signal needs an sdp and a non-zero updatedAt"
    }
    database.getReference(VoiceSignalingPaths.peer(roomId, uid))
      .setValue(signal)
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
        onChange(snapshot.getValue(VoiceSignal::class.java))
      }

      override fun onCancelled(error: DatabaseError) {
        // A denied read (rules) or a lost connection is "no signal", not a
        // crash: the caller can keep listening and retry on the next event.
        onChange(null)
      }
    }
    ref.addValueEventListener(listener)
    return AutoCloseable { ref.removeEventListener(listener) }
  }
}
