package com.estemshan.functions

import com.estemshan.functions.applyleg.ApplyCollectionRef
import com.estemshan.functions.applyleg.ApplyDocRef
import com.estemshan.functions.applyleg.ApplyFirestoreDb
import com.estemshan.functions.applyleg.ApplyWriteBatch
import kotlinx.coroutines.test.runTest
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Hermetic unit tests for the Firebase apply leg. No Admin SDK call, no
 * firebase-admin import in the test body, no network and no environment
 * variable: the HTTP hops, the token minter and the Firestore writer are all
 * injected seams.
 *
 * Pinned here:
 *  - one token per tick, used as the bearer on BOTH Worker calls;
 *  - export first, apply, then ack exactly the exported keys (never before);
 *  - an empty page is never acked, and a failed apply/ack acks nothing;
 *  - a re-run after a failed ack re-applies the same page (absolute values,
 *    so the second apply is idempotent) instead of losing progress;
 *  - two events for one player merge in page order, so an older pre-image can
 *    never overwrite a newer fold when the page is collapsed;
 *  - a `rankedLedger` row or any malformed envelope fails closed with a fixed
 *    reason code, never a guessed pre-image;
 *  - the Admin writer is a batched field-level `update()` on `players/{uid}`.
 */
class ProfileExportApplyTest {

  // ── fakes ─────────────────────────────────────────────────────────────

  private class FakeTokens : ServiceTokenSource {
    var calls = 0
    override suspend fun idToken(): String {
      calls += 1
      return "service-id-token"
    }
  }

  private class FakeTransport(
    var page: ExportPage = ExportPage(emptyList(), false),
    var ackCount: Int = 0,
  ) : ExportLegTransport {
    var exportCalls = 0
    var ackCalls = 0
    var exportUrl: String? = null
    var ackUrl: String? = null
    var token: String? = null
    var ackKeys: List<String>? = null
    var exportFailure: Throwable? = null
    var ackFailure: Throwable? = null

    override suspend fun export(url: String, token: String): ExportPage {
      exportCalls += 1
      exportUrl = url
      this.token = token
      exportFailure?.let { throw it }
      return page
    }

    override suspend fun ack(url: String, token: String, eventKeys: List<String>): Int {
      ackCalls += 1
      ackUrl = url
      this.token = token
      ackKeys = eventKeys
      ackFailure?.let { throw it }
      return ackCount
    }
  }

  private class FakeApplier : ProfileFieldApplier {
    var calls = 0
    var updates: List<ProfileFieldUpdate>? = null
    var failure: Throwable? = null

    override suspend fun applyAll(updates: List<ProfileFieldUpdate>) {
      calls += 1
      this.updates = updates
      failure?.let { throw it }
    }
  }

  private data class HttpCall(
    val url: String,
    val body: Any?,
    val headers: Map<String, String>,
  )

  private class PostRecorder {
    val calls = mutableListOf<HttpCall>()
    private val responses = mutableListOf<Map<String, Any?>>()

    fun respond(response: Map<String, Any?>) {
      responses += response
    }

    val post: SeedJsonPost = { url, body, headers ->
      calls += HttpCall(url, body, headers)
      responses.removeAt(0)
    }
  }

  private fun event(
    key: String,
    uid: String,
    fields: Map<String, Any?>,
    version: Int = 1,
    matchId: String = "m1",
  ): ExportedProfileEvent = ExportedProfileEvent(
    eventKey = key,
    matchId = matchId,
    uid = uid,
    version = version,
    settledAt = null,
    fields = fields,
  )

  private fun eventMap(
    eventKey: String = "profile:m1:u1",
    kind: String = "profileUpdate",
    matchId: String = "m1",
    uid: String = "u1",
    version: Any? = 1.0,
    settledAt: Any? = null,
    fields: Any? = mapOf("rp" to 1.0),
  ): Map<String, Any?> = mapOf(
    "eventKey" to eventKey,
    "kind" to kind,
    "matchId" to matchId,
    "uid" to uid,
    "version" to version,
    "settledAt" to settledAt,
    "fields" to fields,
  )

