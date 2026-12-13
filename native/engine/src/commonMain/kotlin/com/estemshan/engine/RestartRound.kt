package com.estemshan.engine

/**
 * Restart Round vote — a whole-table vote to restart the CURRENT round from
 * the Dash Call step, at the owner's ruling (2026-12-12; record:
 * docs/decisions/2026-12-12-restart-round-vote.md): any seated human
 * at any point in the round may open it, once per player per round (the
 * allowance returns next round; a request is consumed at open whatever the
 * outcome); the window is 15 seconds; passage needs UNANIMOUS agreement of
 * every eligible human (bots never vote — bot-held seats hold no slot and
 * shrink the denominator, exactly the Vote Kick D7 reading); the initiator's
 * ballot is YES from the open; no reason is required; no Koz charge attaches
 * to opening, failing, or passing; only one vote of any kind may be open at
 * a time (enforced by :services, which also owns the once-per-round record
 * and the restart execution). Expiry with no unanimity cancels the restart
 * ("expired = no", mirroring the disconnect ballot's ruled default).
 *
 * Pure Kotlin over caller-supplied inputs — no Firestore, no clock, no
 * GameSession. The 15-second window itself is the caller's timer (the
 * stored deadline), never this file's. The electorate is FROZEN at open
 * (the ballot's slot keys): unanimity means every frozen slot is YES — a
 * voter who goes bot-held mid-vote keeps their slot, a YES they already
 * cast stands, and an uncast slot blocks passage until expiry. (Deliberately
 * unlike Vote Kick's recompute-per-resolve: restart passage must never be
 * manufactured by a departure.)
 *
 * Settled execution lives in :services (reset of the round's document
 * fields + re-deal of the same round number); this file only decides.
 */
object RestartRound {

  /** Owner ruling 2026-12-12: the ballot window, in seconds. */
  const val voteWindowSec: Int = 15
}

/** One voter's choice. YES/NO once, immutable (the Vote Kick rule). */
enum class RestartChoice { YES, NO }

/** Vote lifecycle: OPEN → PASSED / FAILED_NO / FAILED_TIMEOUT. Terminal stays terminal. */
enum class RestartStatus { OPEN, PASSED, FAILED_NO, FAILED_TIMEOUT }

/**
 * One restart ballot. [votes] carries one slot per eligible human at open;
 * the initiator's slot starts YES (owner ruling: the initiator's YES is
 * counted automatically at opening). Ballots of seats that cease to be
 * eligible mid-vote are ignored by resolution, never re-derived into
 * existence.
 */
data class RestartVote(
  val initiatorSeat: String,
  val votes: Map<String, RestartChoice?>,
  val status: RestartStatus,
  val roundOpened: Int,
)

/**
 * Eligible voters: seated humans only — bot-held seats (Vote Kick removals,
 * timeout removals, left seats, takeover removals) hold no slot and count
 * toward no denominator. Inactivity-borrowed seats keep their slot: the
 * seat is still its owner's (the Vote Kick D7 reading, kept deliberately).
 */
fun eligibleRestartVoters(
  seats: Set<String>,
  botSeats: Set<String>,
): Set<String> = seats - botSeats

/**
 * Opens a restart vote. The initiator's YES is cast by construction
 * (owner ruling 2026-12-12); everyone else starts unanswered. The caller
 * (:services) owns every gate — eligibility, once-per-round, concurrency —
 * this constructor only shapes the ballot and refuses a non-eligible
 * initiator outright.
 */
fun openRestartVote(
  initiatorSeat: String,
  eligible: Set<String>,
  roundOpened: Int,
): RestartVote {
  require(initiatorSeat in eligible) { "openRestartVote: initiator '$initiatorSeat' is not an eligible voter." }
  return RestartVote(
    initiatorSeat = initiatorSeat,
    votes = eligible.associateWith { if (it == initiatorSeat) RestartChoice.YES else null },
    status = RestartStatus.OPEN,
    roundOpened = roundOpened,
  )
}

/**
 * Casts one immutable ballot. Returns null on any violation (vote not open,
 * seat holds no frozen slot, seat already voted) — the caller maps null to
 * its denial.
 */
fun castRestartVote(
  vote: RestartVote,
  seat: String,
  choice: RestartChoice,
): RestartVote? {
  if (vote.status != RestartStatus.OPEN) return null
  if (seat !in vote.votes) return null
  if (vote.votes[seat] != null) return null
  return vote.copy(votes = vote.votes + (seat to choice))
}

/**
 * Resolves an OPEN vote against its FROZEN electorate (the ballot's slot
 * keys, captured at open):
 * - every frozen ballot YES (and at least one slot exists) → PASSED;
 * - any frozen ballot NO → FAILED_NO (unanimity is unreachable);
 * - an empty electorate, or the match completed unresolved →
 *   FAILED_TIMEOUT ("expired = no").
 * Terminal votes stay terminal (re-resolution is identity).
 */
fun resolveRestartVote(
  vote: RestartVote,
  matchComplete: Boolean,
): RestartStatus {
  if (vote.status != RestartStatus.OPEN) return vote.status
  if (vote.votes.isEmpty()) return RestartStatus.FAILED_TIMEOUT
  val ballots = vote.votes.values
  return when {
    ballots.all { it == RestartChoice.YES } -> RestartStatus.PASSED
    ballots.any { it == RestartChoice.NO } -> RestartStatus.FAILED_NO
    matchComplete -> RestartStatus.FAILED_TIMEOUT
    else -> RestartStatus.OPEN
  }
}

/**
 * Once-per-player-per-round allowance (owner ruling 2026-12-12): the record
 * is written at OPEN and consumed whatever the outcome — a failed or
 * expired vote does not refund the round's request, and leaving/rejoining
 * the match does not refund it either (the record lives on the match
 * document, keyed by seat). The allowance returns next round.
 */
fun canRequestRestart(
  requestedRounds: Map<String, Int>,
  seatId: String,
  currentRound: Int,
): Boolean = requestedRounds[seatId] != currentRound
