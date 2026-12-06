package com.estemshan.game.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsScreenTest {

  // Owner decision 2026-12-06: guest/anonymous sessions display "Guest"
  // (EN) / "ضيف" (AR) — the composable passes R.string.guest_name in.
  private val guestName = "Guest"

  // --- Label/uid rendering contract: what the Settings account row shows ---

  @Test
  fun accountRowShowsRealLabelNotUid() {
    val label = "Sara"
    val uid = "abc123def456ghi789"
    assertEquals(label, settingsDisplayLabel(label, uid, guestName))
    assertFalse(settingsDisplayLabel(label, uid, guestName) == uid)
    assertFalse(settingsDisplayLabel(label, uid, guestName).contains(uid.take(6)))
  }

  @Test
  fun accountRowTrimsSurroundingWhitespace() {
    assertEquals("Sara", settingsDisplayLabel("  Sara  ", "abc123def456ghi789", guestName))
  }

  @Test
  fun accountRowShowsGuestPlaceholderForUidFallbackAndBlank() {
    // Anonymous / restored sessions carry label == uid (the last-resort
    // fallback from AuthUiState.SignedIn); owner decision 2026-12-06 says
    // those sessions display the guest placeholder — never the uid, in
    // full or in any truncated form.
    val uid = "abc123def456ghi789"
    assertEquals(guestName, settingsDisplayLabel(uid, uid, guestName))
    assertEquals(guestName, settingsDisplayLabel("", uid, guestName))
    assertEquals(guestName, settingsDisplayLabel("   ", uid, guestName))
    assertEquals(guestName, settingsDisplayLabel("", "", guestName))
    assertFalse(settingsDisplayLabel(uid, uid, guestName) == uid)
    assertFalse(settingsDisplayLabel(uid, uid, guestName).contains(uid.take(6)))
  }

  @Test
  fun profileAndSettingsShareTheSameDisplayContract() {
    // Both surfaces must resolve a given (label, uid) pair identically:
    // real label wins, uid fallback and blank both show the guest name.
    assertEquals(
      com.estemshan.game.ui.profile.profileDisplayLabel("Sara", "uid-1", guestName),
      settingsDisplayLabel("Sara", "uid-1", guestName),
    )
    assertEquals(
      com.estemshan.game.ui.profile.profileDisplayLabel("uid-1", "uid-1", guestName),
      settingsDisplayLabel("uid-1", "uid-1", guestName),
    )
    assertEquals(
      com.estemshan.game.ui.profile.profileDisplayLabel("", "uid-1", guestName),
      settingsDisplayLabel("", "uid-1", guestName),
    )
  }

  // --- String resources: both locales define the guest placeholder ---

  @Test
  fun guestNameResourceDefinedInEnglishAndArabic() {
    // Read as source (same pattern as AppNavStandingsPlaceholderTest):
    // a plain JVM test cannot instantiate Android resources.
    assertTrue(
      "values/strings.xml must define guest_name=Guest",
      stringsFile("values").readText().contains("<string name=\"guest_name\">Guest</string>"),
    )
    assertTrue(
      "values-ar/strings.xml must define guest_name=ضيف",
      stringsFile("values-ar").readText().contains("<string name=\"guest_name\">ضيف</string>"),
    )
  }

  private fun stringsFile(valuesDir: String): File {
    val moduleRelative = "app/src/main/res/$valuesDir/strings.xml"
    val relative = "src/main/res/$valuesDir/strings.xml"
    var dir: File? = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
    while (dir != null) {
      File(dir, moduleRelative).takeIf { it.isFile }?.let { return it }
      File(dir, relative).takeIf { it.isFile }?.let { return it }
      dir = dir.parentFile
    }
    error("strings.xml ($valuesDir) not found from ${System.getProperty("user.dir")}")
  }
}
