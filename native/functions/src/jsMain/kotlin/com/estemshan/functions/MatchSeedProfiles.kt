package com.estemshan.functions

/**
 * Firebase-side seed leg for D6 (ruling 5 of 2026-12-01, service identity
 * follow-up of 2026-12-02).
 *
 * A `matches/{matchId}` creation trigger reads the human roster from the match
 * document, Admin-reads each `players/{uid}` pre-image, and POSTs
 * `{ matchId, players: [{ uid, data }] }` to the Worker's existing
 * `/rpc/seedProfiles` route with a Firebase ID token minted for a dedicated
 * service account. The Worker verifies that token through its RS256/JWKS
 * verifier and pins the verified `sub` to `SERVICE_IDENTITY_SUBJECTS`.
 *
 * Boundaries, deliberately:
 *  - NO Firestore write. A failed seed throws so the platform retries; it
 *    never elevates its failure into a match/player write.
 *  - NO settlement semantics. The DO's upsert is already idempotent by `uid`,
 *    so a retry re-sending identical values is a no-op there.
 *  - NO bot profiles. The match document's `players[]` IS the human roster —
 *    the same rule `seedProfilesIntoStore` and the folded seat read use. A seat
 *    occupant absent from that roster is a bot and is never read or seeded.
 *  - NO static shared secret. The web API key used only for the custom-token →
 *    ID-token exchange is a public Firebase client key, never an auth secret
 *    for the Worker.
 */

/** The Worker route is fixed by `native/worker/src/service-routes.js`. */
internal const val SEED_PROFILES_PATH = "/rpc/seedProfiles"

internal const val SEED_FIELD_PLAYERS = "players"

/** One human's pre-image, as the DO's seed seam expects it. */
data class SeedPlayer(val uid: String, val data: Map<String, Any?>)

/** The envelope POSTed to `/rpc/seedProfiles` (no `{ data }` callable wrapper). */
data class SeedPayload(val matchId: String, val players: List<SeedPlayer>)

/** The DO's acknowledgement, reduced to what the trigger may safely log. */
data class SeedAck(val ok: Boolean, val seeded: Int, val skipped: Int)

/**
 * A retriable seed failure. [reason] is a fixed, non-sensitive token — never a
 * uid, profile field, bearer token or response body — so it is safe to log.
 */
class SeedFailure(val reason: String) : Throwable("D6 seed failed: $reason")

/** Admin read of one `players/{uid}` document; null means it does not exist. */
interface ProfileSource {
  suspend fun read(uid: String): Map<String, Any?>?
}

/** The Admin-Auth custom-token mint, injected so tests never touch Admin. */
interface CustomTokenSource {
  suspend fun customToken(uid: String): String
}

/** Supplies the Firebase ID token the Worker will verify. */
interface ServiceTokenSource {
  suspend fun idToken(): String
}

/** The single POST to the Worker, injected so tests never open a socket. */
interface SeedTransport {
  suspend fun post(url: String, token: String, payload: SeedPayload): SeedAck
}

/**
 * A JSON POST helper shape shared by the Auth exchange and the Worker hop.
 * Header maps are explicit so the token never leaks into a body or a log line.
 */
typealias SeedJsonPost = suspend (
  url: String,
  body: Any?,
  headers: Map<String, String>,
) -> Map<String, Any?>

/**
 * The human UIDs of a match, in roster order.
 *
 * `players` is the humans-only roster for EVERY creation path: the client
 * path, the ranked queue and the admin-written bot-filled table all carry it,
 * and `readSeatInputs`/`seedProfilesIntoStore` use exactly this list to skip
 * bots. Seats whose occupant is outside the roster are therefore bots and are
 * excluded here before any profile read — no uid-prefix guessing, no dependence
 * on `botSeats`, which names SEATS rather than players.
 *
 * An absent or empty roster is fail-closed: without it there is no way to tell
 * a human from a bot, so the trigger fails and the platform retries.
 */
fun humanSeedUids(match: Map<String, Any?>): List<String> {
  val roster = (match[SEED_FIELD_PLAYERS] as? List<*>)
    ?.mapNotNull { it as? String }
    ?.filter { it.isNotBlank() }
    ?.distinct()
  if (roster.isNullOrEmpty()) throw SeedFailure("no-human-roster")
  // `seats` is deliberately NOT consulted. A bot seat's occupant is already
  // absent from `players`; letting `botSeats` override the roster could drop a
  // real human on a malformed document, which the fold would never do.
  return roster
}

/**
 * Normalizes an Admin-read profile into the plain map the Worker's `data` field
 * requires. `dynamicToKotlin` is the same choke point the other Admin adapters
 * use: Admin returns plain JS objects, which a Kotlin `as? Map` cast misses.
 */
private fun normalizeProfile(profile: Map<String, Any?>): Map<String, Any?> =
  (dynamicToKotlin(profile) as? Map<String, Any?>)
    ?: throw SeedFailure("profile-malformed")

/** Builds the exact envelope sent to the Worker. Pure, so retries are stable. */
fun buildSeedPayload(
  matchId: String,
  match: Map<String, Any?>,
  profiles: Map<String, Map<String, Any?>>,
): SeedPayload {
  val uids = humanSeedUids(match)
  val missing = uids.any { profiles[it] == null }
  if (missing) throw SeedFailure("profile-missing")
  return SeedPayload(
    matchId,
    uids.map { uid -> SeedPlayer(uid, normalizeProfile(profiles.getValue(uid))) },
  )
}

/**
 * The whole Firebase leg, with every external effect injected.
 *
 * Order: roster → profile reads → token → POST. A missing roster, a missing
 * profile, a token failure or a rejected POST all throw; nothing is written to
 * Firestore and the trigger remains retriable. The payload carries no random
 * or clock value, so a replay sends byte-identical values to the DO's
 * idempotent upsert.
 */
suspend fun seedProfilesForMatch(
  matchId: String,
  match: Map<String, Any?>,
  profiles: ProfileSource,
  tokens: ServiceTokenSource,
  transport: SeedTransport,
  workerUrl: String,
): SeedAck {
  val uids = humanSeedUids(match)
  val preimages = LinkedHashMap<String, Map<String, Any?>>()
  for (uid in uids) {
    preimages[uid] = profiles.read(uid)?.let { normalizeProfile(it) }
      ?: throw SeedFailure("profile-missing")
  }
  val payload = buildSeedPayload(matchId, match, preimages)
  val token = tokens.idToken()
  val url = workerUrl.trimEnd('/') + SEED_PROFILES_PATH
  val ack = transport.post(url, token, payload)
  if (!ack.ok) throw SeedFailure("worker-rejected")
  return ack
}
