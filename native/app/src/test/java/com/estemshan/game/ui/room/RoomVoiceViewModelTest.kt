package com.estemshan.game.ui.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The room voice view model driven through the [VoiceSessionStarter] seam —
 * no Android `Context`, no WebRTC engine, no Firebase. What is pinned here is
 * the permission/roster state machine the screen relies on (muted by default,
 * a permanent denial sticks, a roster change rebuilds the session exactly
 * once); the session's own peer wiring is already covered in :services.
 */
class RoomVoiceViewModelTest {

  private val room = "X7K2PQ"
  private val me = "uid-me"
  private val friend = "uid-friend"
  private val third = "uid-third"

  private fun viewModel(starter: FakeVoiceSessionStarter) =
    RoomVoiceViewModel(starter = starter)

  @Test
  fun theInitialStateIsIdle() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)

    assertEquals(RoomVoiceUiState.Idle, vm.state.value)
    assertTrue("no session before start", starter.starts.isEmpty())
  }

  @Test
  fun permissionNeededSetsPermissionNeeded() {
    val vm = viewModel(FakeVoiceSessionStarter())

    vm.permissionNeeded()

    assertEquals(RoomVoiceUiState.PermissionNeeded, vm.state.value)
  }

  @Test
  fun permissionNeededNeverReappearsAfterAPermanentDenial() {
    val vm = viewModel(FakeVoiceSessionStarter())

    vm.permissionDenied(permanent = true)
    assertEquals(RoomVoiceUiState.Unavailable, vm.state.value)

    vm.permissionNeeded()
    assertEquals(
      "a permanent denial must not be re-offered",
      RoomVoiceUiState.Unavailable, vm.state.value,
    )
  }

  @Test
  fun aPermanentDenialBlocksStart() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)
    vm.permissionDenied(permanent = true)

    vm.start(room, me, listOf(me, friend))

    assertEquals(RoomVoiceUiState.Unavailable, vm.state.value)
    assertTrue("no session may be created", starter.starts.isEmpty())
  }

  @Test
  fun startingForANonMemberIsUnavailableAndCreatesNoSession() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)

    // canSpeak(players, selfUid, isRanked = false) is false here: `me` is not
    // a member of this roster, so there is nobody to speak as.
    vm.start(room, me, listOf(friend, third))

    assertEquals(RoomVoiceUiState.Unavailable, vm.state.value)
    assertTrue("no session may be created", starter.starts.isEmpty())
  }

  @Test
  fun aValidRosterCreatesExactlyOneSessionAndIsReady() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)

    vm.start(room, me, listOf(me, friend))

    assertEquals(RoomVoiceUiState.Ready, vm.state.value)
    assertEquals("exactly one session", 1, starter.starts.size)
    val started = starter.starts.single()
    assertEquals(room, started.roomId)
    assertEquals(me, started.selfUid)
    assertEquals("peers exclude the local user", listOf(friend), started.peerUids)
    assertEquals(0, starter.handles.single().closeCalls)
  }

  @Test
  fun startingAgainWithTheSameKeyCreatesNoSecondSession() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)

    vm.start(room, me, listOf(me, friend))
    vm.start(room, me, listOf(me, friend))

    assertEquals(RoomVoiceUiState.Ready, vm.state.value)
    assertEquals("the same room+roster must not rebuild the mesh", 1, starter.starts.size)
    assertEquals("and must not close the live session", 0, starter.handles.single().closeCalls)
  }

  @Test
  fun changingTheRosterCreatesOneNewSessionAndClosesTheOldOne() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)

    vm.start(room, me, listOf(me, friend))
    vm.start(room, me, listOf(me, friend, third))

    assertEquals(RoomVoiceUiState.Ready, vm.state.value)
    assertEquals("exactly one new session", 2, starter.starts.size)
    assertEquals(listOf(friend, third), starter.starts[1].peerUids)
    assertEquals("the old session is closed", 1, starter.handles[0].closeCalls)
    assertEquals("the new session stays open", 0, starter.handles[1].closeCalls)

    // The key is the room code PLUS the roster: a new room with the same
    // roster is a change too.
    vm.start("OTHER1", me, listOf(me, friend, third))

    assertEquals(3, starter.starts.size)
    assertEquals(1, starter.handles[1].closeCalls)
    assertEquals(RoomVoiceUiState.Ready, vm.state.value)
  }

  @Test
  fun setPushToTalkDelegatesToTheHandle() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)
    vm.start(room, me, listOf(me, friend))
    val handle = starter.handles.single()

    assertTrue("muted by default until held", handle.isMuted())

    vm.setPushToTalk(true)
    assertEquals(listOf(true), handle.pushToTalkCalls)
    assertFalse(handle.isMuted())

    vm.setPushToTalk(false)
    assertEquals(listOf(true, false), handle.pushToTalkCalls)
    assertTrue(handle.isMuted())
  }

  @Test
  fun anOnErrorCallbackSetsFailed() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)
    vm.start(room, me, listOf(me, friend))

    starter.handles.single().fireError("voice peer unreachable")

    assertEquals(
      RoomVoiceUiState.Failed("voice peer unreachable"),
      vm.state.value,
    )
  }

  @Test
  fun aStarterFailureSetsFailed() {
    val starter = FakeVoiceSessionStarter().apply {
      failure = RuntimeException("engine boom")
    }
    val vm = viewModel(starter)

    vm.start(room, me, listOf(me, friend))

    assertEquals(RoomVoiceUiState.Failed("engine boom"), vm.state.value)
    assertTrue("no live handle survives a failed start", starter.handles.isEmpty())
  }

  @Test
  fun closeClosesTheHandleAndResetsToIdle() {
    val starter = FakeVoiceSessionStarter()
    val vm = viewModel(starter)
    vm.start(room, me, listOf(me, friend))

    vm.close()

    assertEquals(1, starter.handles.single().closeCalls)
    assertEquals(RoomVoiceUiState.Idle, vm.state.value)

    // close() also forgets the room+roster key: the same start that was a
    // no-op while live now opens a fresh session.
    vm.start(room, me, listOf(me, friend))
    assertEquals(2, starter.starts.size)
    assertEquals(RoomVoiceUiState.Ready, vm.state.value)
  }

  // ==========================================================================
  //  The stand-in for the production session factory
  // ==========================================================================

  /** What one [FakeVoiceSessionStarter.start] call was asked for. */
  private data class Started(
    val roomId: String,
    val selfUid: String,
    val peerUids: List<String>,
  )

  /**
   * Records every start and hands back a [FakeHandle]. [failure], when set,
   * is thrown instead — the stand-in for the engine/signaling failing to
   * come up, which the view model must surface as `Failed`.
   */
  private class FakeVoiceSessionStarter : VoiceSessionStarter {
    val starts = mutableListOf<Started>()
    val handles = mutableListOf<FakeHandle>()
    var failure: RuntimeException? = null

    override fun start(
      roomId: String,
      selfUid: String,
      peerUids: List<String>,
      onError: (String) -> Unit,
    ): VoiceSessionHandle {
      failure?.let { throw it }
      starts += Started(roomId, selfUid, peerUids)
      val handle = FakeHandle(onError)
      handles += handle
      return handle
    }
  }

  /** A session that only remembers push-to-talk holds, muting and closes. */
  private class FakeHandle(
    private val onError: (String) -> Unit,
  ) : VoiceSessionHandle {
    val pushToTalkCalls = mutableListOf<Boolean>()
    var closeCalls = 0
      private set

    private var muted = true

    override fun setPushToTalk(held: Boolean) {
      pushToTalkCalls += held
      muted = !held
    }

    override fun isMuted(): Boolean = muted

    override fun close() {
      closeCalls += 1
    }

    /** Drives the view model's error callback the way a dropped peer would. */
    fun fireError(message: String) = onError(message)
  }
}
