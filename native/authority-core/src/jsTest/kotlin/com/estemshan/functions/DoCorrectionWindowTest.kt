package com.estemshan.functions

import com.estemshan.functions.Fixtures.matchFields
import com.estemshan.functions.Fixtures.rawRound
import com.estemshan.functions.Fixtures.round1Golden
import com.estemshan.functions.Fixtures.round1Parts
import kotlinx.coroutines.test.runTest
import kotlin.js.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * R25 (owner ruling 2026-12-01 #4) — the DO-local corrections window, read
 * back through the real `DoSettlementDb` adapter over in-memory
 * `node:sqlite` (the same hermetic harness as [DoStorageTest]).
 *
 * Focused on the read path ruling 4 required before launch:
 * - [DoSettlementDb.readCorrectionWindow] over the per-match DO's own
 *   `corrections_window` table — no D1/Firestore read in the settlement
 *   stretch (PreLaunch Checklist item 16);
 * - empty window, the 60-row bound (DETECT_WINDOW newest-first), and
 *   corrupt-row fail-closed;
 * - no uid or payload text in the post-commit detector log lines;
 * - the per-match DO boundary: this window sees only this DO's own
 *   corrections, so cross-match repeat detection is a known limit, not
 *   implemented here.
 *
 * Existing coverage this complements (not duplicates): `DoStorageTest`'s
 * R25 block pins the appendLedger mirror (same resolved `appendedAt` as
 * the recency key) and the corrupt-window settle; `RpGoldenPortTest`
 * pins the pure detector and the Admin-shaped hook wiring on a fake.
 */
class DoCorrectionWindowTest {

  // ── harness (mirrors DoStorageTest; private to this class) ─────────────

  private fun freshDb(): dynamic {
    val db: dynamic = js("new (require('node:sqlite').DatabaseSync)(':memory:')")
    db.exec(DO_SCHEMA)
    return db
  }

  private fun sqlHandle(db: dynamic): dynamic {
    val globals: dynamic = js("globalThis")
    globals.__SQLITE_TEST_DB = db
    return js("({ exec: function (query) { var b = Array.prototype.slice.call(arguments, 1); var s = globalThis.__SQLITE_TEST_DB.prepare(query); var rows = s.all.apply(s, b); return { toArray: function () { return rows; } }; } })")
  }

  private fun seedMatch(db: dynamic, matchId: String, fields: Map<String, Any?>) {
    val v = (fields["version"] as? Number)?.toLong() ?: 0
    val stmt: dynamic = js("db.prepare('INSERT INTO match_state(match_id, version, data, created_at, updated_at) VALUES (?,?,?,?,?)')")
    stmt.run(matchId, v.toDouble(), toJson(fields), 1_000.0, 2_000.0)
  }

  private fun seedArchive(db: dynamic, matchId: String, round: Int, data: Map<String, Any?>) {
    val stmt: dynamic = js("db.prepare('INSERT INTO round_archive(match_id, round, data) VALUES (?,?,?)')")
    stmt.run(matchId, round.toDouble(), toJson(data))
  }

  private fun seedProfile(db: dynamic, uid: String, rp: Int) {
    val stmt: dynamic = js("db.prepare('INSERT INTO profiles(uid, data, updated_at) VALUES (?,?,?)')")
    stmt.run(
      uid,
      toJson(
        linkedMapOf<String, Any?>(
          "uid" to uid,
          "displayName" to "Player-$uid",
          "roomId" to "room-77",
          "rank" to "Gold III",
          "rp" to rp,
        ),
      ),
      1_000.0,
    )
  }

  private fun seedProfiles(db: dynamic) {
    for (uid in listOf("u1", "u2", "u3", "u4")) seedProfile(db, uid, 690)
  }

  private fun claimCount(db: dynamic, matchId: String = "m1"): Int {
    val stmt: dynamic = js("db.prepare('SELECT COUNT(*) AS n FROM settlement_claim WHERE match_id = ?')")
    @Suppress("UNCHECKED_CAST")
    val rows = stmt.all(matchId) as Array<dynamic>
    return (rows[0].n as Number).toInt()
  }

  private fun insertCorrection(db: dynamic, key: String, payload: String, occurredAt: Long) {
    val stmt: dynamic = js("db.prepare('INSERT INTO corrections_window(event_key, match_id, payload, occurred_at) VALUES (?,?,?,?)')")
    stmt.run(key, key, payload, occurredAt.toDouble())
  }

  private fun correctionPayload(
    matchId: String,
    occurredAt: Long,
    outcomeKind: String = SettlementLedger.OUTCOME_CORRECTED,
    players: List<String> = listOf("u1", "u2", "u3", "u4"),
  ): String = toJson(
    linkedMapOf<String, Any?>(
      "schemaVersion" to 1,
      "matchId" to matchId,
      "players" to players,
      "outcomeKind" to outcomeKind,
      "settledBy" to "u1",
      "appendedAt" to occurredAt,
    ),
  )

  private fun correctedRecord(matchId: String, occurredAt: Long): Map<String, Any?> =
    linkedMapOf(
      "schemaVersion" to 1,
      "matchId" to matchId,
      "mode" to "RANKED",
      "gameType" to "FULL",
      "players" to listOf("u1", "u2", "u3", "u4"),
      "outcomeKind" to SettlementLedger.OUTCOME_CORRECTED,
      "corrected" to true,
      "settledBy" to "u1",
      "appendedAt" to occurredAt,
    )

  private suspend fun captureConsole(block: suspend () -> Unit): List<String> {
    val globals: dynamic = js("globalThis")
    val original: dynamic = globals.console.log
    globals.__CAPTURED_LOG_LINES = js("[]")
    globals.console.log = js(
      "function(line) { globalThis.__CAPTURED_LOG_LINES.push(String(line)); }",
    )
    try {
      block()
    } finally {
      globals.console.log = original
    }
    @Suppress("UNCHECKED_CAST")
    return (globals.__CAPTURED_LOG_LINES as Array<String>).toList()
  }

  // ── empty window ────────────────────────────────────────────────────────

  @Test
  fun anEmptyCorrectionsWindowReadsAsEmpty() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))

    assertEquals(emptyList<Map<String, Any?>>(), adapter.readCorrectionWindow())
  }

  @Test
  fun aHandWrittenNonCorrectionRowIsDroppedFromTheWindow() = runTest {
    val db = freshDb()
    // Newest row is APPLIED (e.g. hand-written): the read trusts CORRECTED
    // rows only, exactly the appendTargets mirror rule — it can only shrink
    // the detector's sample, never fabricate a signature.
    insertCorrection(db, "m-old", correctionPayload("m-old", 1_000L), 1_000L)
    insertCorrection(
      db, "m-new",
      correctionPayload("m-new", 2_000L, outcomeKind = SettlementLedger.OUTCOME_APPLIED),
      2_000L,
    )

    val window = DoSettlementDb(sqlHandle(db)).readCorrectionWindow()

    assertEquals(listOf("m-old"), window.map { it["matchId"] })
  }

  // ── 60-row bound ────────────────────────────────────────────────────────

  @Test
  fun sixtyStoredCorrectionsReadBackBoundedNewestFirst() = runTest {
    val db = freshDb()
    val adapter = DoSettlementDb(sqlHandle(db))
    // Insert oldest-recency LAST (60 downTo 1) so insertion order cannot be
    // what makes the read newest-first: only ORDER BY occurred_at DESC,
    // event_key DESC LIMIT DETECT_WINDOW can produce the expected window.
    for (i in 60 downTo 1) {
      val occurredAt = i.toLong() * 1_000L
      insertCorrection(db, "m$i", correctionPayload("m$i", occurredAt), occurredAt)
    }

    val window = adapter.readCorrectionWindow()

    assertEquals(50, SettlementLedger.DETECT_WINDOW, "the pinned R25 window bound")
    assertEquals(SettlementLedger.DETECT_WINDOW, window.size)
    assertEquals((60 downTo 11).map { "m$it" }, window.map { it["matchId"] })
    assertFalse(window.any { it["matchId"] == "m10" }, "rows beyond the bound are not read")
  }

  // ── corrupt-row fail-closed ─────────────────────────────────────────────

  @Test
  fun corruptCorrectionRowsFailClosedWithoutEchoingThePayload() = runTest {
    val secret = "SECRET-PAYLOAD-TOKEN-9f3"
    val corruptPayloads = listOf(
      "{corrupt-$secret",          // invalid JSON
      "[\"$secret\"]",            // valid JSON, not an object
      "\"$secret\"",              // valid JSON string, not an object
    )
    for (payload in corruptPayloads) {
      val db = freshDb()
      insertCorrection(db, "m-valid", correctionPayload("m-valid", 1_000L), 1_000L)
      insertCorrection(db, "m-corrupt", payload, 2_000L)

      val error = assertFailsWith<AuthorityError> {
        DoSettlementDb(sqlHandle(db)).readCorrectionWindow()
      }

      assertEquals("failed-precondition", error.code, "payload was: $payload")
      assertFalse(
        error.message.contains(secret),
        "the corrupt payload must not be echoed: ${error.message}",
      )
    }
  }

  // ── no uid/payload in logs; settlement stands ───────────────────────────

  @Test
  fun aCorruptWindowSilencesOnlyTheDetectorAndLogsNoUidOrPayload() = runTest {
    val db = freshDb()
    val secret = "SECRET-PAYLOAD-TOKEN-9f3"
    insertCorrection(db, "m0", "{corrupt-$secret-SECRET-UID-TOKEN", 1L)

    seedMatch(
      db, "m1",
      matchFields(finalScores = mapOf("p1" to 25, "p2" to -1, "p3" to 12, "p4" to 14)),
    )
    val parts = round1Parts()
    seedArchive(db, "m1", 1, rawRound(round1Golden(), parts.plays, parts.actions))
    seedProfiles(db)

    val adapter = DoSettlementDb(sqlHandle(db))
    var response: Map<String, Any?>? = null
    val lines = captureConsole {
      response = settleOnce(adapter, "u1", json("matchId" to "m1"))
    }

    // Post-commit contract: the settlement already committed, so a corrupt
    // window can only silence the diagnostic — never the outcome.
    assertEquals(true, response!!["settled"])
    assertEquals(true, response!!["corrected"])
    assertEquals(1, claimCount(db))
    assertTrue(
      lines.contains("S62_LEDGER_READ_FAILED matchId=m1"),
      "expected the detector read-failure line, was: $lines",
    )
    for (line in lines) {
      assertFalse(line.contains(secret), "payload text in a log line: $line")
      assertFalse(line.contains("SECRET-UID-TOKEN"), "uid text in a log line: $line")
      for (uid in listOf("u1", "u2", "u3", "u4")) {
        assertFalse(line.contains(uid), "uid '$uid' in a log line: $line")
      }
      assertFalse(line.contains("players="), "roster in a log line: $line")
      assertFalse(line.contains("settledBy="), "settler in a log line: $line")
    }
  }

  // ── per-match DO boundary (known cross-match limit) ─────────────────────

  @Test
  fun theWindowSeesOnlyThisDosOwnCorrections() = runTest {
    // DO-A settles mA corrected; DO-B (a different match's DO) settles mB
    // corrected at the same table. Each DO-local window holds only its own
    // row: the same player corrected in both matches is invisible to either
    // window alone, so cross-match repeat detection cannot fire here. That
    // is the documented R25 limit (PreLaunch Checklist item 3) — pinned so
    // no doc or test can claim cross-match detection on this path.
    val dbA = freshDb()
    val adapterA = DoSettlementDb(sqlHandle(dbA))
    adapterA.appendLedger(correctedRecord("mA", 1_000L))
    val windowA = adapterA.readCorrectionWindow()
    assertEquals(listOf("mA"), windowA.map { it["matchId"] })

    val dbB = freshDb()
    val adapterB = DoSettlementDb(sqlHandle(dbB))
    adapterB.appendLedger(correctedRecord("mB", 1_000L))
    val windowB = adapterB.readCorrectionWindow()
    assertEquals(listOf("mB"), windowB.map { it["matchId"] })

    // Re-seed the handle global to dbA (the shim reads it at call time) and
    // re-read: B's correction still does not leak into A's window.
    val rereadA = DoSettlementDb(sqlHandle(dbA)).readCorrectionWindow()
    assertEquals(listOf("mA"), rereadA.map { it["matchId"] })

    // One corrected match per window is below the repeat threshold in each
    // DO alone — cross-match repeats are the unimplemented limit.
    assertEquals(
      emptyList(),
      SettlementLedger.detectRepeats(windowA.mapNotNull { SettlementLedger.parseEntry(it) }),
    )
    assertEquals(
      emptyList(),
      SettlementLedger.detectRepeats(windowB.mapNotNull { SettlementLedger.parseEntry(it) }),
    )
  }
}