  private fun exportEnvelope(
    events: List<Any?> = emptyList(),
    hasMore: Boolean = false,
  ): Map<String, Any?> = mapOf(
    "result" to mapOf(
      "ok" to true,
      "events" to events,
      "hasMore" to hasMore,
    ),
  )

  // ── the tick ─────────────────────────────────────────────────────────

  @Test
  fun theTickExportsWithTheServiceTokenAppliesThenAcksTheSameKeys() = runTest {
    val transport = FakeTransport(
      page = ExportPage(
        listOf(
          event("profile:m1:u1", "u1", mapOf("rp" to 10)),
          event("profile:m1:u2", "u2", mapOf("rp" to 20)),
        ),
        hasMore = true,
      ),
      ackCount = 2,
    )
    val applier = FakeApplier()
    val tokens = FakeTokens()

    val report = applyExportedProfiles(
      "https://worker.example/base/",
      tokens,
      transport,
      applier,
    )

    assertEquals(ApplyReport(exported = 2, applied = 2, acked = 2, hasMore = true), report)
    assertEquals(1, tokens.calls, "one service token per tick")
    assertEquals("https://worker.example/base/call/exportEvents", transport.exportUrl)
    assertEquals("https://worker.example/base/call/ackEvents", transport.ackUrl)
    assertEquals("service-id-token", transport.token)
    assertEquals(
      listOf("profile:m1:u1", "profile:m1:u2"),
      transport.ackKeys,
      "every exported key is acked, in page order",
    )
    assertEquals(
      listOf(
        ProfileFieldUpdate("u1", mapOf("rp" to 10)),
        ProfileFieldUpdate("u2", mapOf("rp" to 20)),
      ),
      applier.updates,
    )
    assertEquals(1, transport.exportCalls)
    assertEquals(1, transport.ackCalls)
  }

  @Test
  fun anEmptyPageIsNotAckedAndWritesNothing() = runTest {
    val transport = FakeTransport(page = ExportPage(emptyList(), hasMore = false))
    val applier = FakeApplier()

    val report = applyExportedProfiles("https://worker.example", FakeTokens(), transport, applier)

    assertEquals(ApplyReport(0, 0, 0, false), report)
    assertEquals(0, applier.calls, "an empty page has nothing to write")
    assertEquals(0, transport.ackCalls, "an empty page must not call ack")
  }

  @Test
  fun aFailedApplyAcksNothing() = runTest {
    val transport = FakeTransport(
      page = ExportPage(listOf(event("profile:m1:u1", "u1", mapOf("rp" to 1))), false),
      ackCount = 1,
    )
    val applier = FakeApplier()
    applier.failure = ApplyFailure("write-failed")

    val failure = assertFailsWith<ApplyFailure> {
      applyExportedProfiles("https://worker.example", FakeTokens(), transport, applier)
    }

    assertEquals("write-failed", failure.reason)
    assertEquals(0, transport.ackCalls, "nothing may be acked before it is applied")
  }

  @Test
  fun aFailedAckKeepsThePageAndReappliesItIdempotentlyNextTick() = runTest {
    val transport = FakeTransport(
      page = ExportPage(listOf(event("profile:m1:u1", "u1", mapOf("rp" to 7))), false),
      ackCount = 1,
    )
    transport.ackFailure = ApplyFailure("ack-down")
    val applier = FakeApplier()

    assertFailsWith<ApplyFailure> {
      applyExportedProfiles("https://worker.example", FakeTokens(), transport, applier)
    }
    assertEquals(1, applier.calls)

    transport.ackFailure = null
    val report = applyExportedProfiles("https://worker.example", FakeTokens(), transport, applier)

    assertEquals(2, applier.calls, "the un-acked page is applied again")
    assertEquals(ApplyReport(1, 1, 1, false), report)
    assertEquals(listOf("profile:m1:u1"), transport.ackKeys)
  }

