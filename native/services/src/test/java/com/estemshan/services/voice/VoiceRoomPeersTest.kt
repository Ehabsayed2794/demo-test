package com.estemshan.services.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRoomPeersTest {

  @Test
  fun theLocalUserIsAlwaysFirstAmongAtMostFourSpeakers() {
    val players = listOf("host", "me", "b", "c", "d", "e")
    assertEquals(listOf("me", "host", "b", "c"), VoiceRoomPeers.speakers(players, "me"))
    assertEquals(listOf("host", "b", "c"), VoiceRoomPeers.peers(players, "me"))
  }

  @Test
  fun aNonMemberHasNoVoice() {
    assertTrue(VoiceRoomPeers.speakers(listOf("a", "b"), "me").isEmpty())
    assertFalse(VoiceRoomPeers.canSpeak(listOf("a", "b"), "me", isRanked = false))
  }

  @Test
  fun rankedNeverGetsVoice() {
    assertFalse(VoiceRoomPeers.canSpeak(listOf("me", "b"), "me", isRanked = true))
  }

  @Test
  fun fewerThanFourPlayersAreAllSpeakers() {
    assertEquals(
      listOf("me", "b", "c"),
      VoiceRoomPeers.speakers(listOf("b", "me", "c"), "me"),
    )
  }
}
