package com.estemshan.game.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.estemshan.game.R
import com.estemshan.game.data.OnlineServices

/**
 * V1 account deletion (owner ruling 2026-12-01 §6) — the confirmation screen
 * the settings' destructive entry navigates to. Stateless except for the
 * injected view model: every phase renders from [DeleteAccountState], and the
 * callbacks route straight back to it. The screen holds no Firebase type and
 * no coroutine of its own — the view model owns the delete.
 */
@Composable
fun DeleteAccountRoute(
  onDeleted: () -> Unit,
) {
  val vm: DeleteAccountViewModel = viewModel(
    factory = viewModelFactory {
      initializer {
        DeleteAccountViewModel(OnlineServices.deleteAccount)
      }
    },
  )
  val state by vm.state.collectAsStateWithLifecycle()
  DeleteAccountScreen(
    state = state,
    onRequestDelete = vm::requestDelete,
    onCancel = vm::cancel,
    onConfirmDelete = vm::confirmDelete,
    onRetryDelete = vm::retryDelete,
    onDeleted = onDeleted,
  )
}

@Composable
fun DeleteAccountScreen(
  state: DeleteAccountState,
  onRequestDelete: () -> Unit,
  onCancel: () -> Unit,
  onConfirmDelete: () -> Unit,
  onRetryDelete: () -> Unit,
  onDeleted: () -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(stringResource(R.string.delete_account_title), style = MaterialTheme.typography.headlineMedium)

    when (state) {
      DeleteAccountState.Idle -> AccountDeletionPrompt(
        confirmLabel = R.string.delete_account_confirm,
        onConfirm = onRequestDelete,
        onCancel = onCancel,
      )

      DeleteAccountState.Confirming -> AccountDeletionPrompt(
        confirmLabel = R.string.delete_account_confirm,
        onConfirm = onConfirmDelete,
        onCancel = onCancel,
      )

      DeleteAccountState.Deleting -> Text(stringResource(R.string.delete_account_deleting))

      DeleteAccountState.Deleted -> LaunchedEffect(state) {
        if (state is DeleteAccountState.Deleted) onDeleted()
      }

      is DeleteAccountState.Denied -> Text(
        stringResource(R.string.delete_account_error, state.message),
        style = MaterialTheme.typography.bodyMedium,
      )

      is DeleteAccountState.Failed -> Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          stringResource(R.string.delete_account_error, state.message),
          style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = onRetryDelete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
          Text(stringResource(R.string.delete_account_retry))
        }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.delete_account_cancel)) }
      }
    }
  }
}

@Composable
private fun AccountDeletionPrompt(
  confirmLabel: Int,
  onConfirm: () -> Unit,
  onCancel: () -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
      stringResource(R.string.delete_account_body),
      style = MaterialTheme.typography.bodyLarge,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(8.dp))
    Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
      Text(stringResource(confirmLabel))
    }
    Spacer(Modifier.height(8.dp))
    TextButton(onClick = onCancel) { Text(stringResource(R.string.delete_account_cancel)) }
  }
}