  @Test
  fun twoEventsForOnePlayerMergeInPageOrderWithoutLosingFields() = runTest {
    val transport = FakeTransport(
      page = ExportPage(
        listOf(
          event(
            "profile:m1:u1",
            "u1",
            linkedMapOf("rp" to 10, "tier" to "Silver"),
            version = 1,
          ),
          event("profile:m2:u1", "u1", linkedMapOf("rp" to 12), version = 2, matchId = "m2"),
        ),
        false,
      ),
      ackCount = 2,
    )
    val applier = FakeApplier()

    applyExportedProfiles("https://worker.example", FakeTokens(), transport, applier)

    assertEquals(
      listOf(ProfileFieldUpdate("u1", mapOf("rp" to 12, "tier" to "Silver"))),
      applier.updates,
      "the newer pre-image wins on rp and the older-only field survives",
    )
    assertEquals(
      listOf("profile:m1:u1", "profile:m2:u1"),
      transport.ackKeys,
      "both keys are acked because the merged write covers both pre-images",
    )
  }

  @Test
  fun aPlayerWithNoFieldsIsAckedWithoutAWrite() = runTest {
    val transport = FakeTransport(
      page = ExportPage(listOf(event("profile:m1:u1", "u1", emptyMap())), false),
      ackCount = 1,
    )
    val applier = FakeApplier()

    val report = applyExportedProfiles("https://worker.example", FakeTokens(), transport, applier)

    assertEquals(0, applier.calls, "an empty field map is a no-op write")
    assertEquals(listOf("profile:m1:u1"), transport.ackKeys)
    assertEquals(ApplyReport(1, 1, 1, false), report)
  }

  // ── the Worker client ────────────────────────────────────────────────

  @Test
  fun theExportPostCarriesTheBearerAndAnEmptyBodyAndParsesThePage() = runTest {
    val recorder = PostRecorder()
    recorder.respond(
      exportEnvelope(
        events = listOf(
          eventMap(
            version = 3.0,
            settledAt = 1_730_000_000_000.0,
            fields = mapOf("rp" to 732.0, "tier" to "Gold"),
          ),
        ),
        hasMore = true,
      ),
    )

    val page = WorkerApplyTransport(recorder.post).export("https://w/call/exportEvents", "tok")

    assertEquals(
      ExportPage(
        listOf(
          ExportedProfileEvent(
            eventKey = "profile:m1:u1",
            matchId = "m1",
            uid = "u1",
            version = 3,
            settledAt = 1_730_000_000_000L,
            fields = mapOf("rp" to 732.0, "tier" to "Gold"),
          ),
        ),
        hasMore = true,
      ),
      page,
    )
    val call = recorder.calls.single()
    assertEquals("https://w/call/exportEvents", call.url)
    assertEquals(emptyMap<String, Any?>(), call.body)
    assertEquals(mapOf("authorization" to "Bearer tok"), call.headers)
  }

  @Test
  fun theAckPostCarriesTheExactKeysAndReturnsTheStampedCount() = runTest {
    val recorder = PostRecorder()
    recorder.respond(mapOf("result" to mapOf("ok" to true, "acked" to 2.0)))

    val acked = WorkerApplyTransport(recorder.post)
      .ack("https://w/call/ackEvents", "tok", listOf("k1", "k2"))

    assertEquals(2, acked)
    val call = recorder.calls.single()
    assertEquals("https://w/call/ackEvents", call.url)
    assertEquals(mapOf("eventKeys" to listOf("k1", "k2")), call.body)
    assertEquals(mapOf("authorization" to "Bearer tok"), call.headers)
  }

  @Test
  fun aMalformedOrForeignExportFailsClosed() = runTest {
    val cases: List<Pair<Map<String, Any?>, String>> = listOf(
      emptyMap<String, Any?>() to "export-response-not-object",
      mapOf("result" to mapOf("ok" to false, "events" to emptyList<Any?>())) to "export-rejected",
      mapOf("result" to mapOf("ok" to true)) to "export-events-missing",
      exportEnvelope(events = listOf(eventMap(kind = "rankedLedger"))) to "event-kind",
      exportEnvelope(events = listOf(eventMap(eventKey = ""))) to "event-key",
      exportEnvelope(events = listOf(eventMap(uid = " "))) to "uid",
      exportEnvelope(events = listOf(eventMap(version = 1.5))) to "version",
      exportEnvelope(events = listOf(eventMap(settledAt = 1.5))) to "settled-at",
      exportEnvelope(events = listOf(eventMap(fields = listOf("rp")))) to "fields",
      exportEnvelope(events = listOf("not-an-object")) to "event-not-object",
    )

    for ((response, reason) in cases) {
      val recorder = PostRecorder()
      recorder.respond(response)
      val failure = assertFailsWith<ApplyFailure>(reason) {
        WorkerApplyTransport(recorder.post).export("https://w", "tok")
      }
      assertEquals(reason, failure.reason, reason)
    }
  }

