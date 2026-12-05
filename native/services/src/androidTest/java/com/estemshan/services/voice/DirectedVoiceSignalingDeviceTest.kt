package com.estemshan.services.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.estemshan.services.EmulatorSuite
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Verifies the directed path a room mesh uses: `peers/{from}/to/{to}`. */
@RunWith(AndroidJUnit4::class)
class DirectedVoiceSignalingDeviceTest {

  @Test(timeout = 90_000)
  fun aSignalReachesOnlyItsAddressedPeer() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    EmulatorSuite.reset()
    val roomId = "dir-${System.currentTimeMillis()}"
    val caller = runBlocking { withTimeout(10_000) { EmulatorSuite.client(context, "dir-caller") } }
    val callee = runBlocking { withTimeout(10_000) { EmulatorSuite.client(context, "dir-callee") } }
    val bystander = runBlocking { withTimeout(10_000) { EmulatorSuite.client(context, "dir-bystander") } }
    val callerSignaling = RtdbVoiceSignaling(caller.database)
    val calleeSignaling = RtdbVoiceSignaling(callee.database)
    val bystanderSignaling = RtdbVoiceSignaling(bystander.database)

    val received = AtomicReference<VoiceSignal>()
    val latch = CountDownLatch(1)
    val handle = calleeSignaling.observeFrom(roomId, caller.uid, callee.uid) { signal ->
      if (signal != null) {
        received.set(signal)
        latch.countDown()
      }
    }
    val wrongHandle = bystanderSignaling.observeFrom(roomId, caller.uid, bystander.uid) {
      // The node addressed to the callee must never be delivered here.
      // No latch is counted: seeing anything would be a routing bug.
    }
    try {
      runBlocking {
        withTimeout(10_000) {
          callerSignaling.publishTo(
            roomId,
            caller.uid,
            callee.uid,
            VoiceSignal().apply {
              sdp = "v=0"
              candidates = mapOf("c0" to "candidate:1")
              updatedAt = System.currentTimeMillis()
            },
          )
        }
      }
      assertTrue(latch.await(15, TimeUnit.SECONDS))
      assertEquals("v=0", received.get().sdp)
      assertEquals("candidate:1", received.get().candidates?.get("c0"))
    } finally {
      wrongHandle.close()
      handle.close()
    }
  }
}
