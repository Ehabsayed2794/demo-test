package com.estemshan.services

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The future/V2 [SettlementPort] — a thin HTTP read over the Worker-side
 * `settleMatch` callable (`native/worker/src/manifest.js`), prepared while
 * RANKED is deferred from V1 (docs/decisions/2026-11-13-ranked-deferred-from-v1.md).
 * Nothing here activates RANKED in the V1 UI or flow: the trigger stays where
 * it has always been, in `OnlineMatchViewModel.maybeSettle` — RANKED-only and
 * once per session — and this port adds no trigger, debounce, or guard of its
 * own, for the same reason [CallableSettlement] adds none: the settler
 * re-derives everything server-side, so a client-side check against a stale
 * snapshot could only ask the one copy that cannot answer.
 *
 * WIRE — the Firebase callable envelope the Worker speaks
 * (`native/worker/src/callable.js`): POST `{"data": {"matchId": ...}}` with
 * `Authorization: Bearer <Firebase ID token>` to
 * `$WORKER_BASE_URL/call/settleMatch`, answering `{"result": ...}` on success
 * or `{"error": {"status": ..., "message": ...}}` on failure. The body carries
 * the matchId and NOTHING else — no match data, no scores, no uid: the Worker
 * verifies the bearer token, derives the caller from it, and reads the match
 * document (status `complete` only) with its service account. Responses are
 * parsed through the UNCHANGED [SettlementResponse] mapping beside the legacy
 * callable, so the vocabulary (`settled`, `replayed`, `you`, ...) and the
 * retryable-code split cannot drift between the two transports.
 *
 * FAIL SAFE (owner ruling) — a Worker that is down, unreachable, or answering
 * in a shape this build cannot read maps to
 * [SettlementPort.SettlementOutcome.Retryable], the caller's existing bounded
 * "try again later" path, and NEVER falls back to the Firebase callable: a
 * silent success or a second path settling the same match would put two
 * authorities behind one reveal. The same applies to the ingestion race: the
 * Worker settles only matches it has ingested (status `complete`), so a
 * `NOT_FOUND` / `FAILED_PRECONDITION` answer here usually means "not ingested
 * yet", not "denied" — those two codes are therefore retried even though
 * [SettlementResponse.forCodeName] would read them as terminal denials on the
 * legacy path. Every other error status goes through `forCodeName` unchanged,
 * preserving the retryable split (DEADLINE_EXCEEDED / UNAVAILABLE / INTERNAL)
 * this layer already pins.
 */
