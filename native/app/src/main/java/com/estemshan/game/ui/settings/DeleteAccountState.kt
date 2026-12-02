package com.estemshan.game.ui.settings

/**
 * V1 account deletion (owner ruling 2026-12-01 §6) — the settings flow's state
 * machine, mirrored from the outcome the [com.estemshan.game.data.DeleteAccountPort]
 * gives the view model.
 *
 * The phases are exclusive and ordered: the player moves Idle → Confirming →
 * Deleting → a terminal state, and only Confirming → Deleting ever issues the
 * delete. Deleting → Deleted / Denied / Failed all end the flow — the route
 * navigates away on Deleted, and the screen surfaces the rest.
 */
sealed interface DeleteAccountState {

  /** Nothing has been asked of the server yet. */
  data object Idle : DeleteAccountState

  /** The confirmation is on screen; nothing was sent. */
  data object Confirming : DeleteAccountState

  /** The once-only delete is in flight. */
  data object Deleting : DeleteAccountState

  /** The server committed (or replayed its claim) — the caller is gone. */
  data object Deleted : DeleteAccountState

  /** Permanent refusal — unauthenticated, not permitted, malformed, or unreadable. */
  data class Denied(val message: String) : DeleteAccountState

  /** Transient failure — the once-only delete may simply be asked again. */
  data class Failed(val message: String) : DeleteAccountState
}
