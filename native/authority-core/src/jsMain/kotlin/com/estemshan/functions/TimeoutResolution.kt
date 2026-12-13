package com.estemshan.functions

import com.estemshan.engine.BiddingIntent
import com.estemshan.engine.BiddingOutcome
import com.estemshan.engine.BiddingPhase
import com.estemshan.engine.BiddingState
import com.estemshan.engine.BidType
import com.estemshan.engine.Card
import com.estemshan.engine.DEFAULT_SEATS
import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.DisconnectVoteState
import com.estemshan.engine.EmitResult
import com.estemshan.engine.GameType
import com.estemshan.engine.InactiveTakeover
import com.estemshan.engine.InactivityClock
import com.estemshan.engine.KozCharge
import com.estemshan.engine.LeaveMatch
import com.estemshan.engine.LeaveReason
import com.estemshan.engine.MAX_DASH_CALLS
import com.estemshan.engine.ManualPausePhase
import com.estemshan.engine.ManualPauseState
import com.estemshan.engine.MatchMode
import com.estemshan.engine.Play
import com.estemshan.engine.PlayCard
import com.estemshan.engine.PlayEmit
import com.estemshan.engine.RANKS
import com.estemshan.engine.RoundCfg
import com.estemshan.engine.ScoringMode
import com.estemshan.engine.Suit
import com.estemshan.engine.TablePhase
import com.estemshan.engine.TableState
import com.estemshan.engine.bot.BotPersonality
import com.estemshan.engine.bot.BotTier
import com.estemshan.engine.bot.BidBrain
import com.estemshan.engine.bot.PlayBrain
import com.estemshan.engine.emit
import com.estemshan.engine.emitPlay
import com.estemshan.engine.initFastRound
import com.estemshan.engine.initNormalRound
import com.estemshan.engine.initTable
import com.estemshan.engine.previewPlay
import com.estemshan.engine.resolveTrick
import com.estemshan.engine.seventhTakeoverCharge
import com.estemshan.engine.trickWinner
import kotlin.math.floor

/**
 * S61 Stage 1 — the decision-timer authority.
 *
 * RD21/S37 made every human decision timed: Card Play gets
 * `decisionTimerSeconds`, and Dash / Auction / Confirm / Final Estimate get
 * `decisionTimerSeconds + 5` (§0.5-C, S37). S38 makes expiry hand that ONE
 * decision to the **MEDIUM** bot — the same BidBrain/PlayBrain a bot seat
 * uses — and the move is applied exactly as the human's would have been.
 *
 * **Why this lives in the authority layer, not on the acting client.** The
 * decision needs the acting seat's hand, and `hands/{seatId}` is
 * owner-read-only by design (`allow get: if ownsSeat()`), so only the acting
 * player's own app could ever compute it. Resolution would then depend
 * entirely on that one client being foregrounded — the exact failure mode the
 * owner ruled out (backgrounded, disconnected, or terminated). So resolution
 * runs here instead: the storage adapter bypasses firestore.rules the
 * way settlement does (Firebase: the Admin SDK; Cloudflare: the DO/D1
 * transaction), the hand is read server-side, the decision is computed,
 * and only the DECISION is written back. No hand ever crosses the wire to any
 * client — not in the response, not in the doc.
 *
 * **The deadline needs no new field.** Every decision-changing write already
 * stamps `updatedAt` with a server timestamp (MatchService writes
 * `FieldValue.serverTimestamp()`; the authority layer's own writes carry the
 * same value via the storage sentinel). That timestamp is the anchor; the deadline is
 * `updatedAt + duration`, derived exactly the way the rematch vote derives
 * `createdAt + 30s`. Consequently Stage 1 touches no MatchDoc field, no
 * firestore.rules line, and no rules SHA — the existing game flow stays
 * byte-identical, and the doc a client reads is the doc it reads today.
 *
 * **Host-less, like the rematch vote.** Any seated client may trigger the
 * callable when its own derived countdown expires; the transaction re-anchors
 * on the FRESH document, so a player who decided a moment late simply gets
 * NOT_YET_EXPIRED and no write happens. Nothing requires the acting player's
 * process to be alive.
 *
 * Everything here is pure Kotlin over plain parsed maps: no Firestore, no JS
 * SDK. The I/O seam is [TimeoutResolutionDb]/[resolveDecisionTimeout]; this
 * file is fully unit-testable on the JS target with no SDK loaded.
 *
 * Stage 1 deliberately excludes the 15-timeout counter and the S39 inactivity
 * takeover (§0.5-C: only TIMEOUT increments the counter; INACTIVE never does;
 * the two share no state). Those are Stages 2 and 3.
 *
 * Pointer note (S73 Stage 2, C3): the counter landed in Stage 2 and the RD19
 * takeover's read side + clock/marker write landed here — see
 * [inactiveTakeoverSeats], [seatActionCursor] and [inactivityAfterExpiredWindow].
 * "INACTIVE never increments the counter" still holds: it is enforced by
 * [botHeldSeat] suppressing a borrowed seat's expiries.
 */
object TimeoutResolution {

  /** Canonical failure reasons. The seam maps these to AuthorityError codes. */
  object Reason {
    /** Caller is not a player in this match (permission-denied). */
    const val NOT_MEMBER = "NOT_MEMBER"

    /** The match is not waiting on a timed decision right now (failed-precondition). */
    const val NOT_ACTIVE = "NOT_ACTIVE"

    /** A decision is pending but the deadline has not passed. The success case
     *  for a late or raced trigger — no write, and NOT an error the client
     *  surfaces to the player. */
    const val NOT_YET_EXPIRED = "NOT_YET_EXPIRED"

    /** History needed to reconstruct the engine state is missing or contradicts
     *  the engine (failed-precondition). Fail closed; never invent state. */
    const val HISTORY_UNAVAILABLE = "HISTORY_UNAVAILABLE"

    /** Present history contradicts the document's own persisted shape —
     *  today an illegal `currentMultiplier` (O-19). Reported, never repaired
     *  by substituting a default. */
    const val HISTORY_CORRUPT = "HISTORY_CORRUPT"
  }

  /**
   * RD21's phase durations (S37): Card Play runs at the configured value;
   * every bidding decision gets five extra seconds. The phase carries the
   * duration so a caller can render the rule legibly (S37's "must be visible").
   */
  enum class DecisionPhase(val offsetSeconds: Int) {
    BIDDING(offsetSeconds = 5),
    CARD(offsetSeconds = 0),
    ;

    /** The full window for [timerSeconds]: base for CARD, base + 5 otherwise. */
    fun durationSeconds(timerSeconds: Int): Int = timerSeconds + offsetSeconds
  }

  /**
   * A timed decision the match is currently waiting on. [anchorMillis] is the
   * server timestamp the deadline derives from (the doc's `updatedAt`), so a
   * caller can compare it against a server clock without re-reading.
   */
  data class Pending(
    val phase: DecisionPhase,
    val seatId: String,
    val durationSeconds: Int,
    val anchorMillis: Long,
  )

  /** The write that applies one bot decision, in the human path's own shape. */
  data class DecisionWrite(
    /** Doc updates — the exact keys MatchService writes for this action,
     *  `updatedAt` carrying a serverTimestamp() sentinel. */
    val updates: Map<String, Any?>,
    /** What was decided, for the caller's own acknowledgement (S38). Public
     *  information only — the move itself, never any hand. */
    val decided: Map<String, Any?>,
  )

  sealed class Resolution {
    /** Nothing was written. [reason] is one of [Reason]. */
    data class NoWrite(val reason: String, val message: String) : Resolution()

    /** The MEDIUM bot decided and the write applies the decision. */
    data class Applied(val write: DecisionWrite) : Resolution()
  }

  /**
   * S61 Stage 2 — the validated per-seat timeout count and the removal it
   * mandates.
   *
   * The counter increments ONLY on a real TIMEOUT (§0.5-C: INACTIVE never
   * increments it; Stage 3's takeover shares none of this state). It lives at
   * `matches/{id}/timeoutCounts/{uid}` because the match document is readable
   * by every player (`request.auth.uid in resource.data.players`), so a
   * per-player count can never live there — only an owner-read-only
   * subcollection keeps one player's count from the other three.
   *
   * **Fail-closed validation.** A stored count that is not an Int in
   * [MIN_STORED_TIMEOUT_COUNT]..[REMOVAL_TIMEOUT_THRESHOLD] is untrusted, so
   * [shouldRemove] can only ever fire on a count this process validated
   * itself: the write proceeds (the match must still progress), but the
   * counter is neither incremented nor written, and NO removal happens.
   * Corrupt or malformed state therefore can never trigger a removal.
   *
   * **The removal rule.** [shouldRemove] is true iff the VALIDATED stored
   * count is exactly [REMOVAL_TIMEOUT_THRESHOLD] - 1 — i.e. the increment
   * that is about to be written reaches the threshold. [nextCount] clamps so
   * the stored value can never exceed the threshold either.
   */
  data class TimeoutCounter(
    /** The validated stored count. Always non-null once this object exists —
     *  an untrusted stored value yields a null from [fromStored] instead. */
    val stored: Int,
    /** Whether THIS increment removes the seat. Only true when [stored] sits
     *  exactly one below the threshold. */
    val shouldRemove: Boolean,
  ) {

    /** The count to write back, clamped so it can never exceed the threshold. */
    val nextCount: Int get() = (stored + 1).coerceAtMost(REMOVAL_TIMEOUT_THRESHOLD)

    companion object {
      /**
       * Validates then advances. Returns null when the stored value is
       * PRESENT but unparseable or out of range — the FAIL-CLOSED outcome:
       * the caller applies the decision (the match must still progress) but
       * writes no counter and triggers no removal. A corrupted count
       * therefore disables that seat's removal while the seat keeps
       * resolving through the MEDIUM bot, and no malformed state can ever
       * remove a player.
       *
       * A MISSING counter doc also reads null, but that is the legitimate
       * "no timeouts recorded yet" case, so [raw] null is trusted as 0 —
       * the seam's doc-exists check distinguishes the two, and a seat's
       * first timeout must create the counter.
       */
      fun fromStored(raw: Any?, docExists: Boolean = true): TimeoutCounter? {
        if (!docExists) return TimeoutCounter(stored = 0, shouldRemove = false)
        val stored = (raw as? Number)?.toInt() ?: return null
        if (stored !in MIN_STORED_TIMEOUT_COUNT..REMOVAL_TIMEOUT_THRESHOLD) return null
        return TimeoutCounter(
          stored = stored,
          shouldRemove = stored == REMOVAL_TIMEOUT_THRESHOLD - 1,
        )
      }
    }
  }

  /**
   * The `timeoutRemovedUids` write for a removal: appends [uid] to the
   * mechanism's own list, distinct. Never `botSeats`, never Vote Kick's
   * `removedUids` — and since S5 it is accompanied in the SAME write by the
   * removal's own charge map ([TIMEOUT_REMOVED_CHARGES_FIELD], below).
   */
  fun removalWrite(fields: Map<String, Any?>, uid: String): List<String> =
    (timeoutRemovedUids(fields) + uid).distinct()

