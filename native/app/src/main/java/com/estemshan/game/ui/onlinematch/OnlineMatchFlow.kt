package com.estemshan.game.ui.onlinematch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.estemshan.engine.DEFAULT_SEATS
import com.estemshan.engine.RoundCfg
import com.estemshan.engine.Suit
import com.estemshan.engine.TableState
import com.estemshan.engine.initNormalRound
import com.estemshan.engine.initTable
import com.estemshan.game.R
import com.estemshan.game.ui.bidding.BiddingScreen
import com.estemshan.game.ui.sound.LocalSfx
import com.estemshan.game.ui.standings.FinalStandingsScreen
import com.estemshan.game.ui.standings.buildStandings
import com.estemshan.game.ui.table.TableScreen
import com.estemshan.game.ui.theme.EstemshanTheme

/**
 * The online match graph: a PLAIN route, like QUICKMATCH_GRAPH. The matchId
 * lives on [ONLINE_MATCH]'s own route instead — the same split as
 * Routes.ROOM_PATH and its roomCode — because navigation-compose 2.7.7
 * declares `navArgument`s on destinations, not on `navigation()` builders.
 */
const val ONLINE_MATCH_GRAPH = "onlinematch"

/** The graph's single destination — one view model, one state machine. */
const val ONLINE_MATCH = "onlinematch/{matchId}"

/** The nav-arg key [ONLINE_MATCH] declares; the room hands the id over. */
const val MATCH_ID_KEY = "matchId"

/** The one way to address an online match: the graph route with [matchId] in it. */
fun onlineMatchRoute(matchId: String): String = "onlinematch/$matchId"

/**
 * The online match flow — one destination driven by [OnlineMatchViewModel]'s
 * state machine, rendering the EXISTING Bidding/Table/Standings screens
 * unchanged. Unlike the offline quick-match graph this needs no per-screen
 * destinations: there is one view model and one state, so a `when` over it is
 * the whole navigation, and no transition logic is duplicated across three
 * composables. The screens stay stateless — each receives its state and pure
 * callbacks that route straight back to the view model.
 *
 * The view model is scoped to the graph's back-stack entry, so the whole
 * flow's state (and its subscription) drops the moment the player backs out.
 */
fun NavGraphBuilder.onlineMatchGraph(nav: NavController, onLeft: () -> Unit) {
  navigation(startDestination = ONLINE_MATCH, route = ONLINE_MATCH_GRAPH) {
    composable(
      route = ONLINE_MATCH,
      arguments = listOf(navArgument(MATCH_ID_KEY) { type = NavType.StringType }),
    ) {
      // The graph's own back-stack entry scopes the view model: the whole
      // flow's state (and its subscription) drops when the player backs out.
      val parent = remember(nav) { nav.getBackStackEntry(ONLINE_MATCH_GRAPH) }
      val vm: OnlineMatchViewModel = viewModel(parent)
      val matchId = it.arguments?.getString(MATCH_ID_KEY).orEmpty()
      // Seeding from the argument (not a callback) makes the view model the
      // single owner of "which match am I in"; a recomposition is a no-op.
      LaunchedEffect(matchId) { if (matchId.isNotEmpty()) vm.start(matchId) }
      OnlineMatchScreen(vm, onLeft)
    }
  }
}

/**
 * The whole online match, as a state-driven `when`. Leaving on
 * [MatchUiState.NotInMatch] is an effect, not a composition side effect.
 */
