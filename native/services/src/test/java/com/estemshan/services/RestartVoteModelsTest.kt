package com.estemshan.services

import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.RestartVoteDoc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Restart Round vote document model + the `restartRequestRounds` parent
 * field. Pure parsing/round-trip tests (no Firestore): the transaction
 * behaviour is proven against the emulator, never here.
 */
class RestartVoteModelsTest {

  private fun voteFields(vararg extra: Pair<String, Any?>): Map<String, Any?> {
    val base = linkedMapOf<String, Any?>(
      "matchId" to "M1",
      "initiatorSeat" to "p1",
      "votes" to mapOf("p1" to "YES", "p2" to null, "p3" to null, "p4" to null),
      "status" to "OPEN",
      "roundOpened" to 3L,
      "createdAt" to com.google.firebase.Timestamp(java.util.Date(1700000000000L)),
      "version" to 1L,
    )
    for ((k, v) in extra) base[k] = v
    return base
  }

  private fun matchFields(vararg extra: Pair<String, Any?>): Map<String, Any?> {
    val base = linkedMapOf<String, Any?>(
      "roomId" to "ROOM01",
      "players" to listOf("u1", "u2", "u3", "u4"),
      "dealer" to "u1",
      "seats" to mapOf("p1" to "u1", "p2" to "u2", "p3" to "u3", "p4" to "u4"),
      "mode" to "ROOM",
    )
    for ((k, v) in extra) base[k] = v
    return base
  }

  // ── RestartVoteDoc round-trip ─────────────────────────────────────

  @Test
  fun fieldsRoundTrip() {
    val doc = RestartVoteDoc.fromFields(voteFields())!!
    assertEquals("M1", doc.matchId)
    assertEquals("p1", doc.initiatorSeat)
    assertEquals(mapOf("p1" to "YES", "p2" to null, "p3" to null, "p4" to null), doc.votes)
    assertEquals("OPEN", doc.status)
    assertEquals(3, doc.roundOpened)
    assertEquals(1700000000000L, doc.createdAtMillis)
    assertEquals(1, doc.version)
    assertEquals(setOf("p1"), doc.votedSeats())
    assertEquals(1, doc.yesCount())
    assertEquals(0, doc.noCount())
    // Firestore hands whole numbers back as Long — mirror that here.
    val rt = doc.toFields().toMutableMap()
    rt["version"] = (rt["version"] as Int).toLong()
    rt["roundOpened"] = (rt["roundOpened"] as Int).toLong()
    assertEquals(doc, RestartVoteDoc.fromFields(rt))
  }

  @Test
  fun malformedDocsParseNull() {
    assertNull(RestartVoteDoc.fromFields(voteFields("matchId" to null)))
    assertNull(RestartVoteDoc.fromFields(voteFields("initiatorSeat" to null)))
    assertNull(RestartVoteDoc.fromFields(voteFields("votes" to null)))
    assertNull(RestartVoteDoc.fromFields(voteFields("roundOpened" to null)))
    // A missing createdAt still parses, with null millis (deadline never guessed).
    val noStamp = RestartVoteDoc.fromFields(voteFields("createdAt" to null))!!
    assertNull(noStamp.createdAtMillis)
    assertNull(RestartVoteDoc.fromFields(voteFields("status" to "BOGUS")))
  }

  @Test
  fun choiceNamesMapBothWays() {
    assertEquals(com.estemshan.engine.RestartChoice.YES, RestartVoteDoc.choiceOf("YES"))
    assertEquals(com.estemshan.engine.RestartChoice.NO, RestartVoteDoc.choiceOf("NO"))
    assertNull(RestartVoteDoc.choiceOf(null))
    assertNull(RestartVoteDoc.choiceOf("MAYBE"))
    assertEquals("YES", RestartVoteDoc.choiceName(com.estemshan.engine.RestartChoice.YES))
    assertEquals("NO", RestartVoteDoc.choiceName(com.estemshan.engine.RestartChoice.NO))
  }

  // ── MatchDoc restartRequestRounds ─────────────────────────────────

  @Test
  fun absentRestartRequestsParseEmpty() {
    val doc = MatchDoc.fromFields(matchFields())!!
    assertEquals(emptyMap<String, Int>(), doc.restartRequestRounds)
    assertEquals(0, doc.restartCount)
  }

  @Test
  fun restartCountParsesWhenPresent() {
    val doc = MatchDoc.fromFields(matchFields("restartCount" to 2L))!!
    assertEquals(2, doc.restartCount)
  }

  @Test
  fun restartRequestsParseRounds() {
    val doc = MatchDoc.fromFields(
      matchFields("restartRequestRounds" to mapOf("p1" to 3L, "p4" to 7L)),
    )!!
    assertEquals(mapOf("p1" to 3, "p4" to 7), doc.restartRequestRounds)
  }

  @Test
  fun malformedRestartRequestEntriesAreDropped() {
    val doc = MatchDoc.fromFields(
      matchFields(
        "restartRequestRounds" to mapOf<Any?, Any?>(
          "p1" to 3L,
          "p2" to "three",
          9 to 4L,
        ),
      ),
    )!!
    assertEquals(mapOf("p1" to 3), doc.restartRequestRounds)
    assertTrue(doc.restartRequestRounds.size == 1)
  }
}
