package com.estemshan.game.ui.settings

import com.estemshan.engine.Card
import com.estemshan.engine.Suit

/**
 * The player's chosen suit order for their own hand (owner decision
 * 2026-12-10: ready-made presets, display only).
 *
 * This is a DISPLAY preference, not a rule: the engine deal and
 * `compareForSort` stay untouched, bots are unaffected, and only the local
 * player's hand rendering re-sorts. Within each suit, ranks stay descending
 * (ace first), exactly as the standard sort does today.
 */
enum class HandSuitOrderPreset(val order: List<Suit>) {
  /** Current V1 order: spades, hearts, diamonds, clubs. */
  STANDARD(listOf(Suit.SPADES, Suit.HEARTS, Suit.DIAMONDS, Suit.CLUBS)),

  /** Hearts first, then diamonds (owner example). */
  HEARTS_FIRST(listOf(Suit.HEARTS, Suit.DIAMONDS, Suit.SPADES, Suit.CLUBS)),

  /** Clubs first, then hearts (owner example). */
  CLUBS_FIRST(listOf(Suit.CLUBS, Suit.HEARTS, Suit.SPADES, Suit.DIAMONDS));

  companion object {
    /** Unknown/absent stored values fall back to the standard order. */
    fun fromStored(value: String?): HandSuitOrderPreset =
      entries.firstOrNull { it.name == value } ?: STANDARD
  }
}

/**
 * Re-sort one hand for display under [preset]: suits in the preset's order,
 * ranks descending (ace first) within each suit. Sans (trump-only, never
 * dealt) is not in any preset; if it ever appears it sorts after the four
 * dealt suits, still rank-descending. Pure, so JVM-testable.
 */
fun sortHandForDisplay(hand: List<Card>, preset: HandSuitOrderPreset): List<Card> =
  hand.sortedWith(
    compareBy<Card> { preset.order.indexOf(it.suit).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
      .thenByDescending { it.rank.v },
  )
