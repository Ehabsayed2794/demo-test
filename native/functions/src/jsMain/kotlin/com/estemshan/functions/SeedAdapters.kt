package com.estemshan.functions

import com.estemshan.functions.seedauth.getAuth as seedAdminAuth
import com.estemshan.functions.seedhttp.fetch as seedFetch
import kotlin.js.JSON
import kotlinx.coroutines.await

/**
 * The real adapters behind the injected seed seams. Only the exported trigger
 * constructs these; every unit test uses fakes and never touches Admin, the
 * network or an environment variable.
 */

/** Firebase Auth REST endpoint that exchanges a custom token for an ID token. */
internal const val IDENTITY_TOOLKIT_SIGN_IN_PATH =
  "https://identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken"

/** Admin read of `players/{uid}`. No write: the DO remains authoritative. */
class AdminProfileSource : ProfileSource {
  init {
    ensureDefaultAdminApp()
  }

  private val db = getFirestore()

  override suspend fun read(uid: String): Map<String, Any?>? {
    val snapshot = db.collection("players").doc(uid).get().await()
    if (!snapshot.exists) return null
    return dynamicToKotlin(snapshot.data()) as? Map<String, Any?>
      ?: throw SeedFailure("profile-malformed")
  }
}

/** Mints a custom token for the dedicated service account via Admin Auth. */
class AdminCustomTokenSource : CustomTokenSource {
  init {
    ensureDefaultAdminApp()
  }

  override suspend fun customToken(uid: String): String =
    seedAdminAuth().createCustomToken(uid).await()
}

/**
 * Exchanges the custom token for a real Firebase ID token. The Worker's
 * verifier checks the ID token's issuer/audience/signature and then pins its
 * `sub` to `SERVICE_IDENTITY_SUBJECTS`; a custom token alone would be refused.
 *
 * `webApiKey` is the project's PUBLIC web API key (the same value the Android
 * app ships). It is not a shared service secret: the Worker never sees it, and
 * it grants no authority on its own — a caller still needs a custom token
 * signed by the project's service account.
 */
class FirebaseServiceIdentity(
  private val serviceUid: String,
  private val webApiKey: String,
  private val customTokens: CustomTokenSource,
  private val post: SeedJsonPost,
) : ServiceTokenSource {
  override suspend fun idToken(): String {
    val customToken = customTokens.customToken(serviceUid)
    if (customToken.isBlank()) throw SeedFailure("custom-token-missing")
    val url = "$IDENTITY_TOOLKIT_SIGN_IN_PATH?key=$webApiKey"
    val body = post(
      url,
      mapOf("token" to customToken, "returnSecureToken" to true),
      emptyMap(),
    )
    val token = body["idToken"] as? String
    if (token.isNullOrBlank()) throw SeedFailure("id-token-missing")
    return token
  }
}

/** POSTs the seed envelope to the Worker with the service ID token as a bearer. */
class WorkerSeedTransport(
  private val post: SeedJsonPost,
) : SeedTransport {
  override suspend fun post(url: String, token: String, payload: SeedPayload): SeedAck {
    val body = mapOf(
      "matchId" to payload.matchId,
      "players" to payload.players.map { player ->
        mapOf("uid" to player.uid, "data" to player.data)
      },
    )
    val envelope = post(
      url,
      toPlain(body),
      mapOf("authorization" to "Bearer $token"),
    )
    // `ok()` in native/worker/src/callable.js wraps every success as
    // `{ result: ... }`, including the D6 service routes. A malformed success
    // body is a failure, never a silently-success seed.
    @Suppress("UNCHECKED_CAST")
    val result = envelope["result"] as? Map<String, Any?>
      ?: throw SeedFailure("response-not-object")
    val ok = result["ok"] as? Boolean ?: false
    val seeded = (result["seeded"] as? Number)?.toInt() ?: 0
    val skipped = (result["skipped"] as? Number)?.toInt() ?: 0
    return SeedAck(ok, seeded, skipped)
  }
}

/**
 * The only real HTTP call: plain JSON in, plain map out. Non-2xx becomes a
 * fixed reason code so a failing exchange or seed never echoes an upstream body
 * (which could contain a token or a uid) into a log line.
 */
suspend fun seedJsonPost(
  url: String,
  body: Any?,
  headers: Map<String, String>,
): Map<String, Any?> {
  val allHeaders = LinkedHashMap<String, String>()
  allHeaders["content-type"] = "application/json"
  allHeaders.putAll(headers)
  val init = toPlain(
    mapOf(
      "method" to "POST",
      "headers" to allHeaders,
      "body" to JSON.stringify(toPlain(body)),
    ),
  )
  val response = seedFetch(url, init).await()
  if (!response.ok) throw SeedFailure("http-${response.status}")
  val parsed = response.json().await()
  return dynamicToKotlin(parsed) as? Map<String, Any?>
    ?: throw SeedFailure("response-not-object")
}
