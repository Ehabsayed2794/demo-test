package com.estemshan.game.data

import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.tasks.await

/**
 * The narrow callable seam for V1 account deletion (owner ruling 2026-12-01
 * §6). The UI sees ONLY this port: no Firebase type crosses into a Composable
 * or a ViewModel, and no client-side delete touches Firestore or Auth. The
 * callable's Admin SDK is the only writer of the caller's account data.
 *
 * The body deliberately sends no uid: the Functions runtime verifies the
 * caller and the server deletes only that verified identity's documents, so
 * there is no client-supplied identity for a spoofed payload to ride.
 */
interface DeleteAccountPort {

  suspend fun delete(): DeleteAccountOutcome

  sealed interface DeleteAccountOutcome {

    /** The deletion committed (or replayed its claim): the caller is gone. */
    data object Deleted : DeleteAccountOutcome

    /**
     * A permanent denial — unauthenticated, not permitted, the payload was
     * malformed, or the deletion record was unreadable and the server refused.
     * Retrying cannot change the outcome.
     */
    data class Denied(val message: String) : DeleteAccountOutcome

    /**
     * A transient failure — the callable threw a retryable transport error, or
     * answered with a body this layer cannot read as a deletion. The UI backs
     * off and may try again; the server's claim makes a fresh attempt safe.
     */
    data class Retryable(val message: String) : DeleteAccountOutcome
  }
}

/**
 * The delete response → port-outcome mapping, split out of the class so the
 * two halves of this story's contract — which transport codes may be retried,
 * and which keys of a response the client is allowed to read — are pinned in
 * a hermetic JVM test rather than only against the Functions emulator.
 *
 * The wire vocabulary this layer reads is the caller's own deletion answer:
 * `ok` and `deleted`. The server names exactly the two keys that can confirm
 * the deletion; the rest of its reply (`replayed`, `removed`) is deliberately
 * dropped — the client needs no echo of what the server already counted, and a
 * second number for it to disagree with would be worse than none.
 */
object DeleteAccountResponse {

  const val OK = "ok"
  const val DELETED = "deleted"

  /**
   * The caller's own deletion, confirmed: a first execution or a replay of
   * the committed claim both land here, because either way the identity is no
   * longer the caller's. Anything else — a body that is not a map, or a map
   * without a true `deleted` — is not read as a deletion this build can act
   * on, so it is retried rather than guessed at: the server's claim is
   * once-only, and a fresh look is safe.
   */
  fun forData(data: Any?): DeleteAccountPort.DeleteAccountOutcome {
    val fields = data as? Map<*, *> ?: return DeleteAccountPort.DeleteAccountOutcome.Retryable("the deleteAccount response was not a map")
    return if (fields[OK] == true && fields[DELETED] == true) {
      DeleteAccountPort.DeleteAccountOutcome.Deleted
    } else {
      DeleteAccountPort.DeleteAccountOutcome.Retryable("the deleteAccount response did not confirm deletion")
    }
  }

  /**
   * The failure-code split, with the SDK's enum out of the way. Named here, once,
   * and mirrored as literals in the test because `:app`'s seam cannot see the
   * `:functions` core's constants and `FirebaseFunctionsException.Code` cannot
   * be initialized on a plain JVM.
   *
   * The three codes a caller may revisit: transport-level failure. The rest
   * are the server's own terminal refusals (unauthenticated, not permitted,
   * malformed input, unreadable claim) — none of which a retry revisits.
   */
  fun forCodeName(name: String?): DeleteAccountPort.DeleteAccountOutcome =
    if (name in RETRYABLE_CODES) {
      DeleteAccountPort.DeleteAccountOutcome.Retryable("deleteAccount: transient failure (${name ?: "UNKNOWN"})")
    } else {
      DeleteAccountPort.DeleteAccountOutcome.Denied("deleteAccount: denied (${name ?: "UNKNOWN"})")
    }

  fun forCode(code: FirebaseFunctionsException.Code?): DeleteAccountPort.DeleteAccountOutcome =
    forCodeName(code?.name)

  private val RETRYABLE_CODES = setOf("DEADLINE_EXCEEDED", "UNAVAILABLE", "INTERNAL")
}

/**
 * The production [DeleteAccountPort] — a thin typed read over the
 * `deleteAccount` callable's response map.
 *
 * [CallableDecisionTimeout]'s discipline exactly: the callable re-derives
 * everything inside one transaction on the server's own clock and owns the
 * once-only claim, so this layer adds NO client-side guarding of its own — no
 * local "have you deleted" check against a stale local record, no debounce, no
 * retry policy of its own. Its one job is mapping the response to the caller's
 * next action, and mapping FAILURE CODES to terminal-vs-retryable so the UI
 * never spins on a denial.
 */
class CallableDeleteAccount(
  private val functions: FirebaseFunctions,
) : DeleteAccountPort {

  private val callable = functions.getHttpsCallable(NAME)

  override suspend fun delete(): DeleteAccountPort.DeleteAccountOutcome = try {
    val data = callable.call(emptyMap<String, Any>()).await().getData()
    DeleteAccountResponse.forData(data)
  } catch (e: FirebaseFunctionsException) {
    DeleteAccountResponse.forCode(e.code)
  } catch (e: Exception) {
    DeleteAccountPort.DeleteAccountOutcome.Retryable(e.message ?: "deleteAccount call failed")
  }

  private companion object {
    const val NAME = "deleteAccount"
  }
}
