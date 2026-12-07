package com.estemshan.services

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Worker settlement path — wire envelope, outcome mapping, and the
 * single-path cutover — pinned hermetically: a fake [WorkerTransport] records
 * the request and returns canned envelopes, so no socket, no Firebase, and no
 * Android runtime are involved.
 *
 * What is pinned, in the order the owner rulings state it:
 *  - the cutover flag selects exactly ONE path (the other factory never runs,
 *    on either setting, and by default the Worker path is the active one);
 *  - a Worker failure NEVER falls back to the legacy callable — no silent
 *    second authority behind the reveal;
 *  - the request body is `{"data":{"matchId":...}}` and nothing else (no
 *    scores, no uid, no match data), with the ID token only in the header;
 *  - `{result}` maps through the unchanged [SettlementResponse.forData] and
 *    `{error.status}` through the unchanged `forCodeName` split — with the
 *    owner-approved ingestion-race override: NOT_FOUND / FAILED_PRECONDITION
 *    are Retryable here, where the legacy mapping would deny them;
 *  - Worker-down shapes (transport throw, garbage body, missing token) fail
 *    closed to the existing Retryable "try again later" outcome.
 *
 * Deliberately NOT here: the caller's RANKED-only, once-per-session trigger
 * and its retry bound (`OnlineMatchViewModel`, unchanged by this story) and
 * the Worker's own ingestion/settlement (`native/worker/test/`, Node side).
 */
class WorkerSettlementTest {

  private companion object {
    val Retryable = SettlementPort.SettlementOutcome.Retryable
    val Denied = SettlementPort.SettlementOutcome.Denied
    const val BASE_URL = "https://worker.test"
    const val TOKEN = "test-id-token"

    const val SETTLED_BODY =
      """{"result":{"ok":true,"settled":true,"replayed":true,"matchId":"m1",""" +
        """"you":{"previousRp":600,"delta":30}}}"""
  }

  /** Records every request; answers from a canned response or a canned failure. */
  private class FakeTransport(
    var response: WorkerHttpResponse = WorkerHttpResponse(200, SETTLED_BODY),
    var failure: Exception? = null,
  ) : WorkerTransport {
    val requests = mutableListOf<WorkerHttpRequest>()

    override suspend fun post(request: WorkerHttpRequest): WorkerHttpResponse {
      requests += request
      failure?.let { throw it }
      return response
    }
  }

  private class CountingSettlement(
    var outcome: SettlementPort.SettlementOutcome =
      SettlementPort.SettlementOutcome.Settled(replayed = false, you = null),
  ) : SettlementPort {
    var calls = 0
    val matchIds = mutableListOf<String>()

    override suspend fun settle(matchId: String): SettlementPort.SettlementOutcome {
      calls++
      matchIds += matchId
      return outcome
    }
  }

  private fun workerSettlement(
    transport: FakeTransport,
    idTokenProvider: suspend () -> String? = { TOKEN },
    baseUrl: String = BASE_URL,
  ): WorkerSettlement = WorkerSettlement(
    idTokenProvider = idTokenProvider,
    baseUrl = baseUrl,
    transport = transport,
  )

  private fun errorBody(status: String): String =
    """{"error":{"status":"$status","message":"boom"}}"""

  // ── the cutover flag: one path, never both ─────────────────────────────

  @Test
  fun theWorkerFlagSelectsOnlyTheWorkerPath() = runTest {
    var workerBuilt = 0
    var legacyBuilt = 0
    val worker = CountingSettlement(Retryable)
    val legacy = CountingSettlement(SettlementPort.SettlementOutcome.Settled(false, null))

    val port = SettlementCutover.create(
      active = SettlementPath.WORKER,
      worker = { workerBuilt++; worker },
      legacy = { legacyBuilt++; legacy },
    )
    val outcome = port.settle("m1")

    assertEquals(Retryable, outcome)
    assertEquals(1, workerBuilt)
    assertEquals("legacy factory must not run on the Worker path", 0, legacyBuilt)
    assertEquals(1, worker.calls)
    assertEquals("legacy port must never be called on the Worker path", 0, legacy.calls)
  }

