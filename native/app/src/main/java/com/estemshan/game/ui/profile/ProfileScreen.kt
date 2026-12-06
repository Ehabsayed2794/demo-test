package com.estemshan.game.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.estemshan.game.R
import com.estemshan.game.ui.theme.EstemshanTheme

/**
 * Narrow identity card (spec 01): who is signed in. Match stats arrive
 * with the season service — no invented numbers here.
 */
@Composable
fun ProfileScreen(uid: String, label: String) {
  // V1 (ruling 10, 2026-12-01): name + avatar DISPLAY only — no editing UI.
  // Both the name text and the avatar initials come from the display label,
  // never from the uid; [uid] is only used to recognise (and suppress) the
  // last-resort uid fallback inside [profileDisplayLabel]. Guest sessions
  // (owner decision 2026-12-06) show the guest placeholder instead.
  val displayLabel = profileDisplayLabel(label, uid, stringResource(R.string.guest_name))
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
  EstemshanTheme { ProfileScreen(uid = "abc123def456", label = "Sara") }
}