  /**
   * S5 (A8.3 / Q37 + RD31 / Q14d(1), closing IB-22): the 15-timeout removal
   * records its own Koz charge — **1 in ROOM, 2 in RANKED and UNRANKED** —
   * decided by the already-merged engine table, never here:
   * [LeaveMatch.decideLeave] with [LeaveReason.FIFTEEN_TIMEOUT] returns
   * exactly T-15's row. The removal is NOT a departure (Q14b(1)/A6.12), so
   * nothing re-charges it as a leave; this is the one charge the removal
   * itself owes.
   *
   * The amount is persisted adjacent to `timeoutRemovedUids`, on the SAME
   * match document, in [TIMEOUT_REMOVED_CHARGES_FIELD]: a uid → Koz map,
   * admin-written only. Like `timeoutRemovedUids` itself it has no
   * firestore.rules entry — clients are denied by the update dispatch's
   * fall-through `false` while the whole-document `allow get` keeps it
   * readable by every seat, which is the zero-rules path `timeoutRemovedUids`
   * and `inactivity/` already proved (the Admin SDK bypasses rules). No
   * rules change, no SHA touch.
   */
  const val TIMEOUT_REMOVED_CHARGES_FIELD = "timeoutRemovedCharges"

  /**
   * The removal charge in persisted form: the Koz amount, or null when the
   * engine table records nothing. Never null for FIFTEEN_TIMEOUT today — the
   * reason has no None cell — but the write stays conditional so the engine,
   * not this file, remains the single authority on amounts.
   */
  fun removalChargeKoz(mode: MatchMode): Int? =
    when (LeaveMatch.decideLeave(mode, LeaveReason.FIFTEEN_TIMEOUT)) {
      KozCharge.Koz1 -> 1
      KozCharge.Koz2 -> 2
      KozCharge.None -> null
    }

  /**
   * Parses the persisted charge map. Malformed entries are dropped, never
   * guessed — this read feeds [removalChargeWrite]'s carry-forward, so a
   * dropped entry means "not re-recorded", the same fail-closed posture every
   * other stored-value parser here takes.
   */
  fun timeoutRemovedCharges(fields: Map<String, Any?>): Map<String, Int> =
    (fields[TIMEOUT_REMOVED_CHARGES_FIELD] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
      val uid = k as? String ?: return@mapNotNull null
      val koz = (v as? Number)?.toInt() ?: return@mapNotNull null
      uid to koz
    }?.toMap() ?: emptyMap()

  /**
   * The `timeoutRemovedCharges` write for a removal: every already-recorded
   * seat's charge is carried verbatim and this seat's is SET by uid — so two
   * removals accumulate in one map, and a same-uid rewrite is a value-
   * identical no-op (the amount is a pure function of the mode, which is
   * create-only), never an additive double charge.
   */
  fun removalChargeWrite(fields: Map<String, Any?>, uid: String, koz: Int): Map<String, Int> =
    timeoutRemovedCharges(fields) + (uid to koz)

  /**
   * S5: the match's authority mode as this resolver reads it. Mirrors
   * Settlement.parseMatchMode / RoomDoc.parseMatchMode (absent or
   * unrecognised ⇒ ROOM, never throws); `mode` is create-only —
   * `isValidNewMatch` seeds it and no update validator names it — so the
   * value the removal reads at the 15th timeout is the value the match was
   * created with.
   */
  fun storedMatchMode(fields: Map<String, Any?>): MatchMode =
    (fields["mode"] as? String)?.let { runCatching { MatchMode.valueOf(it) }.getOrNull() }
      ?: MatchMode.ROOM

  // ── S7 (A7.3 / A8.2): the per-seat takeover counter and the 7th removal ──

  /**
   * S7 (A7.3 / Q32): the number of qualifying takeovers at which the seat is
   * removed permanently — the "bot takeover counter (7th = match removal)" of
   * the owner ruling. The count lives in the private `inactivity/{uid}`
   * document as [INACTIVITY_TAKEOVER_COUNT_FIELD], managed HERE and not on
   * [InactivityClock] — RD20's separation keeps the clock owning exactly its
   * two fields, and the takeover mechanism owns its own count beside them.
   */
  const val TAKEOVER_REMOVAL_THRESHOLD = 7

  /** The lower bound a stored takeover count must satisfy to be trusted. */
  const val MIN_STORED_TAKEOVER_COUNT = 0

  /**
   * `inactivity/{uid}.inactiveTakeoverCount` — how many qualifying takeovers
   * this seat has already earned. It counts TAKEOVER EVENTS (calls where
   * [inactivityAfterExpiredWindow] returns a non-null takeover), never
   * ordinary timeouts and never borrow-time expiries: the clock only reaches
   * its threshold while a human holds the seat, so the counter advances only
   * on genuine earned takeovers.
   */
  const val INACTIVITY_TAKEOVER_COUNT_FIELD = "inactiveTakeoverCount"

  /** `matches/{id}.takeoverRemovedUids` — the takeover mechanism's own removal list. */
  const val TAKEOVER_REMOVED_UIDS_FIELD = "takeoverRemovedUids"

  /**
   * `matches/{id}.takeoverRemovedCharges` — the 7th takeover's own charge map,
   * a SIBLING of S5's `timeoutRemovedCharges` and never a widening of it: uid
   * → Koz, admin-written on the zero-rules path (no rules entry; the update
   * dispatch falls through to `false` for clients while `allow get` keeps the
   * map readable to every seat). Set-by-uid, so a same-uid rewrite is
   * value-identical, never additive.
   */
  const val TAKEOVER_REMOVED_CHARGES_FIELD = "takeoverRemovedCharges"

  /** The takeover mechanism's own persisted removal list (never another mechanism's). */
  fun takeoverRemovedUids(fields: Map<String, Any?>): Set<String> =
    ((fields[TAKEOVER_REMOVED_UIDS_FIELD] as? List<*>)?.mapNotNull { it as? String }).orEmpty().toSet()

  /** Parses the 7th-takeover charge map, fail-closed exactly like S5's. */
  fun takeoverRemovedCharges(fields: Map<String, Any?>): Map<String, Int> =
    (fields[TAKEOVER_REMOVED_CHARGES_FIELD] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
      val uid = k as? String ?: return@mapNotNull null
      val koz = (v as? Number)?.toInt() ?: return@mapNotNull null
      uid to koz
    }?.toMap() ?: emptyMap()

  /**
   * The 7th takeover's charge amount from the engine table
   * ([com.estemshan.engine.seventhTakeoverCharge] — A7.3: ROOM 1, RANKED and
   * UNRANKED 2). Int form for the persisted map, mirroring
   * [removalChargeKoz]'s convention: the engine, not this file, is the single
   * authority on amounts.
   */
  fun takeoverRemovalChargeKoz(mode: MatchMode): Int? =
    when (seventhTakeoverCharge(mode)) {
      KozCharge.Koz1 -> 1
      KozCharge.Koz2 -> 2
      KozCharge.None -> null
    }

  /** The charge-map write: carried verbatim + this seat SET by uid (never additive). */
  fun takeoverRemovalChargeWrite(fields: Map<String, Any?>, uid: String, koz: Int): Map<String, Int> =
    takeoverRemovedCharges(fields) + (uid to koz)

  /**
   * The stored takeover count: absent ⇒ 0 (no takeovers recorded yet — a
   * document written before S7), present-but-invalid (non-number, fractional,
   * negative, above [TAKEOVER_REMOVAL_THRESHOLD]) ⇒ null, the FAIL-CLOSED
   * outcome in [InactivityClock.fromStored]'s own convention: the caller
   * writes nothing, takes nobody over, and no malformed state can remove a
   * player. A stored 7 is VALID — it is the terminal value the removal
   * itself writes, and the seat it belongs to is bot-held from then on, so it
   * can never be advanced past 7 by this mechanism.
   */
  fun storedTakeoverCount(storedDoc: Map<String, Any?>?): Int? {
    val raw = storedDoc?.get(INACTIVITY_TAKEOVER_COUNT_FIELD) ?: return 0
    val number = raw as? Number ?: return null
    val value = number.toDouble()
    if (value.isNaN() || value.isInfinite()) return null
    if (value != floor(value)) return null
    val count = number.toInt()
    if (count < MIN_STORED_TAKEOVER_COUNT || count > TAKEOVER_REMOVAL_THRESHOLD) return null
    return count
  }

  /**
   * S7 / A7.3 — whether [seatId]'s 7th takeover is due RIGHT NOW from the
   * committed documents alone: the stored count sits exactly one below the
   * threshold AND the stored clock has reached the RD19 threshold at
   * [nowMillis]. This is the read-only evaluation the resolver runs BEFORE
   * the S74 pause gate, so a live WAIT cannot defer the removal.
   *
   * Fail-closed in every direction that could remove a player: an already
   * takeover-removed uid answers false (the removal owns the replay), a seat
   * another mechanism drives answers false, and any untrustworthy stored
   * value answers false. NOTE the structural honesty documented in the S7
   * report: every write this code makes stores an accumulation BELOW the
   * threshold (the expiry that crosses it fires the takeover in the same
   * write), and the open-window anchor is nulled by every persisted window
   * close — so on a runtime-produced document this predicate is true only at
   * the instant the crossing expiry itself resolves, which the ordinary expiry
   * path already owns. It exists because A7.3 demands the WAIT not defer the
   * removal; making it reachable during a pause is E4.3's re-architecture,
   * explicitly out of scope here.
   */
  fun seventhTakeoverOverdue(
    fields: Map<String, Any?>,
    seatId: String,
    storedDoc: Map<String, Any?>?,
    nowMillis: Long,
  ): Boolean {
    val uid = seatUid(fields, seatId) ?: return false
    if (uid in takeoverRemovedUids(fields)) return false
    if (seatId in botControlledSeats(fields) ||
      seatId in inactiveTakeoverSeats(fields) ||
      seatId in disconnectReplacedHeldSeats(fields)
    ) {
      return false
    }
    val count = storedTakeoverCount(storedDoc) ?: return false
    if (count != TAKEOVER_REMOVAL_THRESHOLD - 1) return false
    val clock = InactivityClock.fromStored(
      accumulatedRaw = storedDoc?.get(InactivityClock.ACCUMULATED_FIELD),
      windowStartRaw = storedDoc?.get(InactivityClock.OPEN_WINDOW_FIELD),
      docExists = storedDoc != null,
    ) ?: return false
    return clock.takeoverEligibleAt(nowMillis)
  }

  // ── constants mirrored from :services (not visible to :functions) ────

