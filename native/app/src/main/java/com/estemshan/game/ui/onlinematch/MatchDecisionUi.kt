package com.estemshan.game.ui.onlinematch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.estemshan.engine.DisconnectVoteChoice
import com.estemshan.engine.DisconnectVotePhase
import com.estemshan.engine.DisconnectVoteState
import com.estemshan.engine.ManualPausePhase
import com.estemshan.engine.ManualPauseState
import com.estemshan.engine.MatchMode
import com.estemshan.game.R
import com.estemshan.game.ui.theme.EstemshanTheme
import com.estemshan.services.model.MatchDoc
import com.estemshan.services.model.VoteKickDoc

/**
 * What an active match can show about the three decision mechanisms that live
 * OUTSIDE the trick/bidding state: Vote Kick (S60/RD18), disconnect vote
 * (S74/DEC-DISC-01) and the 7th-takeover removal (S7/A7.3).
 *
 * This is a pure projection. Every value comes from the match document or the
 * services read port; no rule value, eligibility or charge is re-derived here.
 * RANKED is not in V1 (`docs/decisions/2026-11-13-ranked-deferred-from-v1.md`),
 * but the projection stays mode-agnostic — the services decide availability.
 */
data class VoteKickUi(
  val targetSeat: String,
  val reason: String,
  val status: String,
  val yesCount: Int,
  val noCount: Int,
  val eligibleSeats: Set<String>,
  val votedSeats: Set<String>,
  val ourSeat: String?,
) {
  val isOpen: Boolean get() = status == VoteKickDoc.STATUS_OPEN
  val alreadyVoted: Boolean get() = ourSeat != null && ourSeat in votedSeats
  val canVote: Boolean get() = isOpen && ourSeat != null && ourSeat in eligibleSeats && !alreadyVoted
}

/** A public vote marker plus the client-side countdown derived from its deadline. */
data class DisconnectVoteUi(
  val heldSeat: String,
  val phase: DisconnectVotePhase,
  val answeredCount: Int,
  val deadlineMillis: Long?,
  val remainingMillis: Long?,
  val ourSeat: String?,
  val ourSeatIsHeld: Boolean,
  val weCanVote: Boolean,
  /** Close of a ballot reopened during the pause ("continue with bot"), when running. */
  val revoteDeadlineMillis: Long? = null,
) {
  val isBallotOpen: Boolean
    get() = (phase == DisconnectVotePhase.VOTE ||
      (phase == DisconnectVotePhase.WAIT && revoteDeadlineMillis != null)) && weCanVote
  val isWaiting: Boolean get() = phase == DisconnectVotePhase.WAIT
  val isTerminal: Boolean get() = phase == DisconnectVotePhase.REPLACED || phase == DisconnectVotePhase.CANCELLED
}

/** The Manual Pause vote's public marker plus its derived countdown. */
data class ManualPauseUi(
  val phase: ManualPausePhase,
  val answeredCount: Int,
  val deadlineMillis: Long,
  val revoteDeadlineMillis: Long? = null,
  val remainingMillis: Long?,
  val weCanVote: Boolean,
) {
  val ballotDeadlineMillis: Long?
    get() = if (phase == ManualPausePhase.VOTE) deadlineMillis else revoteDeadlineMillis
  val isBallotOpen: Boolean get() = ballotDeadlineMillis != null
  val canVote: Boolean get() = isBallotOpen && weCanVote
  val isWaiting: Boolean get() = phase == ManualPausePhase.WAIT
}

data class MatchDecisionUi(
  val voteKick: VoteKickUi? = null,
  val disconnectVote: DisconnectVoteUi? = null,
  val manualPause: ManualPauseUi? = null,
  /** The gear "Pause" row's lit/dimmed state: eligible here, and no manual ballot open (a WAIT without a reopened ballot can be reopened). */
  val canOpenManualPause: Boolean = false,
  val ourSeatRemovedByTakeover: Boolean = false,
  val ourSeatPermanentlyReplaced: Boolean = false,
)

