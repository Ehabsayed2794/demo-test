package com.estemshan.services.voice

import android.Manifest
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.estemshan.services.EmulatorSuite
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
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
 * Two signed-in Firebase users negotiate a WebRTC call through the real
 * Realtime Database client against the local Firebase emulator. This is the
 * signaling gate: it proves SDP/ICE travel over the published UID-scoped
 * rules, not just through an in-memory test double.
 */
@RunWith(AndroidJUnit4::class)
class RtdbVoiceSignalingDeviceTest {

  private class Peer(
    private val signaling: VoiceSignalingPort,
    private val uid: String,
    private val roomId: String,
    private val scope: CoroutineScope,
    private val expectedRemoteType: SessionDescription.Type,
  ) : VoiceSession.Listener {
    var target: VoiceSession? = null
    val connectedLatch = CountDownLatch(1)
    val trackLatch = CountDownLatch(1)
    val descriptionLatch = CountDownLatch(1)
    val errors = Collections.synchronizedList(mutableListOf<String>())
    val seenSdp = AtomicReference<String>()

    private val localDescription = AtomicReference<SessionDescription>()
    private val candidates = Collections.synchronizedList(mutableListOf<String>())
    private val appliedSdp = AtomicReference<String>()
    private val appliedCandidates = Collections.synchronizedSet(mutableSetOf<String>())
    val remoteDescriptionLatch = CountDownLatch(1)

    override fun onLocalDescription(description: SessionDescription) {
      localDescription.set(description)
      descriptionLatch.countDown()
      publish()
    }

    override fun onIceCandidate(candidate: IceCandidate) {
      candidates.add(serialize(candidate))
      publish()
    }

    override fun onIceGatheringComplete() = Unit

    override fun onRemoteTrack(track: AudioTrack) {
      trackLatch.countDown()
    }

    override fun onRemoteDescriptionSet() {
      remoteDescriptionLatch.countDown()
    }

    override fun onConnectionState(state: PeerConnection.PeerConnectionState) {
      if (state == PeerConnection.PeerConnectionState.CONNECTED) connectedLatch.countDown()
    }

    override fun onError(message: String) {
      errors.add(message)
    }

    fun onRemoteSignal(signal: VoiceSignal?) {
      if (signal == null) return
      val sdp = signal.sdp
      if (!sdp.isNullOrBlank() && sdp != appliedSdp.get()) {
        seenSdp.set(sdp)
        appliedSdp.set(sdp)
        target?.setRemoteDescription(SessionDescription(expectedRemoteType, sdp))
      }
      signal.candidates?.values?.forEach { value ->
        if (appliedCandidates.add(value)) {
          target?.addIceCandidate(deserialize(value))
        }
      }
    }

    private fun publish() {
      val description = localDescription.get()?.description
      if (description.isNullOrBlank()) return
      val candidateMap = mutableMapOf<String, String>()
      var index = 0
      candidates.forEach { candidateMap["c${index++}"] = it }
      val snapshot = VoiceSignal().apply {
        sdp = description
        candidates = candidateMap
        updatedAt = System.currentTimeMillis()
      }
      scope.launch {
        runCatching { withTimeout(10_000) { signaling.publish(roomId, uid, snapshot) } }
          .onFailure { errors.add("signaling timed out") }
      }
    }

    private fun serialize(candidate: IceCandidate): String =
      listOf(candidate.sdpMid ?: "", candidate.sdpMLineIndex.toString(), candidate.sdp).joinToString("|")

    private fun deserialize(value: String): IceCandidate {
      val parts = value.split("|", limit = 3)
      return IceCandidate(parts[0], parts[1].toInt(), parts[2])
    }
  }

  @Test(timeout = 90_000)
  fun twoUsersNegotiateVoiceThroughRealtimeDatabase() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    runCatching {
      instrumentation.uiAutomation.grantRuntimePermission(
        context.packageName,
        Manifest.permission.RECORD_AUDIO,
      )
    }
    EmulatorSuite.reset()

    val roomId = "voice-${System.currentTimeMillis()}"
    val callerClient = kotlinx.coroutines.runBlocking {
      withTimeout(10_000) { EmulatorSuite.client(context, "voice-caller") }
    }
    val calleeClient = kotlinx.coroutines.runBlocking {
      withTimeout(10_000) { EmulatorSuite.client(context, "voice-callee") }
    }
    val callerSignaling = RtdbVoiceSignaling(callerClient.database)
    val calleeSignaling = RtdbVoiceSignaling(calleeClient.database)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val callerPeer = Peer(
      callerSignaling,
      callerClient.uid,
      roomId,
      scope,
      SessionDescription.Type.ANSWER,
    )
    val calleePeer = Peer(
      calleeSignaling,
      calleeClient.uid,
      roomId,
      scope,
      SessionDescription.Type.OFFER,
    )

    val engine = WebRtcVoiceEngine(context)
    val offerer = VoiceSession(engine, callerPeer)
    val answerer = VoiceSession(engine, calleePeer)
    callerPeer.target = offerer
    calleePeer.target = answerer

