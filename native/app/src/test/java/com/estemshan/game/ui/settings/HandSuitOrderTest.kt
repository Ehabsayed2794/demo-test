package com.estemshan.game.ui.settings

import com.estemshan.engine.Card
import com.estemshan.engine.Rank
import com.estemshan.engine.Suit
import org.junit.Assert.assertEquals
import org.junit.Test

/** Display-only hand sorting under each owner-approved preset (2026-12-10). */
class HandSuitOrderTest {

  private fun card(suit: Suit, v: Int) = Card(suit, Rank(v, v.toString()))

  private val mixed = listOf(
    card(Suit.CLUBS, 2),
    card(Suit.HEARTS, 3),
    card(Suit.SPADES, 5),
    card(Suit.HEARTS, 14),
    card(Suit.DIAMONDS, 7),
    card(Suit.SPADES, 9),
    card(Suit.CLUBS, 11),
  )

  private fun ids(hand: List<Card>) = hand.map { it.id }

  @Test
  fun standardKeepsSpadesHeartsDiamondsClubsWithRanksDescending() {
    assertEquals(
      listOf("SPADES-9", "SPADES-5", "HEARTS-14", "HEARTS-3", "DIAMONDS-7", "CLUBS-11", "CLUBS-2"),
      ids(sortHandForDisplay(mixed, HandSuitOrderPreset.STANDARD)),
    )
  }

  @Test
  fun heartsFirstPutsHeartsThenDiamondsFromTheLeft() {
    assertEquals(
      listOf("HEARTS-14", "HEARTS-3", "DIAMONDS-7", "SPADES-9", "SPADES-5", "CLUBS-11", "CLUBS-2"),
      ids(sortHandForDisplay(mixed, HandSuitOrderPreset.HEARTS_FIRST)),
    )
  }

  @Test
  fun clubsFirstPutsClubsThenHeartsFromTheLeft() {
    assertEquals(
      listOf("CLUBS-11", "CLUBS-2", "HEARTS-14", "HEARTS-3", "SPADES-9", "SPADES-5", "DIAMONDS-7"),
      ids(sortHandForDisplay(mixed, HandSuitOrderPreset.CLUBS_FIRST)),
    )
  }

  @Test
  fun emptyHandStaysEmpty() {
    assertEquals(emptyList<Card>(), sortHandForDisplay(emptyList(), HandSuitOrderPreset.HEARTS_FIRST))
  }

  @Test
  fun unknownStoredPresetFallsBackToStandard() {
    assertEquals(HandSuitOrderPreset.STANDARD, HandSuitOrderPreset.fromStored(null))
    assertEquals(HandSuitOrderPreset.STANDARD, HandSuitOrderPreset.fromStored("bogus"))
    assertEquals(HandSuitOrderPreset.CLUBS_FIRST, HandSuitOrderPreset.fromStored("CLUBS_FIRST"))
  }
}