  @Test
  fun theLegacyFlagSelectsOnlyTheLegacyPath() = runTest {
    var workerBuilt = 0
    var legacyBuilt = 0
    val worker = CountingSettlement(Retryable)
    val legacy = CountingSettlement(SettlementPort.SettlementOutcome.Settled(false, null))

    val port = SettlementCutover.create(
      active = SettlementPath.LEGACY_CALLABLE,
      worker = { workerBuilt++; worker },
      legacy = { legacyBuilt++; legacy },
    )
    val outcome = port.settle("m1")

    assertEquals(SettlementPort.SettlementOutcome.Settled(false, null), outcome)
    assertEquals("Worker factory must not run on the legacy path", 0, workerBuilt)
    assertEquals(1, legacyBuilt)
    assertEquals(0, worker.calls)
    assertEquals(1, legacy.calls)
  }

  @Test
  fun theDefaultCutoverIsTheWorkerPath() = runTest {
    assertEquals(SettlementPath.WORKER, SettlementCutover.ACTIVE)

    var legacyBuilt = 0
    val worker = CountingSettlement(Retryable)
    val port = SettlementCutover.create(
      worker = { worker },
      legacy = { legacyBuilt++; CountingSettlement() },
    )

    assertEquals(Retryable, port.settle("m1"))
    assertEquals(0, legacyBuilt)
  }

  @Test
  fun aWorkerFailureNeverFallsBackToTheLegacyCallable() = runTest {
    // The Worker throws at transport level; a cutover port wired to both
    // factories must surface Retryable and leave the legacy counting port
    // at zero calls — a fallback would settle through a second authority.
    val transport = FakeTransport(failure = IOException("worker down"))
    val legacy = CountingSettlement(
      SettlementPort.SettlementOutcome.Settled(replayed = false, you = RpMovement(600, 30)),
    )
    val port = SettlementCutover.create(
      active = SettlementPath.WORKER,
      worker = { workerSettlement(transport) },
      legacy = { legacy },
    )

    assertEquals(Retryable, port.settle("m-ranked"))
    assertEquals("no fallback to the Firebase callable on Worker error", 0, legacy.calls)
    assertTrue(legacy.matchIds.isEmpty())
  }

  // ── the request: matchId only, token in the header ─────────────────────

  @Test
  fun theRequestIsTheMatchIdOnlyWithTheBearerToken() = runTest {
    val transport = FakeTransport()
    val outcome = workerSettlement(transport).settle("m-ranked")

    assertEquals(SettlementPort.SettlementOutcome.Settled(true, RpMovement(600, 30)), outcome)
    assertEquals(1, transport.requests.size)
    val request = transport.requests.single()
    assertEquals("https://worker.test/call/settleMatch", request.url)
    assertEquals(TOKEN, request.bearerToken)
    // Exact-body equality is the pin: no scores, no uid, no match data can
    // ride along — the Worker derives the caller from the bearer token and
    // reads the match document itself.
    assertEquals("""{"data":{"matchId":"m-ranked"}}""", request.bodyJson)
  }

  @Test
  fun aTrailingSlashOnTheBaseUrlDoesNotDoubleThePath() = runTest {
    val transport = FakeTransport()
    workerSettlement(transport, baseUrl = "https://worker.test/").settle("m1")

    assertEquals("https://worker.test/call/settleMatch", transport.requests.single().url)
  }

  // ── {result} mapping: unchanged SettlementResponse.forData ─────────────

  @Test
  fun theResultEnvelopeMapsExactlyLikeTheLegacyData() = runTest {
    val transport = FakeTransport()
    val outcome = workerSettlement(transport).settle("m1")

    val legacyReading = SettlementResponse.forData(
      mapOf(
        "ok" to true,
        "settled" to true,
        "replayed" to true,
        "matchId" to "m1",
        "you" to mapOf("previousRp" to 600, "delta" to 30),
      ),
    )
    assertEquals(legacyReading, outcome)
    assertEquals(
      SettlementPort.SettlementOutcome.Settled(replayed = true, you = RpMovement(600, 30)),
      outcome,
    )
  }

  @Test
  fun theLegacyNotRankedResultIsStillTheTerminalNoOp() = runTest {
    val transport = FakeTransport(
      WorkerHttpResponse(
        200,
        """{"result":{"ok":true,"settled":false,"reason":"NOT_RANKED","mode":"ROOM"}}""",
      ),
    )

    assertEquals(
      SettlementPort.SettlementOutcome.NotRanked("ROOM"),
      workerSettlement(transport).settle("m1"),
    )
  }