  @Test
  fun aRejectedOrMalformedAckIsAFailureNotASilentSuccess() = runTest {
    val cases: List<Pair<Map<String, Any?>, String>> = listOf(
      mapOf("result" to mapOf("ok" to false, "acked" to 0.0)) to "ack-rejected",
      mapOf("result" to mapOf("ok" to true)) to "ack-count-invalid",
      mapOf("result" to mapOf("ok" to true, "acked" to 1.5)) to "ack-count-invalid",
      mapOf("result" to mapOf("ok" to true, "acked" to -1.0)) to "ack-count-invalid",
      emptyMap<String, Any?>() to "ack-response-not-object",
    )

    for ((response, reason) in cases) {
      val recorder = PostRecorder()
      recorder.respond(response)
      val failure = assertFailsWith<ApplyFailure>(reason) {
        WorkerApplyTransport(recorder.post).ack("https://w", "tok", listOf("k1"))
      }
      assertEquals(reason, failure.reason, reason)
    }
  }

  @Test
  fun anHttpFailurePropagatesAndNeverBecomesAnEmptyPage() = runTest {
    val transport = WorkerApplyTransport { _, _, _ -> throw ApplyFailure("http-503") }

    val failure = assertFailsWith<ApplyFailure> { transport.export("https://w", "tok") }

    assertEquals("http-503", failure.reason)
  }

  // ── the Admin writer ────────────────────────────────────────────────

  private class FakeDoc(val id: String) : ApplyDocRef

  private class FakeCollection : ApplyCollectionRef {
    val docs = linkedMapOf<String, FakeDoc>()
    override fun doc(id: String): ApplyDocRef = docs.getOrPut(id) { FakeDoc(id) }
  }

  private class FakeBatch : ApplyWriteBatch {
    val writes = mutableListOf<Pair<String, Any?>>()
    var commits = 0

    override fun update(ref: ApplyDocRef, data: Any?) {
      writes += (ref as FakeDoc).id to data
    }

    override fun commit(): Promise<Any?> {
      commits += 1
      return Promise { resolve, _ -> resolve(null) }
    }
  }

  private class FakeDb : ApplyFirestoreDb {
    val collections = linkedMapOf<String, FakeCollection>()
    val batches = mutableListOf<FakeBatch>()

    override fun collection(path: String): ApplyCollectionRef =
      collections.getOrPut(path) { FakeCollection() }

    override fun batch(): ApplyWriteBatch = FakeBatch().also { batches += it }
  }

  @Test
  fun theAdminWriterIsOneCommittedFieldLevelUpdateBatchOnPlayers() = runTest {
    val db = FakeDb()
    AdminProfileFieldApplier(db).applyAll(
      listOf(
        ProfileFieldUpdate("u1", mapOf("rp" to 12, "tier" to "Gold")),
        ProfileFieldUpdate("u2", mapOf("rp" to 3)),
      ),
    )

    assertEquals(listOf("players"), db.collections.keys.toList())
    val batch = db.batches.single()
    assertEquals(1, batch.commits)
    assertEquals(listOf("u1", "u2"), batch.writes.map { it.first })
    assertEquals(
      mapOf("rp" to 12, "tier" to "Gold"),
      dynamicToKotlin(batch.writes[0].second) as Map<String, Any?>,
    )
    assertEquals(
      mapOf("rp" to 3),
      dynamicToKotlin(batch.writes[1].second) as Map<String, Any?>,
    )
  }

  @Test
  fun theAdminWriterSkipsAnEmptyPageInsteadOfCommittingIt() = runTest {
    val db = FakeDb()
    AdminProfileFieldApplier(db).applyAll(emptyList())
    assertTrue(db.batches.isEmpty(), "no batch is created for no writes")
  }
}