@Composable
fun OnlineMatchScreen(vm: OnlineMatchViewModel, onLeft: () -> Unit) {
  val state by vm.state.collectAsStateWithLifecycle()
  val reconnecting by vm.reconnecting.collectAsStateWithLifecycle()
  val opponentAway by vm.opponentAway.collectAsStateWithLifecycle()
  // S73 (RD19): the seats the configured bot is borrowing, straight off the
  // match document. The chip marks them for every seat; the banner below is
  // for the one player whose own seat is among them.
  val borrowedSeats by vm.borrowedSeats.collectAsStateWithLifecycle()
  val decisions by vm.decisions.collectAsStateWithLifecycle()
  val showVoteKickOpen = remember { mutableStateOf(false) }
  val showLeaveConfirm = remember { mutableStateOf(false) }
  val ourSeat = (state as? MatchUiState.Bidding)?.userSeat
    ?: (state as? MatchUiState.Table)?.userSeat
  val ourSeatIsBorrowed = ourSeat != null && ourSeat in borrowedSeats
  // S27: card snap per play, tick per bid submit.
  val sfx = LocalSfx.current

  LaunchedEffect(state) {
    if (state is MatchUiState.NotInMatch) onLeft()
  }
  // S27: a scored round landed — the round-score chime, once per round.
  LaunchedEffect(state) {
    if (state is MatchUiState.RoundStandings) sfx.roundScored()
  }

  Box(Modifier.fillMaxSize()) {
    when (val s = state) {
      is MatchUiState.Bidding -> EstemshanTheme {
        // userSeat is always OUR seat: the screens gate their controls on
        // turn == userSeat, so passing the acting seat would let this device
        // submit for an opponent.
        BiddingScreen(
          state = s.state,
          userSeat = s.userSeat,
          rejection = s.rejection,
          forbidden = s.forbidden,
          floor = s.floor,
          onIntent = { intent -> sfx.bidSubmitted(); vm.submitBidding(intent) },
          borrowedSeats = borrowedSeats,
        )
      }
      is MatchUiState.Table -> EstemshanTheme {
        // The played seat is decided by the services layer from the signed-in
        // user, so the screen's seat argument is not forwarded.
        TableScreen(
          state = s.state,
          userSeat = s.userSeat,
          rejection = s.rejection,
          onPlay = { _, card -> sfx.cardPlaced(); vm.playCard(card) },
          onResolve = vm::resolve,
          borrowedSeats = borrowedSeats,
        )
      }
      is MatchUiState.RoundStandings -> EstemshanTheme { OnlineRoundStandings(s) }
      is MatchUiState.MatchComplete -> EstemshanTheme { OnlineMatchComplete(s, onLeft) }
      // S18: every entry into this graph is (re)joining a live remote match
      // document, so the pre-snapshot gap reads as reconnecting rather than a
      // first-time connect — and the fail-open overlay must cover that
      // cold-start window instead of dropping the player back to the lobby.
      MatchUiState.Connecting ->
        OnlineMatchOverlay(
          label = stringResource(R.string.online_reconnecting),
          body = stringResource(R.string.online_reconnecting_body),
        )
      MatchUiState.NotInMatch -> OnlineMatchOverlay(
        label = stringResource(R.string.online_not_in_match),
      )
      is MatchUiState.Failed -> OnlineMatchFailed(s, onLeft)
    }
    // S19/S73: a passive, non-blocking hint. It marks the top of the table and
    // covers nothing — the controls stay live, and the overlay below still
    // draws over it when the listener is retrying. One slot, and a borrowed OWN
    // seat outranks "opponent appears away": that message is about this player,
    // and the away signal they need is the bot's, not a guess about a rival.
    if (ourSeatIsBorrowed) {
      SeatBorrowedHint(
        Modifier
          .align(Alignment.TopCenter)
          .padding(top = 16.dp),
      )
    } else if (opponentAway) {
      OpponentAwayHint(
        Modifier
          .align(Alignment.TopCenter)
          .padding(top = 16.dp),
      )
    }
    // Fail-open: the overlay never replaces the screen under it, only marks
    // it — the local game is still playable from the last good document.
    if (reconnecting) {
      OnlineMatchOverlay(
        label = stringResource(R.string.online_reconnecting),
        body = stringResource(R.string.online_reconnecting_body),
      )
    }
    // S60/S74/S7: non-blocking decision UI. It never replaces the game screen.
    DecisionMarkers(
      decisions,
      Modifier
        .align(Alignment.TopCenter)
        .padding(top = 64.dp),
    )
    DecisionCards(
      decisions = decisions,
      onVoteKick = vm::castVoteKick,
      onDisconnect = vm::castDisconnectVote,
      modifier = Modifier
        .align(Alignment.TopCenter)
        .padding(top = 112.dp),
    )
    if (ourSeat != null && state !is MatchUiState.MatchComplete && state !is MatchUiState.NotInMatch) {
      Row(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(onClick = { showVoteKickOpen.value = true }) {
          Text(stringResource(R.string.online_vote_kick_open))
        }
        OutlinedButton(onClick = { showLeaveConfirm.value = true }) {
          Text(stringResource(R.string.online_leave_match))
        }
      }
    }
    if (showVoteKickOpen.value) {
      VoteKickOpenDialog(
        onDismiss = { showVoteKickOpen.value = false },
        onOpen = { target, reason ->
          showVoteKickOpen.value = false
          vm.openVoteKick(target, reason)
        },
      )
    }
    if (showLeaveConfirm.value) {
      LeaveMatchDialog(
        onDismiss = { showLeaveConfirm.value = false },
        onConfirm = {
          showLeaveConfirm.value = false
          vm.leaveMatch()
        },
      )
    }
  }
}

