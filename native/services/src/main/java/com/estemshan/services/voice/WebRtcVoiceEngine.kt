package com.estemshan.services.voice

import android.content.Context
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * Thin WebRTC lifecycle wrapper for the V1 voice spike (ADR 0004).
 *
 * Owns the process-wide factory, one audio source and the local push-to-talk
 * track. "Muted by default" and "mic open only while held" are mechanical
 * here, not a UI convention: the track starts disabled and is enabled only by
 * [setPushToTalk].
 *
 * SDP negotiation and remote-track playback belong to the two-device spike;
 * this class does not pretend they are verified.
 */
class WebRtcVoiceEngine(context: Context) : AutoCloseable {
  private val factory: PeerConnectionFactory
  private val audioSource: AudioSource
  val localAudioTrack: AudioTrack

  init {
    PeerConnectionFactory.initialize(
      PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
        .createInitializationOptions(),
    )
    factory = PeerConnectionFactory.builder()
      .setAudioDeviceModule(
        JavaAudioDeviceModule.builder(context.applicationContext).createAudioDeviceModule(),
      )
      .createPeerConnectionFactory()
    audioSource = factory.createAudioSource(MediaConstraints())
    localAudioTrack = factory.createAudioTrack(LOCAL_TRACK_ID, audioSource)
    localAudioTrack.setEnabled(false)
  }

  /** Push-to-talk: held = transmit, released = silent. */
  fun setPushToTalk(held: Boolean) {
    localAudioTrack.setEnabled(VoiceRoomPolicy.micEnabled(held))
  }

  fun isMuted(): Boolean = !localAudioTrack.enabled()

  /**
   * One mesh leg. The returned connection already has the local track added;
   * the caller drives offer/answer and remote-track handling.
   */
  fun createPeerConnection(observer: PeerConnection.Observer): PeerConnection {
    val config = PeerConnection.RTCConfiguration(defaultIceServers())
    config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
    val connection = requireNotNull(factory.createPeerConnection(config, observer)) {
      "PeerConnectionFactory returned null"
    }
    connection.addTrack(localAudioTrack)
    return connection
  }

  override fun close() {
    localAudioTrack.dispose()
    audioSource.dispose()
    factory.dispose()
  }

  companion object {
    const val LOCAL_TRACK_ID = "estemshan-voice"
    const val STUN_URL = "stun:stun.l.google.com:19302"

    /** V1 uses public STUN only; TURN is deferred to v1.1 (ADR 0004). */
    fun defaultIceServers(): List<PeerConnection.IceServer> =
      listOf(PeerConnection.IceServer.builder(STUN_URL).createIceServer())
  }
}