/** Build the projection from the current document and the live Vote Kick read. */
fun buildMatchDecisionUi(
  doc: MatchDoc?,
  voteKickDoc: VoteKickDoc?,
  ourSeat: String?,
  nowMillis: Long,
): MatchDecisionUi {
  if (doc == null) return MatchDecisionUi()
  val seat = ourSeat
  val vote = voteKickDoc?.let { v ->
    VoteKickUi(
      targetSeat = v.targetSeat,
      reason = v.reason,
      status = v.status,
      yesCount = v.yesCount(),
      noCount = v.noCount(),
      eligibleSeats = v.votes.keys,
      votedSeats = v.votedSeats(),
      ourSeat = seat,
    )
  }
  val marker = doc.disconnectVote.values.firstOrNull { it.phase == DisconnectVotePhase.VOTE }
    ?: doc.disconnectVote.values.firstOrNull { it.phase == DisconnectVotePhase.WAIT }
  val disconnect = marker?.let { v: DisconnectVoteState ->
    val remaining = v.deadlineMillis?.minus(nowMillis)?.coerceAtLeast(0)
    DisconnectVoteUi(
      heldSeat = v.seatId,
      phase = v.phase,
      answeredCount = v.answeredCount,
      deadlineMillis = v.deadlineMillis,
      remainingMillis = remaining,
      ourSeat = seat,
      ourSeatIsHeld = seat == v.seatId,
      weCanVote = seat != null && seat != v.seatId &&
        seat in doc.seats.keys && seat !in doc.botControlledSeats() &&
        seat !in doc.disconnectHeldSeats(),
      revoteDeadlineMillis = v.revoteDeadlineMillis,
    )
  }
  // The Manual Pause electorate, client-approximated (the server re-derives
  // it): ROOM / UNRANKED only, seated, not bot-controlled, not disconnect-held.
  val manualEligible = seat != null && doc.mode != MatchMode.RANKED &&
    seat in doc.seats.keys && seat !in doc.botControlledSeats() &&
    seat !in doc.disconnectHeldSeats()
  val manual = doc.manualPause?.let { state: ManualPauseState ->
    val effectiveEnd = maxOf(state.deadlineMillis, state.revoteDeadlineMillis ?: state.deadlineMillis)
    ManualPauseUi(
      phase = state.phase,
      answeredCount = state.answeredCount,
      deadlineMillis = state.deadlineMillis,
      revoteDeadlineMillis = state.revoteDeadlineMillis,
      remainingMillis = (effectiveEnd - nowMillis).coerceAtLeast(0),
      weCanVote = manualEligible,
    )
  }
  val canOpenManual = manualEligible &&
    (manual == null || (manual.phase == ManualPausePhase.WAIT && manual.revoteDeadlineMillis == null))
  val ourUid = seat?.let { doc.seats[it] }
  return MatchDecisionUi(
    voteKick = vote,
    disconnectVote = disconnect,
    manualPause = manual,
    canOpenManualPause = canOpenManual,
    ourSeatRemovedByTakeover = ourUid != null && ourUid in doc.takeoverRemovedUids,
    ourSeatPermanentlyReplaced = ourUid != null && ourUid in doc.disconnectReplacedUids,
  )
}

/**
 * Non-blocking markers, shown above the game surface. They never replace the
 * screen underneath: the match keeps being playable while a vote is open.
 */
