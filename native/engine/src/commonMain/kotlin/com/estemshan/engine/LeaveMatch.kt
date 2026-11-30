package com.estemshan.engine

/**
 * S72 — explicit leave / domain-level Koz charge: what the career Koz count
 * records when a seat leaves a match, pure over the match mode and the leave
 * reason.
 *
 * Charge table as ruled by the ratified register
 * (docs/decisions/OPEN_QUESTIONS.md as of 2026-10-23; owner rulings of
 * 2026-10-22 — Q14b / Q14b(1) / Q14d(1) / Q37 (A8.3) / A6.12 / A7.4 — which
 * supersede the repealed 2026-10-16 OPEN-4 option (a) / C1 closure this file
 * cited before):
 * - Explicit Leave Match → +2 Koz in RANKED and UNRANKED, +1 Koz in ROOM
 *   (Q14b, confirmed by the A6.12 / Q14b(1) record).
 * - Vote Kick → +2 Koz (Q14d(1), supersedes A5.1's "1 Koz, final"). The vote
 *   holds in RANKED + UNRANKED since the 2026-10-17 owner clarification and
 *   is never held in ROOM, so the charge stays deliberately
 *   mode-independent.
 * - The 15-timeout automatic removal is NOT a departure (Q14b(1), A6.12): it
 *   keeps its own charge — 2 Koz in RANKED and UNRANKED, 1 Koz in ROOM.
 *   The ROOM amount is closed: CANONICAL_RULES.md's "Pointer, 2026-10-23"
 *   on the O-03d cell rules "the 15-timeout removal records 1 Koz in ROOM
 *   (2 Koz in RANKED/UNRANKED unchanged)" — closed by A8.3 / Q37,
 *   superseding Q14b(1)'s historical "open per O-03d" wording (the register
 *   leaves those rows verbatim under the pointer convention).
 * - A non-voluntary disconnect or app close is not a departure and charges
 *   nothing (Q14b(1)); the permanent disconnect-replacement charge is
 *   DisconnectVote's own (Q33 / A7.4: UNRANKED 2 Koz, ROOM none, RANKED has
 *   no vote) and no leave penalty is added on top.
 * - Seat still reclaimable and the human returns → no departure, no Koz.
 * - The 7th inactivity takeover keeps its own charge too (A7.3 / Q32): 1 Koz
 *   in ROOM, 2 Koz in RANKED and UNRANKED — [seventhTakeoverCharge], the table
 *   S7 records at the moment the takeover removes the seat. It is NOT a
 *   [LeaveReason] and never passes through [LeaveMatch.decideLeave]: the
 *   removal is a takeover event, not a departure; its nature is
 *   [LeaveNature.AUTOMATIC_REMOVAL], not additionally charged as a leave, and
 *   no double on one removal event. The pinned DepartureContractTest contract
 *   is untouched.
 *
 * Layering: everything here is pure Kotlin over caller-supplied inputs — no
 * Firestore, no clock, no GameSession, no standings. :services translates
 * documents into these inputs and records the charge; this file only decides
 * it. Pure functions, no I/O.
 */

/** The Koz charge recorded on a departure: none, or +1 / +2 to the career count. */
sealed interface KozCharge {
  data object None : KozCharge
  data object Koz1 : KozCharge
  data object Koz2 : KozCharge
}

/**
 * The voluntary/involuntary discriminator (A6.12, 2026-10-22; Q14b(1); the
 * plan's `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` §4 E3.5 / §5.2 "Departure
 * charges" and CANONICAL_RULES.md A6.12 note that [LeaveReason] carried no
 * voluntary/involuntary discriminator). The ruling this encodes changes NO
 * charge value and introduces no new KOZ value — [KozCharge] is unchanged and
 * every [LeaveMatch.decideLeave] output for every existing input is identical
 * (A6.12 "Charge values unchanged, and no new value is introduced"; Q14b(1)
 * "No charge value changes and no new value is introduced" — no new result
 * enum; A5.1 option (c) rejection reaffirmed). It only names what was already
 * implicit so S5/S7 + [accumulateDepartureCharge] can apply departure-charge
 * rules correctly without double-charging.
 *
 * **Departure = VOLUNTARY only (A6.12).** Exactly one nature is a departure:
 * [VOLUNTARY_LEAVE]. A non-voluntary disconnect or app close charges nothing
 * as a *leave* (Q14b(1)); an automatic removal is not a departure but keeps
 * its own charge (Q14b(1) / Q32 / Q33 / Q37 / A7.3 / A7.4); a reconnect
 * inside the takeover window / reclaimable return is never a departure.
 * Automatic removals keep their own charge and are NEVER additionally charged
 * as a leave, so one removal event is charged exactly once (A6.12; A7.3; A7.4;
 * docs/decisions/2026-10-27-s7-takeover-timeout-precedence.md — 7th takeover
 * owns the removal on collision with the 15th timeout; never double-charged).
 * A server/quota failure and a replay charges nothing on either path (T-15).
 *
 * Exhaustive `when` over this enum (and over [LeaveReason]) is required at
 * every consumer: a new entry cannot slip past without handling.
 */
