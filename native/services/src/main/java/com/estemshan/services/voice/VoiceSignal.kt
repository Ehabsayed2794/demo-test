package com.estemshan.services.voice

/**
 * Signaling metadata only — an SDP blob and ICE candidates. It never carries
 * audio, and it is written to Firebase Realtime Database, never Firestore
 * (ADR 0004).
 *
 * Deliberately a bean with a public no-arg constructor and mutable properties:
 * Firebase Realtime Database deserializes it with
 * `getValue(VoiceSignal::class.java)`.
 */
class VoiceSignal {
  var sdp: String? = null
  var candidates: Map<String, String>? = null
  var updatedAt: Long = 0L

  /** Refuses to publish an empty signal that would only create noise. */
  fun isPublishable(): Boolean = !sdp.isNullOrBlank() && updatedAt > 0L
}
