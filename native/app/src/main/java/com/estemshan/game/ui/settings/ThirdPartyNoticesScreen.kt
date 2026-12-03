package com.estemshan.game.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.estemshan.game.R

/**
 * R21 release gate: the two permissive notices that must accompany the
 * shipped WebRTC AAR. The text lives in a raw resource so the legal wording
 * is never reflowed by a translation file.
 */
@Composable
fun ThirdPartyNoticesRoute(onBack: () -> Unit) {
  val context = LocalContext.current
  val notices = remember {
    context.resources.openRawResource(R.raw.third_party_notices)
      .bufferedReader()
      .use { it.readText() }
  }
  ThirdPartyNoticesScreen(notices = notices, onBack = onBack)
}

@Composable
fun ThirdPartyNoticesScreen(notices: String, onBack: () -> Unit) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(24.dp),
  ) {
    Text(
      stringResource(R.string.notices_title),
      style = MaterialTheme.typography.headlineMedium,
    )
    Spacer(Modifier.height(16.dp))
    Text(notices, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(24.dp))
    Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
      Text(stringResource(R.string.notices_back))
    }
  }
}