  /**
   * RD21's Decision Timer default, bounds, and the round's card total. These
   * live on [com.estemshan.services.model.MatchModels] in :services, which
   * this module cannot see (it depends on :engine only), so the values are
   * mirrored here the way [Settlement] mirrors RoomDoc's parsers — a drift
   * between them would be caught by the rules layer's own bounds check.
   */
  private const val DEFAULT_DECISION_TIMER_SECONDS = 15
  private const val MIN_DECISION_TIMER_SECONDS = 5
  private const val MAX_DECISION_TIMER_SECONDS = 20

  private const val MILLIS_PER_SECOND = 1000L

  /**
   * S61 Stage 2: a seat that is already permanently bot-driven does not make
   * the table wait the full human window. The deadline the resolver derives
   * shortens to this for bot-controlled seats, so a timeout-removed (or
   * Vote-Kick-removed) seat plays promptly instead of stalling the match for
   * `decisionTimerSeconds` on every subsequent decision. Server-authoritative
   * — the anchor is still `updatedAt`, only the derived duration changes, so
   * the Stage 1 idempotency proof (the write re-stamps `updatedAt`, the next
   * caller re-anchors past it) is untouched.
   */
  const val BOT_DECISION_SECONDS = 2

  /** The timeout count at which a seat is permanently removed (§0.5-C). */
  const val REMOVAL_TIMEOUT_THRESHOLD = 15

  /** The lower bound a stored timeout count must satisfy to be trusted. */
  const val MIN_STORED_TIMEOUT_COUNT = 0

  /**
   * S73 (RD19): the lower bound a stored seat-action cursor must satisfy to be
   * trusted. Deliberately 0 rather than 1 — the cursor is 0 for a real seat
   * (round 1 before the seat has committed anything), and rejecting it would
   * make the very first window unrecordable.
   */
  const val MIN_STORED_SEAT_CURSOR = 0L

  /** `timeoutCounts/{uid}`'s single field. */
  const val COUNT_FIELD = "count"

  /**
   * The floor for [millisUntilDeadline]. A deadline that has just passed (or a
   * clock that ticked over) must not hand back a zero/negative delay the
   * client could spin on — a controlled retry floor, not a tight loop.
   */
  const val MIN_RETRY_AFTER_MILLIS = 250L

