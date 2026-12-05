package com.estemshan.functions

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

/**
 * V1 account deletion (owner ruling 2026-12-01 §6) — the callable's behaviour
 * pinned against an in-memory [AccountDeletion.Db] fake, never the Admin SDK.
 * The fake records every uid it is asked to touch, so a deletion that crosses
 * into another player's data or into a match/room fails here, not in review.
 */
class AccountDeletionTest {

  private object NoClaim

  private class FakeDb(
    val present: MutableSet<String> = mutableSetOf(),
    var storedClaim: Map<String, Any?>? = null,
    /** Voice signaling nodes as `voice/{roomId}/peers/{uid}` paths. */
    val voicePresent: MutableSet<String> = mutableSetOf(),
    var voiceThrows: Boolean = false,
  ) : AccountDeletion.Db {
    val events = mutableListOf<String>()
    var claims = 0

    override suspend fun readClaim(uid: String): Map<String, Any?>? = storedClaim

    override suspend fun deleteOwnDocuments(uid: String): List<String> {
      val removed = ArrayList<String>()
      for (collection in AccountDeletion.OWN_DOCUMENTS) {
        val key = "$collection/$uid"
        events += "delete:$key"
        if (present.remove(key)) removed += collection
      }
      return removed
    }

    override suspend fun deleteVoiceSignals(uid: String): Int {
      events += "voice:$uid"
      if (voiceThrows) throw AuthorityError("internal", "voice delete failed (test)")
      var removed = 0
      val nodes = voicePresent.iterator()
      while (nodes.hasNext()) {
        val path = nodes.next()
        // voice/{roomId}/peers/{uid} - the uid segment must match exactly.
        val segments = path.split("/")
        if (segments.size == 4 && segments[3] == uid) {
          nodes.remove()
          removed++
        }
      }
      return removed
    }

    override suspend fun deleteAuthIdentity(uid: String): Boolean {
      events += "auth:$uid"
      return true
    }

    override suspend fun writeClaim(uid: String, record: Map<String, Any?>) {
      claims++
      storedClaim = record
      events += "claim:$uid"
    }
  }

  private fun fakeRequest(uid: String?, claimed: Any? = NoClaim): CallableRequest =
    object : CallableRequest {
      override val data: Any? = {
        // A plain JS object, exactly what request.data is in the runtime.
        val obj: dynamic = js("({})")
        if (claimed !== NoClaim) obj["uid"] = claimed
        obj
      }()
      override val auth: AuthData? = uid?.let { caller ->
        object : AuthData {
          override val uid: String = caller
          override val token: AuthToken? = null
        }
      }
      override val instanceIdToken: String? = null
      override val rawRequest: Any? = null
      override val app: Any? = null
    }

  private fun seedCallerAndOther(): MutableSet<String> {
    val present = mutableSetOf<String>()
    for (collection in AccountDeletion.OWN_DOCUMENTS) {
      present += "$collection/u1"
      present += "$collection/u2"
    }
    return present
  }

  /** u1 is present in two voice rooms, u2 in one - the cross-uid trap. */
  private fun seedVoiceNodes(): MutableSet<String> = mutableSetOf(
    "voice/r1/peers/u1",
    "voice/r2/peers/u1",
    "voice/r1/peers/u2",
  )

  @Test
  fun unauthenticatedCallDeniesBeforeAnyReadOrDelete() = runTest {
    val db = FakeDb(seedCallerAndOther())

    val error = assertFailsWith<AuthorityError> {
      AccountDeletion.deleteOnce(db, fakeRequest(uid = null))
    }

    assertEquals(CallableAuth.Code.UNAUTHENTICATED, error.code)
    assertTrue(db.events.isEmpty(), "no work happens without a verified identity: ${db.events}")
    assertEquals(0, db.claims)
  }

  @Test
  fun wrongUidInTheBodyIsDeniedWithoutTouchingEitherPlayer() = runTest {
    val db = FakeDb(seedCallerAndOther())

    val error = assertFailsWith<AuthorityError> {
      AccountDeletion.deleteOnce(db, fakeRequest(uid = "u1", claimed = "u2"))
    }

    assertEquals(CallableAuth.Code.PERMISSION_DENIED, error.code)
    assertTrue(db.events.isEmpty(), "ownership mismatch must precede every deletion: ${db.events}")
    assertEquals(8, db.present.size, "neither player's documents changed")
  }

