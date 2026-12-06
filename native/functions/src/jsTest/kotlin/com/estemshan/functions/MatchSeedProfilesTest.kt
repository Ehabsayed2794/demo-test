package com.estemshan.functions

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Hermetic unit tests for the Firebase seed leg. No Admin SDK, no firebase-admin
 * import, no network and no environment variable is touched here: every effect
 * goes through one of the four injected seams. This is the pattern the other
 * Functions suites use for Admin-backed logic.
 *
 * Pinned here:
 *  - the human roster (`players[]`) is the ONLY source of seedable uids; a seat
 *    occupant outside it is a bot and is never read;
 *  - the ID token is obtained by exchanging a service custom token, and it is
 *    the bearer presented to `/rpc/seedProfiles`;
 *  - a failure at any stage throws (retriable) and never reaches a Firestore
 *    write — this logic has no write seam at all;
 *  - identical inputs produce an identical envelope, so a retry is safe against
 *    the DO's already-idempotent per-uid upsert.
 */
class MatchSeedProfilesTest {

  private fun matchDoc(
    players: List<String>? = listOf("u1", "u2"),
    seats: Map<String, String>? = linkedMapOf(
      "p1" to "u1",
      "p2" to "u2",
      "p3" to "bot:unranked:p3",
      "p4" to "bot:unranked:p4",
    ),
    botSeats: List<String> = listOf("p3", "p4"),
  ): Map<String, Any?> = linkedMapOf(
    "roomId" to "room-1",
    "players" to players,
    "seats" to seats,
    "botSeats" to botSeats,
    "status" to "starting",
  )

  private class FakeProfiles(
    private val data: Map<String, Map<String, Any?>>,
  ) : ProfileSource {
    val reads = mutableListOf<String>()
    override suspend fun read(uid: String): Map<String, Any?>? {
      reads += uid
      return data[uid]
    }
  }

  private class FakeTokens : ServiceTokenSource {
    var calls = 0
    override suspend fun idToken(): String {
      calls++
      return "service-id-token"
    }
  }

  private class FakeTransport(
    private val ack: SeedAck = SeedAck(true, 2, 0),
  ) : SeedTransport {
    var calls = 0
    var url: String? = null
    var token: String? = null
    var payload: SeedPayload? = null
    override suspend fun post(
      url: String,
      token: String,
      payload: SeedPayload,
    ): SeedAck {
      calls++
      this.url = url
      this.token = token
      this.payload = payload
      return ack
    }
  }

  private class FakeCustomTokens : CustomTokenSource {
    var uid: String? = null
    override suspend fun customToken(uid: String): String {
      this.uid = uid
      return "custom-token-1"
    }
  }

  private data class HttpCall(
    val url: String,
    val body: Any?,
    val headers: Map<String, String>,
  )

  private class PostRecorder(
    var response: Map<String, Any?> = emptyMap(),
  ) {
    val calls = mutableListOf<HttpCall>()
    val post: SeedJsonPost = { url, body, headers ->
      calls += HttpCall(url, body, headers)
      response
    }
  }

  // ── the orchestration ──────────────────────────────────────────────────

  @Test
  fun theSeedCarriesOnlyHumanProfilesWithTheServiceToken() = runTest {
    val profiles = FakeProfiles(
      mapOf(
        "u1" to mapOf("rp" to 10, "tier" to "Silver"),
        "u2" to mapOf("rp" to 20, "tier" to "Gold"),
        "bot:unranked:p3" to mapOf("rp" to 9999),
      ),
    )
    val tokens = FakeTokens()
    val transport = FakeTransport()

    val ack = seedProfilesForMatch(
      "m1",
      matchDoc(),
      profiles,
      tokens,
      transport,
      "https://worker.example/base/",
    )

    assertEquals(SeedAck(true, 2, 0), ack)
    assertEquals(listOf("u1", "u2"), profiles.reads, "bot uids are never read")
    assertEquals(1, tokens.calls, "one ID token per trigger invocation")
    assertEquals(1, transport.calls)
    assertEquals("https://worker.example/base/rpc/seedProfiles", transport.url)
    assertEquals("service-id-token", transport.token)
    assertEquals(
      listOf(
        SeedPlayer("u1", mapOf("rp" to 10, "tier" to "Silver")),
        SeedPlayer("u2", mapOf("rp" to 20, "tier" to "Gold")),
      ),
      transport.payload?.players,
    )
    assertEquals("m1", transport.payload?.matchId)
  }

  @Test
  fun aSeatOccupantOutsideThePlayerRosterIsSkipped() = runTest {
    val profiles = FakeProfiles(
      mapOf(
        "u1" to mapOf("rp" to 1),
        "bot:unranked:p3" to mapOf("rp" to 2),
        "bot:unranked:p4" to mapOf("rp" to 3),
      ),
    )
    val transport = FakeTransport(SeedAck(true, 1, 0))

    seedProfilesForMatch(
      "m2",
      matchDoc(players = listOf("u1")),
      profiles,
      FakeTokens(),
      transport,
      "https://worker.example",
    )

    assertEquals(listOf("u1"), profiles.reads)
    assertEquals(listOf("u1"), transport.payload?.players?.map { it.uid })
  }

