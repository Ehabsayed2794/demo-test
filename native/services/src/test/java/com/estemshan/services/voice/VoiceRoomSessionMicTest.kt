package com.estemshan.services.voice

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.webrtc.PeerConnection

/**
 * The real [VoiceRoomSession] on the JVM, against a recording engine port
 * and a recording signaling fake. Zero peers on purpose: no WebRTC leg is
 * created, which isolates exactly the behaviors under test — push-to-talk
 * publishing (dedupe + failure isolation), mute-all never touching the
 * engine/local track, and the close-time mic clear. Remote-track storage
 * itself is covered in [VoiceMicStateCoreTest] via the controller the
 * session delegates to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceRoomSessionMicTest {

  private val roomId = "room-1"
  private val selfUid = "uid-self"

  private class FakeEngine : VoiceEnginePort {
    val pushToTalkCalls = mutableListOf<Boolean>()
    var closeCalls = 0
      private set
    private var held = false

    override fun createPeerConnection(observer: PeerConnection.Observer): PeerConnection =
      throw AssertionError("no peers in this test: no leg may be created")

    override fun setPushToTalk(held: Boolean) {
      pushToTalkCalls += held
      this.held = held
    }

    override fun isMuted(): Boolean = !held

    override fun close() {
      closeCalls += 1
    }
  }

  private class FakeSignaling : DirectVoiceSignalingPort {
    val events = mutableListOf<String>()
    var failMicPublish = false

    override suspend fun publishTo(roomId: String, fromUid: String, toUid: String, signal: VoiceSignal) = Unit

    override fun observeFrom(
      roomId: String,
      fromUid: String,
      toUid: String,
      onChange: (VoiceSignal?) -> Unit,
    ): AutoCloseable = AutoCloseable { }

    override suspend fun remove(roomId: String, uid: String) {
      events += "remove:$uid"
    }

    override suspend fun removeOnDisconnect(roomId: String, uid: String) {
      events += "disconnect:$uid"
    }

    override suspend fun publishMicState(roomId: String, uid: String, micOn: Boolean) {
      if (failMicPublish) throw RuntimeException("rtdb down")
      events += "mic:$uid:$micOn"
    }
  }

  private class Fixture {
    val engine = FakeEngine()
    val signaling = FakeSignaling()
    val errors = mutableListOf<String>()
    val scope = TestScope()
    val session = VoiceRoomSession(
      engine = engine,
      signaling = signaling,
      roomId = "room-1",
      selfUid = "uid-self",
      peerUids = emptyList(),
      onError = { errors += it },
      scope = scope,
    )
  }

  @Test
  fun constructionRegistersRemoveOnDisconnect() {
    val fixture = Fixture()

    fixture.scope.advanceUntilIdle()

    assertEquals(listOf("disconnect:uid-self"), fixture.signaling.events)
    fixture.session.close()
  }

  @Test
  fun pushToTalkPublishesHeldStateOncePerChange() {
    val fixture = Fixture()
    fixture.scope.advanceUntilIdle()
    fixture.signaling.events.clear()

    fixture.session.setPushToTalk(true)
    fixture.session.setPushToTalk(true)
    fixture.scope.advanceUntilIdle()

    assertEquals("engine sees every hold, unchanged", listOf(true, true), fixture.engine.pushToTalkCalls)
    assertEquals("mic leaf published once (deduped)", listOf("mic:uid-self:true"), fixture.signaling.events)

    fixture.session.setPushToTalk(false)
    fixture.scope.advanceUntilIdle()

    assertEquals(
      listOf("mic:uid-self:true", "mic:uid-self:false"),
      fixture.signaling.events,
    )
    assertTrue(fixture.session.isMuted())
    fixture.session.close()
  }

  @Test
  fun failedMicPublishIsReportedAndNeverWedgesPushToTalk() {
    val fixture = Fixture()
    fixture.scope.advanceUntilIdle()
    fixture.signaling.failMicPublish = true

    // Must not throw into push-to-talk.
    fixture.session.setPushToTalk(true)
    fixture.scope.advanceUntilIdle()

    assertEquals(listOf(true), fixture.engine.pushToTalkCalls)
    assertFalse(fixture.session.isMuted())
    assertEquals(listOf("voice signaling failed"), fixture.errors)
    fixture.session.close()
  }

  @Test
  fun muteAllNeverTouchesTheEngineOrLocalTrack() {
    val fixture = Fixture()
    fixture.scope.advanceUntilIdle()

    fixture.session.setPushToTalk(true)
    assertEquals(listOf(true), fixture.engine.pushToTalkCalls)

    fixture.session.setMuteAllActive(true)
    fixture.session.setMuteAllActive(false)

    assertEquals(
      "mute-all must not call the engine at all",
      listOf(true),
      fixture.engine.pushToTalkCalls,
    )
    assertFalse("local mic still held after mute-all toggles", fixture.session.isMuted())
    fixture.session.close()
  }

  @Test
  fun closeClearsMicLeafBeforeRemovingThePeerNode() {
    val fixture = Fixture()
    fixture.scope.advanceUntilIdle()
    fixture.session.setPushToTalk(true)
    fixture.scope.advanceUntilIdle()
    fixture.signaling.events.clear()

    fixture.session.close()

    assertEquals(
      listOf("mic:uid-self:false", "remove:uid-self"),
      fixture.signaling.events,
    )
    assertEquals(1, fixture.engine.closeCalls)
  }
}
