package com.estemshan.game.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The callable response -> roster map contract, pinned without a backend:
 * only the names map leaves, values are trimmed, and anything a roster must
 * not render (blank, uid-equal, non-string, malformed) becomes null or drops.
 */
class RoomNamesResponseTest {

  private val me = "uid-me"
  private val friend = "uid-friend"

  @Test
  fun parsesTheNamesMap() {
    val parsed = RoomNamesResponse.names(
      mapOf(
        "ok" to true,
        "names" to mapOf(
          me to " Khaled_X ",
          friend to "Omar_K",
        ),
      ),
    )
    assertEquals(mapOf(me to "Khaled_X", friend to "Omar_K"), parsed)
  }

  @Test
  fun keepsTheSeatKeyAndNullsAnUnusableName() {
    val parsed = RoomNamesResponse.names(
      mapOf(
        "names" to mapOf(
          me to "   ",
          friend to friend,
          "uid-third" to null,
          "uid-fourth" to 42,
        ),
      ),
    )
    assertEquals(
      mapOf(me to null, friend to null, "uid-third" to null, "uid-fourth" to null),
      parsed,
    )
  }

  @Test
  fun dropsNonStringKeys() {
    val parsed = RoomNamesResponse.names(
      mapOf("names" to mapOf(42 to "Sara", me to "Khaled_X")),
    )
    assertEquals(mapOf(me to "Khaled_X"), parsed)
  }

  @Test
  fun aMalformedResponseIsEmptyNeverACrash() {
    assertTrue(RoomNamesResponse.names(null).isEmpty())
    assertTrue(RoomNamesResponse.names("nope").isEmpty())
    assertTrue(RoomNamesResponse.names(mapOf("ok" to true)).isEmpty())
    assertTrue(RoomNamesResponse.names(mapOf("names" to "nope")).isEmpty())
  }
}