class WorkerSettlement(
  /**
   * Supplies the Firebase ID token for the `Authorization` header. Injected
   * (rather than read from FirebaseAuth here) because `:services` carries no
   * auth dependency in its main source set — the wiring point in `:app`
   * supplies a lambda over the signed-in user. A null, blank, or throwing
   * provider fails closed to Retryable without touching the transport.
   */
  private val idTokenProvider: suspend () -> String?,
  private val baseUrl: String = WORKER_BASE_URL,
  private val transport: WorkerTransport = HttpURLConnectionWorkerTransport,
) : SettlementPort {

  override suspend fun settle(matchId: String): SettlementPort.SettlementOutcome {
    val token = try {
      idTokenProvider()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      return SettlementPort.SettlementOutcome.Retryable
    }
    if (token.isNullOrBlank()) {
      return SettlementPort.SettlementOutcome.Retryable
    }

    val base = baseUrl.trim().trimEnd('/')
    if (!base.startsWith("http://") && !base.startsWith("https://")) {
      // No usable Worker endpoint is a transport failure, not a verdict:
      // fail closed to the retryable path and never to the legacy callable.
      return SettlementPort.SettlementOutcome.Retryable
    }

    val response = try {
      transport.post(
        WorkerHttpRequest(
          url = base + CALL_PATH,
          bearerToken = token,
          bodyJson = requestBody(matchId),
        ),
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      // Worker-down: no network, no route, an interrupted call. The caller's
      // bounded backoff owns these, exactly as on the legacy path.
      return SettlementPort.SettlementOutcome.Retryable
    }

    return outcomeForEnvelope(response.statusCode, response.body)
  }

  /**
   * Maps one Worker envelope body to the outcome [SettlementResponse] already
   * defines. `{result}` on a 2xx goes through [SettlementResponse.forData]
   * untouched; `{error.status}` goes through [SettlementResponse.forCodeName]
   * with the two ingestion-race codes forced to Retryable (see the class
   * doc). Anything else — unparseable, not an envelope, a success payload on
   * an error status — is Retryable: this layer never guesses a verdict, and
   * the caller's retry bound makes Retryable the fail-safe direction.
   */
  private fun outcomeForEnvelope(statusCode: Int, body: String): SettlementPort.SettlementOutcome {
    val envelope = (try {
      WorkerJsonParser.parse(body)
    } catch (e: Exception) {
      return SettlementPort.SettlementOutcome.Retryable
    }) as? Map<*, *> ?: return SettlementPort.SettlementOutcome.Retryable

    val error = envelope[ERROR] as? Map<*, *>
    if (error != null) {
      val status = error[STATUS] as? String
        ?: return SettlementPort.SettlementOutcome.Retryable
      return if (status in INGESTION_RACE_CODES) {
        SettlementPort.SettlementOutcome.Retryable
      } else {
        SettlementResponse.forCodeName(status)
      }
    }

    if (envelope.containsKey(RESULT)) {
      if (statusCode !in 200..299) {
        return SettlementPort.SettlementOutcome.Retryable
      }
      return SettlementResponse.forData(envelope[RESULT])
    }

    return SettlementPort.SettlementOutcome.Retryable
  }

  /** The exact request body: the matchId and nothing else — no uid, no scores. */
  private fun requestBody(matchId: String): String =
    "{\"data\":{\"matchId\":\"${escapeJsonString(matchId)}\"}}"

  private fun escapeJsonString(value: String): String = buildString(value.length) {
    for (ch in value) {
      when (ch) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        '\b' -> append("\\b")
        '\u000C' -> append("\\f")
        else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
      }
    }
  }

  companion object {
    /**
     * The deployed Worker's base URL, confirmed against `wrangler deploy`
     * (worker `estemshan-ranked` on the ehabselbarbary account). Constructor-
     * injected so a future build-config value can replace it without touching
     * this file; an unreachable or wrong value fails closed to Retryable above,
     * never to the legacy callable.
     */
    const val WORKER_BASE_URL = "https://estemshan-ranked.ehabselbarbary.workers.dev"

    const val CALL_PATH = "/call/settleMatch"

    /**
     * The ingestion-race codes: the match document exists in Firestore but
     * the Worker's poll (complete matches only) has not ingested it yet, or
     * the callable name is not being served. Retryable here even though the
     * legacy mapping reads both as terminal — a bounded retry is the owner's
     * approved answer, and the settler's once-only record makes it safe.
     */
    private val INGESTION_RACE_CODES = setOf("NOT_FOUND", "FAILED_PRECONDITION")

    private const val RESULT = "result"
    private const val ERROR = "error"
    private const val STATUS = "status"
  }
}

/** One POST to the Worker: enough to make the call, nothing to log a token in. */
data class WorkerHttpRequest(
  val url: String,
  val bearerToken: String,
  val bodyJson: String,
)

/** One Worker reply: the HTTP status and the raw body, parsed by the caller. */
data class WorkerHttpResponse(
  val statusCode: Int,
  val body: String,
)

/**
 * The HTTP seam under [WorkerSettlement] — the same boundary `FirebaseFunctions`
 * is for [CallableSettlement]. Production is [HttpURLConnectionWorkerTransport];
 * the hermetic JVM test stands in with a fake that records the request and
 * returns a canned envelope, so the wire shape and the outcome mapping are
 * pinned without a socket.
 */
