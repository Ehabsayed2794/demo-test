// This file deliberately has NO package declaration even though it sits under
// the com/estemshan/functions directory. @JsExport builds the export name from
// the package chain, and BOTH the Firebase CLI's trigger discovery and the
// deploy-manifest parity test expect a FLAT `kotlin.seedProfilesOnMatchCreated`.
// The logic stays packaged and testable in MatchSeedProfiles.kt / SeedAdapters.kt;
// only this entry point is top-level.

import com.estemshan.functions.AdminCustomTokenSource
import com.estemshan.functions.AdminProfileSource
import com.estemshan.functions.FirebaseServiceIdentity
import com.estemshan.functions.SeedFailure
import com.estemshan.functions.WorkerSeedTransport
import com.estemshan.functions.dynamicToKotlin
import com.estemshan.functions.onDocumentCreated
import com.estemshan.functions.seedJsonPost
import com.estemshan.functions.seedProfilesForMatch
import com.estemshan.functions.toPlain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.promise

/** Module scope for the trigger's Promise bridge, as in SeasonResetExports.kt. */
private val SeedTriggerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/**
 * D6 seed leg (owner ruling 2026-12-01 §5, service identity follow-up
 * 2026-12-02, option 2): every match creation — client, ranked queue, bot-filled
 * table or emulator harness — is observed at one point. The created document's
 * `players[]` is the human roster; bots are skipped before any Admin read.
 *
 * The handler throws on every failure, so a draft, token-exchange failure or
 * Worker rejection stays a FAILED trigger that the platform retries. It never
 * writes Firestore, and the DO's per-uid upsert makes a replay harmless.
 *
 * Deploy-time environment (owner provisioning, no credential in this repo):
 *  - SEED_WORKER_URL       base URL of the Worker (route is appended);
 *  - FIREBASE_WEB_API_KEY  project's public web key for custom→ID exchange;
 *  - SEED_SERVICE_UID      dedicated service uid, allow-listed in the Worker's
 *                          SERVICE_IDENTITY_SUBJECTS.
 */
@JsExport
@JsName("seedProfilesOnMatchCreated")
val seedProfilesOnMatchCreated = onDocumentCreated("matches/{matchId}") { event ->
  val matchId = event.params.matchId
  SeedTriggerScope.promise {
    try {
      val workerUrl = js("process.env.SEED_WORKER_URL") as? String
      val apiKey = js("process.env.FIREBASE_WEB_API_KEY") as? String
      val serviceUid = js("process.env.SEED_SERVICE_UID") as? String
      if (workerUrl.isNullOrBlank() || apiKey.isNullOrBlank() || serviceUid.isNullOrBlank()) {
        throw SeedFailure("configuration-missing")
      }
      val match = dynamicToKotlin(event.data.data()) as? Map<String, Any?>
        ?: throw SeedFailure("match-document-unreadable")

      val identity = FirebaseServiceIdentity(
        serviceUid,
        apiKey,
        AdminCustomTokenSource(),
        ::seedJsonPost,
      )
      val ack = seedProfilesForMatch(
        matchId,
        match,
        AdminProfileSource(),
        identity,
        WorkerSeedTransport(::seedJsonPost),
        workerUrl,
      )
      // Counts and matchId only. No uid, profile field or token is ever logged.
      console.log(
        "D6_SEED matchId=$matchId seeded=${ack.seeded} skipped=${ack.skipped}",
      )
      toPlain(
        mapOf(
          "matchId" to matchId,
          "seeded" to ack.seeded,
          "skipped" to ack.skipped,
        ),
      )
    } catch (failure: Throwable) {
      val reason = if (failure is SeedFailure) failure.reason else "unexpected"
      console.warn("D6_SEED_FAILED matchId=$matchId reason=$reason")
      throw failure
    }
  }
}