  @Test
  fun aMissingRosterFailsClosedBeforeTokenOrTransport() = runTest {
    val profiles = FakeProfiles(emptyMap())
    val tokens = FakeTokens()
    val transport = FakeTransport()

    val failure = assertFailsWith<SeedFailure> {
      seedProfilesForMatch(
        "m3",
        matchDoc(players = null),
        profiles,
        tokens,
        transport,
        "https://worker.example",
      )
    }

    assertEquals("no-human-roster", failure.reason)
    assertEquals(emptyList<String>(), profiles.reads)
    assertEquals(0, tokens.calls)
    assertEquals(0, transport.calls)
  }

  @Test
  fun aMissingHumanProfileFailsBeforeTheWorkerCall() = runTest {
    val profiles = FakeProfiles(mapOf("u1" to mapOf("rp" to 1)))
    val tokens = FakeTokens()
    val transport = FakeTransport()

    val failure = assertFailsWith<SeedFailure> {
      seedProfilesForMatch(
        "m4",
        matchDoc(),
        profiles,
        tokens,
        transport,
        "https://worker.example",
      )
    }

    assertEquals("profile-missing", failure.reason)
    assertEquals(listOf("u1", "u2"), profiles.reads)
    assertEquals(0, tokens.calls, "no token is minted for an unseedable match")
    assertEquals(0, transport.calls)
  }

  @Test
  fun aWorkerRejectionPropagatesSoTheTriggerCanRetry() = runTest {
    val failure = assertFailsWith<SeedFailure> {
      seedProfilesForMatch(
        "m5",
        matchDoc(),
        FakeProfiles(mapOf("u1" to mapOf("rp" to 1), "u2" to mapOf("rp" to 2))),
        FakeTokens(),
        FakeTransport(SeedAck(false, 0, 0)),
        "https://worker.example",
      )
    }

    assertEquals("worker-rejected", failure.reason)
  }

  @Test
  fun reSeedingIdenticalValuesSendsAnIdenticalEnvelope() = runTest {
    val match = matchDoc()
    val profiles = mapOf("u1" to mapOf("rp" to 7), "u2" to mapOf("rp" to 8))
    val first = FakeTransport()
    val second = FakeTransport()

    seedProfilesForMatch("m6", match, FakeProfiles(profiles), FakeTokens(), first, "https://w")
    seedProfilesForMatch("m6", match, FakeProfiles(profiles), FakeTokens(), second, "https://w")

    assertEquals(first.payload, second.payload, "no clock or random field in the envelope")
    assertEquals(first.token, second.token)
  }

  // ── the HTTP seams ─────────────────────────────────────────────────────

  @Test
  fun theServiceCustomTokenIsExchangedForAnIdTokenBeforeTheSeedCall() = runTest {
    val recorder = PostRecorder(mapOf("idToken" to "verified-service-id-token"))
    val custom = FakeCustomTokens()
    val identity = FirebaseServiceIdentity(
      "serviceAccounts/seed",
      "public-web-key",
      custom,
      recorder.post,
    )

    val token = identity.idToken()

    assertEquals("verified-service-id-token", token)
    assertEquals("serviceAccounts/seed", custom.uid)
    val call = recorder.calls.single()
    assertEquals(
      "$IDENTITY_TOOLKIT_SIGN_IN_PATH?key=public-web-key",
      call.url,
    )
    assertEquals(
      mapOf("token" to "custom-token-1", "returnSecureToken" to true),
      call.body,
    )
    assertTrue(call.headers.isEmpty(), "the exchange carries no bearer secret")
  }

  @Test
  fun aMissingIdTokenFailsBeforeAnySeedRequest() = runTest {
    val recorder = PostRecorder(mapOf("error" to mapOf("message" to "bad token")))
    val identity = FirebaseServiceIdentity(
      "serviceAccounts/seed",
      "public-web-key",
      FakeCustomTokens(),
      recorder.post,
    )

    val failure = assertFailsWith<SeedFailure> { identity.idToken() }

    assertEquals("id-token-missing", failure.reason)
    assertEquals(1, recorder.calls.size)
  }

  @Test
  fun theWorkerPostCarriesTheBearerAndTheExactEnvelope() = runTest {
    val recorder = PostRecorder(
      mapOf("result" to mapOf("ok" to true, "seeded" to 1, "skipped" to 0)),
    )
    val transport = WorkerSeedTransport(recorder.post)

    val ack = transport.post(
      "https://worker.example/rpc/seedProfiles",
      "verified-service-id-token",
      SeedPayload("m7", listOf(SeedPlayer("u1", mapOf("rp" to 42)))),
    )

    assertEquals(SeedAck(true, 1, 0), ack)
    val call = recorder.calls.single()
    assertEquals("https://worker.example/rpc/seedProfiles", call.url)
    assertEquals(
      mapOf("authorization" to "Bearer verified-service-id-token"),
      call.headers,
    )
    val sent = dynamicToKotlin(call.body) as Map<String, Any?>
    assertEquals("m7", sent["matchId"])
    val players = sent["players"] as List<*>
    val player = players.single() as Map<String, Any?>
    assertEquals("u1", player["uid"])
    assertEquals(mapOf("rp" to 42), player["data"])
  }

  @Test
  fun aMalformedWorkerSuccessFailsClosed() = runTest {
    val recorder = PostRecorder(mapOf("ok" to true, "seeded" to 1))
    val transport = WorkerSeedTransport(recorder.post)

    val failure = assertFailsWith<SeedFailure> {
      transport.post(
        "https://worker.example/rpc/seedProfiles",
        "service-id-token",
        SeedPayload("m8", listOf(SeedPlayer("u1", mapOf("rp" to 1)))),
      )
    }

    assertEquals("response-not-object", failure.reason)
  }
}
