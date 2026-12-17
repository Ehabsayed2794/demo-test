package com.estemshan.services.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure mic-state core behind the RTDB observer and the session's local
 * mute-all. These run the exact production classes the device path uses —
 * only the Firebase/WebRTC edges around them stay device-only.
 */
class VoiceMicStateCoreTest {

  // ---------------------------------------------------------- MicStateSnapshot

  @Test
  fun snapshotTracksLatestValuePerUid() {
    val snapshot = MicStateSnapshot()

    assertEquals(mapOf("a" to true), snapshot.put("a", true))
    assertEquals(mapOf("a" to true, "b" to false), snapshot.put("b", false))
    assertEquals(mapOf("a" to false, "b" to false), snapshot.put("a", false))
  }

  @Test
  fun nullValueRemovesTheUidLikeACancelledRead() {
    val snapshot = MicStateSnapshot()
    snapshot.put("a", true)
    snapshot.put("b", true)

    assertEquals(mapOf("b" to true), snapshot.put("a", null))
    assertEquals(emptyMap<String, Boolean>(), snapshot.remove("b"))
  }

  @Test
  fun earlierSnapshotsAreNotMutatedByLaterEvents() {
    val snapshot = MicStateSnapshot()
    val first = snapshot.put("a", true)

    snapshot.put("a", false)
    snapshot.put("b", true)

    assertEquals(mapOf("a" to true), first)
  }

  @Test
  fun badUidsNeverEnterTheSnapshot() {
    val snapshot = MicStateSnapshot()

    assertEquals(mapOf("ok" to true), snapshot.put("ok", true))
    assertEquals(mapOf("ok" to true), snapshot.put("bad/uid", true))
    assertEquals(mapOf("ok" to true), snapshot.put("", true))
  }

  // ------------------------------------------------------- RemoteTrackMuteController

  private class RecordingControl(
    private val fail: Boolean = false,
  ) : RemoteTrackMuteController.TrackControl {
    val enabledCalls = mutableListOf<Boolean>()

    override fun setEnabled(enabled: Boolean) {
      if (fail) throw RuntimeException("track gone")
      enabledCalls += enabled
    }
  }

  @Test
  fun newTrackImmediatelyGetsTheCurrentMuteAllFlag() {
    val controller = RemoteTrackMuteController()
    val first = RecordingControl()

    controller.put("peer-a", first)
    assertEquals(listOf(true), first.enabledCalls)

    controller.setMuteAllActive(true)
    val late = RecordingControl()
    controller.put("peer-b", late)

    assertEquals(listOf(true, false), first.enabledCalls)
    assertEquals(listOf(false), late.enabledCalls)
  }

  @Test
  fun togglingMuteAllReappliesToEveryStoredTrack() {
    val controller = RemoteTrackMuteController()
    val a = RecordingControl()
    val b = RecordingControl()
    controller.put("peer-a", a)
    controller.put("peer-b", b)

    controller.setMuteAllActive(true)
    controller.setMuteAllActive(false)

    assertEquals(listOf(true, false, true), a.enabledCalls)
    assertEquals(listOf(true, false, true), b.enabledCalls)
  }

  @Test
  fun replacingATrackAppliesTheFlagToTheReplacementOnly() {
    val controller = RemoteTrackMuteController()
    val old = RecordingControl()
    controller.put("peer-a", old)
    controller.setMuteAllActive(true)

    val replacement = RecordingControl()
    controller.put("peer-a", replacement)

    assertEquals(listOf(true, false), old.enabledCalls)
    assertEquals(listOf(false), replacement.enabledCalls)
  }

  @Test
  fun oneFailingTrackNeverBlocksTheOthers() {
    val controller = RemoteTrackMuteController()
    val broken = RecordingControl(fail = true)
    val healthy = RecordingControl()
    controller.put("broken", broken)
    controller.put("healthy", healthy)

    controller.setMuteAllActive(true)

    assertEquals(listOf(true, false), healthy.enabledCalls)
  }

  @Test
  fun clearStopsAnyFurtherTrackUpdates() {
    val controller = RemoteTrackMuteController()
    val track = RecordingControl()
    controller.put("peer-a", track)

    controller.clear()
    controller.setMuteAllActive(true)

    assertEquals(listOf(true), track.enabledCalls)
  }

  // --------------------------------------------------------- observePeerMicStates

  private class RecordingSignaling : DirectVoiceSignalingPort {
    var observeMicCalls = 0
    var observedRoomId: String? = null
    var observedPeers: List<String>? = null
    var micCallback: ((Map<String, Boolean>) -> Unit)? = null
    var observerClosed = false

    override suspend fun publishTo(roomId: String, fromUid: String, toUid: String, signal: VoiceSignal) = Unit

    override fun observeFrom(
      roomId: String,
      fromUid: String,
      toUid: String,
      onChange: (VoiceSignal?) -> Unit,
    ): AutoCloseable = AutoCloseable { }

    override suspend fun remove(roomId: String, uid: String) = Unit

    override suspend fun removeOnDisconnect(roomId: String, uid: String) = Unit

    override fun observeMicStates(
      roomId: String,
      peerUids: List<String>,
      onChange: (Map<String, Boolean>) -> Unit,
    ): AutoCloseable {
      observeMicCalls += 1
      observedRoomId = roomId
      observedPeers = peerUids
      micCallback = onChange
      return AutoCloseable { observerClosed = true }
    }
  }

  @Test
  fun observePeerMicStatesDoesNothingWithoutPeers() {
    val signaling = RecordingSignaling()

    val handle = observePeerMicStates(signaling, "room-1", emptyList()) { }

    assertEquals(0, signaling.observeMicCalls)
    handle.close()
  }

  @Test
  fun observePeerMicStatesForwardsCopiedSnapshotsAndClosesThrough() {
    val signaling = RecordingSignaling()
    val received = mutableListOf<Map<String, Boolean>>()
    val handle = observePeerMicStates(
      signaling, "room-1", listOf("peer-a", "peer-b"),
    ) { received += it }

    assertEquals("room-1", signaling.observedRoomId)
    assertEquals(listOf("peer-a", "peer-b"), signaling.observedPeers)

    val source = mutableMapOf<String, Boolean>("peer-a" to true)
    signaling.micCallback!!.invoke(source)
    source["peer-a"] = false
    source["peer-b"] = true

    assertEquals(listOf(mapOf("peer-a" to true)), received)

    handle.close()
    assertTrue(signaling.observerClosed)
  }
}
