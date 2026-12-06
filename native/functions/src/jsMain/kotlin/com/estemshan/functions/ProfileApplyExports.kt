// This file deliberately has NO package declaration even though it sits under
// the com/estemshan/functions directory. @JsExport builds the export name from
// the package chain, and BOTH the Firebase CLI's trigger discovery and the
// deploy-manifest parity test expect a FLAT
// `kotlin.applyExportedProfileUpdates`. The logic stays packaged and testable
// in ProfileExportApply.kt / ProfileApplyAdapters.kt; only this entry point is
// top-level.

import com.estemshan.functions.AdminCustomTokenSource
import com.estemshan.functions.AdminProfileFieldApplier
import com.estemshan.functions.ApplyFailure
import com.estemshan.functions.FirebaseServiceIdentity
import com.estemshan.functions.WorkerApplyTransport
import com.estemshan.functions.applyExportedProfiles
import com.estemshan.functions.onSchedule
import com.estemshan.functions.seedJsonPost
import com.estemshan.functions.toPlain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.promise

/** Module scope for the scheduled handler's Promise bridge, as in SeasonResetExports.kt. */
private val ApplyScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/**
 * D6 apply leg (owner ruling 2026-12-01 §5, service identity follow-up
 * 2026-12-02, option 2): every minute, poll the Worker's existing
 * `/call/exportEvents`, apply the absolute folded `profileUpdate` values to
 * `players/{uid}` with field-level Firestore `update()`, then POST
 * `/call/ackEvents` so the Worker stamps `applied_at`.
 *
 * The token is a Firebase ID token minted for the dedicated service account;
 * the Worker verifies it with its existing RS256/JWKS verifier and pins the
 * subject to `SERVICE_IDENTITY_SUBJECTS`. No shared secret exists.
 *
 * Every failure throws, so the run stays FAILED and the platform retries.
 * That is safe by construction: values are absolute, the Firestore write is
 * idempotent, and un-acked keys are simply exported again. Nothing is ever
 * acked before it is applied.
 *
 * Deploy-time environment (owner provisioning, no credential in this repo):
 *  - APPLY_WORKER_URL     base URL of the Worker (route is appended);
 *  - FIREBASE_WEB_API_KEY project's public web key for custom→ID exchange;
 *  - APPLY_SERVICE_UID    dedicated service uid, allow-listed in the Worker's
 *                         SERVICE_IDENTITY_SUBJECTS. It must name the same
 *                         service account the seed leg uses if both run.
 */
@JsExport
@JsName("applyExportedProfileUpdates")
val applyExportedProfileUpdates = onSchedule(
  js("({ schedule: '* * * * *', timeZone: 'UTC' })"),
) { _ ->
  ApplyScope.promise {
    try {
      val workerUrl = js("process.env.APPLY_WORKER_URL") as? String
      val apiKey = js("process.env.FIREBASE_WEB_API_KEY") as? String
      val serviceUid = js("process.env.APPLY_SERVICE_UID") as? String
      if (workerUrl.isNullOrBlank() || apiKey.isNullOrBlank() || serviceUid.isNullOrBlank()) {
        throw ApplyFailure("configuration-missing")
      }

      val report = applyExportedProfiles(
        workerUrl,
        FirebaseServiceIdentity(
          serviceUid,
          apiKey,
          AdminCustomTokenSource(),
          ::seedJsonPost,
        ),
        WorkerApplyTransport(::seedJsonPost),
        AdminProfileFieldApplier(),
      )
      // Counts only. No uid, event key, field value or token is ever logged.
      console.log(
        "D6_APPLY exported=${report.exported} applied=${report.applied} " +
          "acked=${report.acked} hasMore=${report.hasMore}",
      )
      toPlain(
        mapOf(
          "exported" to report.exported,
          "applied" to report.applied,
          "acked" to report.acked,
          "hasMore" to report.hasMore,
        ),
      )
    } catch (failure: Throwable) {
      val reason = if (failure is ApplyFailure) failure.reason else "unexpected"
      console.warn("D6_APPLY_FAILED reason=$reason")
      throw failure
    }
  }
}