interface WorkerTransport {
  suspend fun post(request: WorkerHttpRequest): WorkerHttpResponse
}

/**
 * The production [WorkerTransport]: a plain `HttpURLConnection` POST on the IO
 * dispatcher (the transport blocks; the caller may be on any dispatcher).
 * Deliberately no HTTP-client dependency — `:services` declares none, and this
 * one call needs none. Timeouts are bounded so a hung Worker surfaces as the
 * Retryable transport failure above rather than an unbounded await.
 */
object HttpURLConnectionWorkerTransport : WorkerTransport {

  private const val CONNECT_TIMEOUT_MS = 10_000
  private const val READ_TIMEOUT_MS = 15_000

  override suspend fun post(request: WorkerHttpRequest): WorkerHttpResponse =
    withContext(Dispatchers.IO) {
      val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        doOutput = true
        setRequestProperty("Authorization", "Bearer ${request.bearerToken}")
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Accept", "application/json")
      }
      try {
        connection.outputStream.use { it.write(request.bodyJson.toByteArray(Charsets.UTF_8)) }
        val statusCode = connection.responseCode
        val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        WorkerHttpResponse(statusCode = statusCode, body = body)
      } finally {
        connection.disconnect()
      }
    }
}

/**
 * The owner-approved single-path cutover flag. Exactly ONE settlement path is
 * active at a time — [SettlementPath.WORKER] (the new [WorkerSettlement]) or
 * [SettlementPath.LEGACY_CALLABLE] (the existing `CallableSettlement` over the
 * `settleMatch` Firebase callable) — never both: [create] invokes only the
 * selected factory, so the inactive port is not even constructed, and a Worker
 * failure on the active path can never fall through to the other. Flipping
 * [ACTIVE] is the whole cutover (and the whole rollback).
 */
enum class SettlementPath {
  WORKER,
  LEGACY_CALLABLE,
}

/** The cutover itself: one flag, one active path, selected at wiring time. */
object SettlementCutover {

  /**
   * The prepared V2 cutover: the Worker path is active for the settlement
   * seam. RANKED is deferred from V1, so no V1 flow reaches this seam; when
   * RANKED returns, the Worker — not the Firebase callable — is the path
   * behind `OnlineServices.settlements`, with the legacy callable one flip
   * away as the rollback.
   */
  val ACTIVE: SettlementPath = SettlementPath.WORKER

  /**
   * Builds the ONE active settlement port. Only [active]'s factory runs; the
   * other path's factory is never invoked, so the inactive transport cannot
   * be constructed, let alone called, by accident.
   */
  fun create(
    active: SettlementPath = ACTIVE,
    worker: () -> SettlementPort,
    legacy: () -> SettlementPort,
  ): SettlementPort = when (active) {
    SettlementPath.WORKER -> worker()
    SettlementPath.LEGACY_CALLABLE -> legacy()
  }
}

/**
 * The smallest JSON reader that can read a callable envelope — objects,
 * arrays, strings, numbers, booleans, null — into the `Map`/`List` shapes
 * [SettlementResponse.forData] already consumes. Hand-rolled because
 * `:services` declares no JSON library and the Android `org.json` stubs throw
 * on a plain JVM, which would put the mapping under test out of hermetic
 * reach. Numbers arrive as [Long] when integral and [Double] otherwise;
 * `forData` reads either through `Number`. Malformed input throws
 * [IllegalArgumentException], which the caller maps to Retryable.
 */
private object WorkerJsonParser {

  fun parse(text: String): Any? {
    val parser = Parser(text)
    parser.skipWhitespace()
    val value = parser.parseValue(depth = 0)
    parser.skipWhitespace()
    require(parser.atEnd()) { "trailing content after JSON value" }
    return value
  }

  private class Parser(private val text: String) {
    private var pos = 0