  @Test
  fun successfulDeletionRemovesOnlyTheCallersOwnDataAndIdentity() = runTest {
    val db = FakeDb(seedCallerAndOther(), voicePresent = seedVoiceNodes())

    val result = AccountDeletion.deleteOnce(db, fakeRequest(uid = "u1"))

    assertEquals(mapOf("ok" to true, "deleted" to true, "replayed" to false, "removed" to 4), result)
    assertTrue(
      db.present.none { it.endsWith("/u1") },
      "all of u1's documents are gone: ${db.present}",
    )
    assertTrue(
      db.present.all { it.endsWith("/u2") },
      "only u1's documents are gone; u2's remain: ${db.present}",
    )
    assertEquals(4, db.present.size)
    // Voice signaling: only u1's peer nodes, across every room, are removed.
    assertEquals(
      setOf("voice/r1/peers/u2"),
      db.voicePresent,
      "only u1's voice nodes are gone; u2's node and no room root remain touched: ${db.voicePresent}",
    )
    assertEquals(1, db.events.count { it == "auth:u1" }, "the caller's identity is deleted once")
    assertFalse(db.events.any { it.contains("u2") }, "no other uid is ever touched: ${db.events}")
    // The contract order: Firestore -> voice -> Auth -> claim.
    assertEquals(
      listOf(
        "delete:players/u1",
        "delete:inventory/u1",
        "delete:rankedSearches/u1",
        "delete:dailyRewards/u1",
        "voice:u1",
        "auth:u1",
        "claim:u1",
      ),
      db.events,
      "deletion order is Firestore, then voice, then Auth, then the claim",
    )
    assertEquals(1, db.claims)
    assertEquals(4, (db.storedClaim!!["removed"] as Number).toInt(), "all four own documents recorded")
    assertEquals(
      2,
      (db.storedClaim!!["voiceSignalsRemoved"] as Number).toInt(),
      "the claim records how many voice nodes were removed",
    )
  }

  @Test
  fun aRetryReplaysTheClaimAndDeletesNothingAgain() = runTest {
    val db = FakeDb(seedCallerAndOther(), voicePresent = seedVoiceNodes())
    val first = AccountDeletion.deleteOnce(db, fakeRequest(uid = "u1"))
    val eventsAfterFirst = db.events.toList()
    val voiceAfterFirst = db.voicePresent.toSet()

    val retry = AccountDeletion.deleteOnce(db, fakeRequest(uid = "u1"))

    assertEquals(mapOf("ok" to true, "deleted" to true, "replayed" to true, "removed" to 4), retry)
    assertEquals(eventsAfterFirst, db.events, "a replay issues no delete, voice call, auth call or claim write")
    assertEquals(voiceAfterFirst, db.voicePresent, "a replay removes no voice node")
    assertEquals(1, db.events.count { it == "voice:u1" }, "the voice deletion ran exactly once across the retry")
    assertEquals(1, db.claims)
    assertEquals(first["removed"], retry["removed"])
  }

  @Test
  fun aPreExistingClaimReplaysWithoutAnyDeletion() = runTest {
    val db = FakeDb(
      present = seedCallerAndOther(),
      storedClaim = linkedMapOf("removed" to 4, "voiceSignalsRemoved" to 2, "authDeleted" to true),
      voicePresent = seedVoiceNodes(),
    )

    val result = AccountDeletion.deleteOnce(db, fakeRequest(uid = "u1"))

    assertEquals(true, result["replayed"])
    assertEquals(4, result["removed"])
    assertEquals(0, db.claims)
    assertTrue(db.events.isEmpty(), "a committed deletion is never re-applied: ${db.events}")
    assertEquals(8, db.present.size, "both players' documents are untouched on replay")
    assertEquals(3, db.voicePresent.size, "no voice node is removed on replay")
  }

  @Test
  fun aVoiceSignalingFailureFailsClosedBeforeTheAuthIdentityIsDeleted() = runTest {
    val db = FakeDb(seedCallerAndOther(), voicePresent = seedVoiceNodes(), voiceThrows = true)

    val error = assertFailsWith<AuthorityError> {
      AccountDeletion.deleteOnce(db, fakeRequest(uid = "u1"))
    }

    assertEquals("internal", error.code)
    assertTrue(
      db.events.none { it.startsWith("auth:") },
      "the Auth identity is never deleted after a failed voice cleanup: ${db.events}",
    )
    assertEquals(0, db.claims, "no claim is written, so a retry can finish the job")
    assertNull(db.storedClaim)
  }

  @Test
  fun aNonStringBodyUidFailsClosed() = runTest {
    val db = FakeDb(seedCallerAndOther())

    val error = assertFailsWith<AuthorityError> {
      AccountDeletion.deleteOnce(db, fakeRequest(uid = "u1", claimed = 42))
    }

    assertEquals("invalid-argument", error.code)
    assertTrue(db.events.isEmpty())
    assertNull(db.storedClaim)
  }

  @Test
  fun noBodyUidStillDeletesOnlyTheVerifiedCallersData() = runTest {
    val db = FakeDb(seedCallerAndOther(), voicePresent = seedVoiceNodes())

    val result = AccountDeletion.deleteOnce(db, fakeRequest(uid = "u2"))

    assertEquals(false, result["replayed"])
    assertTrue(db.present.all { it.endsWith("/u1") }, "u2's own data was removed, u1's was not")
    assertEquals(setOf("voice/r1/peers/u1", "voice/r2/peers/u1"), db.voicePresent)
    assertEquals(1, db.events.count { it == "auth:u2" })
    assertFalse(db.events.any { it.contains("u1") }, "the other player is untouched: ${db.events}")
  }
}