enum class LeaveNature {
  /**
   * A voluntary leave — the only departure (A6.12; Q14b). Today
   * [LeaveReason.EXPLICIT_LEAVE] (S72 Explicit Leave Match). The S5 charge
   * applies when the match finishes and only if the player did not return
   * (Q14b; CANONICAL_RULES.md A6.6 / A6.12): `ROOM` 1 Koz, `RANKED`/`UNRANKED`
   * 2 Koz, via [LeaveMatch.decideLeave]. The recording is the S5/S6 settlement
   * path: [accumulateDepartureCharge] deliberately records nothing for `ROOM`,
   * where the forced KOZ is written by settlement instead. No leave penalty is
   * added for anything else.
   */
  VOLUNTARY_LEAVE,

  /**
   * A NON-VOLUNTARY disconnect or app close (A6.12; Q14b(1)): the human did
   * not choose to leave. Charges NOTHING as a *leave* — no leave penalty is
   * added. This does not cancel a separate consequence: a seat lost this way
   * can still become a PERMANENT disconnect replacement
   * ([DisconnectVotePhase.REPLACED]) carrying its own ratified charge
   * ([DisconnectVote.permanentCharge]; A7.4 / Q33 — `UNRANKED` 2 Koz, `ROOM`
   * none, `RANKED` has no vote). A reconnect inside the takeover window /
   * while the seat is reclaimable is [NOT_A_DEPARTURE], never this, and a
   * temporary borrowal is never a departure. Never counted as voluntary.
   */
  NON_VOLUNTARY_DISCONNECT,

  /**
   * An AUTOMATIC removal — the seat is taken by the system/table, not a
   * voluntary choice: the automatic **15-timeout removal**
   * ([LeaveReason.FIFTEEN_TIMEOUT]; Q14b(1) / Q37 / A8.3 — 2 Koz `RANKED` /
   * `UNRANKED`, 1 Koz `ROOM`), the **7th inactivity takeover**
   * ([seventhTakeoverCharge]; A7.3 / Q32 — 1 Koz `ROOM`, 2 Koz `RANKED` /
   * `UNRANKED`, fired immediately even with a ballot or WAIT open; NOT a
   * [LeaveReason], own table), a passed **Vote Kick**
   * ([LeaveReason.VOTE_KICK]; Q14d(1) — 2 Koz `RANKED` / `UNRANKED`, `ROOM`
   * not held), and the **permanent disconnect replacement**
   * ([DisconnectVote.permanentCharge]; A7.4 / Q33 — `UNRANKED` 2 Koz, `ROOM`
   * none, `RANKED` no vote; NOT a [LeaveReason], own table). Not a departure
   * (A6.12) but NOT uncharged: keeps its own charge; never additionally
   * charged as a leave; no double on one removal event (Q-S7-4; no second
   * charge on replay). A separate [NON_VOLUNTARY_DISCONNECT] leave penalty is
   * never added on top.
   */
  AUTOMATIC_REMOVAL,

  /**
   * No departure at all — not voluntary, not non-voluntary, not a removal:
   * the seat is reclaimable and the human returned ([LeaveReason.RETURNED_ALLOWED];
   * A6.12 "a reconnect inside the takeover window is never a departure";
   * A5.1 borrowed-seat discriminator "return when allowed = no penalty";
   * A7.3 reconnect while the table waits restores the seat; S74 disconnect
   * `HOLD`/`VOTE`/`WAIT` are borrowals). Charges nothing in any mode; the
   * automatic-removal bookkeeping already on record is untouched (e.g. S7's
   * own charge on a 7th takeover is its own event, not re-read here).
   */
  NOT_A_DEPARTURE,
}