  // ── {error.status} mapping: forCodeName, plus the race override ────────

  @Test
  fun theRetryableCodesArePreservedThroughForCodeName() = runTest {
    val cases = listOf(
      504 to "DEADLINE_EXCEEDED",
      503 to "UNAVAILABLE",
      500 to "INTERNAL",
    )
    for ((httpStatus, code) in cases) {
      val transport = FakeTransport(WorkerHttpResponse(httpStatus, errorBody(code)))
      assertEquals("$code must stay retryable", Retryable, workerSettlement(transport).settle("m1"))
      assertEquals("forCodeName agrees for $code", Retryable, SettlementResponse.forCodeName(code))
    }
  }

  @Test
  fun everyOtherErrorCodeStaysDeniedThroughForCodeName() = runTest {
    val cases = listOf(
      401 to "UNAUTHENTICATED",
      403 to "PERMISSION_DENIED",
      400 to "INVALID_ARGUMENT",
      501 to "UNIMPLEMENTED",
    )
    for ((httpStatus, code) in cases) {
      val transport = FakeTransport(WorkerHttpResponse(httpStatus, errorBody(code)))
      assertEquals("$code must stay denied", Denied, workerSettlement(transport).settle("m1"))
      assertEquals("forCodeName agrees for $code", Denied, SettlementResponse.forCodeName(code))
    }
  }

  @Test
  fun notFoundAndFailedPreconditionAreTheRetryableIngestionRace() = runTest {
    // Owner ruling: the Worker ingests complete matches asynchronously, so
    // these two codes mean "not there yet" on this path — bounded retry,
    // even though the legacy mapping reads both as terminal denials.
    val cases = listOf(
      404 to "NOT_FOUND",
      400 to "FAILED_PRECONDITION",
    )
    for ((httpStatus, code) in cases) {
      val transport = FakeTransport(WorkerHttpResponse(httpStatus, errorBody(code)))
      assertEquals("$code must fail safe to retryable", Retryable, workerSettlement(transport).settle("m1"))
      assertEquals("the legacy reading of $code stays denied", Denied, SettlementResponse.forCodeName(code))
    }
  }

  // ── Worker-down shapes: fail closed to Retryable ───────────────────────

  @Test
  fun aTransportFailureIsRetryable() = runTest {
    val transport = FakeTransport(failure = IOException("connect reset"))
    assertEquals(Retryable, workerSettlement(transport).settle("m1"))
    assertEquals(1, transport.requests.size)
  }

  @Test
  fun aMissingOrThrowingTokenFailsClosedWithoutCallingTheTransport() = runTest {
    val providers: List<suspend () -> String?> = listOf(
      { null },
      { "" },
      { throw IOException("auth unavailable") },
    )
    for (provider in providers) {
      val transport = FakeTransport()
      val outcome = workerSettlement(transport, idTokenProvider = provider).settle("m1")
      assertEquals(Retryable, outcome)
      assertTrue("no request without a token", transport.requests.isEmpty())
    }
  }

  @Test
  fun anUnusableBaseUrlFailsClosedWithoutCallingTheTransport() = runTest {
    val transport = FakeTransport()
    val outcome = workerSettlement(transport, baseUrl = "").settle("m1")
    assertEquals(Retryable, outcome)
    assertTrue(transport.requests.isEmpty())
  }

  @Test
  fun anUnrecognizedEnvelopeIsRetryableNeverSettled() = runTest {
    val bodies = listOf(
      200 to "not json at all",
      200 to "{}",
      200 to """{"error":{"message":"no status"}}""",
      200 to """{"result":null}""",
      // A success payload on an error status is not read as a settlement.
      500 to """{"result":{"settled":true}}""",
      // A proxy/down-worker error page is not a verdict about the match.
      502 to "<html>bad gateway</html>",
    )
    for ((httpStatus, body) in bodies) {
      val transport = FakeTransport(WorkerHttpResponse(httpStatus, body))
      val outcome = workerSettlement(transport).settle("m1")
      assertEquals("body=$body status=$httpStatus", Retryable, outcome)
    }
  }
}
