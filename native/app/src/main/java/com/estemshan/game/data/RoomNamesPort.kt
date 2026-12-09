package com.estemshan.game.data

import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Part 2 of the profile-name story (owner ruling 2026-12-09) - the seam over
 * the `getRoomPlayerNames` callable.
 *
 * Layering (docs/specs/02-engine-api.md §6):
 *   UI -> RoomNamesPort -> (Cloud Functions name source) -> Firestore
 *
 * WHY A SEAM. `players/{uid}` is owner-read-only and `list: if false`, and
 * `rooms/{id}` has no names field, so a client can read only its OWN name.
 * The names of the other seats exist only behind a server-side Admin read;
 * this interface is what lets a hermetic JVM test stand in for that callable
 * while the production implementation talks to it.
 */
interface RoomNamesPort {

  /**
   * The room's roster names: uid -> saved display name, with a null value for
   * a seat that has none (absent profile, blank name, or a name equal to the
   * uid). Only the room's members are ever answered for.
   *
   * NEVER throws at this boundary: a denial, a transport failure or an
   * unreachable callable is an empty map, and the roster falls back to the
   * guest placeholder for every seat. The next poll retries.
   */
  suspend fun names(roomId: String): Map<String, String?>

  /**
   * Publish the CURRENT player's name to the room's name board. A default
   * no-op keeps existing fakes and the (undeployed) callable implementation
   * unchanged; the free-tier Realtime Database implementation overrides it.
   * Never throws at this boundary.
   */
  suspend fun publish(roomCode: String, uid: String, name: String) = Unit

  /**
   * Watch the room's name board and emit the usable names whenever any seat's
   * name changes. A default no-op keeps the (undeployed) callable
   * implementation and existing fakes compiling; the free-tier RTDB source
   * overrides it with one listener per seated uid. The returned handle cancels
   * every listener; denied/missing children are simply omitted.
   */
  fun observe(
    roomCode: String,
    uids: List<String>,
    onChange: (Map<String, String>) -> Unit,
  ): AutoCloseable = AutoCloseable { }
}

/**
 * The production [RoomNamesPort] over the callable.
 *
 * The response -> map parsing lives in [RoomNamesResponse] so it is pinned in
 * a hermetic JVM test; this class is only the transport.
 */
class CallableRoomNames(
  private val functions: FirebaseFunctions,
) : RoomNamesPort {

  private val callable = functions.getHttpsCallable(NAME)

  override suspend fun names(roomId: String): Map<String, String?> {
    if (roomId.isBlank()) return emptyMap()
    val data = try {
      callable.call(mapOf(ROOM_ID to roomId)).await().getData()
    } catch (e: CancellationException) {
      // Cancellation is not a failed call - let it propagate so a leaving
      // screen's coroutine actually stops instead of writing into cleared state.
      throw e
    } catch (e: Exception) {
      // A denial (not seated, no room) or a transport failure both mean the
      // same thing to a waiting-room roster: no names this tick.
      return emptyMap()
    }
    return RoomNamesResponse.names(data)
  }

  private companion object {
    const val NAME = "getRoomPlayerNames"
    const val ROOM_ID = "roomId"
  }
}

/**
 * The callable's response -> roster map, split out of [CallableRoomNames] so
 * the one contract that matters without a backend is testable: only the
 * `names` map leaves, only string keys are kept, and a value is trimmed and
 * dropped when blank or equal to its uid. Anything malformed is an empty map
 * (the roster then shows the guest placeholder), never a crash.
 */
object RoomNamesResponse {

  fun names(data: Any?): Map<String, String?> {
    val fields = data as? Map<*, *> ?: return emptyMap()
    val raw = fields[NAMES] as? Map<*, *> ?: return emptyMap()
    val names = LinkedHashMap<String, String?>()
    for ((key, value) in raw) {
      val uid = (key as? String)?.takeIf { it.isNotBlank() } ?: continue
      names[uid] = RoomNameBoard.usableName(value, uid)
    }
    return names
  }

  private const val NAMES = "names"
}
