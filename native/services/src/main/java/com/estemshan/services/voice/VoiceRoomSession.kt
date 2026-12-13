package com.estemshan.services.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import java.util.concurrent.ConcurrentHashMap

/**
 * The room's voice mesh (ADR 0004): at most four speakers, one [VoiceSession]
 * per other speaker, all push-to-talk through one shared [WebRtcVoiceEngine].
 *
 * Direction is deterministic (`selfUid < peerUid` offers) so every device
 * derives the same roles from the same roster. Signaling is directed:
 * `voice/$roomId/peers/$fromUid/to/$toUid`, which matches the published rules.
 *
 * Callers own the engine lifecycle through [close]; no Firebase or Android UI
 * type leaks into this class beyond the signaling seam.
 */
class VoiceRoomSession(
  private val engine: WebRtcVoiceEngine,
  private val signaling: DirectVoiceSignalingPort,
  private val roomId: String,
  private val selfUid: String,
  peerUids: List<String>,
  private val onError: (String) -> Unit = {},
  private val onMicStates: (Map<String, Boolean>) -> Unit = {},
) : AutoCloseable {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val legs = mutableMapOf<String, Leg>()
  private val sessions = mutableMapOf<String, VoiceSession>()
  private val observers = mutableListOf<AutoCloseable>()
  private val remoteTracks = ConcurrentHashMap<String, AudioTrack>()

  @Volatile private var pushToTalkHeld = false

  @Volatile private var muteAllActive = false

  val peerCount: Int get() = sessions.size

  init {
    require(selfUid.isNotBlank()) { "voice needs a signed-in uid" }
    val peers = peerUids.filter { it.isNotBlank() && it != selfUid }.distinct()
    require(VoiceRoomPolicy.canJoin(roomId, isRanked = false, currentSpeakers = peers.size)) {
      "voice allows at most ${VoiceRoomPolicy.MAX_SPEAKERS} speakers"
    }
    peers.forEach { peerUid ->
      val leg = Leg(peerUid, isOfferer = selfUid < peerUid)
      val session = VoiceSession(engine, leg)
      leg.session = session
      sessions[peerUid] = session
      observers += signaling.observeFrom(roomId, peerUid, selfUid) { leg.onRemoteSignal(it) }
      if (leg.isOfferer) session.createOffer()
    }
    if (peers.isNotEmpty()) {
      observers += signaling.observeMicStates(roomId, peers) { states ->
        onMicStates(states.toMap())
      }
    }
    // A crashed app must not leave its SDP/ICE node behind; the server
    // removes this user's whole peer node when the socket drops.
    scope.launch {
      runCatching { withTimeout(10_000) { signaling.removeOnDisconnect(roomId, selfUid) } }
    }
  }

  /**
   * Push-to-talk: held = transmit, released = silent. The engine call is
   * unchanged; the held state is also published on this device's `micOn`
   * leaf so peers can render a truthful mic icon. A failed publish is
   * reported like any signaling failure and never wedges push-to-talk.
   */
  fun setPushToTalk(held: Boolean) {
    engine.setPushToTalk(VoiceRoomPolicy.micEnabled(held))
    if (pushToTalkHeld == held) return
    pushToTalkHeld = held
    scope.launch {
      runCatching {
        signaling.publishMicState(roomId, selfUid, held)
      }.onFailure { onError("voice signaling failed") }
    }
  }

  /**
   * Local output mute only: silences playback of every remote track on THIS
   * device. Peers are never signalled and the local track is never touched.
   */
  fun setMuteAllActive(active: Boolean) {
    muteAllActive = active
    remoteTracks.values.forEach { track ->
      runCatching { track.setEnabled(!active) }
    }
  }

  fun isMuted(): Boolean = engine.isMuted()

  override fun close() {
    observers.forEach { runCatching { it.close() } }
    sessions.values.forEach { runCatching { it.close() } }
    // Best-effort: clear the mic leaf first; the node removal that follows
    // is the backstop (and removeOnDisconnect covers a crash).
    runCatching {
      runBlocking { withTimeout(10_000) { signaling.publishMicState(roomId, selfUid, false) } }
    }
    // Normal leave: remove the signaling node before cancelling the scope,
    // so no SDP/ICE metadata survives the room. Best-effort only.
    runCatching {
      runBlocking { withTimeout(10_000) { signaling.remove(roomId, selfUid) } }
    }
    scope.cancel()
    engine.close()
  }

  private inner class Leg(
    private val peerUid: String,
    val isOfferer: Boolean,
  ) : VoiceSession.Listener {
    lateinit var session: VoiceSession
    private var localDescription: String? = null
    private val candidates = mutableListOf<String>()
    private var appliedSdp: String? = null
    private val appliedCandidates = mutableSetOf<String>()

    override fun onLocalDescription(description: SessionDescription) {
      localDescription = description.description
      publish()
    }

    override fun onIceCandidate(candidate: IceCandidate) {
      candidates.add(VoiceSignalCodec.serialize(candidate))
      publish()
    }

    override fun onIceGatheringComplete() = Unit

    override fun onRemoteTrack(track: AudioTrack) {
      remoteTracks[peerUid] = track
      runCatching { track.setEnabled(!muteAllActive) }
    }

    override fun onRemoteDescriptionSet() = Unit

    override fun onConnectionState(state: PeerConnection.PeerConnectionState) {
      if (state == PeerConnection.PeerConnectionState.FAILED) {
        onError("voice peer unreachable")
      }
    }

    override fun onError(message: String) = this@VoiceRoomSession.onError(message)

    fun onRemoteSignal(signal: VoiceSignal?) {
      if (signal == null) return
      val sdp = signal.sdp
      if (!sdp.isNullOrBlank() && sdp != appliedSdp) {
        appliedSdp = sdp
        val type = if (isOfferer) SessionDescription.Type.ANSWER else SessionDescription.Type.OFFER
        session.setRemoteDescription(SessionDescription(type, sdp))
      }
      signal.candidates?.values?.forEach { value ->
        if (appliedCandidates.add(value)) {
          runCatching { session.addIceCandidate(VoiceSignalCodec.deserialize(value)) }
            .onFailure { onError("bad voice candidate") }
        }
      }
    }

    private fun publish() {
      val description = localDescription
      if (description.isNullOrBlank()) return
      val map = mutableMapOf<String, String>()
      candidates.forEachIndexed { index, value -> map["c$index"] = value }
      val signal = VoiceSignal().apply {
        sdp = description
        candidates = map
        updatedAt = System.currentTimeMillis()
      }
      scope.launch {
        runCatching {
          signaling.publishTo(roomId, selfUid, peerUid, signal)
        }.onFailure { onError("voice signaling failed") }
      }
    }
  }
}
