package com.estemshan.game.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.estemshan.game.BuildConfig
import com.estemshan.game.R
import com.estemshan.game.ui.theme.EstemshanTheme

/** The public web resource Play requires alongside the in-app deletion path. */
private const val ACCOUNT_DELETION_WEB_URL =
  "https://ehabsayed2794.github.io/demo-test/account-deletion/"

/** Published with the deletion page from main/docs via GitHub Pages. */
private const val PRIVACY_POLICY_WEB_URL =
  "https://ehabsayed2794.github.io/demo-test/privacy/"

/**
 * Minimal settings (spec 01): account, sound, logout, delete account.
 * Stateless except for the injected VM — every row shows real state. The
 * delete entry only NAVIGATES to the deletion route; the teardown itself is
 * one server-side callable behind the DeleteAccountPort seam.
 */
@Composable
fun SettingsRoute(
  uid: String,
  label: String,
  versionName: String = BuildConfig.VERSION_NAME,
  onSignOut: () -> Unit,
  onDeleteAccount: () -> Unit,
  onNotices: () -> Unit,
) {
  val context = LocalContext.current
  val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(context))
  val sound by vm.soundEnabled.collectAsStateWithLifecycle()
  val suitOrder by vm.suitOrderPreset.collectAsStateWithLifecycle()
  SettingsScreen(
    uid = uid,
    label = label,
    soundEnabled = sound,
    versionName = versionName,
    onSoundChange = vm::setSoundEnabled,
    onSignOut = onSignOut,
    onDeleteAccount = onDeleteAccount,
    onNotices = onNotices,
    suitOrderPreset = suitOrder,
    onSuitOrderChange = vm::setSuitOrderPreset,
  )
}

@Composable
fun SettingsScreen(
  uid: String,
  label: String,
  soundEnabled: Boolean,
  versionName: String,
  onSoundChange: (Boolean) -> Unit,
  onSignOut: () -> Unit,
  onDeleteAccount: () -> Unit,
  onNotices: () -> Unit,
  suitOrderPreset: HandSuitOrderPreset = HandSuitOrderPreset.STANDARD,
  onSuitOrderChange: (HandSuitOrderPreset) -> Unit = {},
) {
  // The account row shows the human-readable label (see
  // [settingsDisplayLabel]); [uid] is only used to recognise and suppress
  // the last-resort uid fallback, never rendered itself.
  val displayLabel = settingsDisplayLabel(label, uid, stringResource(R.string.guest_name))
  val context = LocalContext.current
  Column(
    modifier = Modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium)

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.settings_account), style = MaterialTheme.typography.titleMedium)
        Text(displayLabel, style = MaterialTheme.typography.labelLarge)
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.settings_sound), style = MaterialTheme.typography.titleMedium)
        Text(
          stringResource(if (soundEnabled) R.string.settings_sound_on else R.string.settings_sound_off),
          style = MaterialTheme.typography.bodyMedium,
        )
      }
      Switch(checked = soundEnabled, onCheckedChange = onSoundChange)
    }

    // Hand suit order (owner decision 2026-12-10): ready-made presets, display
    // only — the chosen sequence applies to this player's hand in the table.
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(stringResource(R.string.settings_card_order), style = MaterialTheme.typography.titleMedium)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        HandSuitOrderPreset.entries.forEach { preset ->
          val symbols = preset.order.joinToString(" ") { it.symbol }
          val chipModifier = Modifier.weight(1f).heightIn(min = 44.dp)
          if (preset == suitOrderPreset) {
            Button(onClick = { onSuitOrderChange(preset) }, modifier = chipModifier) {
              Text(symbols)
            }
          } else {
            OutlinedButton(onClick = { onSuitOrderChange(preset) }, modifier = chipModifier) {
              Text(symbols)
            }
          }
        }
      }
    }

    Text(stringResource(R.string.settings_version, versionName), style = MaterialTheme.typography.bodyMedium)

    Spacer(Modifier.height(8.dp))
    Button(
      onClick = onSignOut,
      modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.settings_logout)) }

    Spacer(Modifier.height(8.dp))
    // V1 account deletion (owner ruling 2026-12-01 §6): the destructive
    // entry. It only NAVIGATES here — the teardown itself is one server-side
    // callable behind the DeleteAccountPort seam, and this screen never holds
    // a Firebase type.
    Button(
      onClick = onDeleteAccount,
      modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.settings_delete_account)) }

    TextButton(
      onClick = {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ACCOUNT_DELETION_WEB_URL)))
      },
      modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.settings_delete_account_web)) }

    // Play policy: the privacy policy must also be reachable inside the app.
    TextButton(
      onClick = {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_WEB_URL)))
      },
      modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.settings_privacy)) }

    // R21: legal notices for the bundled WebRTC binary (BSD-3 + MIT).
    TextButton(
      onClick = onNotices,
      modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.settings_notices)) }
  }
}

/**
 * The account name shown in Settings — the same contract as
 * `profileDisplayLabel` on the Profile surface: the trimmed
 * human-readable [label] when it is a real name, otherwise [guestName]
 * (owner decision 2026-12-06: "Guest" / "ضيف"; the composable passes the
 * locale-correct `R.string.guest_name`). A label that is only the
 * last-resort uid fallback (it equals [uid]) or that is blank is never
 * presented as the account name, no truncated uid form is rendered
 * either, and the uid itself is never returned. Pure helper so the
 * label/uid rendering contract is JVM-testable without a composable test.
 */
fun settingsDisplayLabel(label: String, uid: String, guestName: String): String {
  val trimmed = label.trim()
  return if (trimmed.isEmpty() || trimmed == uid) guestName else trimmed
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun SettingsPreview() {
  EstemshanTheme {
    SettingsScreen(
      uid = "abc123def456ghi789",
      label = "Sara",
      soundEnabled = true,
      versionName = "0.1.0",
      onSoundChange = {},
      onSignOut = {},
      onDeleteAccount = {},
      onNotices = {},
    )
  }
}