/** A scored round, while the document advances to the next one. */
@Composable
private fun OnlineRoundStandings(state: MatchUiState.RoundStandings) {
  Column(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f)) { FinalStandingsScreen(state.standings) }
    Text(
      stringResource(R.string.online_round_opening),
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      style = MaterialTheme.typography.bodyMedium,
    )
  }
}

/** The terminal standings, with the one way out. */
@Composable
private fun OnlineMatchComplete(state: MatchUiState.MatchComplete, onLeft: () -> Unit) {
  Column(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f)) {
      // The ranked reveal rides the state when the settlement callable
      // answered with the caller's own movement (RD13); a null ranked keeps
      // the plain standings rendering byte-identically to before.
      FinalStandingsScreen(state.standings, ranked = state.ranked)
    }
    Button(
      onClick = onLeft,
      modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
      Text(stringResource(R.string.online_leave_match))
    }
  }
}

/**
 * The fail-open / fail-closed overlay. Full-bleed gold-on-dark, so it reads
 * as the match paused rather than an error page.
 */
@Composable
private fun OnlineMatchOverlay(label: String, body: String? = null) {
  Column(
    modifier = Modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(label, style = MaterialTheme.typography.headlineMedium)
    if (body != null) {
      Text(body, style = MaterialTheme.typography.bodyMedium)
    }
  }
}

/**
 * S19's passive staleness hint — small, gold-on-dark and NON-BLOCKING: it
 * marks the top of the table and never covers it, and the controls stay live
 * the whole time. The wording is "appears away" and nothing stronger — the
 * frozen rules make true presence impossible (players/{uid} is
 * owner-read-only, `list: if false`), so this reports only what this client
 * observed: the match document did not move while it was an opponent's turn.
 */
@Composable
private fun OpponentAwayHint(modifier: Modifier = Modifier) {
  EstemshanTheme {
    Surface(
      modifier = modifier,
      color = MaterialTheme.colorScheme.surface,
      shape = MaterialTheme.shapes.small,
    ) {
      Text(
        stringResource(R.string.online_opponent_away),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelMedium,
      )
    }
  }
}

/**
 * S73 (RD19)'s persistent banner — same non-blocking treatment as
 * [OpponentAwayHint]: gold on dark, marks the top of the table, covers
 * nothing, and says nothing stronger than what the document proves (the bot
 * holds the seat NOW). It never claims the player was inactive for a stated
 * duration and it is not an accusation — inactivity is not network loss, and
 * no error colour is used anywhere in this flow. The seat comes back by
 * itself, so the copy says when it returns rather than offering a button:
 * there is no "I'm back" screen in this story.
 */
@Composable
private fun SeatBorrowedHint(modifier: Modifier = Modifier) {
  EstemshanTheme {
    Surface(
      modifier = modifier,
      color = MaterialTheme.colorScheme.surface,
      shape = MaterialTheme.shapes.small,
    ) {
      Text(
        stringResource(R.string.online_seat_borrowed),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }
}

@Composable
private fun OnlineMatchFailed(state: MatchUiState.Failed, onLeft: () -> Unit) {
  Column(
    modifier = Modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
      stringResource(R.string.online_failed_title),
      style = MaterialTheme.typography.headlineMedium,
    )
    if (state.message.isNotEmpty()) {
      Text(
        state.message,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 8.dp),
      )
    }
    Button(
      onClick = onLeft,
      modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    ) {
      Text(stringResource(R.string.online_leave_match))
    }
  }
}