/** Why a seat stopped being occupied by its human. */
enum class LeaveReason(
  /** A6.12 voluntary/involuntary discriminator — see [LeaveNature]. */
  val nature: LeaveNature,
) {
  /** The player chose Explicit Leave Match (S72). Voluntary. */
  EXPLICIT_LEAVE(LeaveNature.VOLUNTARY_LEAVE),
  /**
   * The automatic 15-timeout removal (S61's counter, S42's enforcement;
   * Q14b(1) / Q37 / A8.3). NOT a voluntary leave / not a departure; keeps
   * its own charge (2 Koz `RANKED`/`UNRANKED`, 1 Koz `ROOM`); not
   * additionally charged as a leave; no double.
   */
  FIFTEEN_TIMEOUT(LeaveNature.AUTOMATIC_REMOVAL),
  /**
   * A passed manual Vote Kick (S60 / RD18; Q14d(1)). NOT a voluntary leave /
   * not a departure; keeps its own 2-Koz charge in `RANKED` + `UNRANKED`
   * (not held in `ROOM`); not additionally charged as a leave; no double.
   */
  VOTE_KICK(LeaveNature.AUTOMATIC_REMOVAL),
  /**
   * The seat is reclaimable and the human returned — no departure at all
   * (A6.12; A5.1 borrowed seat; A7.3 / S74 reconnect). No charge.
   */
  RETURNED_ALLOWED(LeaveNature.NOT_A_DEPARTURE),
}

/**
 * A6.12: only a VOLUNTARY leave is a departure; a non-voluntary disconnect /
 * app close charges nothing as a leave; an automatic removal is not a
 * departure but keeps its own charge without an added leave penalty; no
 * double on one removal event; no new value is introduced. Exhaustive `when`.
 */
val LeaveNature.isVoluntaryDeparture: Boolean
  get() = when (this) {
    LeaveNature.VOLUNTARY_LEAVE -> true
    LeaveNature.NON_VOLUNTARY_DISCONNECT,
    LeaveNature.AUTOMATIC_REMOVAL,
    LeaveNature.NOT_A_DEPARTURE -> false
  }

/** The seat's removal is NOT a voluntary leave / not a departure (A6.12). */
val LeaveNature.isAutomaticRemoval: Boolean
  get() = when (this) {
    LeaveNature.AUTOMATIC_REMOVAL -> true
    LeaveNature.VOLUNTARY_LEAVE,
    LeaveNature.NON_VOLUNTARY_DISCONNECT,
    LeaveNature.NOT_A_DEPARTURE -> false
  }

/**
 * Charges nothing as a *leave* (A6.12): everything except a voluntary leave —
 * a non-voluntary disconnect / app close adds no leave penalty, an automatic
 * removal is not additionally charged as a leave (its own charge stands), and
 * a return is no departure. The event's own separate charge, if any, is
 * outside this predicate. Exhaustive `when`.
 */
val LeaveNature.chargesNothingAsLeave: Boolean
  get() = when (this) {
    LeaveNature.VOLUNTARY_LEAVE -> false
    LeaveNature.NON_VOLUNTARY_DISCONNECT,
    LeaveNature.AUTOMATIC_REMOVAL,
    LeaveNature.NOT_A_DEPARTURE -> true
  }

/** This reason's A6.12 voluntary/involuntary discriminator. */
val LeaveReason.isVoluntaryDeparture: Boolean get() = nature.isVoluntaryDeparture

/** This reason is an automatic removal, not a voluntary leave (A6.12). */
val LeaveReason.isAutomaticRemoval: Boolean get() = nature.isAutomaticRemoval

