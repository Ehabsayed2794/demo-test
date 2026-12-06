package com.estemshan.game.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the removal of the placeholder standings destination.
 *
 * Standings are only ever shown from the match flows, which pass real
 * results (QuickMatchFlow / OnlineMatchFlow). AppNav used to register
 * `Routes.STANDINGS` with `FinalStandingsScreen(buildStandings(emptyMap()))`
 * — an unlinked dead destination that could only render an empty table.
 * This is the regression check: it fails if either half comes back.
 *
 * AppNav.kt is read as source because the placeholder is a registration
 * inside a Compose graph that a plain JVM test cannot instantiate; the
 * assertions encode the grep. Gradle runs unit tests with the app module
 * as the working directory, and the walk upwards also covers an IDE run
 * from the native or repository root.
 */
class AppNavStandingsPlaceholderTest {

  @Test
  fun appNavRegistersNoPlaceholderStandingsComposable() {
    val source = appNavSource().readText()
    assertFalse(
      "AppNav.kt must not reference Routes.STANDINGS",
      source.contains("Routes.STANDINGS"),
    )
    assertFalse(
      "AppNav.kt must not render empty standings",
      source.contains("buildStandings(emptyMap())"),
    )
  }

  @Test
  fun routesExposeNoStandingsDestination() {
    assertTrue(
      "Routes.STANDINGS must stay removed",
      Routes::class.java.declaredFields.none { it.name == "STANDINGS" },
    )
  }

  private fun appNavSource(): File {
    val relative = "src/main/java/com/estemshan/game/ui/AppNav.kt"
    val moduleRelative = "app/$relative"
    val start = checkNotNull(System.getProperty("user.dir")) { "user.dir is not set" }
    var dir: File? = File(start).absoluteFile
    while (dir != null) {
      File(dir, moduleRelative).takeIf { it.isFile }?.let { return it }
      File(dir, relative).takeIf { it.isFile }?.let { return it }
      dir = dir.parentFile
    }
    error("AppNav.kt not found from ${System.getProperty("user.dir")}")
  }
}
