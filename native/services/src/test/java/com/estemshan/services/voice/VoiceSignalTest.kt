package com.estemshan.services.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSignalTest {

  @Test
  fun anEmptySignalIsNotPublishable() {
    assertFalse(VoiceSignal().isPublishable())
  }

  @Test
  fun aSignalNeedsBothAnSdpAndATimestamp() {
    assertFalse(VoiceSignal().apply { sdp = "v=0" }.isPublishable())
    assertFalse(VoiceSignal().apply { updatedAt = 1L }.isPublishable())
    assertTrue(
      VoiceSignal().apply {
        sdp = "v=0"
        updatedAt = 1L
      }.isPublishable(),
    )
  }

  @Test
  fun allDigitCandidateKeysAreRefused() {
    assertFalse(
      VoiceSignal().apply {
        sdp = "v=0"
        updatedAt = 1L
        candidates = mapOf("0" to "candidate:1")
      }.isPublishable(),
    )
    assertTrue(
      VoiceSignal().apply {
        sdp = "v=0"
        updatedAt = 1L
        candidates = mapOf("c0" to "candidate:1")
      }.isPublishable(),
    )
  }

  @Test
  fun aBlankSdpIsNotPublishable() {
    assertFalse(
      VoiceSignal().apply {
        sdp = "   "
        updatedAt = 1L
      }.isPublishable(),
    )
  }
}
