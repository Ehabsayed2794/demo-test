package com.estemshan.functions

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Part 2 of the profile-name story - `getRoomPlayerNames`, on a fake
 * [RoomNamesDb].
 *
 * The load-bearing assertions are the membership gate (a signed-in stranger
 * must not be able to read a room's names), the exact read sequence (the room,
 * then one profile per seated player, and nothing else - no collection
 * enumeration), and the name sanitizing (absent / blank / uid-equal all become
 * null rather than a uid or an empty string).
 *
 * The no-write contract is structural: [RoomNamesDb] has no write method, so a
 * write cannot even be expressed here. The test still pins the observable half
 * - the reads are the only effects, and the fake's room and profiles are
 * unchanged afterwards.
 */
class RoomNamesTest {

  private val roomId = "X7K2PQ"
  private val host = "uid-host"
  private val friend = "uid-friend"

  private class FakeRoomNamesDb(
    var room: Map<String, Any?>?,
    val profiles: MutableMap<String, Map<String, Any?>> = mutableMapOf(),
  ) : RoomNamesDb {

    /** Every touch in order, so "reads only, and which ones" is assertable. */
    val reads = mutableListOf<String>()

    override suspend fun readRoom(roomId: String): Map<String, Any?>? {
      reads += "room:$roomId"
      return room
    }

    override suspend fun readPlayer(uid: String): Map<String, Any?>? {
      reads += "player:$uid"
      return profiles[uid]
    }
  }

  private fun db(
    players: List<String> = listOf(host),
    profiles: Map<String, Map<String, Any?>> = emptyMap(),
  ): FakeRoomNamesDb =
    FakeRoomNamesDb(mapOf("players" to players)).apply { this.profiles.putAll(profiles) }

  private fun request(
    uid: String? = host,
    roomId: Any? = this.roomId,
  ): CallableRequest = object : CallableRequest {
    override val data: Any? =
      if (roomId == null) emptyMap<String, Any?>() else mapOf("roomId" to roomId)
    override val auth: AuthData? = uid?.let {
      object : AuthData {
        override val uid: String = it
        override val token: AuthToken? = null
      }
    }
    override val instanceIdToken: String? = null
    override val rawRequest: Any? = null
    override val app: Any? = null
  }

  private class Refusal(val code: String)

  private suspend fun refused(block: suspend () -> Any?): Refusal {
    try {
      block()
    } catch (e: Throwable) {
      val code = e.asDynamic().code as? String
        ?: throw AssertionError("expected an HttpsError, got $e")
      return Refusal(code)
    }
    throw AssertionError("expected HttpsError")
  }

  @Suppress("UNCHECKED_CAST")
  private fun namesOf(response: Map<String, Any?>): Map<String, String?> =
    response.getValue("names") as Map<String, String?>

  // ── the happy path ───────────────────────────────────────────────────

  @Test
  fun returnsTheRostersNames() = runTest {
    val db = db(
      players = listOf(host, friend),
      profiles = mapOf(
        host to mapOf("displayName" to "  Khaled_X  "),
        friend to mapOf("displayName" to "Omar_K"),
      ),
    )
    val response = roomNamesOnce(db, request())
    assertEquals(true, response["ok"])
    assertEquals(mapOf(host to "Khaled_X", friend to "Omar_K"), namesOf(response))
  }

  @Test
  fun readsOnlyTheRoomAndItsRoster_neverWrites() = runTest {
    val db = db(
      players = listOf(host, friend),
      profiles = mapOf(
        host to mapOf("displayName" to "A"),
        friend to mapOf("displayName" to "B"),
      ),
    )
    val roomBefore = db.room
    val profilesBefore = db.profiles.toMap()

    roomNamesOnce(db, request())

    assertEquals(
      expected = listOf("room:$roomId", "player:$host", "player:$friend"),
      actual = db.reads,
      message = "the room, then exactly its roster - no other document",
    )
    assertEquals(expected = roomBefore, actual = db.room, message = "the read path mutates nothing")
    assertEquals(expected = profilesBefore, actual = db.profiles, message = "no profile is written")
  }

  // ── the membership gate ──────────────────────────────────────────────

  @Test
  fun deniesACallerWhoIsNotSeated() = runTest {
    val db = db(players = listOf(host))
    val refusal = refused { roomNamesOnce(db, request(uid = "uid-outsider")) }
    assertEquals("permission-denied", refusal.code)
    assertEquals(
      expected = listOf("room:$roomId"),
      actual = db.reads,
      message = "a stranger costs the room read and no profile read",
    )
  }

  @Test
  fun requiresASignedInCaller() = runTest {
    val db = db()
    assertEquals("unauthenticated", refused { roomNamesOnce(db, request(uid = null)) }.code)
    assertEquals(
      expected = emptyList<String>(),
      actual = db.reads,
      message = "nothing is read before auth",
    )
  }

  // ── argument and room errors ─────────────────────────────────────────

  @Test
  fun rejectsABlankOrNonStringRoomId() = runTest {
    val db = db()
    for (bad in listOf(null, "", "   ", 42)) {
      assertEquals("invalid-argument", refused { roomNamesOnce(db, request(roomId = bad)) }.code)
    }
    assertEquals(
      expected = emptyList<String>(),
      actual = db.reads,
      message = "no read for a bad argument",
    )
  }

  @Test
  fun aMissingRoomIsNotFound() = runTest {
    assertEquals("not-found", refused { roomNamesOnce(FakeRoomNamesDb(null), request()) }.code)
  }

  // ── name sanitizing ─────────────────────────────────────────────────

  @Test
  fun blankMissingAndUidEqualNamesAreNull() = runTest {
    val third = "uid-third"
    val fourth = "uid-fourth"
    val db = db(
      players = listOf(host, friend, third, fourth),
      profiles = mapOf(
        host to mapOf("displayName" to "Sara"),
        friend to mapOf("displayName" to "   "),
        // third has no profile document at all
        fourth to mapOf("displayName" to fourth),
      ),
    )
    assertEquals(
      mapOf(host to "Sara", friend to null, third to null, fourth to null),
      namesOf(roomNamesOnce(db, request())),
    )
  }

  @Test
  fun rosterNameTrimsAndRejectsBlankAndUid() {
    assertEquals("Sara", rosterName(" Sara ", "uid"))
    assertNull(rosterName(null, "uid"))
    assertNull(rosterName("   ", "uid"))
    assertNull(rosterName("uid", "uid"))
    assertNull(rosterName(42, "uid"))
  }

  @Test
  fun normalizesShortRoomCodesButNotLegacyIds() {
    assertEquals("X7K2PQ", normalizeRoomId(" x7k2pq "))
    assertEquals("AbC123LongLegacy", normalizeRoomId("AbC123LongLegacy"))
  }
}
