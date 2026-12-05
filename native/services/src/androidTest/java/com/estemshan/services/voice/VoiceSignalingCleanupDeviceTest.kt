package com.estemshan.services.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.estemshan.services.EmulatorSuite
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Device-level regression for the voice signaling cleanup primitive (ADR 0004,
 * the `VoiceRoomSession.close()` leave path): a remove deletes the caller's
 * directed Realtime Database signaling node and the recipient's observer of
 * that node observes the removal as a `null` signal.
 *
 * Two signed-in anonymous users over the local emulators: the caller publishes
 * a directed [VoiceSignal] (`voice/$roomId/peers/$fromUid/to/$toUid`), the
 * recipient watches that node, then the caller removes — the primitive a room
 * session calls on a normal leave — and the recipient must see `null`.
 *
 * Scope: this pins the RTDB remove + observer-null leg only. It does NOT
 * exercise the whole room ViewModel, and it does NOT test `removeOnDisconnect`
 * (socket-drop cleanup needs a drop simulation and is out of scope here).
 */
@RunWith(AndroidJUnit4::class)
class VoiceSignalingCleanupDeviceTest {

  @Test(timeout = 90_000)
  fun aLeaveRemovesTheCallersSignalingNodeAndObserversSeeNull() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    EmulatorSuite.reset()
    val roomId = "cleanup-${System.currentTimeMillis()}"
    val caller = runBlocking { withTimeout(10_000) { EmulatorSuite.client(context, "cleanup-caller") } }
    val callee = runBlocking { withTimeout(10_000) { EmulatorSuite.client(context, "cleanup-callee") } }
    val callerSignaling = RtdbVoiceSignaling(caller.database)
    val calleeSignaling = RtdbVoiceSignaling(callee.database)

    val lastSignal = AtomicReference<VoiceSignal?>(null)
    val sawSignal = AtomicBoolean(false)
    val signalArrived = CountDownLatch(1)
    val cleared = CountDownLatch(1)
    val handle = calleeSignaling.observeFrom(roomId, caller.uid, callee.uid) { signal ->
      lastSignal.set(signal)
      if (signal == null) {
        // A freshly attached listener can deliver null for a node that does
        // not exist yet; only a null observed AFTER the published signal is
        // the removal landing.
        if (sawSignal.get()) cleared.countDown()
      } else {
        sawSignal.set(true)
        signalArrived.countDown()
      }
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
      assertTrue("the directed voice signal never arrived", signalArrived.await(15, TimeUnit.SECONDS))
      assertEquals("v=0", lastSignal.get()?.sdp)
      assertEquals("candidate:1", lastSignal.get()?.candidates?.get("c0"))

      runBlocking {
        withTimeout(10_000) { callerSignaling.remove(roomId, caller.uid) }
      }

      assertTrue("the observer must see the removal as null within 10s", cleared.await(10, TimeUnit.SECONDS))
      assertNull(lastSignal.get())
    } finally {
      handle.close()
    }
  }
}
