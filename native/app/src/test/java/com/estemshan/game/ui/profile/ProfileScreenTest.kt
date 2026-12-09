package com.estemshan.game.ui.profile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileScreenTest {

  // Owner decision 2026-12-06: guest/anonymous sessions display "Guest"
  // (EN) / "ضيف" (AR) — the composable passes R.string.guest_name in.
  private val guestName = "Guest"

  // --- Avatar initials: derived from the display label, never the uid ---

  @Test
  fun avatarUsesFirstTwoAlphanumericsOfLabel() {
    assertEquals("SA", avatarLetters("Sara"))
    assertEquals("SA", avatarLetters("sara@example.com"))
    assertEquals("AB", avatarLetters("abc123"))
    assertEquals("12", avatarLetters("12"))
  }

  @Test
  fun avatarDoublesSingleCharacterLabel() {
    assertEquals("AA", avatarLetters("a"))
  }

  @Test
  fun avatarFallsBackSafelyForBlankOrSymbolOnlyLabels() {
    // avatarLetters itself stays defensive; the composable pipeline below
    // never feeds it a blank (blank resolves to the guest placeholder).
    assertEquals("E?", avatarLetters(""))
    assertEquals("E?", avatarLetters("   "))
    assertEquals("E?", avatarLetters("!!!"))
  }

  @Test
  fun avatarDerivesFromGuestPlaceholder() {
    assertEquals("GU", avatarLetters("Guest"))
    assertEquals("ضي", avatarLetters("ضيف"))
  }

  // --- Label/uid rendering contract: what ProfileScreen renders ---

  @Test
  fun displayLabelShowsRealLabelNotUid() {
    val label = "Sara"
    val uid = "abc123def456"
    assertEquals(label, profileDisplayLabel(label, uid, guestName))
    assertFalse(profileDisplayLabel(label, uid, guestName) == uid)
  }

  @Test
  fun displayLabelTrimsSurroundingWhitespace() {
    assertEquals("Sara", profileDisplayLabel("  Sara  ", "abc123def456", guestName))
  }

  @Test
  fun displayLabelShowsGuestPlaceholderForUidFallbackAndBlank() {
    // Anonymous / restored sessions carry label == uid (the last-resort
    // fallback from AuthUiState.SignedIn); owner decision 2026-12-06 says
    // those sessions display the guest placeholder — never the uid.
    val uid = "abc123def456"
    assertEquals(guestName, profileDisplayLabel(uid, uid, guestName))
    assertEquals(guestName, profileDisplayLabel("", uid, guestName))
    assertEquals(guestName, profileDisplayLabel("   ", uid, guestName))
    assertEquals(guestName, profileDisplayLabel("", "", guestName))
    assertFalse(profileDisplayLabel(uid, uid, guestName) == uid)
    assertFalse(profileDisplayLabel(uid, uid, guestName).contains(uid))
  }

  @Test
  fun avatarIsDerivedFromDisplayLabelNotUid() {
    // Mirrors the composable pipeline: avatarLetters(profileDisplayLabel(...)).
    assertEquals("SA", avatarLetters(profileDisplayLabel("Sara", "abc123def456", guestName)))
    // No real label -> initials from the guest placeholder, never the uid.
    assertEquals("GU", avatarLetters(profileDisplayLabel("abc123def456", "abc123def456", guestName)))
    assertEquals("GU", avatarLetters(profileDisplayLabel("", "abc123def456", guestName)))
  }

  // --- Name field validation: what Save may ever write ---

  @Test
  fun profileNameAcceptsLettersDigitsAndSpaces() {
    assertTrue(isValidProfileName("Sara"))
    assertTrue(isValidProfileName("  Omar 2  "))
    assertTrue(isValidProfileName("خالد"))
    assertTrue(isValidProfileName("مُحمد")) // harakat are combining marks, not symbols
    assertTrue(isValidProfileName("خالد ٢٠٢٦"))
    assertTrue(isValidProfileName("a".repeat(PROFILE_NAME_MAX_LENGTH)))
  }

  @Test
  fun profileNameRejectsBlankSymbolsAndOverLimit() {
    assertFalse(isValidProfileName(""))
    assertFalse(isValidProfileName("   "))
    assertFalse(isValidProfileName("Sara!"))
    assertFalse(isValidProfileName("a@b"))
    assertFalse(isValidProfileName("😀"))
    assertFalse(isValidProfileName("a".repeat(PROFILE_NAME_MAX_LENGTH + 1)))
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
