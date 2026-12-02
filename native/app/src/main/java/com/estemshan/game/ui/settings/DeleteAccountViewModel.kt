package com.estemshan.game.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.estemshan.game.data.DeleteAccountPort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * V1 account deletion (owner ruling 2026-12-01 §6) — the settings flow's
 * view model. Confirms the player tapped through, then issues the ONE delete
 * behind the [DeleteAccountPort] seam and watches the outcome.
 *
 * The state machine is the phase ladder: Idle → Confirming → Deleting, then
 * the outcome lands on Deleted / Denied / Failed. The delete itself is
 * server-authoritative and once-only; this layer adds no second guard of its
 * own (no local "already deleted" probe, no debounce) — the server re-derives
 * inside its claim transaction and a retry of a committed deletion replays.
 */
class DeleteAccountViewModel(
  private val deleteAccount: DeleteAccountPort,
) : ViewModel() {

  private val _state = MutableStateFlow<DeleteAccountState>(DeleteAccountState.Idle)
  val state: StateFlow<DeleteAccountState> = _state.asStateFlow()

  /** The player saw the confirmation and tapped the destructive action. */
  fun requestDelete() {
    _state.value = DeleteAccountState.Confirming
  }

  /** Backing out before anything was ever sent: nothing was asked of the server. */
  fun cancel() {
    _state.value = DeleteAccountState.Idle
  }

  /** The player confirmed: one once-only delete, watched to its outcome. */
  fun confirmDelete() {
    _state.value = DeleteAccountState.Deleting
    viewModelScope.launch {
      when (val outcome = deleteAccount.delete()) {
        DeleteAccountPort.DeleteAccountOutcome.Deleted -> _state.value = DeleteAccountState.Deleted
        is DeleteAccountPort.DeleteAccountOutcome.Denied ->
          _state.value = DeleteAccountState.Denied(outcome.message)
        is DeleteAccountPort.DeleteAccountOutcome.Retryable ->
          _state.value = DeleteAccountState.Failed(outcome.message)
      }
    }
  }

  /** A transient failure: the player already acknowledged once, so re-ask. */
  fun retryDelete() {
    _state.value = DeleteAccountState.Confirming
  }
}