/**
 * Decides the Koz charge for a seat that left (or did not). The only inputs
 * are the match's authority mode and the reason — nothing else, so the answer
 * is deterministic and testable without a match doc.
 *
 * **Unchanged by the A6.12 discriminator.** [LeaveReason.nature]
 * ([LeaveNature]) classifies voluntary vs non-voluntary vs automatic removal;
 * it does NOT alter this table. Outputs are IDENTICAL for every existing
 * input and the four-row [LeaveReason] table stays intact
 * (DepartureContractTest pin: "The disconnect row is not a [LeaveReason]").
 * A non-voluntary disconnect / app close is NOT a [LeaveReason]: it is
 * classified by [LeaveNature.NON_VOLUNTARY_DISCONNECT] and charges nothing as
 * a *leave*; any separate permanent-replacement charge is
 * [DisconnectVote.permanentCharge], A7.4 / Q33, not added on top.
 * No new KOZ value; [KozCharge] unchanged; automatic removals keep their own
 * charge and are not additionally charged as a leave; no double on one
 * removal event; exhaustive `when` over [LeaveReason].
 */
object LeaveMatch {
  fun decideLeave(mode: MatchMode, reason: LeaveReason): KozCharge {
    return when (reason) {
      LeaveReason.RETURNED_ALLOWED -> KozCharge.None
      // Four-row contract pinned by DepartureContractTest: no fifth reason.
      // A6.12 / Q14b(1): a non-voluntary disconnect or app close is not a
      // departure, is NOT a LeaveReason, and charges nothing as a leave via
      // LeaveNature.NON_VOLUNTARY_DISCONNECT; its separate permanent-replacement
      // charge (A7.4 / Q33) is applied on its own path, never on top here.
      LeaveReason.VOTE_KICK -> KozCharge.Koz2
      LeaveReason.EXPLICIT_LEAVE -> when (mode) {
        MatchMode.RANKED, MatchMode.UNRANKED -> KozCharge.Koz2
        MatchMode.ROOM -> KozCharge.Koz1
      }
      // ROOM = 1 Koz (Q37): "O-03d is closed by A8.3 / Q37" — the doc's
      // "Pointer, 2026-10-23" on the O-03d cell; a positive value, not zero.
      LeaveReason.FIFTEEN_TIMEOUT -> when (mode) {
        MatchMode.RANKED, MatchMode.UNRANKED -> KozCharge.Koz2
        MatchMode.ROOM -> KozCharge.Koz1
      }
    }
  }
}

/**
 * S7 (A7.3 / Q32): the charge the 7th inactivity takeover records when it
 * removes the seat — **1 Koz in ROOM, 2 Koz in RANKED and UNRANKED** — fired
 * immediately, even with a ballot open or a WAIT running.
 *
 * A standalone table, deliberately NOT a [LeaveReason]: the takeover removal
 * is not a departure (A6.12 keeps only voluntary leaves departures) but its
 * nature is [LeaveNature.AUTOMATIC_REMOVAL] — not a voluntary leave, keeps
 * its own charge, never additionally charged as a leave, no double on one
 * removal event. It never passes through [LeaveMatch.decideLeave], keeping
 * that pinned contract (DepartureContractTest) untouched; it does not consume
 * a `NON_VOLUNTARY_DISCONNECT` leave penalty on top. The 7th takeover OWNS
 * the removal on collision with the 15th timeout — exactly one removal, one
 * charge; the 15-timeout removal+charge is suppressed; never double-charged
 * (docs/decisions/2026-10-27-s7-takeover-timeout-precedence.md, Q-S7-4;
 * A8.2/Q36 cancels an open ballot; no replay resurrection). The resolver
 * records the amount at the removal and the settlement path consumes it
 * later — the two halves are separate lanes.
 */
fun seventhTakeoverCharge(mode: MatchMode): KozCharge = when (mode) {
  MatchMode.ROOM -> KozCharge.Koz1
  MatchMode.RANKED, MatchMode.UNRANKED -> KozCharge.Koz2
}

/**
 * S7's discriminator (A6.12): the 7th inactivity takeover removal's nature —
 * [LeaveNature.AUTOMATIC_REMOVAL], NOT a voluntary leave and NOT a
 * [LeaveReason], NOT a departure, keeps its own charge
 * ([seventhTakeoverCharge]), never additionally charged as a leave, no
 * double on one removal event. Exposed so callers can `when`-match on
 * [LeaveNature] uniformly with [LeaveReason.nature]. No value change.
 */
val seventhTakeoverNature: LeaveNature = LeaveNature.AUTOMATIC_REMOVAL