  /**
   * S61 Stage 2: the seats a bot drives, for ANY permanent reason — Vote
   * Kick's `botSeats`, a seat whose uid the 15-timeout counter removed, or a
   * seat whose uid the 7th takeover removed (S7/A7.3: the takeover removal is
   * permanent exactly like RD20's). Mirrors MatchDoc.botControlledSeats()
   * read-side-only: the mechanisms keep separate persisted lists and this
   * never writes either.
   */
  fun botControlledSeats(fields: Map<String, Any?>): Set<String> {
    val botSeats = (fields["botSeats"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
    val timeoutRemoved = timeoutRemovedUids(fields)
    val takeoverRemoved = takeoverRemovedUids(fields)
    val seats = strMap(fields["seats"]) ?: return botSeats.toSet()
    return botSeats.toSet() +
      seats.entries.mapNotNull { (seat, uid) ->
        if (uid in timeoutRemoved || uid in takeoverRemoved) seat else null
      }
  }

  /** The timeout mechanism's own persisted removal list (never Vote Kick's). */
  fun timeoutRemovedUids(fields: Map<String, Any?>): Set<String> =
    ((fields["timeoutRemovedUids"] as? List<*>)?.mapNotNull { it as? String }).orEmpty().toSet()

  // ── S73 (RD19): the inactivity clock, its cursor, and the takeover ────

  /**
   * The seat-action cursor's round term. `advanceToNextRound` prunes both logs
   * and clears `bids` in the same transaction that increments `currentRound`,
   * so the round term is what keeps the cursor monotone across a round
   * boundary even though the per-round terms restart at zero.
   */
  private const val CURSOR_ROUND_STRIDE = 1_000_000L

  /** The cursor's per-card term — a seat plays at most one card per trick. */
  private const val CURSOR_CARD_STRIDE = 1_000L

  /** One logged bidding action contributes one unit; a committed estimate the
   *  same. Both stay far below [CURSOR_CARD_STRIDE], so the terms cannot carry. */
  private const val CURSOR_BIDDING_STRIDE = 1L
  private const val CURSOR_COMMITTED_BID = 1L

  /**
   * S73 (RD19): the seats the takeover currently BORROWS. Read-side only, and
   * deliberately NOT folded into [botControlledSeats] — the mirror of
   * MatchDoc.botControlledSeats() stays Vote Kick + timeout removal, because a
   * borrowed seat returns to the same player in the same seat (DEC-RD19-04) and
   * must therefore keep its Vote Kick slot and stay kickable.
   *
   * A malformed entry parses as "not borrowed" ([InactiveTakeover.parseAll]
   * drops it): corrupt takeover state must never strand a human out of their own
   * seat, and it must never hand a bot one either. The seat's own clock then
   * keeps accumulating and a genuine takeover overwrites the garbage.
   */
  fun inactiveTakeoverSeats(fields: Map<String, Any?>): Set<String> =
    InactiveTakeover.takeoverSeats(fields[InactiveTakeover.TAKEOVER_FIELD])

  /**
   * S74 — the seats the disconnect vote is holding RIGHT NOW, every phase of
   * it: `HOLD` (detected, queued for the ballot), `VOTE` (the 30 s ballot
   * open), `WAIT` (the granted pause) and `REPLACED` (the waiting ended; the
   * seat is the configured bot's for the rest of the match). From the instant
   * of detection the seat is bot-played, so this is the read every pacing
   * site consults — and, like [inactiveTakeoverSeats], it is READ-SIDE ONLY
   * and deliberately NOT folded into [botControlledSeats]: the mirror of
   * MatchDoc.botControlledSeats() stays Vote Kick + timeout removal, and a
   * disconnect-held seat keeps its Vote Kick slot exactly as a borrowed one
   * does.
   *
   * Malformed entries parse as "not held" ([DisconnectVoteState.parseAll]
   * drops them, fail-closed); the resolver re-detects a genuinely dropped
   * player on its next pass. Gated on the mode the same way every S74 write
   * is: a RANKED document never asks the question, so even a tampered marker
   * left on one can change no seat's pace there (the RD28 canary lives in
   * [DisconnectVoteFlow.modeEligible], consulted once, here).
   */
  fun disconnectHeldSeats(fields: Map<String, Any?>): Set<String> =
    if (!DisconnectVoteFlow.modeEligible(fields)) {
      emptySet()
    } else {
      DisconnectVoteState.heldSeats(fields[DisconnectVoteState.VOTE_FIELD])
    }

  /**
   * S74 — the pause a granted `WAIT` window is running, in millis remaining,
   * or null when no pause is live. A winning WAIT stops the table for a
   * bounded 90 seconds BEGINNING AFTER the verdict (A5.3 item 4): during that
   * window no decision resolves and no deadline runs, because the pause is
   * "the table waits for its player". The bound is the entry's own
   * [DisconnectVoteState.DEADLINE_FIELD] — a server stamp the resolver wrote —
   * and an expired pause returns null the moment it is overdue: the pause is
   * bounded, never indefinite, even if no one has repeated the ballot yet
   * (2026-12-13: expiry repeats the ballot instead of replacing).
   */
  fun disconnectPauseRemaining(fields: Map<String, Any?>, nowMillis: Long): Long? {
    if (!DisconnectVoteFlow.modeEligible(fields)) return null
    val deadline = DisconnectVoteState.waitDeadlineMillis(
      fields[DisconnectVoteState.VOTE_FIELD],
    ) ?: return null
    val remaining = deadline - nowMillis
    if (remaining <= 0L) return null
    return remaining.coerceAtLeast(DisconnectVoteFlow.MIN_RETRY_AFTER_MILLIS)
  }

  /**
   * Manual Pause (owner ruling 2026-12-13) — the pause a granted manual
   * `WAIT` window is running, in millis remaining, or null when none is.
   * The same bounded-stop semantics as the disconnect WAIT above, including
   * a reopened ballot inside the pause extending the effective end to its
   * own close. Mode-gated exactly like the disconnect pause (ROOM /
   * UNRANKED only): a tampered marker on a RANKED document stops nothing.
   */
  fun manualPauseRemaining(fields: Map<String, Any?>, nowMillis: Long): Long? {
    if (!ManualPauseFlow.modeEligible(fields)) return null
    val state = ManualPauseState.parse(fields[ManualPauseState.FIELD]) ?: return null
    if (state.phase != ManualPausePhase.WAIT) return null
    val revoteEnd = state.revoteDeadlineMillis
    val effectiveEnd = if (revoteEnd != null && revoteEnd > state.deadlineMillis) {
      revoteEnd
    } else {
      state.deadlineMillis
    }
    val remaining = effectiveEnd - nowMillis
    if (remaining <= 0L) return null
    return remaining.coerceAtLeast(DisconnectVoteFlow.MIN_RETRY_AFTER_MILLIS)
  }

  /**
   * The pause the decision machine must obey right now: the disconnect
   * WAIT's remaining window, the Manual Pause's, or whichever ends sooner
   * when both somehow sit on one document. One vote at a time keeps them
   * from coexisting at runtime; the union is the fail-safe read.
   */
  fun pauseRemaining(fields: Map<String, Any?>, nowMillis: Long): Long? {
    val disconnect = disconnectPauseRemaining(fields, nowMillis)
    val manual = manualPauseRemaining(fields, nowMillis)
    return when {
      disconnect == null -> manual
      manual == null -> disconnect
      else -> minOf(disconnect, manual)
    }
  }

  /**
   * S7 / A7.3: the seat whose granted WAIT pause is live, or null when none
   * is. The 7th-takeover evaluation the resolver runs before the pause gate
   * asks about exactly this seat — the pause belongs to its ballot, so the
   * removal that cancels the ballot is a fact about this seat and no other
   * ("a 7th takeover of seat A must not cancel seat B's live WAIT").
   */
  fun disconnectWaitSeat(fields: Map<String, Any?>): String? {
    if (!DisconnectVoteFlow.modeEligible(fields)) return null
    return DisconnectVoteState.parseAll(fields[DisconnectVoteState.VOTE_FIELD])
      .entries.sortedBy { it.key }
      .firstOrNull { it.value.phase == DisconnectVotePhase.WAIT }
      ?.key
  }

  /**
   * S7: the disconnect-held seats whose waiting has already ENDED — the
   * `REPLACED` entries. The inactivity clock keeps its pre-S7 freeze for
   * these on purpose: the flow has already made the seat permanently the
   * configured bot's (its own provenance list, its own charge), so letting it
   * ALSO earn RD19 takeovers would stack a second permanent removal — and at
   * the 7th, a second charge — on a seat another mechanism already replaced,
   * against A8.2's no-double-charge. The borrowing phases (`HOLD`/`VOTE`/
   * `WAIT`) are the ones whose clock accrual S7 lifted; see
   * [inactivityAfterExpiredWindow].
   */
  fun disconnectReplacedHeldSeats(fields: Map<String, Any?>): Set<String> =
    if (!DisconnectVoteFlow.modeEligible(fields)) {
      emptySet()
    } else {
      DisconnectVoteState.parseAll(fields[DisconnectVoteState.VOTE_FIELD])
        .filterValues { it.phase == DisconnectVotePhase.REPLACED }
        .keys
    }

  /**
   * Whether [seatId] is being driven by a bot right now, for any reason:
   * permanently ([botControlledSeats]), borrowed ([inactiveTakeoverSeats]), or
   * held by the S74 disconnect vote ([disconnectHeldSeats]). All of them
   * shorten the window to [BOT_DECISION_SECONDS] and none may increment the
   * timeout counter; only the permanence differs, and the disconnect flow is
   * the one billed as reclaimable while the table waits.
   */
  private fun botHeldSeat(fields: Map<String, Any?>, seatId: String): Boolean =
    seatId in botControlledSeats(fields) ||
      seatId in inactiveTakeoverSeats(fields) ||
      seatId in disconnectHeldSeats(fields)

  /** The bot that plays one expired decision. [tier] is what the card path
   *  takes ([PlayBrain.decide] has no personality parameter); the bidding path
   *  takes both. */
  data class BotProfile(
    val tier: BotTier,
    val personality: BotPersonality,
  )

  /**
   * S73 (RD19, the fork-1 amendment): WHICH bot plays [seatId]'s expired
   * decision.
   *
   * A **borrowed** seat plays the table's CONFIGURED difficulty. The takeover is
   * the human's own seat played on their behalf, and the host picked that
   * difficulty for every seat at this table — an EXPERT table whose absent player
   * is suddenly played by a MEDIUM bot is a different game, and the seat's owner
   * returns to the middle of it.
   *
   * Everything else keeps RD20's pin, byte-identical to Stage 1: a permanently
   * bot-controlled seat (`botSeats`, and the 15-timeout removals S61 shipped) is
   * played by the brain the room created it with, never through here, and a seat
   * with no takeover marker — a human whose own timer expired — stays
   * MEDIUM/[BotPersonality.DEFAULT]. So no non-S73 path changes value, and the
   * only documents that can produce a different tier are exactly the ones
   * carrying a marker the resolver itself wrote.
   *
   * The configured pair is read through the `RoomDoc` fallbacks
   * ([parseBotTier]/[parseBotPersonality]): a match created before the trio's
   * persistence, or a value no client could have written, resolves to
   * MEDIUM/BALANCED rather than throwing or guessing.
   *
   * S74 adds the third reason the configured pair is used: a disconnect-held
   * seat (DEC-DISC-01's configured-bot default — \"no agreement inside 30 s
   * continues with the configured bot\", A5.2:434). Same seat-played-on-its-
   * owner's-behalf logic as the borrowed half, same fallbacks.
   */
  fun botProfileFor(fields: Map<String, Any?>, seatId: String): BotProfile =
    if (seatId in inactiveTakeoverSeats(fields) || seatId in disconnectHeldSeats(fields)) {
      BotProfile(
        tier = parseBotTier(fields["botTier"]),
        personality = parseBotPersonality(fields["botPersonality"]),
      )
    } else {
      BotProfile(tier = BotTier.MEDIUM, personality = BotPersonality.DEFAULT)
    }

  /** One log entry's (seat, round), or null when the entry cannot be attributed. */
  private fun entrySeatAndRound(value: Any?): Pair<String, Int>? {
    val map = strMap(value) ?: return null
    val seat = map["seatId"] as? String ?: return null
    val round = num(map["round"]) ?: return null
    return seat to round
  }

  /**
   * RD19's reset input: [seatId]'s own committed-action count in the current
   * round, carried forward by the round term. This is what lets a server that
   * is invoked ONLY on expiry (it never sees a window open, and never sees an
   * answered one) detect "the player acted inside their own window": the report
   * IS the move, already on the document, so no client ever writes toward RD19
   * and no permission is widened.
   *
   * The committed estimate is part of the count because a fast round's ONLY
   * bidding action is `submitBid`, which writes `bids/{seat}` and no log entry —
   * leaving it out would make an on-time estimate invisible to the cursor and
   * take over a player who was answering every window. It can decrease (round
   * advance, a general pass consuming its round), and a change in either direction resets, so
   * the failure mode of a decrease is a reset the rule would have granted anyway
   * — never a false takeover. Biasing every judgement here toward resetting is
   * the fail-closed direction: a wrong reset delays a takeover, a wrong
   * non-reset takes a present player out of their seat.
   *
   * Null when the document cannot be read: an entry that is not a
   * (seatId, round) pair could be this seat's unlooked-for action, so no cursor
   * — and therefore no clock advance and no takeover — is derived from it.
   */
  fun seatActionCursor(fields: Map<String, Any?>, seatId: String): Long? {
    val round = num(fields["currentRound"]) ?: return null
    var cards = 0L
    for (entry in (fields["cardLog"] as? List<*>).orEmpty()) {
      val attributed = entrySeatAndRound(entry) ?: return null
      if (attributed.first == seatId && attributed.second == round) cards++
    }
    var actions = 0L
    for (entry in (fields["biddingLog"] as? List<*>).orEmpty()) {
      val attributed = entrySeatAndRound(entry) ?: return null
      if (attributed.first == seatId && attributed.second == round) actions++
    }
    val committed = if (strMap(fields["bids"])?.get(seatId) is Number) CURSOR_COMMITTED_BID else 0L
    return round * CURSOR_ROUND_STRIDE + cards * CURSOR_CARD_STRIDE + actions + committed
  }

  /** Cards committed in [round], for the trick a takeover is stamped with. */
  private fun roundCardCount(fields: Map<String, Any?>, round: Int): Int? {
    var count = 0
    for (entry in (fields["cardLog"] as? List<*>).orEmpty()) {
      val attributed = entrySeatAndRound(entry) ?: return null
      if (attributed.second == round) count++
    }
    return count
  }

  /**
   * The cursor projected over [write] — the resolver's own decision is appended
   * to the same logs the cursor counts, and it is always attributed to this
   * seat, so persisting the un-projected count would make the bot's move look
   * like the human's next expiry did act. Every false reset in one write.
   */
  private fun cursorAfterWrite(
    fields: Map<String, Any?>,
    seatId: String,
    write: DecisionWrite,
    cursorNow: Long,
  ): Long = when {
    "biddingLog" in write.updates -> cursorNow + CURSOR_BIDDING_STRIDE
    "cardLog" in write.updates -> cursorNow + CURSOR_CARD_STRIDE
    else -> {
      val justCommitted = (strMap(fields["bids"])?.get(seatId) !is Number) &&
        (strMap(write.updates["bids"])?.get(seatId) is Number)
      if (justCommitted) cursorNow + CURSOR_COMMITTED_BID else cursorNow
    }
  }

  /**
   * The whole state of one seat's inactivity after an expired window: the three
   * fields of the private `matches/{id}/inactivity/{uid}` document, plus the
   * marker when the accumulation crossed RD19's threshold.
   */
  data class InactivityUpdate(
    /** The COMPLETE private document — [InactivityClock.storedFieldNames] plus
     *  [InactiveTakeover.CURSOR_FIELD], and [INACTIVITY_TAKEOVER_COUNT_FIELD]
     *  whenever a stored document is being replaced (S7). Written as a
     *  replacement, never a merge, because these are the only state this
     *  mechanism owns. */
    val docFields: Map<String, Any?>,
    /** The takeover this window earned, or null. Its marker entry is merged
     *  into the match document by the caller; the entry's own neighbours are
     *  carried verbatim by [InactiveTakeover.withTakeover]. */
    val takeover: InactiveTakeover?,
  )

  /**
   * Advances RD19's clock for the seat whose window just expired.
   *
   * The sequencing is the whole of DEC-RD19-01 as Stage 1 closed it: an
   * ordinary expiry does NOT reset the clock (the bot's move substitutes for the
   * player, it is not evidence of them), a genuine interaction inside one of the
   * player's own windows DOES, and the accumulation is checked against the 50 s
   * threshold only after that. A closed window contributes at most its own
   * length, so a trigger that fires late — or a player who wandered off after
   * the deadline — cannot manufacture time.
   *
   * Returns null — write NOTHING, take nobody over — when the state cannot be
   * trusted: the seat has no uid to key the document by, the seat is already
   * permanently bot-driven or already borrowed (a borrowed seat's clock stopped
   * accruing the moment it was taken over; reclaim owns restarting it), the
   * logs will not yield a cursor, or the stored clock is present-but-invalid.
   * [InactivityClock.fromStored] is what makes the last of those a fail-closed
   * read rather than a fresh zero.
   *
   * S7 / A7.3: a disconnect-held seat's clock is deliberately NOT suppressed
   * here while the hold is a BORROWING (`HOLD`/`VOTE`/`WAIT`) — the one
   * semantic change of this story. The hold is a borrowing, and RD19's clock
   * measures the human's absence, not the mechanism's own doing: a seat can
   * therefore EARN its 7th takeover while a ballot about it is open, which is
   * exactly what A7.3 demands ("fires immediately, even with a 30 s ballot
   * open"). A REPLACED hold keeps the pre-S7 freeze ([disconnectReplacedHeldSeats]
   * — that flow already made the seat permanently its own), the RD20 timeout
   * counter keeps its own suppression for every held seat (the caller's
   * `humanHeldSeat`), and a takeover-removed seat is suppressed here through
   * [botControlledSeats].
   *
   * A takeover zeroes the clock on purpose, and it is load-bearing: an
   * accumulation at or above the threshold is one `fromStored` rejects, so
   * leaving 50 s on the document would kill the clock for that seat permanently
   * and leave it neither re-takeover-able nor able to earn a second one.
   *
   * S7 also carries the per-seat takeover count ([INACTIVITY_TAKEOVER_COUNT_FIELD]):
   * read from [storedDoc] with [storedTakeoverCount]'s fail-closed parse
   * (invalid ⇒ null ⇒ this whole advance refuses), and written back as
   * `stored + (1 if this window earned a takeover else 0)` whenever a stored
   * document is being replaced — the replacement must never erase a count
   * that is already on it. A first write (no stored document) keeps S73's
   * exact three-field shape; there is no count to erase, and the field reads
   * as 0 until the document next replaces.
   */
  fun inactivityAfterExpiredWindow(
    fields: Map<String, Any?>,
    pending: Pending,
    seatUid: String?,
    storedDoc: Map<String, Any?>?,
    nowMillis: Long,
    write: DecisionWrite,
  ): InactivityUpdate? {
    val seatId = pending.seatId
    if (seatUid == null) return null
    // S7/A7.3 lifted the BORROWING half of the disconnect hold here on purpose
    // — see the KDoc. The permanent union, the borrowed set, and a REPLACED
    // disconnect hold (already permanent by its own mechanism) still suppress.
    if (seatId in botControlledSeats(fields) ||
      seatId in inactiveTakeoverSeats(fields) ||
      seatId in disconnectReplacedHeldSeats(fields)
    ) {
      return null
    }
    val round = num(fields["currentRound"]) ?: return null
    val cursorNow = seatActionCursor(fields, seatId) ?: return null
    val clock = InactivityClock.fromStored(
      accumulatedRaw = storedDoc?.get(InactivityClock.ACCUMULATED_FIELD),
      windowStartRaw = storedDoc?.get(InactivityClock.OPEN_WINDOW_FIELD),
      docExists = storedDoc != null,
    ) ?: return null
    val storedTakeovers = storedTakeoverCount(storedDoc) ?: return null

    // A cursor the mechanism never wrote is not state to advance from; a cursor
    // that was never written at all is the seat's first window, so it only means
    // "nothing to compare yet" and cannot reset.
    val rawCursor = storedDoc?.get(InactiveTakeover.CURSOR_FIELD)
    val storedCursor = if (rawCursor == null) null else {
      val number = rawCursor as? Number ?: return null
      val value = number.toLong()
      if (value.toDouble() != number.toDouble() || value < MIN_STORED_SEAT_CURSOR) return null
      value
    }
    val acted = storedCursor != null && storedCursor != cursorNow

    val advanced = if (acted) {
      InactivityClock()
    } else {
      val durationMillis = pending.durationSeconds.toLong() * MILLIS_PER_SECOND
      // A stored open window is an anchor left by a resolution that died before
      // its write; the only window that can be named now is this one, so it
      // closes at this one's length rather than nesting a second anchor.
      val opened = if (clock.openWindowStartMillis != null) clock
      else clock.windowOpened(pending.anchorMillis)
      opened.windowClosed(nowMillis, durationMillis)
    }

    val takeover = if (advanced.takeoverEligibleAt(nowMillis)) {
      val cards = roundCardCount(fields, round) ?: return null
      InactiveTakeover(
        takenOverAtMillis = nowMillis,
        roundAtTakeover = round,
        // The trick as the document has it BEFORE this write, so a takeover
        // struck mid-trick is bounded by that trick finishing (DEC-RD19-04) and
        // not by the one the bot's own card may have just completed.
        trickAtTakeover = InactiveTakeover.trickNo(cards),
      )
    } else {
      null
    }

    val persisted = if (takeover != null) InactivityClock() else advanced
    val nextTakeoverCount = (storedTakeovers + if (takeover != null) 1 else 0)
      .coerceAtMost(TAKEOVER_REMOVAL_THRESHOLD)
    return InactivityUpdate(
      docFields = persisted.storedFields() +
        (InactiveTakeover.CURSOR_FIELD to cursorAfterWrite(fields, seatId, write, cursorNow)) +
        // Carried/replaced only: a first write (storedDoc == null) keeps S73's
        // three-field document, and the count reads as 0 until it exists.
        if (storedDoc != null) {
          mapOf(INACTIVITY_TAKEOVER_COUNT_FIELD to nextTakeoverCount)
        } else {
          emptyMap()
        },
      takeover = takeover,
    )
  }

  /** 13 tricks × the seats at the table (maybeCompleteRound's own check). */
  private fun cardTotal(seats: Int): Int = 13 * seats

  // ── parsing (plain Admin-SDK maps → typed inputs) ─────────────────────

  private fun num(value: Any?): Int? = (value as? Number)?.toInt()

  private fun strMap(value: Any?): Map<String, Any?>? {
    val map = value as? Map<*, *> ?: return null
    val out = LinkedHashMap<String, Any?>(map.size)
    for ((k, v) in map) {
      out[k as? String ?: return null] = v
    }
    return out
  }

  private fun parseSuit(value: Any?): Suit? =
    (value as? String)?.let { runCatching { Suit.valueOf(it) }.getOrNull() }

  /** Mirrors RoomDoc.parseGameType: absent/unrecognised ⇒ FULL. */
  fun parseGameType(value: Any?): GameType =
    (value as? String)?.let { runCatching { GameType.valueOf(it) }.getOrNull() }
      ?: GameType.FULL

  /** Mirrors Settlement.parseScoringMode: absent/unrecognised ⇒ NORMAL. S1
   *  threads this through the replayed auction's own state — a CLASSIC
   *  match's all-pass never escalates the engine's next-round multiplier. */
  fun parseScoringMode(value: Any?): ScoringMode =
    (value as? String)?.let { runCatching { ScoringMode.valueOf(it) }.getOrNull() }
      ?: ScoringMode.NORMAL

  /** Mirrors RoomDoc.parseDecisionTimerSeconds: absent, non-numeric, or
   *  outside RD21's 5..20 s window ⇒ 15 s — a read can never surface a timer
   *  the host never picked. */
  fun parseDecisionTimerSeconds(value: Any?): Int {
    val seconds = num(value) ?: return DEFAULT_DECISION_TIMER_SECONDS
    return if (seconds in MIN_DECISION_TIMER_SECONDS..MAX_DECISION_TIMER_SECONDS) seconds
    else DEFAULT_DECISION_TIMER_SECONDS
  }

  /** Mirrors RoomDoc.parseBotTier: absent/unrecognised ⇒ MEDIUM. The rules
   *  layer refuses an unknown name, so a read that cannot map one is a document
   *  from before the trio's persistence, not a difficulty nobody chose. */
  fun parseBotTier(value: Any?): BotTier =
    (value as? String)?.let { runCatching { BotTier.valueOf(it) }.getOrNull() }
      ?: BotTier.MEDIUM

  /** Mirrors RoomDoc.parseBotPersonality: absent/unrecognised ⇒ BALANCED
   *  (RD21's default) — the value the client would have shown in the lobby. */
  fun parseBotPersonality(value: Any?): BotPersonality =
    (value as? String)?.let { runCatching { BotPersonality.valueOf(it) }.getOrNull() }
      ?: BotPersonality.BALANCED

  /** The doc's `updatedAt` as epoch millis (see JsBridging.timestampToMillis). */
  fun parseUpdatedAtMillis(fields: Map<String, Any?>): Long? =
    timestampToMillis(fields["updatedAt"])

  /** Canonical seat order for the seats actually present (Settlement's rule). */
  fun parseOrder(fields: Map<String, Any?>): List<String>? {
    val seats = strMap(fields["seats"]) ?: return null
    val order = DEFAULT_SEATS.filter { seats.containsKey(it) }
    return if (order.isEmpty()) null else order
  }

  /**
   * S61 Stage 2 — the membership gate over a LIVE match document.
   *
   * Settlement.parseMatch is the wrong gate here: it requires `completedRound`,
   * a key only endMatch ever writes (MatchService.kt:737), so every mid-match
   * document — exactly the documents a timeout resolves — fails it and the
   * callable answers failed-precondition. Settlement needs that field for its
   * converged-history replay; the resolver needs only the caller's membership.
   * This parse takes what a live doc actually carries from buildMatchFields: a
   * non-empty `players` list of uids and a `status`.
   */
  fun parsePlayers(fields: Map<String, Any?>): List<String>? {
    if (fields["status"] as? String == null) return null
    val players = (fields["players"] as? List<*>) ?: return null
    return players.map { it as? String ?: return null }.takeIf { it.isNotEmpty() }
  }

  /** The seat a uid occupies, from the doc's own seats map — never a
   *  client-supplied seat id (the vote machine's own rule). */
  fun seatOfUid(fields: Map<String, Any?>, uid: String): String? {
    val seats = strMap(fields["seats"]) ?: return null
    return seats.entries.firstOrNull { it.value == uid }?.key
  }

  private fun parseCardEntry(fields: Any?): Play? {
    val map = strMap(fields) ?: return null
    val seat = map["seatId"] as? String ?: return null
    val card = strMap(map["card"]) ?: return null
    val suit = parseSuit(card["suit"]) ?: return null
    val rank = RANKS.firstOrNull { it.v == num(strMap(card["rank"])?.get("v")) } ?: return null
    return Play(seat, Card(suit, rank))
  }

  private sealed interface LoggedIntent {
    val seat: String
    data class Dash(override val seat: String, val declared: Boolean) : LoggedIntent
    data class AuctionPass(override val seat: String) : LoggedIntent
    data class AuctionBid(override val seat: String, val tricks: Int, val suit: Suit) : LoggedIntent
    data class Confirm(override val seat: String, val tricks: Int, val suit: Suit) : LoggedIntent
  }

  private fun parseLoggedAction(fields: Any?): LoggedIntent? {
    val map = strMap(fields) ?: return null
    val seat = map["seatId"] as? String ?: return null
    return when (map["actionType"] as? String) {
      "SubmitDashCallDecision" -> LoggedIntent.Dash(
        seat, map["declaredDashCall"] as? Boolean ?: return null,
      )
      "SubmitAuctionBid" -> {
        if (map["isPass"] as? Boolean == true) {
          LoggedIntent.AuctionPass(seat)
        } else {
          LoggedIntent.AuctionBid(
            seat,
            num(map["tricks"]) ?: return null,
            parseSuit(map["suit"]) ?: return null,
          )
        }
      }
      "SubmitConfirmCall" -> LoggedIntent.Confirm(
        seat,
        num(map["tricks"]) ?: return null,
        parseSuit(map["suit"]) ?: return null,
      )
      else -> null
    }
  }

  private fun loggedIntents(fields: Map<String, Any?>): List<LoggedIntent>? {
    val raw = fields["biddingLog"] as? List<*> ?: return emptyList()
    return raw.map { parseLoggedAction(it) ?: return null }
  }

  /**
   * F1 (owner ruling 2026-10-24): the number of DECLARED Dash Calls the
   * document claims for [round]. Null when a biddingLog entry is too
   * malformed even to count — the caller reports corrupt history by name
   * rather than replaying a guess.
   */
  private fun declaredDashCalls(fields: Map<String, Any?>, round: Int): Int? {
    val raw = fields["biddingLog"] as? List<*> ?: return 0
    var count = 0
    for (item in raw) {
      val map = strMap(item) ?: return null
      if (num(map["round"]) != round) continue
      if (map["actionType"] as? String != "SubmitDashCallDecision") continue
      if (map["declaredDashCall"] as? Boolean == true) count++
    }
    return count
  }

  /**
   * T-09 (§5, fail-closed): a fast round's active declaration cycle is
   * PERSISTED, never inferred. The atomic CONFIRM write appends the
   * confirmation, replaces `bids` with the caller's confirmed number and
   * bumps `biddingCycle`, all in one transaction — so for the round in play:
   *
   * - `biddingCycle` equals the number of confirmations on record;
   * - the LAST caller's slot still holds the number it confirmed (the one
   *   declaration the active cycle inherits from the confirmation).
   *
   * A document that fails either was written before that wipe existed. Its
   * `bids` hold the PRE-confirm declarations the confirmation already
   * cancelled, and replaying them as the active cycle's re-declarations
   * would invent a round. The message names the contract so the refusal is
   * distinguishable from a merely unreplayable history.
   *
   * Null when the round is trustworthy — or when an entry is too malformed
   * to judge, which the replay's own parse then fails closed on.
   */
  private fun cycleHistoryCorruption(fields: Map<String, Any?>, round: Int): String? {
    var confirms = 0
    var lastSeat: String? = null
    var lastTricks: Int? = null
    for (item in (fields["biddingLog"] as? List<*>).orEmpty()) {
      val map = strMap(item) ?: return null
      if (num(map["round"]) != round) continue
      if (map["actionType"] as? String != "SubmitConfirmCall") continue
      confirms++
      lastSeat = map["seatId"] as? String ?: return null
      lastTricks = num(map["tricks"]) ?: return null
    }
    val cycle = num(fields["biddingCycle"]) ?: 0
    if (cycle != confirms) {
      return "resolveDecisionTimeout: round $round holds $confirms fast Super Call " +
        "confirmation(s) but biddingCycle is $cycle — the document never persisted the " +
        "re-declaration reset; refusing to replay superseded declarations."
    }
    val seat = lastSeat ?: return null
    val confirmed = lastTricks ?: return null
    val stored = num(strMap(fields["bids"])?.get(seat))
    if (stored != confirmed) {
      return "resolveDecisionTimeout: round $round's active cycle is $cycle but seat " +
        "'$seat' confirmed $confirmed trick(s) and bids/$seat holds $stored — the reset's " +
        "own declaration is missing; refusing to replay the cycle."
    }
    return null
  }

  // ── detection: which decision is timed, and when does it expire ──────

  /**
   * The timed decision the match is waiting on right now, or null when there
   * is nothing a timeout could resolve (match complete, round not dealt,
   * round played out and awaiting advance, or no seat waiting).
   *
   * Pure: parses + replays the round's own bidding history through the real
   * engine to find `waitingFor` (the same replay Settlement performs), so the
   * acting seat comes from the rules rather than from a client claim. Reads no
   * hands — the caller only spends those reads once a deadline has passed.
   *
   * The replay is the authority on which phase is live. `biddingOpen` only says
   * where to look first, so a flag left true after the auction — which is what
   * every Dash-Caller round carries — cannot leave a dealt round unowned.
   */
  fun pendingDecision(fields: Map<String, Any?>): Pending? {
    if ((fields["status"] as? String) == "complete") return null
    val order = parseOrder(fields) ?: return null
    val currentRound = num(fields["currentRound"]) ?: return null
    val dealtRound = num(strMap(fields["gameState"])?.get("dealtRound")) ?: 0
    if (dealtRound < currentRound) return null
    val timerSeconds = parseDecisionTimerSeconds(fields["decisionTimerSeconds"])
    val anchor = parseUpdatedAtMillis(fields) ?: return null

    // A round with every card on the document is over — maybeCompleteRound's
    // own structural check — so no bidding decision can be legal and a
    // finished round waiting on advanceToNextRound is NOT a timed decision.
    // Checked before the replay: a played-out round must never be sent back
    // into an auction its (already archived) log cannot reconstruct.
    val cardCount = (fields["cardLog"] as? List<*>)?.size ?: 0
    if (cardCount >= cardTotal(order.size)) return null

    // The replay is the authority on which phase is live; `biddingOpen` only
    // says where to look first. It cannot say "nothing is pending" on its own:
    // a fast Super Call's CONFIRM opens exactly when the last declaration
    // lands, and that same submitBid CLOSES the flag (both writers derive it
    // from "every seat has a bid") — so a flag-only gate would leave the
    // trump selection untimed forever. Ask the bidding replay whenever the
    // round is dealt; it reports its waiting seat while the auction is live,
    // and a DONE auction falls through to the cards.
    val bidding = replayBidding(fields, order, currentRound)
    if (bidding == null) {
      // Unreplayable history. With the flag open nothing may be guessed, and
      // with it closed the card path below still owns the round.
      if (fields["biddingOpen"] as? Boolean == true) return null
    } else if (bidding.subPhase != BiddingPhase.DONE) {
      val waiting = bidding.waitingFor ?: return null
      if (waiting !in order) return null
      return Pending(
        phase = DecisionPhase.BIDDING,
        seatId = waiting,
        durationSeconds = durationFor(fields, waiting, timerSeconds, DecisionPhase.BIDDING),
        anchorMillis = anchor,
      )
    }
    // The flag is a write-shape artifact, not the auction's authority: both
    // writers derive it from "every seat has a bid", and a Dash Caller never
    // submits an estimate, so it outlives the auction on every round that has
    // one — a derivation `firestore.rules:799` pins for client writes. A DONE
    // replay means the round is playing cards, so fall through below rather
    // than leaving the table with no timed decision at all: that silence stops
    // RD20's card timeouts and RD19's takeover from ever firing.

    // Card play. Once the opening card is published, the document's own
    // `turn` is the authority (PLAY mid-trick, or RESOLVING where it already
    // holds the trick winner who leads next). Before it, the engine-selected
    // opening leader must publish — the doc's turn is still null (rounds 2+)
    // or the round-1 dealer placeholder — so the leader comes from the
    // auction.
    val seat = if (fields["cardPhase"] != null) {
      val turnUid = fields["turn"] as? String ?: return null
      seatOfUid(fields, turnUid) ?: return null
    } else {
      replayBiddingOutcome(fields, order, currentRound)?.leaderId ?: return null
    }
    if (seat !in order) return null
    return Pending(
      phase = DecisionPhase.CARD,
      seatId = seat,
      durationSeconds = durationFor(fields, seat, timerSeconds, DecisionPhase.CARD),
      anchorMillis = anchor,
    )
  }

  /**
   * S61 Stage 2: the window for [seatId]'s decision. A bot-driven seat gets
   * [BOT_DECISION_SECONDS] — a permanently bot-held seat should not stall the
   * table through the full human timer on every later decision — while a
   * human seat keeps the RD21 phase duration. Server-authoritative either
   * way: only the derived duration moves, never the `updatedAt` anchor.
   *
   * S73 (RD19) extends the short window to a BORROWED seat, which is what the
   * owner's fork settles: the fixed 2 s pace belongs to any bot at the table,
   * whichever path put it there, and the configurable timer is for humans only.
   * A seat with no marker therefore keeps this expression's Stage-2 value,
   * byte for byte.
   */
  private fun durationFor(
    fields: Map<String, Any?>,
    seatId: String,
    timerSeconds: Int,
    phase: DecisionPhase,
  ): Int =
    if (botHeldSeat(fields, seatId)) BOT_DECISION_SECONDS
    else phase.durationSeconds(timerSeconds)

  /** True iff [nowMillis] is at or past the pending decision's derived deadline. */
  fun isExpired(pending: Pending, nowMillis: Long): Boolean =
    nowMillis >= pending.anchorMillis + pending.durationSeconds * MILLIS_PER_SECOND

  /**
   * S61 Stage 2: the server-authoritative milliseconds until [pending]'s
   * deadline, from the SAME server clock that judges expiry. This is what the
   * client re-arms its alarm on when it called early and received
   * NOT_YET_EXPIRED — it never re-arms on its own estimate, because
   * `updatedAt` is not on `MatchDoc` and the client cannot know the anchor.
   * Floored so a just-expired deadline cannot hand back a negative delay.
   */
  fun millisUntilDeadline(pending: Pending, nowMillis: Long): Long =
    (pending.anchorMillis + pending.durationSeconds * MILLIS_PER_SECOND - nowMillis)
      .coerceAtLeast(MIN_RETRY_AFTER_MILLIS)

  // ── reconstruction + decision ────────────────────────────────────────

  /**
   * Rebuilds the acting seat's engine state from the document and asks its
   * [botProfileFor] bot for the one decision the timer expired on. The bot's
   * intent is re-validated by the brain itself before any write is built (BidBrain and
   * PlayBrain both assert legality or throw), so an impossible reconstruction
   * fails closed instead of writing an illegal move.
   *
   * [hands] is the round's dealt hands, read server-side. The card path needs
   * all of them (PlayBrain reads the table's own hand map, and the replay
   * subtracts each played card); the bidding path needs only the acting
   * seat's. Nothing here is returned to a client.
   */
  fun resolveExpired(
    fields: Map<String, Any?>,
    hands: Map<String, List<Card>>,
    pending: Pending,
  ): Resolution {
    val order = parseOrder(fields)
      ?: return Resolution.NoWrite(
        Reason.HISTORY_UNAVAILABLE,
        "resolveDecisionTimeout: the match has no seats.",
      )
    val currentRound = num(fields["currentRound"])
      ?: return Resolution.NoWrite(
        Reason.HISTORY_UNAVAILABLE,
        "resolveDecisionTimeout: currentRound is missing.",
      )
    // O-19: a corrupt persisted multiplier is reported, never replayed at 1.
    if (storedRoundMultiplier(fields) == null) {
      return Resolution.NoWrite(
        Reason.HISTORY_CORRUPT,
        "resolveDecisionTimeout: currentMultiplier is not an integer in " +
          "$ROUND_MULTIPLIER_DEFAULT..$MAX_ROUND_MULTIPLIER (or a Classic match does not hold 1).",
      )
    }

    return when (pending.phase) {
      DecisionPhase.BIDDING -> {
        // T-09 (§5): a fast round's active declaration cycle is PERSISTED, not
        // inferred. A document whose cycle counter and confirmation log do not
        // agree (a pre-T-09 writer, a lost update) cannot be replayed — its
        // bids/ are the wiped seats' PRE-confirm declarations — so it is
        // refused by name rather than reinterpreted as the active cycle.
        if (parseGameType(fields["gameType"]).isFastRound(currentRound)) {
          val corrupt = cycleHistoryCorruption(fields, currentRound)
          if (corrupt != null) {
            return Resolution.NoWrite(Reason.HISTORY_CORRUPT, corrupt)
          }
        }
        // F1 (owner ruling 2026-10-24): a persisted window claiming more
        // than MAX_DASH_CALLS declared Dash Calls is corrupt history — the
        // normalising write boundaries can never persist it — and is
        // refused BY NAME before any replay, never silently clamped.
        val declared = declaredDashCalls(fields, currentRound)
          ?: return Resolution.NoWrite(
            Reason.HISTORY_CORRUPT,
            "resolveDecisionTimeout: round $currentRound's biddingLog is malformed.",
          )
        if (declared > MAX_DASH_CALLS) {
          return Resolution.NoWrite(
            Reason.HISTORY_CORRUPT,
            "resolveDecisionTimeout: round $currentRound's log claims $declared " +
              "declared Dash Calls — the strict maximum is $MAX_DASH_CALLS; " +
              "refusing to replay a window the write boundary would never persist.",
          )
        }
        val state = replayBidding(fields, order, currentRound)
          ?: return Resolution.NoWrite(
            Reason.HISTORY_UNAVAILABLE,
            "resolveDecisionTimeout: the round's bidding history cannot be replayed.",
          )
        if (state.subPhase == BiddingPhase.DONE || state.waitingFor != pending.seatId) {
          // The match moved between detection and resolution — a late trigger.
          return Resolution.NoWrite(Reason.NOT_ACTIVE, describeState(state))
        }
        val hand = hands[pending.seatId]
          ?: return Resolution.NoWrite(
            Reason.HISTORY_UNAVAILABLE,
            "resolveDecisionTimeout: no dealt hand for seat '${pending.seatId}'.",
          )
        decideBidding(fields, order, state, pending.seatId, hand)
      }
      DecisionPhase.CARD -> {
        val table = replayTable(fields, order, currentRound, hands)
          ?: return Resolution.NoWrite(
            Reason.HISTORY_UNAVAILABLE,
            "resolveDecisionTimeout: the round's history cannot be replayed into a table.",
          )
        if (table.phase != TablePhase.PLAY || table.turn != pending.seatId) {
          return Resolution.NoWrite(Reason.NOT_ACTIVE, describeTable(table))
        }
        decideCard(fields, table, pending.seatId)
      }
    }
  }

  // ── bidding: replay the auction, then BidBrain ───────────────────────

  /**
   * O-19 (Option B): the match doc's `currentMultiplier` is the multiplier
   * the current round is scored at — and the one its auction replay must be
   * armed with. It never changes a decision's legality, but replaying a
   * document that says ×4 at ×1 would be a silent reset, which Option B
   * forbids: the value is read from the doc, and a present-but-illegal one
   * fails the replay closed (reported by [resolveExpired]) instead of
   * falling back to 1. Absent means a document written before the field,
   * where 1 is the defined legacy reading.
   */
  private const val ROUND_MULTIPLIER_DEFAULT = 1

  private const val MAX_ROUND_MULTIPLIER = 8

  /**
   * The document's stored multiplier: [ROUND_MULTIPLIER_DEFAULT] when the
   * field is absent (legacy), the value when it is a legal int 1..8 (Classic
   * exactly 1), and null — corrupt, fail closed — otherwise.
   */
  internal fun storedRoundMultiplier(fields: Map<String, Any?>): Int? {
    val raw = fields["currentMultiplier"] ?: return ROUND_MULTIPLIER_DEFAULT
    val value = num(raw) ?: return null
    if (value < ROUND_MULTIPLIER_DEFAULT || value > MAX_ROUND_MULTIPLIER) return null
    if (parseScoringMode(fields["scoringMode"]) == ScoringMode.CLASSIC && value != 1) return null
    return value
  }

  /**
   * Replays the round's biddingLog (and, once the auction closes, the doc's
   * transient `bids` as FinalEstimate intents) through the real engine and
   * returns the resulting state — or null when the history does not replay
   * legally. Mirrors Settlement.scoreRound's replay, and under S1 terminates
   * on a general pass at the engine's own cancelled-round state without a
   * document write or a same-round re-deal.
   */
  fun replayBidding(
    fields: Map<String, Any?>,
    order: List<String>,
    round: Int,
  ): BiddingState? = replayBiddingUntilOutcome(fields, order, round).state

  /** The closed auction's outcome, or null when the auction has not closed. */
  private fun replayBiddingOutcome(
    fields: Map<String, Any?>,
    order: List<String>,
    round: Int,
  ): BiddingOutcome? = replayBiddingUntilOutcome(fields, order, round).outcome

  private data class BiddingReplay(val state: BiddingState?, val outcome: BiddingOutcome?)

  /**
   * One walk over the logged intents, continuing into the doc's stored
   * estimates until the auction closes or a seat is waiting. Emits the state
   * to keep, or the outcome once closed; either may be null for the caller to
   * treat as "not replayable" / "not closed".
   */
  private fun replayBiddingUntilOutcome(
    fields: Map<String, Any?>,
    order: List<String>,
    round: Int,
  ): BiddingReplay {
    val gameType = parseGameType(fields["gameType"])
    val scoringMode = parseScoringMode(fields["scoringMode"])
    // O-19: the auction replays at the document's own multiplier; an illegal
    // stored value is corrupt history, not a licence to default to 1.
    val roundMultiplier = storedRoundMultiplier(fields) ?: return BiddingReplay(null, null)
    val dealerSeat = seatOfUid(fields, fields["dealer"] as? String ?: return BiddingReplay(null, null))
      ?.takeIf { it in order } ?: return BiddingReplay(null, null)
    val fast = gameType.isFastRound(round)
    // T-09: a fast round's active cycle is persisted; a document that never
    // recorded the wipe must not be replayed at all (see
    // [cycleHistoryCorruption]) — detection and card resolution included.
    if (fast && cycleHistoryCorruption(fields, round) != null) return BiddingReplay(null, null)
    var state: BiddingState = if (fast) {
      initFastRound(round, dealerSeat, order, roundMultiplier, gameType, scoringMode)
    } else {
      initNormalRound(round, dealerSeat, order, roundMultiplier, gameType, scoringMode)
    }

    val stored = strMap(fields["bids"])?.mapNotNull { (seat, value) ->
      num(value)?.let { seat to it }
    }?.toMap().orEmpty()

    val logged = loggedIntents(fields) ?: return BiddingReplay(null, null)
    for (index in logged.indices) {
      val entry = logged[index]
      if (entry.seat !in order) return BiddingReplay(null, null)
      if (fast && entry is LoggedIntent.Confirm) {
        // A fast Super Call is NOT the end of the fast round: the
        // confirmation cancels the forced trump, the Super Caller takes a
        // new one and EVERY other seat declares again counter-clockwise
        // (T-09). A declaration above the confirmed number opens the NEXT
        // cycle, so the log can hold several confirmations and none of
        // them closes the round.
        //
        // T-09 live schema: each confirmation atomically wiped bids/ to the
        // caller's own number and bumped biddingCycle, so the document's
        // stored values are the ACTIVE cycle's declarations — the caller's
        // confirmed number plus every re-declaration since. The walk below
        // the loop therefore feeds exactly those re-declarations, in the
        // engine's own turn order, and closes the round only once the last
        // one is on record.
        if (state.subPhase != BiddingPhase.ESTIMATES) return BiddingReplay(null, null)
        val chain = ArrayList<FastSuperConfirm>()
        var cursor = index
        while (cursor < logged.size) {
          val next = logged[cursor]
          if (next !is LoggedIntent.Confirm) return BiddingReplay(null, null)
          if (next.seat !in order) return BiddingReplay(null, null)
          chain.add(FastSuperConfirm(next.seat, next.tricks, next.suit))
          cursor++
        }
        val replayed = replayFastSuperCallChain(state, chain, stored)
          ?: return BiddingReplay(null, null)
        if (replayed.outcome != null) return BiddingReplay(replayed.state, replayed.outcome)
        // The chain consumed the rest of the log — there are no logged
        // entries left to emit; continue with the active cycle's stored
        // declarations.
        state = replayed.state
        break
      }
      val intent = when (entry) {
        is LoggedIntent.Dash -> BiddingIntent.DashCallDecision(entry.seat, entry.declared)
        is LoggedIntent.AuctionPass -> BiddingIntent.AuctionBid(entry.seat, isPass = true)
        is LoggedIntent.AuctionBid -> BiddingIntent.AuctionBid(
          entry.seat, isPass = false, tricks = entry.tricks, suit = entry.suit,
        )
        is LoggedIntent.Confirm -> BiddingIntent.ConfirmCall(entry.seat, entry.tricks, entry.suit)
      }
      when (val emitted = emit(state, intent)) {
        is EmitResult.Completed -> return BiddingReplay(emitted.state, emitted.outcome)
        is EmitResult.GeneralPass -> {
          // S1 (A8.7 / Q51): the pass CANCELS this round — its own log ends
          // here, nobody waits, and the auction for the NEXT round lives
          // behind the persisted round transition. Re-initialising the same
          // round would resurrect a round S1 consumed: the replay keeps the
          // engine's cancelled-round state as terminal, so detection sees a
          // decisionless round (negligible: nothing left to decide until the
          // document advances) instead of an endless re-litigated auction.
          if (fast) return BiddingReplay(null, null)
          state = emitted.state
        }
        is EmitResult.Applied -> state = emitted.state
        is EmitResult.Rejected -> return BiddingReplay(null, null)
      }
    }

    // The log did not close the auction; continue from the doc's committed
    // estimates in the engine's own turn order until it closes or a seat is
    // waiting on one. This is seedStoredEstimates' own walk.
    var guard = 0
    while (guard <= order.size) {
      guard++
      val waiting = state.waitingFor ?: return BiddingReplay(state, null)
      if (state.subPhase != BiddingPhase.ESTIMATES) return BiddingReplay(state, null)
      val value = stored[waiting] ?: return BiddingReplay(state, null)
      when (val emitted = emit(state, BiddingIntent.FinalEstimate(waiting, value))) {
        is EmitResult.Completed -> return BiddingReplay(emitted.state, emitted.outcome)
        is EmitResult.Applied -> state = emitted.state
        is EmitResult.GeneralPass -> return BiddingReplay(null, null)
        is EmitResult.Rejected -> return BiddingReplay(null, null)
      }
    }
    return BiddingReplay(state, null)
  }

  /** Runs the seat's [botProfileFor] bot and builds the write the human path
   *  would make. */
  private fun decideBidding(
    fields: Map<String, Any?>,
    order: List<String>,
    state: BiddingState,
    seatId: String,
    hand: List<Card>,
  ): Resolution {
    val profile = botProfileFor(fields, seatId)
    val intent = try {
      BidBrain.decide(state, hand, seatId, profile.tier, profile.personality)
    } catch (e: Throwable) {
      return Resolution.NoWrite(
        Reason.HISTORY_UNAVAILABLE,
        "resolveDecisionTimeout: the bot could not decide for seat " +
          "'$seatId' (${state.subPhase}) — the reconstructed state disagrees " +
          "with the document.",
      )
    }

    return when (intent) {
      is BiddingIntent.FinalEstimate -> {
        // submitBid's own write shape: bids/ + biddingOpen + lastBidSeat.
        val bids = LinkedHashMap(strMap(fields["bids"]) ?: emptyMap())
        bids[seatId] = intent.tricks
        val allSubmitted = order.all { bids[it] != null }
        Resolution.Applied(DecisionWrite(
          updates = mapOf(
            "bids" to bids,
            "biddingOpen" to !allSubmitted,
            "lastBidSeat" to seatId,
            "version" to (num(fields["version"]) ?: 0) + 1,
            "updatedAt" to AuthoritySentinels.serverTimestamp(),
          ),
          decided = mapOf(
            "phase" to state.subPhase.name,
            "seatId" to seatId,
            "estimate" to intent.tricks,
            "botTier" to profile.tier.name,
          ),
        ))
      }
      is BiddingIntent.DashCallDecision -> {
        // F1 (owner ruling 2026-10-24, strict two-Dash maximum): this write
        // boundary mirrors the engine reducer — an over-cap declared attempt
        // is applied as a PASS there, so it is PERSISTED as a decline and
        // the seat stays in the auction pool. Same count the reducer itself
        // derives (existing DASHCALL bids in the replayed state).
        val existingEffective = state.bids.values.count { it.type == BidType.DASHCALL }
        val declared = intent.declaredDashCall && existingEffective < MAX_DASH_CALLS
        biddingWrite(
          fields, loggedDashCall(seatId, state.round, declared),
          mapOf(
            "phase" to state.subPhase.name,
            "seatId" to seatId,
            "declaredDashCall" to declared,
            "botTier" to profile.tier.name,
          ),
        )
      }
      is BiddingIntent.AuctionBid -> biddingWrite(
        fields, loggedAuctionBid(seatId, state.round, intent),
        mapOf(
          "phase" to state.subPhase.name,
          "seatId" to seatId,
          "isPass" to intent.isPass,
          "tricks" to intent.tricks,
          "suit" to intent.suit?.name,
          "botTier" to profile.tier.name,
        ),
      )
      is BiddingIntent.ConfirmCall -> if (state.fastRound) {
        // T-09: a fast-round CONFIRM is the Super Call's trump selection and
        // commits the SAME atomic reset MatchService.submitBiddingAction
        // performs — the log entry, the wipe to the caller's own number, the
        // re-opened declarations and the cycle bump, in ONE update. An
        // append-only log write (biddingWrite) would leave bids/ full, and
        // every re-declaration would be refused as ALREADY_BID.
        Resolution.Applied(DecisionWrite(
          updates = mapOf(
            "biddingLog" to AuthoritySentinels.arrayUnion(
              toPlain(loggedConfirmCall(seatId, state.round, intent)),
            ),
            "bids" to mapOf(seatId to intent.tricks),
            "biddingOpen" to true,
            "lastBidSeat" to null,
            "biddingCycle" to (num(fields["biddingCycle"]) ?: 0) + 1,
            "version" to (num(fields["version"]) ?: 0) + 1,
            "updatedAt" to AuthoritySentinels.serverTimestamp(),
          ),
          decided = mapOf(
            "phase" to state.subPhase.name,
            "seatId" to seatId,
            "tricks" to intent.tricks,
            "suit" to intent.suit.name,
            "botTier" to profile.tier.name,
          ),
        ))
      } else {
        biddingWrite(
          fields, loggedConfirmCall(seatId, state.round, intent),
          mapOf(
            "phase" to state.subPhase.name,
            "seatId" to seatId,
            "tricks" to intent.tricks,
            "suit" to intent.suit.name,
            "botTier" to profile.tier.name,
          ),
        )
      }
    }
  }

  /** BiddingLogEntry.toFields' own shape, built from the bot's intent. */
  private fun loggedDashCall(seatId: String, round: Int, declared: Boolean): Map<String, Any?> =
    mapOf(
      "seatId" to seatId,
      "actionType" to "SubmitDashCallDecision",
      "declaredDashCall" to declared,
      "round" to round,
    )

  private fun loggedAuctionBid(
    seatId: String,
    round: Int,
    intent: BiddingIntent.AuctionBid,
  ): Map<String, Any?> = mapOf(
    "seatId" to seatId,
    "actionType" to "SubmitAuctionBid",
    "isPass" to (intent.isPass == true),
    "tricks" to intent.tricks,
    "suit" to intent.suit?.name,
    "round" to round,
  )

  private fun loggedConfirmCall(
    seatId: String,
    round: Int,
    intent: BiddingIntent.ConfirmCall,
  ): Map<String, Any?> = mapOf(
    "seatId" to seatId,
    "actionType" to "SubmitConfirmCall",
    "tricks" to intent.tricks,
    "suit" to intent.suit.name,
    "round" to round,
  )

  /** submitBiddingAction's own write shape: append-only biddingLog + version. */
  private fun biddingWrite(
    fields: Map<String, Any?>,
    entry: Map<String, Any?>,
    decided: Map<String, Any?>,
  ): Resolution = Resolution.Applied(DecisionWrite(
    updates = mapOf(
      "biddingLog" to AuthoritySentinels.arrayUnion(toPlain(entry)),
      "version" to (num(fields["version"]) ?: 0) + 1,
      "updatedAt" to AuthoritySentinels.serverTimestamp(),
    ),
    decided = decided,
  ))

  // ── card play: replay the tricks, then PlayBrain at MEDIUM ───────────

  /**
   * Rebuilds the round's table from the closed auction plus the dealt hands,
   * then replays the round's cardLog through emitPlay/resolveTrick — the same
   * alternation the online client's own catch-up loop performs, so the table
   * is the one every seat converged on. Null when any step contradicts the
   * engine (fail closed, never invent a card).
   */
  fun replayTable(
    fields: Map<String, Any?>,
    order: List<String>,
    round: Int,
    hands: Map<String, List<Card>>,
  ): TableState? {
    val outcome = replayBiddingOutcome(fields, order, round) ?: return null
    // O-19: the table carries the document's multiplier, never a default.
    val roundMultiplier = storedRoundMultiplier(fields) ?: return null
    val resolvedHands = LinkedHashMap<String, List<Card>>()
    for (seat in order) {
      resolvedHands[seat] = hands[seat] ?: return null
    }
    val table0 = initTable(
      RoundCfg(
        round = round,
        trump = outcome.trump,
        callerId = outcome.callerId,
        withPlayers = outcome.withPlayers,
        estimates = outcome.estimates,
        dashCallers = outcome.dashCallers,
        leaderId = outcome.leaderId,
        riskId = outcome.riskPlayerId,
        multiplier = roundMultiplier,
        hands = resolvedHands,
      ),
      order,
    )

    var table = table0
    for (play in (fields["cardLog"] as? List<*>).orEmpty().mapNotNull { parseCardEntry(it) }) {
      if (play.playerId !in order) return null
      when (val emitted = emitPlay(table, PlayCard(play.playerId, play.card))) {
        is PlayEmit.Applied -> {
          table = emitted.state
          if (table.phase == TablePhase.RESOLVING) {
            table = resolveTrick(table)
            if (table.phase != TablePhase.PLAY && table.phase != TablePhase.DONE) return null
          }
        }
        is PlayEmit.Rejected -> return null
      }
    }
    return table
  }

  /** Runs the seat's [botProfileFor] tier and builds submitCard's own write shape. */
  private fun decideCard(
    fields: Map<String, Any?>,
    table: TableState,
    seatId: String,
  ): Resolution {
    val profile = botProfileFor(fields, seatId)
    val play = try {
      PlayBrain.decide(table, seatId, profile.tier)
    } catch (e: Throwable) {
      return Resolution.NoWrite(
        Reason.HISTORY_UNAVAILABLE,
        "resolveDecisionTimeout: the bot could not play for seat " +
          "'$seatId' — the reconstructed table disagrees with the document.",
      )
    }
    val preview = previewPlay(table, seatId, play.card)
    if (!preview.legal) {
      return Resolution.NoWrite(
        Reason.HISTORY_UNAVAILABLE,
        "resolveDecisionTimeout: the bot's card was rejected for seat '$seatId'.",
      )
    }

    // The opening card's `turn`/`cardPhase` publication is a separate atomic
    // write on the client because the card ruleset requires the old turn to
    // already hold the opening seat. The authority layer bypasses the rules,
    // so one update carries the publication and the card together — a seat
    // whose app died before publishing still unblocks the round.
    val nextTurnUid = if (preview.nextPhase == TablePhase.RESOLVING) {
      // submitCard's own fourth-card rule: the persisted turn becomes the
      // engine-derived trick winner, never null.
      val winnerSeat = trickWinnerAfter(table, seatId, play.card)
        ?: return Resolution.NoWrite(
          Reason.HISTORY_UNAVAILABLE,
          "resolveDecisionTimeout: the resolving trick has no complete engine context.",
        )
      seatUid(fields, winnerSeat)
    } else {
      preview.nextTurnSeat?.let { seatUid(fields, it) }
    }

    val entry = mapOf(
      "seatId" to seatId,
      "card" to storedCardFields(play.card),
      "round" to table.cfg.round,
    )
    return Resolution.Applied(DecisionWrite(
      updates = mapOf(
        // See biddingWrite: the entry must be plain JS before arrayUnion.
        "cardLog" to AuthoritySentinels.arrayUnion(toPlain(entry)),
        "lastCardSeat" to seatId,
        "turn" to nextTurnUid,
        "cardPhase" to preview.nextPhase?.name,
        "version" to (num(fields["version"]) ?: 0) + 1,
        "updatedAt" to AuthoritySentinels.serverTimestamp(),
      ),
      decided = mapOf(
        "phase" to "CARD",
        "seatId" to seatId,
        "card" to storedCardFields(play.card),
        "trickNo" to table.trickNo,
        "botTier" to profile.tier.name,
      ),
    ))
  }

  /**
   * The trick's winner once [card] is the table's fourth play — the engine's
   * own trickWinner over the completed trick, exactly the value
   * MatchService.resolveFourthCardWinnerUid persists (it reads the same last
   * four plays through the same function).
   */
  private fun trickWinnerAfter(table: TableState, seatId: String, card: Card): String? {
    val plays = table.plays + Play(seatId, card)
    if (plays.size != table.seats.size) return null
    return trickWinner(table.cfg.trump, plays.first().card.suit, plays)
  }

  /**
   * The uid occupying [seatId], or null when the seat is empty. Public for the
   * counter: `timeoutCounts/{uid}` is keyed by the PLAYER, and the seats map
   * is RETAINED on removal (S60 writes only `botSeats`/`removedUids`), so a
   * seat whose uid `isSeated()` no longer admits still resolves to its uid
   * here — that is how the counter keeps counting for the right player after
   * a removal, and how a Vote-Kick-removed seat is recognized as already
   * bot-controlled.
   */
  fun seatUid(fields: Map<String, Any?>, seatId: String): String? =
    (strMap(fields["seats"])?.get(seatId) as? String)

  /** { suit, rank: { v, s } } — StoredCard.toFields' own shape. */
  private fun storedCardFields(card: Card): Map<String, Any?> = mapOf(
    "suit" to card.suit.name,
    "rank" to mapOf("v" to card.rank.v, "s" to card.rank.s),
  )

  private fun describeState(state: BiddingState): String =
    "resolveDecisionTimeout: the match moved on — bidding is ${state.subPhase}, " +
      "waiting on ${state.waitingFor}."

  private fun describeTable(table: TableState): String =
    "resolveDecisionTimeout: the match moved on — the table is ${table.phase}, " +
      "waiting on ${table.turn}."
}
