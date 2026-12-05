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
import org.webrtc.SessionDescription
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * "Two peers, one audio track" spike on a single Android runtime (ADR 0004).
 * Both legs run in the same process, so this exercises the real SDP/ICE code
 * and the real WebRTC media path over host candidates. It deliberately does
 * NOT use Firebase: signaling transport and two physical devices are separate
 * gates. No claim of two-device audio is made by this test.
 */
@RunWith(AndroidJUnit4::class)
class VoiceSessionLoopbackDeviceTest {

  private class Recorder : VoiceSession.Listener {
    /** The peer this leg's candidates are trickled to. */
    var other: VoiceSession? = null
    private val ready = java.util.concurrent.atomic.AtomicBoolean(false)
    private val pending = Collections.synchronizedList(mutableListOf<IceCandidate>())
    val description = AtomicReference<SessionDescription>()
    val descriptionLatch = CountDownLatch(1)
    val iceCompleteLatch = CountDownLatch(1)
    val remoteDescriptionLatch = CountDownLatch(1)
    val remoteTrack = AtomicReference<AudioTrack>()
    val trackLatch = CountDownLatch(1)
    val connectedLatch = CountDownLatch(1)
    val errors = Collections.synchronizedList(mutableListOf<String>())

    override fun onLocalDescription(description: SessionDescription) {
      this.description.set(description)
      descriptionLatch.countDown()
    }

    override fun onIceCandidate(candidate: IceCandidate) {
      pending.add(candidate)
      drain()
    }

    override fun onIceGatheringComplete() {
      iceCompleteLatch.countDown()
    }

    override fun onRemoteTrack(track: AudioTrack) {
      remoteTrack.set(track)
      trackLatch.countDown()
    }

    override fun onRemoteDescriptionSet() {
      ready.set(true)
      drain()
      remoteDescriptionLatch.countDown()
    }

    fun attach(session: VoiceSession) {
      other = session
      drain()
    }

    private fun drain() {
      val target = other ?: return
      if (!ready.get()) return
      synchronized(pending) {
        pending.forEach { target.addIceCandidate(it) }
        pending.clear()
      }
    }

    override fun onConnectionState(state: PeerConnection.PeerConnectionState) {
      if (state == PeerConnection.PeerConnectionState.CONNECTED) connectedLatch.countDown()
    }

    override fun onError(message: String) {
      errors.add(message)
    }
  }

  @Test(timeout = 90_000)
  fun twoSessionsNegotiateAndExchangeAudio() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    runCatching {
      instrumentation.uiAutomation.grantRuntimePermission(
        instrumentation.targetContext.packageName,
        Manifest.permission.RECORD_AUDIO,
      )
    }

    val engine = WebRtcVoiceEngine(instrumentation.targetContext)
    val caller = Recorder()
    val callee = Recorder()
    val offerer = VoiceSession(engine, caller)
    val answerer = VoiceSession(engine, callee)
    caller.attach(answerer)
    callee.attach(offerer)
    try {
      assertTrue(engine.isMuted())

      offerer.createOffer()
      assertTrue(caller.descriptionLatch.await(10, TimeUnit.SECONDS))
      val offer = caller.description.get()
      assertTrue(offer.description.contains("m=audio"))

      answerer.setRemoteDescription(offer)
      assertTrue(callee.remoteDescriptionLatch.await(10, TimeUnit.SECONDS))

      answerer.createAnswer()
      assertTrue(callee.descriptionLatch.await(10, TimeUnit.SECONDS))
      offerer.setRemoteDescription(callee.description.get())
      assertTrue(caller.remoteDescriptionLatch.await(10, TimeUnit.SECONDS))

      // Candidates are trickled by the Recorder as soon as each side has a
      // remote description. Waiting for IceGatheringState.COMPLETE is not
      // required and is unreliable when a public STUN server is unreachable.
      assertTrue(caller.connectedLatch.await(30, TimeUnit.SECONDS))
      assertTrue(callee.connectedLatch.await(30, TimeUnit.SECONDS))
      assertTrue(callee.trackLatch.await(10, TimeUnit.SECONDS))
      assertTrue(callee.remoteTrack.get() != null)

      engine.setPushToTalk(true)
      assertFalse(engine.isMuted())
      Thread.sleep(2_000)

      val sent = bytes(offerer, "outbound-rtp", "bytesSent")
      val received = bytes(answerer, "inbound-rtp", "bytesReceived")
      assertTrue("expected audio bytes to be sent, got $sent", sent > 0L)
      assertTrue("expected audio bytes to be received, got $received", received > 0L)

      engine.setPushToTalk(false)
      assertTrue(engine.isMuted())
      assertTrue("WebRTC errors: ${caller.errors + callee.errors}", caller.errors.isEmpty() && callee.errors.isEmpty())
    } finally {
      offerer.close()
      answerer.close()
      engine.close()
    }
  }

  private fun bytes(session: VoiceSession, type: String, member: String): Long {
    val result = AtomicLong(0L)
    val latch = CountDownLatch(1)
    session.peerConnection.getStats(
      object : RTCStatsCollectorCallback {
        override fun onStatsDelivered(report: org.webrtc.RTCStatsReport?) {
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
