package com.estemshan.game.ui.room

import com.estemshan.game.ui.profile.profileDisplayLabel

/**
 * Resolves one room seat's label without ever rendering a uid.
 *
 * Today only the current player's own name is actually available: the frozen
 * rules make `players/{uid}` owner-read-only (`list: if false`) and the room
 * document carries no name map, so a client can read its OWN profile and no
 * one else's. [otherNames] is the future server-side source (a callable that
 * resolves the room's uids); until one exists the caller passes nothing and
 * other seats resolve to [guestName] rather than to their raw uid.
 *
 * [ownName]/[otherNames] entries that are blank or equal to the seat's uid are
 * treated as absent, matching `profileDisplayLabel`'s contract on the Profile
 * and Settings surfaces.
 */
fun resolveSeatLabel(
  uid: String,
  currentUid: String?,
  ownName: String?,
  otherNames: Map<String, String> = emptyMap(),
  guestName: String,
): String {
  val candidate = if (uid == currentUid) ownName else otherNames[uid]
  // One fallback contract for every identity surface: real name wins, blank
  // and uid-equal both resolve to the guest placeholder, never the uid.
  return profileDisplayLabel(candidate.orEmpty(), uid, guestName)
}