    // The callee watches the caller's node and applies the offer; the caller
    // watches the callee's node and applies the answer.
    val observeCaller = calleeSignaling.observe(roomId, callerClient.uid) { signal ->
      Log.d("RtdbVoiceTest", "callee saw caller signal: ${signal?.sdp?.take(20)}")
      calleePeer.onRemoteSignal(signal)
    }
    val observeCallee = callerSignaling.observe(roomId, calleeClient.uid) { signal ->
      Log.d("RtdbVoiceTest", "caller saw callee signal: ${signal?.sdp?.take(20)}")
      callerPeer.onRemoteSignal(signal)
    }
    try {
      assertTrue(engine.isMuted())

      offerer.createOffer()
      assertTrue(callerPeer.descriptionLatch.await(15, TimeUnit.SECONDS))
      assertTrue(
        "callee errors=${calleePeer.errors}, sdpSeen=${calleePeer.seenSdp.get()?.take(40)}",
        calleePeer.remoteDescriptionLatch.await(20, TimeUnit.SECONDS),
      )

      answerer.createAnswer()
      assertTrue(calleePeer.descriptionLatch.await(15, TimeUnit.SECONDS))
      assertTrue(callerPeer.remoteDescriptionLatch.await(20, TimeUnit.SECONDS))

      assertTrue(callerPeer.connectedLatch.await(30, TimeUnit.SECONDS))
      assertTrue(calleePeer.connectedLatch.await(30, TimeUnit.SECONDS))
      assertTrue(calleePeer.trackLatch.await(15, TimeUnit.SECONDS))

      engine.setPushToTalk(true)
      assertFalse(engine.isMuted())
      Thread.sleep(2_000)

      val sent = bytes(offerer, "outbound-rtp", "bytesSent")
      val received = bytes(answerer, "inbound-rtp", "bytesReceived")
      assertTrue("expected audio bytes sent, got $sent", sent > 0L)
      assertTrue("expected audio bytes received, got $received", received > 0L)

      engine.setPushToTalk(false)
      assertTrue(engine.isMuted())
      val errors = callerPeer.errors + calleePeer.errors
      assertTrue("WebRTC errors: $errors", errors.isEmpty())
    } finally {
      observeCaller.close()
      observeCallee.close()
      offerer.close()
      answerer.close()
      engine.close()
    }
  }

  /**
   * The waiting room's mic icons ride on one leaf: `…/peers/$uid/micOn`.
   * This proves the leaf round-trips through the real RTDB rules between
   * two signed-in users, observers see true then false, and a mic publish
   * never erases the sibling displayName sharing the peer node.
   */
  @Test(timeout = 90_000)
  fun micStateLeafRoundTripsWithoutErasingSiblings() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    EmulatorSuite.reset()

    val roomId = "voice-mic-${System.currentTimeMillis()}"
    val callerClient = runBlocking {
      withTimeout(10_000) { EmulatorSuite.client(context, "mic-caller") }
    }
    val calleeClient = runBlocking {
      withTimeout(10_000) { EmulatorSuite.client(context, "mic-callee") }
    }
    val callerSignaling = RtdbVoiceSignaling(callerClient.database)
    val calleeSignaling = RtdbVoiceSignaling(calleeClient.database)

    val seen = AtomicReference<Map<String, Boolean>>(emptyMap())
    val trueLatch = CountDownLatch(1)
    val falseLatch = CountDownLatch(1)
    val observe = calleeSignaling.observeMicStates(roomId, listOf(callerClient.uid)) { states ->
      seen.set(states)
      if (states[callerClient.uid] == true) trueLatch.countDown()
      if (states[callerClient.uid] == false) falseLatch.countDown()
    }
    try {
      // A sibling leaf sharing the peer node, written the way the name
      // board writes it, before any mic traffic.
      runBlocking {
        callerClient.database
          .getReference(VoiceSignalingPaths.peer(roomId, callerClient.uid) + "/displayName")
          .setValue("Caller")
          .await()
      }

      runBlocking { callerSignaling.publishMicState(roomId, callerClient.uid, true) }
      assertTrue(
        "callee never saw micOn=true, last seen=${seen.get()}",
        trueLatch.await(20, TimeUnit.SECONDS),
      )

      val micOn = runBlocking {
        callerClient.database
          .getReference(VoiceSignalingPaths.micOnPath(roomId, callerClient.uid))
          .get()
          .await()
          .getValue(Boolean::class.java)
      }
      assertEquals(true, micOn)
      val nameAfterTrue = runBlocking {
        callerClient.database
          .getReference(VoiceSignalingPaths.peer(roomId, callerClient.uid) + "/displayName")
          .get()
          .await()
          .getValue(String::class.java)
      }
      assertEquals("mic publish erased the sibling displayName", "Caller", nameAfterTrue)

      runBlocking { callerSignaling.publishMicState(roomId, callerClient.uid, false) }
      assertTrue(
        "callee never saw micOn=false, last seen=${seen.get()}",
        falseLatch.await(20, TimeUnit.SECONDS),
      )
    } finally {
      observe.close()
      runCatching { runBlocking { callerSignaling.remove(roomId, callerClient.uid) } }
      runCatching { runBlocking { calleeSignaling.remove(roomId, calleeClient.uid) } }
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
