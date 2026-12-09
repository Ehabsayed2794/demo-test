package com.estemshan.game.ui.bot

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.estemshan.engine.bot.BotPersonality
import com.estemshan.engine.bot.BotTier

/**
 * Player-facing bot chrome in the app's current language.
 *
 * The engine keeps [BotTier.displayName] / [BotTier.blurb] and
 * [BotPersonality.displayName] / [BotPersonality.blurb] as the English source
 * and the non-Arabic fallback, with the owner-approved Egyptian Arabic text
 * beside them. This is the one place the UI chooses between the two, from the
 * same Configuration Android uses to pick values-ar/ for every other string —
 * so the Arabic screens cannot drift into English and the English screens keep
 * their English copy.
 */
@Composable
fun BotTier.displayLabel(): String =
  if (LocalConfiguration.current.isArabic) displayNameAr else displayName

@Composable
fun BotTier.displayBlurb(): String =
  if (LocalConfiguration.current.isArabic) blurbAr else blurb

@Composable
fun BotPersonality.displayLabel(): String =
  if (LocalConfiguration.current.isArabic) displayNameAr else displayName

@Composable
fun BotPersonality.displayBlurb(): String =
  if (LocalConfiguration.current.isArabic) blurbAr else blurb

/** True when the activity's resolved locale is Arabic (values-ar/). */
private val Configuration.isArabic: Boolean
  get() = !locales.isEmpty && locales[0].language == "ar"
