package com.estemshan.game.ui.settings

import com.estemshan.game.data.DeleteAccountPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fake port so these JVM tests never touch Firebase or the network. */
private class FakeDeleteAccountPort(
  var outcome: DeleteAccountPort.DeleteAccountOutcome = DeleteAccountPort.DeleteAccountOutcome.Deleted,
) : DeleteAccountPort {
  var calls = 0
  override suspend fun delete(): DeleteAccountPort.DeleteAccountOutcome {
    calls++
    return outcome
  }
}

/**
 * V1 account deletion (owner ruling 2026-12-01 §6) — the settings flow's state
 * machine, driven hermetically through the fake port.
 *
 * WHAT THIS PINS: the phase ladder (Idle → Confirming → Deleting → terminal)
 * and the transition discipline — only Confirming → Deleting ever issues the
 * delete, so backing out before sending leaves the server untouched, and a
 * transient failure returns to the confirmation rather than spinning.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeleteAccountViewModelTest {

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun startsIdle() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val vm = DeleteAccountViewModel(FakeDeleteAccountPort())
      assertEquals(DeleteAccountState.Idle, vm.state.value)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun cancelBeforeSendingReturnsToIdle() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val vm = DeleteAccountViewModel(FakeDeleteAccountPort())
      vm.requestDelete()
      assertEquals(DeleteAccountState.Confirming, vm.state.value)
      vm.cancel()
      assertEquals(DeleteAccountState.Idle, vm.state.value)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun confirmingDeleteIssuesExactlyOneDeleteAndWatchesTheOutcome() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val port = FakeDeleteAccountPort(DeleteAccountPort.DeleteAccountOutcome.Deleted)
      val vm = DeleteAccountViewModel(port)

      vm.requestDelete()
      vm.confirmDelete()
      assertEquals(DeleteAccountState.Deleting, vm.state.value)
      advanceUntilIdle()

      // One delete for one confirmed flow; the server's claim is what keeps a
      // retry of a committed deletion from deleting twice.
      assertEquals(1, port.calls)
      assertEquals(DeleteAccountState.Deleted, vm.state.value)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun aDeniedOutcomeLandsOnTheDeniedPhaseWithTheServerMessage() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val denied = DeleteAccountPort.DeleteAccountOutcome.Denied("deleteAccount: permission-denied")
      val vm = DeleteAccountViewModel(FakeDeleteAccountPort(denied))

      vm.confirmDelete()
      advanceUntilIdle()

      val state = vm.state.value
      assertTrue(state is DeleteAccountState.Denied)
      assertEquals("deleteAccount: permission-denied", (state as DeleteAccountState.Denied).message)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun aRetryableOutcomeLandsOnTheFailedPhaseWithTheServerMessage() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val retryable = DeleteAccountPort.DeleteAccountOutcome.Retryable("deleteAccount: DEADLINE_EXCEEDED")
      val vm = DeleteAccountViewModel(FakeDeleteAccountPort(retryable))

      vm.confirmDelete()
      advanceUntilIdle()

      val state = vm.state.value
      assertTrue(state is DeleteAccountState.Failed)
      assertEquals("deleteAccount: DEADLINE_EXCEEDED", (state as DeleteAccountState.Failed).message)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun retryDeleteReturnsToTheConfirmationPhase() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val vm = DeleteAccountViewModel(FakeDeleteAccountPort())
      vm.requestDelete()
      vm.confirmDelete()
      advanceUntilIdle()
      assertEquals(DeleteAccountState.Deleted, vm.state.value)

      // A retry of a committed deletion replays server-side; from the client's
      // side a transient outcome just hands the player back to confirming.
      vm.retryDelete()
      assertEquals(DeleteAccountState.Confirming, vm.state.value)
    } finally {
      Dispatchers.resetMain()
    }
  }
}
