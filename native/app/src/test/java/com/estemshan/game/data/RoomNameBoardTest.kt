package com.estemshan.game.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure contracts of the free-tier RTDB name board — no Firebase in JVM tests. */
class RoomNameBoardTest {

  @Test
  fun childPathNormalizesTheCodeAndTargetsOnlyTheOwnUidChild() {
    assertEquals(
      "voice/X7K2PQ/peers/uid-host/displayName",
      RoomNameBoard.childPath("x7k2pq", "uid-host"),
    )
    assertEquals(
      "voice/X7K2PQ/peers/uid-host/displayName",
      RoomNameBoard.childPath(" X7K2PQ ", " uid-host "),
    )
  }

  @Test
  fun childPathRefusesBlankOrInvalidKeys() {
    assertNull(RoomNameBoard.childPath("", "uid-host"))
    assertNull(RoomNameBoard.childPath("X7K2PQ", " "))
    // VoiceSignalingPaths forbids '.' in a Firebase key; the helper fails open.
    assertNull(RoomNameBoard.childPath("X7K2PQ", "uid.host"))
  }

  @Test
  fun usableNameTrimsAndNeverReturnsBlankOrTheUid() {
    assertEquals("Khaled_X", RoomNameBoard.usableName("  Khaled_X  ", "uid-host"))
    assertNull(RoomNameBoard.usableName("   ", "uid-host"))
    assertNull(RoomNameBoard.usableName("uid-host", "uid-host"))
    assertNull(RoomNameBoard.usableName(42, "uid-host"))
  }

  @Test
  fun publishableNameAppliesTheProfileLengthLimitAtTheWriteBoundary() {
    assertEquals("Khaled_X", RoomNameBoard.publishableName("  Khaled_X  "))
    assertNull(RoomNameBoard.publishableName("   "))
    assertNull(RoomNameBoard.publishableName("a".repeat(21)))
    assertEquals("a".repeat(20), RoomNameBoard.publishableName("a".repeat(20)))
  }

  @Test
  fun parsePeersKeepsOnlyUsableNames() {
    val peers = mapOf<String, Any?>(
      "uid-host" to mapOf("displayName" to "Khaled_X"),
      "uid-friend" to mapOf("displayName" to "  Omar_K  "),
      "uid-empty" to mapOf("displayName" to "   "),
      "uid-self" to mapOf("displayName" to "uid-self"),
      "uid-wrongtype" to mapOf("displayName" to 7),
      "uid-nomap" to "not a map",
    )
    assertEquals(
      mapOf("uid-host" to "Khaled_X", "uid-friend" to "Omar_K"),
      RoomNameBoard.parsePeers(peers),
    )
  }
}
