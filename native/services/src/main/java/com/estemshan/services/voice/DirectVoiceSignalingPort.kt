package com.estemshan.services.voice

/**
 * Directed signaling for a room mesh: a sender writes only under its own uid
 * (`voice/$roomId/peers/$fromUid/to/$toUid`), which is what the published
 * UID-scoped rules authorize. Recipients watch the node addressed to them.
 */
interface DirectVoiceSignalingPort {
  suspend fun publishTo(
    roomId: String,
    fromUid: String,
    toUid: String,
    signal: VoiceSignal,
  )

  fun observeFrom(
    roomId: String,
    fromUid: String,
    toUid: String,
    onChange: (VoiceSignal?) -> Unit,
  ): AutoCloseable

  /** Cleanup on a normal leave and on a dropped socket. */
  suspend fun remove(roomId: String, uid: String)

  suspend fun removeOnDisconnect(roomId: String, uid: String)
}
