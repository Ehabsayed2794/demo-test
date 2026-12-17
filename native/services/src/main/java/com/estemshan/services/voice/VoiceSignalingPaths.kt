package com.estemshan.services.voice

/**
 * Realtime Database paths for voice signaling. Firebase keys cannot contain
 * '.', '#', '$', '[', ']' or '/'; validating here stops a malformed room id or
 * uid from silently producing a different path than the security rules
 * authorize (`voice/$roomId/peers/$uid`).
 */
object VoiceSignalingPaths {
  private val FORBIDDEN = charArrayOf('.', '#', '$', '[', ']', '/')

  /** All seated peers of one room, e.g. for the free-tier name board. */
  fun peers(roomId: String): String {
    requireValidKey("roomId", roomId)
    return "voice/$roomId/peers"
  }

  fun peer(roomId: String, uid: String): String {
    requireValidKey("roomId", roomId)
    requireValidKey("uid", uid)
    return "voice/$roomId/peers/$uid"
  }

  fun candidates(roomId: String, uid: String): String = "${peer(roomId, uid)}/candidates"

  /** Push-to-talk held leaf under a peer node, read by the roster per seat. */
  const val MIC_ON_CHILD = "micOn"

  fun micOnPath(roomId: String, uid: String): String = "${peer(roomId, uid)}/$MIC_ON_CHILD"

  /**
   * Parse a peers snapshot into uid -> micOn. Only a Boolean `micOn` child
   * counts; absent, wrong-typed or bad-uid entries are omitted — the same
   * fail-open rule as the free-tier name board's parsePeers.
   */
  fun parseMicPeers(peers: Map<String, Any?>): Map<String, Boolean> {
    val out = LinkedHashMap<String, Boolean>()
    peers.forEach { (uid, value) ->
      if (!isValidKey(uid)) return@forEach
      val fields = value as? Map<*, *> ?: return@forEach
      (fields[MIC_ON_CHILD] as? Boolean)?.let { out[uid] = it }
    }
    return out
  }

  /**
   * A signal from [fromUid] addressed to [toUid]. Each sender owns the node,
   * so the published UID-scoped rules authorize it; each recipient reads only
   * a peer node whose uid it already knows from the room roster.
   */
  fun signal(roomId: String, fromUid: String, toUid: String): String =
    "${peer(roomId, fromUid)}/to/$toUid"

  fun isValidKey(value: String): Boolean =
    value.isNotEmpty() && value.none { it in FORBIDDEN }

  private fun requireValidKey(name: String, value: String) {
    require(isValidKey(value)) { "$name is not a valid Realtime Database key" }
  }
}
