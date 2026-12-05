package com.estemshan.services.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSignalingPathsTest {

  @Test
  fun buildsTheRulesAuthorizedPeerPath() {
    assertEquals("voice/room-1/peers/uid-1", VoiceSignalingPaths.peer("room-1", "uid-1"))
    assertEquals(
      "voice/room-1/peers/uid-1/candidates",
      VoiceSignalingPaths.candidates("room-1", "uid-1"),
    )
  }

  @Test
  fun buildsTheDirectedSignalPath() {
    assertEquals(
      "voice/room-1/peers/uid-a/to/uid-b",
      VoiceSignalingPaths.signal("room-1", "uid-a", "uid-b"),
    )
    assertThrows(IllegalArgumentException::class.java) {
      VoiceSignalingPaths.signal("room.1", "uid-a", "uid-b")
    }
  }

  @Test
  fun rejectsEveryFirebaseForbiddenCharacter() {
    listOf(".", "#", "$", "[", "]", "/").forEach { forbidden ->
      assertThrows(IllegalArgumentException::class.java) {
        VoiceSignalingPaths.peer("room$forbidden", "uid")
      }
      assertThrows(IllegalArgumentException::class.java) {
        VoiceSignalingPaths.peer("room", "uid$forbidden")
      }
    }
  }

  @Test
  fun rejectsEmptyKeys() {
    assertThrows(IllegalArgumentException::class.java) {
      VoiceSignalingPaths.peer("", "uid")
    }
    assertThrows(IllegalArgumentException::class.java) {
      VoiceSignalingPaths.peer("room", "")
    }
  }

  @Test
  fun acceptsAnAuthUidAndARoomCode() {
    assertTrue(VoiceSignalingPaths.isValidKey("AbC123xyz"))
    assertTrue(VoiceSignalingPaths.isValidKey("room-2026_12"))
    assertFalse(VoiceSignalingPaths.isValidKey("room/1"))
  }
}
