package com.estemshan.services.voice

import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription

/**
 * One audio-only WebRTC leg (ADR 0004). It owns no factory and no audio
 * source — those belong to [WebRtcVoiceEngine] and are shared — and only
 * drives SDP/ICE negotiation for a single peer connection.
 *
 * All callbacks arrive on WebRTC's own threads; callers must synchronise.
 * This seam exists so the two-device spike can exercise the real negotiation
 * code instead of reimplementing it inside a test.
 */
class VoiceSession(
  private val engine: WebRtcVoiceEngine,
  private val listener: Listener,
) : AutoCloseable {

  interface Listener {
    /** The local offer/answer is ready and already installed as local description. */
    fun onLocalDescription(description: SessionDescription)

    /** A local ICE candidate to forward to the other peer. */
    fun onIceCandidate(candidate: IceCandidate)

    /** All local ICE candidates have been gathered. */
    fun onIceGatheringComplete()

    /** A remote audio track arrived. */
    fun onRemoteTrack(track: AudioTrack)

    /** We installed the peer's offer/answer. */
    fun onRemoteDescriptionSet()

    /** Peer connection state changed. */
    fun onConnectionState(state: PeerConnection.PeerConnectionState)

    /** A WebRTC callback failed; the caller must surface "voice unavailable now". */
    fun onError(message: String)
  }

  val peerConnection: PeerConnection = engine.createPeerConnection(PeerObserver())

  /** Creates an offer and installs it locally before exposing it for signaling. */
  fun createOffer() {
    peerConnection.createOffer(
      descriptionObserver { description ->
        peerConnection.setLocalDescription(
          localInstallObserver(description),
          description,
        )
      },
      MediaConstraints(),
    )
  }

  /** Creates an answer to a previously installed remote offer. */
  fun createAnswer() {
    peerConnection.createAnswer(
      descriptionObserver { description ->
        peerConnection.setLocalDescription(
          localInstallObserver(description),
          description,
        )
      },
      MediaConstraints(),
    )
  }

  fun setRemoteDescription(description: SessionDescription) {
    peerConnection.setRemoteDescription(
      object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription?) = Unit
        override fun onCreateFailure(error: String?) = listener.onError(error ?: "create failed")
        override fun onSetSuccess() = listener.onRemoteDescriptionSet()
        override fun onSetFailure(error: String?) = listener.onError(error ?: "set failed")
      },
      description,
    )
  }

  fun addIceCandidate(candidate: IceCandidate) {
    // No callback overload is used: a bad candidate is logged by WebRTC and
    // the connection can still succeed on the remaining candidates.
    peerConnection.addIceCandidate(candidate)
  }

  override fun close() {
    peerConnection.close()
  }

  private fun descriptionObserver(onSuccess: (SessionDescription) -> Unit): SdpObserver =
    object : SdpObserver {
      override fun onCreateSuccess(description: SessionDescription?) {
        if (description != null) onSuccess(description)
      }
      override fun onCreateFailure(error: String?) = listener.onError(error ?: "create failed")
      override fun onSetSuccess() = Unit
      override fun onSetFailure(error: String?) = listener.onError(error ?: "set failed")
    }

  private fun localInstallObserver(description: SessionDescription): SdpObserver =
    object : SdpObserver {
      override fun onCreateSuccess(unused: SessionDescription?) = Unit
      override fun onCreateFailure(error: String?) = listener.onError(error ?: "create failed")
      override fun onSetSuccess() = listener.onLocalDescription(description)
      override fun onSetFailure(error: String?) = listener.onError(error ?: "set failed")
    }

  private inner class PeerObserver : PeerConnection.Observer {
    override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
    override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
      if (state == PeerConnection.IceGatheringState.COMPLETE) listener.onIceGatheringComplete()
    }

    override fun onIceCandidate(candidate: IceCandidate?) {
      if (candidate != null) listener.onIceCandidate(candidate)
    }

    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
    override fun onAddStream(stream: MediaStream?) = Unit
    override fun onRemoveStream(stream: MediaStream?) = Unit
    override fun onDataChannel(channel: org.webrtc.DataChannel?) = Unit
    override fun onRenegotiationNeeded() = Unit

    override fun onConnectionChange(state: PeerConnection.PeerConnectionState?) {
      if (state != null) listener.onConnectionState(state)
    }

    override fun onTrack(transceiver: RtpTransceiver?) {
      val track = transceiver?.receiver?.track()
      if (track is AudioTrack) listener.onRemoteTrack(track)
    }

    override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
      val track = receiver?.track()
      if (track is AudioTrack) listener.onRemoteTrack(track)
    }
  }
}
