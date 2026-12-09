package com.estemshan.game.ui.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The STOP-GATE helper only: RoomScreen still prints the raw uid for other
 * seats until the owner picks a server-side name source.
 */
class SeatLabelTest {

  private val guest = "Guest"
  private val me = "uid-me"
  private val friend = "uid-friend"

  @Test
  fun ownSeatUsesOwnName() {
    assertEquals("Khaled_X", resolveSeatLabel(me, me, "Khaled_X", guestName = guest))
  }

  @Test
  fun otherSeatWithoutAServerSourceShowsGuestNotUid() {
    val label = resolveSeatLabel(friend, me, "Khaled_X", guestName = guest)
    assertEquals(guest, label)
    assertFalse(label.contains("uid"))
  }

  @Test
  fun otherSeatUsesTheNameMapWhenAServerSourceProvidesIt() {
    assertEquals(
      "Omar_K",
      resolveSeatLabel(friend, me, "Khaled_X", mapOf(friend to "Omar_K"), guest),
    )
  }

  @Test
  fun blankOrUidEqualNamesFallBackToGuest() {
    assertEquals(guest, resolveSeatLabel(me, me, "   ", guestName = guest))
    assertEquals(guest, resolveSeatLabel(me, me, me, guestName = guest))
    assertEquals(guest, resolveSeatLabel(friend, me, "Khaled_X", mapOf(friend to ""), guest))
    assertEquals(guest, resolveSeatLabel(friend, me, "Khaled_X", mapOf(friend to friend), guest))
  }

  @Test
  fun signedOutCurrentUidNeverMatchesASeat() {
    assertEquals(guest, resolveSeatLabel(me, null, "Khaled_X", guestName = guest))
  }
}
