package com.estemshan.services.voice

/**
 * Signaling seam. Production uses [RtdbVoiceSignaling]; hermetic tests use a
 * fake, so no test needs a Firebase project or a device.
 */
interface VoiceSignalingPort {
  /** Publishes this user's offer/answer metadata under their own uid. */
  suspend fun publish(roomId: String, uid: String, signal: VoiceSignal)

  /** Removes this user's node (leaving the room or ending push-to-talk). */
  suspend fun remove(roomId: String, uid: String)

  /** Server-side cleanup when the socket drops without a clean leave. */
  suspend fun removeOnDisconnect(roomId: String, uid: String)

  /** Observes one peer's node; returns a handle that removes the listener. */
  fun observe(
    roomId: String,
    peerUid: String,
    onChange: (VoiceSignal?) -> Unit,
  ): AutoCloseable
}
