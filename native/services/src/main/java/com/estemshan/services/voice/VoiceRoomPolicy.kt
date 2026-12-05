package com.estemshan.services.voice

/**
 * Pure V1 voice policy (ADR 0004; 2026-09-21 decisions V1–V5):
 * push-to-talk only, muted by default, casual rooms only, at most four
 * speakers, never Ranked, no recording and no transcription.
 *
 * This object holds no Android or Firebase types, so it is unit-tested on the
 * JVM and is the single place the UI and the engine read the rules from.
 */
object VoiceRoomPolicy {
  const val MAX_SPEAKERS = 4

  /** Voice exists only inside a casual room, never in a Ranked match. */
  fun isVoiceAllowed(roomId: String?, isRanked: Boolean): Boolean =
    !isRanked && !roomId.isNullOrBlank()

  /** A fifth speaker is refused; the caller shows "voice unavailable now". */
  fun canJoin(roomId: String?, isRanked: Boolean, currentSpeakers: Int): Boolean =
    isVoiceAllowed(roomId, isRanked) &&
      currentSpeakers >= 0 &&
      currentSpeakers < MAX_SPEAKERS

  /** The microphone is open only while the push-to-talk control is held. */
  fun micEnabled(pushToTalkHeld: Boolean): Boolean = pushToTalkHeld
}
