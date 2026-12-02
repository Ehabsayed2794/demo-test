package com.estemshan.services.voice

/**
 * Realtime Database paths for voice signaling. Firebase keys cannot contain
 * '.', '#', '$', '[', ']' or '/'; validating here stops a malformed room id or
 * uid from silently producing a different path than the security rules
 * authorize (`voice/$roomId/peers/$uid`).
 */
object VoiceSignalingPaths {
  private val FORBIDDEN = charArrayOf('.', '#', '$', '[', ']', '/')

  fun peer(roomId: String, uid: String): String {
    requireValidKey("roomId", roomId)
    requireValidKey("uid", uid)
    return "voice/$roomId/peers/$uid"
  }

  fun candidates(roomId: String, uid: String): String = "${peer(roomId, uid)}/candidates"

  fun isValidKey(value: String): Boolean =
    value.isNotEmpty() && value.none { it in FORBIDDEN }

  private fun requireValidKey(name: String, value: String) {
    require(isValidKey(value)) { "$name is not a valid Realtime Database key" }
  }
}
