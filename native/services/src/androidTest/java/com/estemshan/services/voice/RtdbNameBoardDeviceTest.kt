package com.estemshan.services.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.estemshan.services.EmulatorSuite
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Real-Emulator evidence for the free-tier S08 name board.
 *
 * The JVM tests pin the pure path/parse helpers and the ViewModel wiring with
 * a fake port. This device test covers what a fake cannot: the exact
 * `voice/{code}/peers/{uid}/displayName` child under `database.rules.json`,
 * where the owner may write only their own child and any signed-in seat may
 * read it live.
 *
 * Scope: RTDB read/write/observation and the ownership gate only. It does not
 * start the Room screen or the app's ViewModel.
 */
@RunWith(AndroidJUnit4::class)
class RtdbNameBoardDeviceTest {

  @Test(timeout = 90_000)
  fun anOwnerWritesItsNameAndAnotherSeatSeesItLive() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    EmulatorSuite.reset()
    val code = "X7K2PQ"
    val owner = runBlocking { withTimeout(10_000) { EmulatorSuite.client(context, "name-owner") } }
    val other = runBlocking { withTimeout(10_000) { EmulatorSuite.client(context, "name-other") } }
    val path = "${VoiceSignalingPaths.peer(code, owner.uid)}/displayName"
    val ref = other.database.getReference(path)

    val seen = AtomicReference<String?>(null)
    val arrival = CountDownLatch(1)
    val listener = object : ValueEventListener {
      override fun onDataChange(snapshot: DataSnapshot) {
        // Registration fires immediately with the current (empty) value:
        // that first null must not trip the latch, or the test races the
        // owner's write below and intermittently asserts this null.
        val value = snapshot.getValue(String::class.java)
        if (value != null) {
          seen.set(value)
          arrival.countDown()
        }
      }

      override fun onCancelled(error: DatabaseError) {
        // A denied read is "no name"; counting down lets the assertion fail
        // with the observed null rather than hanging until the test timeout.
        arrival.countDown()
      }
    }
    ref.addValueEventListener(listener)
    try {
      runBlocking {
        withTimeout(10_000) { owner.database.getReference(path).setValue("Khaled_X").await() }
      }
      assertTrue("the other seat must receive the owner's name", arrival.await(15, TimeUnit.SECONDS))
      assertEquals("Khaled_X", seen.get())

      val denied = runCatching {
        runBlocking {
          withTimeout(10_000) { other.database.getReference(path).setValue("Impostor").await() }
        }
      }
      assertTrue("a non-owner write to another seat's name child must be denied", denied.isFailure)
    } finally {
      ref.removeEventListener(listener)
      runCatching {
        runBlocking { withTimeout(10_000) { owner.database.getReference(path).removeValue().await() } }
      }
    }
  }
}
