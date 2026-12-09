package com.estemshan.functions

/**
 * Part 2 of the profile-name story (owner ruling 2026-12-09) - the
 * `getRoomPlayerNames` callable: the rules-compliant name source for the S08
 * waiting-room roster.
 *
 * WHY A CALLABLE. `players/{uid}` is owner-read-only and `list: if false`, and
 * `rooms/{id}` carries no names field (firestore.rules:62-75 and :101-129), so
 * a client can read only its OWN name. The Admin SDK bypasses rules, so this
 * callable reads the room, checks that the caller is one of its seated
 * players, reads exactly those players' profiles, and returns nothing but
 * their display names. No rules change, no room-schema change.
 *
 * PRIVACY SHAPE. The response is `{ ok, names: { uid -> name? } }`: the caller
 * already knows the roster's uids from the room document it can read, and no
 * other profile field (email, coins, rank, RP, ...) leaves this function.
 *
 * The [RoomNamesDb] port is read-only BY CONSTRUCTION - it has no write method
 * - so this callable cannot mutate anything even by mistake.
 */

private const val KEY_ROOM_ID = "roomId"
private const val KEY_PLAYERS = "players"
private const val KEY_DISPLAY_NAME = "displayName"

/** `RoomDoc.ROOM_CODE_LENGTH`, duplicated: :functions cannot see :services. */
private const val ROOM_CODE_LENGTH = 6

/**
 * `RoomDoc.normalizeRoomCode`, mirrored for the same reason as the constant:
 * short codes are case-insensitive ("x7k2pq" is room "X7K2PQ"), long legacy
 * auto-IDs are case-sensitive and pass through untouched.
 */
internal fun normalizeRoomId(raw: String): String {
  val trimmed = raw.trim()
  return if (trimmed.length <= ROOM_CODE_LENGTH) trimmed.uppercase() else trimmed
}

/**
 * One stored name as a roster may show it: trimmed, non-blank and never the
 * seat's own uid. Null is the honest answer for absent, blank, wrong-typed or
 * uid-equal values - the client renders those as the guest placeholder.
 */
fun rosterName(raw: Any?, uid: String): String? {
  val name = (raw as? String)?.trim() ?: return null
  return name.takeIf { it.isNotEmpty() && it != uid }
}

/**
 * The whole Firestore touch, read-only by construction. The interface exists so
 * [roomNamesOnce] is unit-testable with a fake - this repo ships no Firestore
 * fake by design - and only [AdminRoomNamesDb] loads the Admin SDK.
 */
interface RoomNamesDb {
  /** `rooms/{roomId}`, or null when it does not exist. */
  suspend fun readRoom(roomId: String): Map<String, Any?>?

  /** `players/{uid}`, or null when the account has no profile document. */
  suspend fun readPlayer(uid: String): Map<String, Any?>?
}

/**
 * Runs one name lookup: auth -> argument -> room -> membership gate -> one
 * profile read per seated player -> uid -> name map.
 *
 * Throws [HttpsError] on every denial (the client switches on `code`): the
 * caller must be signed in, name a room that exists, and be seated in it -
 * a signed-in stranger can never use this to read a room's names. Returns
 * Kotlin maps; the callable applies [toPlain] once at the serialization
 * boundary.
 */
suspend fun roomNamesOnce(db: RoomNamesDb, request: CallableRequest): Map<String, Any?> {
  val caller = CallableAuth.requireUid(request)

  // The runtime delivers request.data as a PLAIN JS OBJECT, not a Kotlin map.
  val data = dynamicToKotlin(request.data) as? Map<*, *>
  val rawRoomId = (data?.get(KEY_ROOM_ID) as? String)?.takeIf { it.isNotBlank() }
    ?: throw HttpsError(
      "invalid-argument",
      "getRoomPlayerNames: roomId must be a non-blank string.",
    )
  val roomId = normalizeRoomId(rawRoomId)

  val room = db.readRoom(roomId)
    ?: throw HttpsError(
      "not-found",
      "getRoomPlayerNames: no room with this code exists.",
    )

  val players = (room[KEY_PLAYERS] as? List<*>)
    ?.mapNotNull { it as? String }
    ?.filter { it.isNotBlank() }
    ?.distinct()
    .orEmpty()
  if (caller !in players) {
    throw HttpsError(
      "permission-denied",
      "getRoomPlayerNames: only a seated player may read this room's names.",
    )
  }

  val names = LinkedHashMap<String, String?>()
  for (uid in players) {
    names[uid] = rosterName(db.readPlayer(uid)?.get(KEY_DISPLAY_NAME), uid)
  }
  return mapOf("ok" to true, "names" to names)
}
