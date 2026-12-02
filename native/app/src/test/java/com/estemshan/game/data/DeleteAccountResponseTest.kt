package com.estemshan.game.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V1 account deletion (owner ruling 2026-12-01 §6) — the mapping half: what the
 * client is allowed to learn from the `deleteAccount` callable's response, and
 * what a failed call means for the ONE delete.
 *
 * These cover the mapping in the order the flow acts on it: a clean success
 * confirms the deletion, an unreadable body is retried rather than read (the
 * server's once-only claim makes a fresh attempt safe), and a body without a
 * true `deleted` is not read as a deletion this build can act on either. The
 * three retryable transport codes are pinned against every other code the SDK
 * can hand back, because the difference between them is the difference between
 * a first attempt that stops and one that never will.
 *
 * The wire vocabulary this layer reads (`ok`, `deleted`) and the transport
 * codes' NAMES are repeated here as literals because `:app`'s seam cannot see
 * the `:functions` core's constants and `FirebaseFunctionsException.Code`
 * cannot be initialized on a plain JVM — the same unavoidable duplication
 * [SettlementResponse] documents. And this file is the wire contract's only
 * guard until a device or emulator suite can reach the real callable.
 */
class DeleteAccountResponseTest {

  private companion object {
    val Deleted = DeleteAccountPort.DeleteAccountOutcome.Deleted

    /**
     * `FirebaseFunctionsException.Code`, spelled as NAMES — the SDK type is
     * loaded nowhere in this file because its enum cannot be initialized on a
     * plain JVM (its static initializer needs the Android runtime). The
     * mapping under test therefore takes the name; `forCode` — the one-line
     * delegation to it — is proven on a device.
     */
    val ALL_SDK_CODE_NAMES = listOf(
      "CANCELLED",
      "UNKNOWN",
      "INVALID_ARGUMENT",
      "DEADLINE_EXCEEDED",
      "NOT_FOUND",
      "ALREADY_EXISTS",
      "PERMISSION_DENIED",
      "RESOURCE_EXHAUSTED",
      "FAILED_PRECONDITION",
      "ABORTED",
      "OUT_OF_RANGE",
      "UNIMPLEMENTED",
      "INTERNAL",
      "UNAVAILABLE",
      "DATA_LOSS",
      "UNAUTHENTICATED",
    )
  }

  private fun outcomeOf(data: Any?): DeleteAccountPort.DeleteAccountOutcome = DeleteAccountResponse.forData(data)

  // ── the delete response as the callable builds it ──────────────────────

  @Test
  fun aCleanSuccessConfirmsTheDeletion() {
    val fields = mapOf("ok" to true, "deleted" to true, "replayed" to false, "removed" to 4)

    // The server's reply names exactly the two keys that can confirm the
    // deletion; the rest (`replayed`, `removed`) is deliberately dropped — the
    // client needs no echo of what the server already counted.
    assertEquals(Deleted, outcomeOf(fields))
  }

  @Test
  fun anUnreadableResponseIsRetriedRatherThanRead() {
    val shapes: List<Any?> = listOf(null, "deleted", 1, 0.5, emptyList<Any>(), true)

    // Not a denial, not a success this build can read: the callable is
    // idempotent (the claim is once-only and a replay returns the recorded
    // outcome), so a fresh look is safe and a permanent stop is not. The same
    // doctrine the settlement's unreadable-response test carries.
    for (shape in shapes) {
      assertTrue(
        "an unreadable delete response must be retried, not guessed at: $shape",
        outcomeOf(shape) is DeleteAccountPort.DeleteAccountOutcome.Retryable,
      )
    }
  }

  @Test
  fun aResponseWithoutADeletedConfirmationIsRetried() {
    val okOnly = mapOf("ok" to true)
    val deletedFalse = mapOf("ok" to true, "deleted" to false)
    val deletedIsAString = mapOf("ok" to true, "deleted" to "true")

    // Only a true `deleted` — the real flag — confirms. A missing flag, a false
    // one, or a truthy-looking string is a shape this build cannot read as the
    // deletion having happened, and the safe answer is the retry.
    for (fields in listOf(okOnly, deletedFalse, deletedIsAString)) {
      assertTrue(
        "a delete response that did not confirm deletion must be retried",
        outcomeOf(fields) is DeleteAccountPort.DeleteAccountOutcome.Retryable,
      )
    }
  }

  // ── the codes: which failures come back ────────────────────────────────

  @Test
  fun theThreeRetryableCodesAreTheTransportOnes() {
    for (name in listOf("DEADLINE_EXCEEDED", "UNAVAILABLE", "INTERNAL")) {
      assertTrue(
        "$name must be retried by the delete",
        DeleteAccountResponse.forCodeName(name) is DeleteAccountPort.DeleteAccountOutcome.Retryable,
      )
    }
  }

  @Test
  fun everyOtherCodeTheServerCanChooseIsTerminal() {
    val retryable = listOf("DEADLINE_EXCEEDED", "UNAVAILABLE", "INTERNAL")

    // The callable throws for the rest: unauthenticated, permission-denied,
    // invalid-argument (a blank or non-string body uid), failed-precondition (an
    // unreadable claim) — none is revisited by asking again, because the
    // server's claim is once-only and a retry of a committed deletion replays.
    val denials = ALL_SDK_CODE_NAMES - retryable
    assertEquals(ALL_SDK_CODE_NAMES.size - 3, denials.size)
    for (name in denials) {
      assertTrue(
        "$name must end the deletion attempt",
        DeleteAccountResponse.forCodeName(name) is DeleteAccountPort.DeleteAccountOutcome.Denied,
      )
    }
  }

  @Test
  fun aCodeNameThisBuildHasNeverSeenIsTerminal() {
    assertTrue(
      "an unknown code stops the deletion attempt",
      DeleteAccountResponse.forCodeName("A_CODE_ADDED_IN_A_LATER_SDK") is
        DeleteAccountPort.DeleteAccountOutcome.Denied,
    )
  }
}
