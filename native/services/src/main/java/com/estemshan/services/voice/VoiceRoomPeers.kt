package com.estemshan.services.voice

/**
 * Pure speaker selection for a casual room (ADR 0004). The player list is
 * already in host-first order in RoomDoc; the local user is put first so the
 * same roster yields the same four speakers on every device. A fifth player
 * gets "voice unavailable now" rather than a fifth peer connection.
 */
object VoiceRoomPeers {
  fun speakers(players: List<String>, selfUid: String): List<String> {
    if (selfUid.isBlank() || selfUid !in players) return emptyList()
    return (listOf(selfUid) + players.filter { it != selfUid }.distinct())
      .take(VoiceRoomPolicy.MAX_SPEAKERS)
  }

  fun peers(players: List<String>, selfUid: String): List<String> =
    speakers(players, selfUid).filter { it != selfUid }

  fun canSpeak(players: List<String>, selfUid: String, isRanked: Boolean): Boolean =
    !isRanked && selfUid in speakers(players, selfUid)
}
