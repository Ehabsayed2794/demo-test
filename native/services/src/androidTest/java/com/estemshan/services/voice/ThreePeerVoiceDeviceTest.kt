package com.estemshan.services.voice

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.RTCStatsCollectorCallback
import org.webrtc.RTCStatsReport
import org.webrtc.SessionDescription
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Three-speaker room audio on one Android runtime (ADR 0004). Each of the
 * three speakers needs one leg per peer, so this opens six real WebRTC peer
 * connections and drives all three offer/answer exchanges with in-memory
 * signaling. It proves a mesh of three sends and receives audio; it does NOT
 * prove two physical devices or carrier/NAT behaviour.
 */
@RunWith(AndroidJUnit4::class)
class ThreePeerVoiceDeviceTest {

  private class Peer(val expectedRemoteType: SessionDescription.Type) : VoiceSession.Listener {
    var paired: Peer? = null
    var session: VoiceSession? = null
    val descriptionLatch = CountDownLatch(1)
    val remoteDescriptionLatch = CountDownLatch(1)
    val connectedLatch = CountDownLatch(1)
    val errors = Collections.synchronizedList(mutableListOf<String>())

    private val localSdp = AtomicReference<String>()
    private val appliedSdp = AtomicReference<String>()
    private val candidates = mutableListOf<String>()
    private val appliedCandidates = mutableSetOf<String>()
    private val pendingCandidates = mutableListOf<String>()

    override fun onLocalDescription(description: SessionDescription) {
      localSdp.set(description.description)
      descriptionLatch.countDown()
      publish()
    }

    override fun onIceCandidate(candidate: IceCandidate) {
      candidates.add(VoiceSignalCodec.serialize(candidate))
      publish()
    }

    override fun onIceGatheringComplete() = Unit

    override fun onRemoteTrack(track: AudioTrack) = Unit

    override fun onRemoteDescriptionSet() {
      remoteDescriptionLatch.countDown()
      // The answerer must answer as soon as the offer is installed; the test
      // cannot call createAnswer for six legs at the right moment itself.
      if (expectedRemoteType == SessionDescription.Type.OFFER) session?.createAnswer()
      synchronized(pendingCandidates) {
        pendingCandidates.forEach { addCandidate(it) }
        pendingCandidates.clear()
      }
    }

    override fun onConnectionState(state: PeerConnection.PeerConnectionState) {
      if (state == PeerConnection.PeerConnectionState.CONNECTED) connectedLatch.countDown()
    }

    override fun onError(message: String) {
      errors.add(message)
    }

    fun onRemote(signal: VoiceSignal?) {
      if (signal == null) return
      val sdp = signal.sdp
      if (!sdp.isNullOrBlank() && sdp != appliedSdp.get()) {
        appliedSdp.set(sdp)
        session?.setRemoteDescription(SessionDescription(expectedRemoteType, sdp))
      }
      signal.candidates?.values?.forEach { value ->
        if (appliedCandidates.add(value)) {
          if (remoteDescriptionLatch.count == 0L) addCandidate(value)
          else synchronized(pendingCandidates) { pendingCandidates.add(value) }
        }
      }
    }

    private fun addCandidate(value: String) {
      runCatching { session?.addIceCandidate(VoiceSignalCodec.deserialize(value)) }
        .onFailure { errors.add("bad ICE candidate") }
    }

    private fun publish() {
      val sdp = localSdp.get() ?: return
      val map = mutableMapOf<String, String>()
      candidates.forEachIndexed { index, value -> map["c$index"] = value }
      paired?.onRemote(
        VoiceSignal().apply {
          this.sdp = sdp
          this.candidates = map
          updatedAt = System.currentTimeMillis()
        },
      )
    }
  }

  @Test(timeout = 90_000)
  fun threeSpeakersExchangeAudioOverThreePeerConnections() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    runCatching {
      instrumentation.uiAutomation.grantRuntimePermission(
        instrumentation.targetContext.packageName,
        Manifest.permission.RECORD_AUDIO,
      )
    }
    val engine = WebRtcVoiceEngine(instrumentation.targetContext)

    // A offers to B and C; B offers to C. Lexicographic roles match
    // VoiceRoomSession's deterministic offerer choice.
    val aToB = Peer(SessionDescription.Type.ANSWER)
    val bToA = Peer(SessionDescription.Type.OFFER)
    val aToC = Peer(SessionDescription.Type.ANSWER)
    val cToA = Peer(SessionDescription.Type.OFFER)
    val bToC = Peer(SessionDescription.Type.ANSWER)
    val cToB = Peer(SessionDescription.Type.OFFER)

    val peers = listOf(aToB, bToA, aToC, cToA, bToC, cToB)
    val sessions = peers.map { VoiceSession(engine, it) }
    peers.forEachIndexed { index, peer -> peer.session = sessions[index] }
    aToB.paired = bToA
    bToA.paired = aToB
    aToC.paired = cToA
    cToA.paired = aToC
    bToC.paired = cToB
    cToB.paired = bToC

    try {
      assertTrue(engine.isMuted())
      listOf(aToB, aToC, bToC).forEach { it.session!!.createOffer() }

      peers.forEach { peer ->
        assertTrue("description: ${peer.errors}", peer.descriptionLatch.await(15, TimeUnit.SECONDS))
        assertTrue("remote description: ${peer.errors}", peer.remoteDescriptionLatch.await(20, TimeUnit.SECONDS))
      }
      peers.forEach { peer ->
        assertTrue("connection: ${peer.errors}", peer.connectedLatch.await(30, TimeUnit.SECONDS))
      }

      engine.setPushToTalk(true)
      assertFalse(engine.isMuted())
      Thread.sleep(2_000)

      listOf(
        aToB to bToA,
        aToC to cToA,
        bToC to cToB,
      ).forEach { (offerer, answerer) ->
        val sent = bytes(offerer.session!!, "outbound-rtp", "bytesSent")
        val received = bytes(answerer.session!!, "inbound-rtp", "bytesReceived")
        assertTrue("expected sent bytes, got $sent", sent > 0L)
        assertTrue("expected received bytes, got $received", received > 0L)
      }

      engine.setPushToTalk(false)
      assertTrue(engine.isMuted())
      val errors = peers.flatMap { it.errors }
      assertTrue("WebRTC errors: $errors", errors.isEmpty())
    } finally {
      sessions.forEach { runCatching { it.close() } }
      engine.close()
    }
  }

  private fun bytes(session: VoiceSession, type: String, member: String): Long {
    val result = AtomicLong(0L)
    val latch = CountDownLatch(1)
    session.peerConnection.getStats(
      object : RTCStatsCollectorCallback {
        override fun onStatsDelivered(report: RTCStatsReport?) {
          report?.statsMap?.values
            ?.filter { it.type == type }
            ?.forEach { stat ->
              val value = stat.members[member]
              if (value is Number) result.set(value.toLong())
            }
          latch.countDown()
        }
      },
    )
    assertTrue("stats callback never arrived", latch.await(10, TimeUnit.SECONDS))
    return result.get()
  }
}
