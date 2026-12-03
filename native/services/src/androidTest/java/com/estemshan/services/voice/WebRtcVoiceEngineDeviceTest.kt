package com.estemshan.services.voice

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Single-device leg of the V1 voice spike (ADR 0004). It proves the pinned
 * AAR's native library loads and its audio device module can be created on a
 * real Android runtime, and that push-to-talk is mechanically muted by
 * default. It does not prove that two devices can hear each other; that
 * remains the two-device spike.
 */
@RunWith(AndroidJUnit4::class)
class WebRtcVoiceEngineDeviceTest {

  @Test(timeout = 90_000)
  fun nativeEngineLoadsAndPushToTalkStartsMuted() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    runCatching {
      instrumentation.uiAutomation.grantRuntimePermission(
        instrumentation.targetContext.packageName,
        Manifest.permission.RECORD_AUDIO,
      )
    }

    val engine = WebRtcVoiceEngine(instrumentation.targetContext)
    try {
      assertTrue("the microphone must start closed", engine.isMuted())
      engine.setPushToTalk(true)
      assertFalse("holding push-to-talk must open the microphone", engine.isMuted())
      engine.setPushToTalk(false)
      assertTrue("releasing push-to-talk must close it again", engine.isMuted())
    } finally {
      engine.close()
    }
  }
}
