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
  fun buildsTheMicOnLeafPath() {
    assertEquals("micOn", VoiceSignalingPaths.MIC_ON_CHILD)
    assertEquals(
      "voice/room-1/peers/uid-1/micOn",
      VoiceSignalingPaths.micOnPath("room-1", "uid-1"),
    )
    assertThrows(IllegalArgumentException::class.java) {
      VoiceSignalingPaths.micOnPath("room.1", "uid-1")
    }
    assertThrows(IllegalArgumentException::class.java) {
      VoiceSignalingPaths.micOnPath("room-1", "uid/1")
    }
    assertThrows(IllegalArgumentException::class.java) {
      VoiceSignalingPaths.micOnPath("", "uid-1")
    }
  }

  @Test
  fun parsesOnlyBooleanMicChildren() {
    val peers = mapOf<String, Any?>(
      "uid-on" to mapOf("micOn" to true),
      "uid-off" to mapOf("micOn" to false),
      "uid-absent" to mapOf("displayName" to "Friend"),
      "uid-wrong-type" to mapOf("micOn" to "yes"),
      "uid-number" to mapOf("micOn" to 1),
      "uid-null" to mapOf("micOn" to null),
      "uid-not-a-map" to true,
      "bad/uid" to mapOf("micOn" to true),
      "" to mapOf("micOn" to true),
    )

    assertEquals(
      mapOf("uid-on" to true, "uid-off" to false),
      VoiceSignalingPaths.parseMicPeers(peers),
    )
  }

  @Test
  fun acceptsAnAuthUidAndARoomCode() {
    assertTrue(VoiceSignalingPaths.isValidKey("AbC123xyz"))
    assertTrue(VoiceSignalingPaths.isValidKey("room-2026_12"))
    assertFalse(VoiceSignalingPaths.isValidKey("room/1"))
  }
}