    fun atEnd(): Boolean = pos >= text.length

    fun skipWhitespace() {
      while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    fun parseValue(depth: Int): Any? {
      require(depth <= MAX_DEPTH) { "JSON nesting too deep" }
      skipWhitespace()
      require(!atEnd()) { "unexpected end of JSON" }
      return when (text[pos]) {
        '{' -> parseObject(depth)
        '[' -> parseArray(depth)
        '"' -> parseString()
        't' -> parseLiteral("true", true)
        'f' -> parseLiteral("false", false)
        'n' -> parseLiteral("null", null)
        else -> parseNumber()
      }
    }

    private fun parseObject(depth: Int): Map<String, Any?> {
      pos++ // consume '{'
      val fields = LinkedHashMap<String, Any?>()
      skipWhitespace()
      if (!atEnd() && text[pos] == '}') {
        pos++
        return fields
      }
      while (true) {
        skipWhitespace()
        val key = parseString()
        skipWhitespace()
        expect(':')
        fields[key] = parseValue(depth + 1)
        skipWhitespace()
        require(!atEnd()) { "unterminated JSON object" }
        when (text[pos]) {
          ',' -> pos++
          '}' -> {
            pos++
            return fields
          }
          else -> throw IllegalArgumentException("expected ',' or '}' in JSON object")
        }
      }
    }

    private fun parseArray(depth: Int): List<Any?> {
      pos++ // consume '['
      val items = ArrayList<Any?>()
      skipWhitespace()
      if (!atEnd() && text[pos] == ']') {
        pos++
        return items
      }
      while (true) {
        items.add(parseValue(depth + 1))
        skipWhitespace()
        require(!atEnd()) { "unterminated JSON array" }
        when (text[pos]) {
          ',' -> pos++
          ']' -> {
            pos++
            return items
          }
          else -> throw IllegalArgumentException("expected ',' or ']' in JSON array")
        }
      }
    }

    private fun parseString(): String {
      expect('"')
      val out = StringBuilder()
      while (pos < text.length) {
        val ch = text[pos++]
        when (ch) {
          '"' -> return out.toString()
          '\\' -> out.append(parseEscape())
          else -> out.append(ch)
        }
      }
      throw IllegalArgumentException("unterminated JSON string")
    }

    private fun parseEscape(): Char {
      require(pos < text.length) { "unterminated JSON escape" }
      return when (val esc = text[pos++]) {
        '"' -> '"'
        '\\' -> '\\'
        '/' -> '/'
        'b' -> '\b'
        'f' -> '\u000C'
        'n' -> '\n'
        'r' -> '\r'
        't' -> '\t'
        'u' -> {
          require(pos + 4 <= text.length) { "truncated \\u escape" }
          val hex = text.substring(pos, pos + 4)
          pos += 4
          hex.toInt(16).toChar()
        }
        else -> throw IllegalArgumentException("invalid JSON escape: \\$esc")
      }
    }

    private fun parseLiteral(word: String, value: Any?): Any? {
      require(text.startsWith(word, pos)) { "invalid JSON literal" }
      pos += word.length
      return value
    }

    private fun parseNumber(): Number {
      val start = pos
      while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
      require(pos > start) { "invalid JSON value" }
      val raw = text.substring(start, pos)
      val integral = raw.none { it == '.' || it == 'e' || it == 'E' }
      return if (integral) {
        raw.toLongOrNull() ?: raw.toDoubleOrNull()
          ?: throw IllegalArgumentException("invalid JSON number: $raw")
      } else {
        raw.toDoubleOrNull() ?: throw IllegalArgumentException("invalid JSON number: $raw")
      }
    }

    private fun expect(expected: Char) {
      skipWhitespace()
      require(!atEnd() && text[pos] == expected) { "expected '$expected' in JSON" }
      pos++
    }
  }

  private const val MAX_DEPTH = 64
}