@Composable
fun DecisionMarkers(decisions: MatchDecisionUi, modifier: Modifier = Modifier) {
  val texts = buildList {
    if (decisions.ourSeatRemovedByTakeover) {
      add(stringResource(R.string.online_takeover_removed))
    } else if (decisions.ourSeatPermanentlyReplaced) {
      add(stringResource(R.string.online_takeover_removed))
    }
    decisions.disconnectVote?.takeIf { it.isWaiting }?.remainingMillis?.let { ms ->
      add(stringResource(R.string.online_disconnect_waiting, (ms / 1000L).coerceAtLeast(0) + 1))
    }
    decisions.manualPause?.takeIf { it.isWaiting }?.remainingMillis?.let { ms ->
      add(stringResource(R.string.online_disconnect_waiting, (ms / 1000L).coerceAtLeast(0) + 1))
    }
    decisions.voteKick?.takeIf { it.isOpen }?.let { vk ->
      add(stringResource(R.string.online_vote_kick_target, vk.targetSeat))
    }
  }
  if (texts.isEmpty()) return
  EstemshanTheme {
    Surface(
      modifier = modifier,
      color = MaterialTheme.colorScheme.surface,
      shape = MaterialTheme.shapes.small,
    ) {
      Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        texts.forEach {
          Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        }
      }
    }
  }
}

/** The cast cards: only the state the services already decided is rendered. */
@Composable
fun DecisionCards(
  decisions: MatchDecisionUi,
  onVoteKick: (String) -> Unit,
  onDisconnect: (DisconnectVoteChoice) -> Unit,
  modifier: Modifier = Modifier,
) {
  val vk = decisions.voteKick
  val dv = decisions.disconnectVote
  if (vk == null && dv?.isBallotOpen != true) return
  EstemshanTheme {
    Surface(
      modifier = modifier,
      color = MaterialTheme.colorScheme.surface,
      shape = MaterialTheme.shapes.small,
    ) {
      Column(Modifier.fillMaxWidth().padding(12.dp)) {
        if (vk != null) {
          Text(stringResource(R.string.online_vote_kick_title), style = MaterialTheme.typography.titleSmall)
          Text(
            stringResource(R.string.online_vote_kick_tally, vk.yesCount, vk.noCount, vk.eligibleSeats.size),
            style = MaterialTheme.typography.bodySmall,
          )
          if (vk.alreadyVoted) {
            Text(stringResource(R.string.online_vote_kick_already_voted), style = MaterialTheme.typography.bodySmall)
          } else if (vk.canVote) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(onClick = { onVoteKick(VoteKickDoc.VOTE_YES) }) {
                Text(stringResource(R.string.online_vote_kick_yes))
              }
              OutlinedButton(onClick = { onVoteKick(VoteKickDoc.VOTE_NO) }) {
                Text(stringResource(R.string.online_vote_kick_no))
              }
            }
          }
        }
        if (dv?.isBallotOpen == true) {
          Text(stringResource(R.string.online_disconnect_prompt), style = MaterialTheme.typography.bodyMedium)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onDisconnect(DisconnectVoteChoice.CONTINUE) }) {
              Text(stringResource(R.string.online_disconnect_continue))
            }
            OutlinedButton(onClick = { onDisconnect(DisconnectVoteChoice.WAIT) }) {
              Text(stringResource(R.string.online_disconnect_wait))
            }
          }
        }
      }
    }
  }
}

@Composable
fun VoteKickOpenDialog(
  onDismiss: () -> Unit,
  onOpen: (String, String) -> Unit,
) {
  var target = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
  var reason = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.online_vote_kick_open)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(value = target.value, onValueChange = { target.value = it }, label = { Text("P1 / P2 / P3 / P4") })
        TextField(
          value = reason.value,
          onValueChange = { reason.value = it },
          label = { Text(stringResource(R.string.online_vote_kick_reason)) },
        )
      }
    },
    confirmButton = {
      TextButton(onClick = { if (target.value.isNotBlank()) onOpen(target.value.trim(), reason.value.trim()) }) {
        Text(stringResource(R.string.online_vote_kick_confirm))
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.online_leave_cancel)) } },
  )
}

@Composable
fun LeaveMatchDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.online_leave_confirm_title)) },
    text = { Text(stringResource(R.string.online_leave_confirm_body)) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.online_leave_confirm)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.online_leave_cancel)) } },
  )
}
