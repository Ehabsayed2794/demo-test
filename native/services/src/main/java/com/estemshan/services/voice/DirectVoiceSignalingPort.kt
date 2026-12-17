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

  /**
   * Publish this device's push-to-talk state on its own `micOn` leaf, which
   * the roster reads per seat. Default no-op: existing fakes keep compiling.
   */
  suspend fun publishMicState(roomId: String, uid: String, micOn: Boolean) = Unit

  /**
   * Watch the `micOn` leaf of every uid in [peerUids] as one snapshot map.
   * Default: no observation. Callers filter self out if they do not want it.
   */
  fun observeMicStates(
    roomId: String,
    peerUids: List<String>,
    onChange: (Map<String, Boolean>) -> Unit,
  ): AutoCloseable = AutoCloseable { }

  /** Cleanup on a normal leave and on a dropped socket. */
  suspend fun remove(roomId: String, uid: String)

  suspend fun removeOnDisconnect(roomId: String, uid: String)
}
