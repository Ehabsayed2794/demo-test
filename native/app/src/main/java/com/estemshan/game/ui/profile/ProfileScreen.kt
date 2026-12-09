package com.estemshan.game.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.estemshan.game.R
import com.estemshan.game.ui.theme.EstemshanTheme
import kotlinx.coroutines.launch

/** The longest name the field accepts, in characters. */
const val PROFILE_NAME_MAX_LENGTH = 20

/**
 * Letters (Latin + Arabic, and any other Unicode letter), combining marks
 * (Arabic harakat such as fatha/damma), decimal digits (including
 * Arabic-Indic) and spaces. Deliberately no punctuation, symbols or emoji: a
 * seat label must never look like a uid, a badge or markup.
 */
private val PROFILE_NAME_ALLOWED = Regex("^[\\p{L}\\p{M}\\p{Nd} ]+$")

/**
 * Whether [name] may be written as a display name: trimmed, non-blank, at most
 * [PROFILE_NAME_MAX_LENGTH] characters, letters/digits/spaces only. A blank
 * name is invalid on purpose — a merge with "" would ERASE the stored name,
 * including the guest placeholder's underlying value.
 */
fun isValidProfileName(name: String): Boolean {
  val trimmed = name.trim()
  return trimmed.isNotEmpty() &&
    trimmed.length <= PROFILE_NAME_MAX_LENGTH &&
    PROFILE_NAME_ALLOWED.matches(trimmed)
}

/** The save flow's visible state. */
private enum class ProfileSaveState { Idle, Saving, Saved, Failed }

/**
 * Narrow identity card (spec 01): who is signed in, plus the one editable
 * field. The profile-name ruling carried by this task replaces the old
 * "display only" decision: the player TYPES their name here, it is persisted
 * through [onSaveName] (players/{uid}.displayName) and read back later, and
 * guests keep seeing the guest placeholder instead of a uid.
 *
 * [onSaveName] is the profile seam's write, returning true when the merge
 * completed. It is suspend so the screen can show saving/saved/failed without
 * blocking composition, and it must never throw (the service contract).
 */
@Composable
fun ProfileScreen(
  uid: String,
  label: String,
  onSaveName: suspend (String) -> Boolean,
) {
  // Both the name text and the avatar initials come from the display label,
  // never from the uid; [uid] is only used to recognise (and suppress) the
  // last-resort uid fallback inside [profileDisplayLabel]. Guest sessions
  // (owner decision 2026-12-06) show the guest placeholder instead.
  val guestName = stringResource(R.string.guest_name)
  val displayLabel = profileDisplayLabel(label, uid, guestName)

  // Prefill with the resolved name, but never with the guest placeholder: a
  // guest starts from an empty field, so saving cannot turn "Guest" into a
  // stored name by accident.
  var name by rememberSaveable(displayLabel) {
    mutableStateOf(if (displayLabel == guestName) "" else displayLabel)
  }
  var saveState by remember { mutableStateOf(ProfileSaveState.Idle) }
  val scope = rememberCoroutineScope()

  val trimmed = name.trim()
  val valid = isValidProfileName(trimmed)
  val canSave = valid && trimmed != displayLabel && saveState != ProfileSaveState.Saving

  Column(
    modifier = Modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.headlineMedium)
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
      Column(
        Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Card(
          shape = CircleShape,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
          Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
            Text(
              avatarLetters(displayLabel),
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.onPrimary,
            )
          }
        }
        Text(displayLabel, style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.profile_signed_in), style = MaterialTheme.typography.bodyMedium)
      }
    }

    OutlinedTextField(
      value = name,
      onValueChange = {
        name = it
        // A changed draft is no longer the previous save's result.
        if (saveState != ProfileSaveState.Saving) saveState = ProfileSaveState.Idle
      },
      label = { Text(stringResource(R.string.profile_display_name)) },
      placeholder = { Text(stringResource(R.string.profile_name_hint)) },
      singleLine = true,
      isError = name.isNotBlank() && !valid,
      enabled = saveState != ProfileSaveState.Saving,
      modifier = Modifier.fillMaxWidth(),
    )
    Button(
      onClick = {
        // Belt and braces: the button is disabled, but a blank or invalid
        // name must never reach the write even if that changes.
        if (!canSave) return@Button
        saveState = ProfileSaveState.Saving
        scope.launch {
          val saved = runCatching { onSaveName(trimmed) }.getOrDefault(false)
          saveState = if (saved) ProfileSaveState.Saved else ProfileSaveState.Failed
        }
      },
      enabled = canSave,
      modifier = Modifier.fillMaxWidth().height(48.dp),
    ) { Text(stringResource(R.string.profile_save)) }
    when (saveState) {
      ProfileSaveState.Saving -> Text(
        stringResource(R.string.profile_saving),
        style = MaterialTheme.typography.bodyMedium,
      )
      ProfileSaveState.Saved -> Text(
        stringResource(R.string.profile_saved),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
      )
      ProfileSaveState.Failed -> Text(
        stringResource(R.string.profile_save_failed),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
      )
      ProfileSaveState.Idle -> Unit
    }
    Spacer(Modifier.height(8.dp))
  }
}

/**
 * The name shown on identity surfaces: the trimmed human-readable [label]
 * when it is a real name, otherwise [guestName] (owner decision
 * 2026-12-06: guest/anonymous sessions display "Guest" / "ضيف"; the
 * composable passes the locale-correct `R.string.guest_name` so this
 * helper stays pure and JVM-testable). A label that is only the
 * last-resort uid fallback — i.e. it equals [uid] — or that is blank is
 * never presented as a name, and the uid is never returned either.
 */
fun profileDisplayLabel(label: String, uid: String, guestName: String): String {
  val trimmed = label.trim()
  return if (trimmed.isEmpty() || trimmed == uid) guestName else trimmed
}

/**
 * Avatar initials derived from the display [label] (already resolved
 * through [profileDisplayLabel] by the composable): the first two
 * alphanumeric characters, uppercased; a single character is doubled;
 * blank/short labels with no alphanumeric characters fall back to "E?".
 * The uid is never passed in here, so initials can never be uid-derived.
 */
fun avatarLetters(label: String): String {
  val alnum = label.filter { it.isLetterOrDigit() }
  return when {
    alnum.length >= 2 -> "${alnum[0]}${alnum[1]}".uppercase()
    alnum.length == 1 -> "${alnum[0]}${alnum[0]}".uppercase()
    else -> "E?"
  }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun ProfilePreview() {
  EstemshanTheme { ProfileScreen(uid = "abc123def456", label = "Sara", onSaveName = { true }) }
}