// ── Previews: one per state, per the screen conventions ───────────────

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchGapOverlayPreview() {
  // The cold-start gap: MatchUiState.Connecting now renders the reconnecting
  // treatment, the same two strings the warm overlay over a live table uses.
  EstemshanTheme {
    OnlineMatchOverlay(
      stringResource(R.string.online_reconnecting),
      stringResource(R.string.online_reconnecting_body),
    )
  }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchReconnectingPreview() {
  EstemshanTheme {
    OnlineMatchOverlay(
      stringResource(R.string.online_reconnecting),
      stringResource(R.string.online_reconnecting_body),
    )
  }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchFailedPreview() {
  EstemshanTheme {
    OnlineMatchFailed(MatchUiState.Failed("Firestore is not initialized.")) {}
  }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchBiddingPreview() {
  val state = MatchUiState.Bidding(
    state = initNormalRound(round = 1, dealer = "p1", seats = DEFAULT_SEATS),
    userSeat = "p1",
    rejection = null,
    forbidden = null,
    floor = null,
  )
  EstemshanTheme {
    BiddingScreen(
      state = state.state,
      userSeat = state.userSeat,
      rejection = state.rejection,
      forbidden = state.forbidden,
      floor = state.floor,
      onIntent = {},
    )
  }
}

/** The table fixture the online previews share — our seat mid-trick. */
private fun previewTable(): TableState = initTable(
  RoundCfg(
    round = 1,
    trump = Suit.HEARTS,
    callerId = "p2",
    withPlayers = emptyList(),
    estimates = mapOf("p2" to 7),
    dashCallers = emptyList(),
    leaderId = "p2",
    riskId = "p1",
    hands = mapOf("p1" to emptyList()),
  ),
)

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchTablePreview() {
  val state = MatchUiState.Table(previewTable(), "p1", "Follow HEARTS")
  EstemshanTheme {
    TableScreen(
      state = state.state,
      userSeat = state.userSeat,
      rejection = state.rejection,
      onPlay = { _, _ -> },
      onResolve = {},
    )
  }
}

// ── S19: the staleness hint's two states, against the same table ───────

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchTableOpponentAwayPreview() {
  // An opponent's turn has gone stale: the hint marks the top of the screen,
  // covers nothing, and the controls below stay live.
  EstemshanTheme {
    Box(Modifier.fillMaxSize()) {
      TableScreen(
        state = previewTable(),
        userSeat = "p1",
        rejection = null,
        onPlay = { _, _ -> },
        onResolve = {},
      )
      OpponentAwayHint(
        Modifier
          .align(Alignment.TopCenter)
          .padding(top = 16.dp),
      )
    }
  }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchTableOpponentActivePreview() {
  // The same table with the hint absent — the state every fresh document
  // renders, and the contrast "appears away" has to read against.
  EstemshanTheme {
    Box(Modifier.fillMaxSize()) {
      TableScreen(
        state = previewTable(),
        userSeat = "p1",
        rejection = null,
        onPlay = { _, _ -> },
        onResolve = {},
      )
    }
  }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchRoundStandingsPreview() {
  val state = MatchUiState.RoundStandings(
    standings = buildStandings(
      mapOf("p1" to 42, "p2" to 31, "p3" to 28, "p4" to 35),
      lastDeltas = mapOf("p1" to 14, "p2" to -3, "p3" to 4, "p4" to 11),
    ),
    round = 1,
    isLastRound = false,
  )
  EstemshanTheme { OnlineRoundStandings(state) }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun OnlineMatchCompletePreview() {
  val state = MatchUiState.MatchComplete(
    buildStandings(mapOf("p1" to 120, "p2" to 98, "p3" to 134, "p4" to 77)),
  )
  EstemshanTheme { OnlineMatchComplete(state) {} }
}
