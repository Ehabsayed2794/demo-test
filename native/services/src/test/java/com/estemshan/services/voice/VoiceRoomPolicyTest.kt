package com.estemshan.services.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRoomPolicyTest {

  @Test
  fun rankedMatchesNeverGetVoice() {
    assertFalse(VoiceRoomPolicy.isVoiceAllowed("room-1", isRanked = true))
    assertFalse(VoiceRoomPolicy.canJoin("room-1", isRanked = true, currentSpeakers = 0))
  }

  @Test
  fun aMissingRoomCannotOpenVoice() {
    assertFalse(VoiceRoomPolicy.isVoiceAllowed(null, isRanked = false))
    assertFalse(VoiceRoomPolicy.isVoiceAllowed("", isRanked = false))
    assertFalse(VoiceRoomPolicy.isVoiceAllowed("   ", isRanked = false))
  }

  @Test
  fun fourIsTheSpeakerCap() {
    assertTrue(VoiceRoomPolicy.canJoin("room-1", isRanked = false, currentSpeakers = 3))
    assertFalse(VoiceRoomPolicy.canJoin("room-1", isRanked = false, currentSpeakers = 4))
  }

  @Test
  fun aNegativeSpeakerCountIsRefused() {
    assertFalse(VoiceRoomPolicy.canJoin("room-1", isRanked = false, currentSpeakers = -1))
  }

  @Test
  fun theMicIsClosedByDefaultAndOpenOnlyWhileHeld() {
    assertFalse(VoiceRoomPolicy.micEnabled(pushToTalkHeld = false))
    assertTrue(VoiceRoomPolicy.micEnabled(pushToTalkHeld = true))
  }
}
