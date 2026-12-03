package com.estemshan.services.voice

import org.webrtc.IceCandidate

/**
 * ICE candidates are stored as strings in Realtime Database. `|` never occurs
 * in an SDP candidate line, so it is a safe separator, and the key prefix in
 * VoiceSignalCodec's caller (`c0`, `c1`) avoids Firebase's numeric-key array
 * coercion.
 */
object VoiceSignalCodec {
  fun serialize(candidate: IceCandidate): String =
    listOf(candidate.sdpMid ?: "", candidate.sdpMLineIndex.toString(), candidate.sdp)
      .joinToString("|")

  fun deserialize(value: String): IceCandidate {
    require(value.count { it == '|' } >= 2) { "malformed ICE candidate" }
    val parts = value.split("|", limit = 3)
    return IceCandidate(parts[0], parts[1].toInt(), parts[2])
  }
}
