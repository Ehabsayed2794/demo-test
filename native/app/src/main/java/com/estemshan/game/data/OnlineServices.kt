package com.estemshan.game.data

import com.estemshan.engine.GameSession
import com.estemshan.services.CoroutineMatchScheduler
import com.estemshan.services.CallableDecisionTimeout
import com.estemshan.services.CallableDisconnectVote
import com.estemshan.services.DisconnectVotePort
import com.estemshan.services.CallableMatchmaking
import com.estemshan.services.CallableRankDownJoin
import com.estemshan.services.CallableSeatReclaim
import com.estemshan.services.CallableSettlement
import com.estemshan.services.DecisionTimeoutPort
import com.estemshan.services.FirebaseMatchmakingTransport
import com.estemshan.services.Heartbeat
import com.estemshan.services.MatchAdapter
import com.estemshan.services.MatchListenerFactory
import com.estemshan.services.MatchScheduler
import com.estemshan.services.MatchService
import com.estemshan.services.MatchmakingPort
import com.estemshan.services.PlayerHeartbeat
import com.estemshan.services.PlayerPort
import com.estemshan.services.RankDownJoinPort
import com.estemshan.services.PlayerService
import com.estemshan.services.RoomPort
import com.estemshan.services.RoomService
import com.estemshan.services.SeatReclaimPort
import com.estemshan.services.SettlementCutover
import com.estemshan.services.SettlementPort
import com.estemshan.services.WorkerSettlement
import com.estemshan.services.VoteKickReadPort
import com.estemshan.services.VoteKickReadService
import com.estemshan.services.RestartVoteService
import com.estemshan.services.VoteKickService
import com.estemshan.services.session.AuthPort
import com.estemshan.services.session.GameSessionBridge
import com.estemshan.services.session.GameSessionPort
import com.estemshan.services.session.MatchStore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.tasks.await

/**
 * The online stack's wiring point: the process-scoped pieces a screen builds
 * its MatchService/RoomService/MatchAdapter from. Only the two that have a
 * consumer today are here — the service factories arrive with the screens
 * that use them, so nothing here is dead code in the meantime.
 *
 * [scheduler] is [CoroutineMatchScheduler], not [MatchScheduler.Immediate]:
 * Immediate is the *test* default by design, and shipping it would make every
 * reconnect fire instantly instead of backing off. CoroutineMatchScheduler
 * only honors the delay MatchAdapter computes, so the backoff policy stays in
 * exactly one place.
 *
 * CONSTRAINT — [auth] must stay `by lazy`. It builds an [AuthRepository] over
 * a FirebaseAuthBackend, whose constructor default reads [FirebaseModule.auth]
 * — a computed getter over the Firebase singleton that MainActivity
 * initializes from an Android Context. If [auth] were eager, merely
 * referencing [OnlineServices] (say, `OnlineServices.scheduler`) in a JVM unit
 * test would touch Firebase before any Context exists and throw. The
 * scheduler carries no such hazard, so it initializes eagerly: it only builds
 * a coroutine scope.
 */
object OnlineServices {

  /** Outlives any one screen, so a pending reconnect survives navigation. */
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  /** The deferred scheduler — [MatchScheduler.Immediate] is the *test* default
   *  by design; production wires this one to get the real exponential backoff
   *  rather than an instant reconnect. */
  val scheduler: MatchScheduler = CoroutineMatchScheduler(scope)

  /** The services layer's auth seam over the app's repository. Lazy: reading
   *  it constructs a FirebaseAuthBackend, which must not happen until the app
   *  has initialized Firebase. */
  val auth: AuthPort by lazy { AuthPortAdapter(AuthRepository(FirebaseAuthBackend())) }

  /**
   * The player-profile seam — players/{uid}.currentMatchId, the reconnect
   * entry point S17's OnlineMatchViewModel reads on a cold start. Lazy for
   * the same reason as [auth]: it reads [FirebaseModule.db].
   */
  /**
   * The write reaches Firestore through an injected function rather than a
   * bare FirebaseFirestore because that function IS the hermetic boundary —
   * "the profile write cannot clobber anything" is the heartbeat's contract,
   * and a JVM test asserts it against the payload it receives.
   */
  val players: PlayerPort by lazy {
    val db = FirebaseModule.db
    PlayerService(
      profileRef = { db.collection("players").document(it) },
      mergeOwnProfile = { uid, fields ->
        db.collection("players").document(uid).set(fields, SetOptions.merge()).await()
      },
    )
  }

  /**
   * S19's lastSeenAt cadence — the one activity signal the frozen rules let a
   * player emit, on their OWN doc and nowhere else. Lazy for the same reason
   * as [auth]: [PlayerHeartbeat] closes over [players], which reads
   * [FirebaseModule.db].
   */
  val heartbeat: Heartbeat by lazy { PlayerHeartbeat(players) }

  /**
   * S61's timeout resolver seam — the `resolveDecisionTimeout` callable. Lazy
   * for the same reason as [auth]: it reads [FirebaseModule.functions], a
   * computed getter over the Firebase singleton MainActivity initializes.
   */
  val timeouts: DecisionTimeoutPort by lazy {
    CallableDecisionTimeout(FirebaseModule.functions)
  }

  /**
   * S73 (RD19) — the seat-reclaim seam, the `reclaimInactiveSeat` callable.
   * It is the only door from this process back into a borrowed seat: the
   * takeover marker is admin-written and named by no client validator, so the
   * frozen rules deny a direct write, and the poll below can only ask the
   * server. Lazy for the same reason as [timeouts]: it reads
   * [FirebaseModule.functions].
   */
  val reclaims: SeatReclaimPort by lazy {
    CallableSeatReclaim(FirebaseModule.functions)
  }

  /**
   * S70 (RD29/RD30) — the Rank-down join gate, the `joinRankDownRoom` callable.
   * A Rank-down join cannot be a client transaction because the check compares
   * the caller's rank against the host's, and RD29 forbids a client from reading
   * another player's rank. Lazy for the same reason as [timeouts].
   */
  val rankDownJoins: RankDownJoinPort by lazy {
    CallableRankDownJoin(FirebaseModule.functions)
  }

  /**
   * S08 roster's name source (owner ruling 2026-12-09): the FREE Realtime
   * Database name board. `players/{uid}` is owner-read-only and Cloud
   * Functions requires Blaze, but `database.rules.json` already lets a player
   * write only their own `voice/{code}/peers/{uid}/displayName` and every
   * signed-in player read the whole board. No rules change and no deploy.
   * The undeployed callable seam is kept in source but is not used here.
   */
  val roomNames: RoomNamesPort by lazy { RtdbRoomNames(FirebaseModule.database) }

  /**
   * The settlement seam — the `settleMatch` callable (RD12/RD13), the once-
   * only authority a completed RANKED match's RP movement comes from. Lazy
   * for the same reason as [timeouts]: it reads [FirebaseModule.functions],
   * a computed getter over the Firebase singleton MainActivity initializes.
   */
  val settlements: SettlementPort by lazy {
    // Single-path cutover (owner approved): SettlementCutover runs exactly one
    // factory — the Worker path while ACTIVE is WORKER, the legacy callable
    // only on an explicit flip — and a Worker failure never falls back to the
    // other path. The token lambda reads FirebaseAuth only when a settlement
    // is actually attempted, never at wiring time.
    SettlementCutover.create(
      worker = {
        WorkerSettlement(
          idTokenProvider = {
            FirebaseModule.auth.currentUser?.getIdToken(false)?.await()?.token
          },
        )
      },
      legacy = { CallableSettlement(FirebaseModule.functions) },
    )
  }

  /**
   * S56/S71 — the solo-queue seam, the `enqueueSearch` / `pollSearch` /
   * `cancelSearch` callables. The eligible tier pool is derived server-side
   * (RD9), so this port sends a GameType and a mode and nothing else — no
   * tier, no division, no RP value and no identity ever reaches the wire.
   * The mode is the player's own choice of what to play: it separates the
   * Ranked and Unranked pools and buys no privilege, because an Unranked
   * search awards no RP — the tier, the division and the RP stay
   * Ranked-only — while its results count towards the career counters like
   * any other mode's (Q46/N-1, 2026-10-22). Lazy for the same
   * reason as [timeouts]: it reads [FirebaseModule.functions], a computed
   * getter over the Firebase singleton MainActivity initializes.
   */
  val matchmaking: MatchmakingPort by lazy {
    CallableMatchmaking(FirebaseMatchmakingTransport(FirebaseModule.functions))
  }

  /**
   * The Room screen's match writer. Lazy for the same reason as [auth]:
   * [MatchService] reads [FirebaseModule.db], and [MatchAdapter]'s listener
   * factory closes over it too.
   *
   * [session] is the single [GameSession] this process mirrors an online
   * match into, reached through the [GameSessionBridge] held in
   * [sessionPort]. It is exposed (not private) so S17's
   * OnlineMatchViewModel drives the ONE instance the adapter replays into —
   * a second graph would hold a second store and the two would never agree.
   * [matches] stays a [MatchStore] rather than the concrete [MatchService]
   * for the same reason the adapter's seams are interfaces: it is the
   * boundary a hermetic JVM test can stand in for, since this repo ships no
   * [com.google.firebase.firestore.FirebaseFirestore] fake by design.
   *
   * [adapter] gets the REAL [MatchListenerFactory.firestore], not
   * [MatchListenerFactory.Unavailable]: Unavailable is the test default, and
   * shipping it would make every room-started match a listener that never
   * listens. [scheduler] is the deferred one, for the same reason as above.
   */
  val session: GameSession by lazy { GameSession() }

  private val sessionPort: GameSessionPort by lazy { GameSessionBridge(session) }

  val adapter: MatchAdapter by lazy {
    MatchAdapter(
      session = sessionPort,
      listen = MatchListenerFactory.firestore(FirebaseModule.db),
      scheduler = scheduler,
    )
  }

  val matches: MatchStore by lazy {
    MatchService(
      db = FirebaseModule.db,
      auth = auth,
      session = sessionPort,
      adapter = adapter,
      profileMatchSync = players::setCurrentMatchId,
    )
  }

  /**
   * S60 — live Vote Kick state. All three seams read FirebaseModule, so they
   * stay lazy for the same reason as [auth]: a JVM test must be able to touch
   * [scheduler] before any Android Context exists.
   */
  val voteKickRead: VoteKickReadPort by lazy {
    VoteKickReadService.firestore(FirebaseModule.db, auth)
  }
  val voteKicks: VoteKickService by lazy { VoteKickService(FirebaseModule.db, auth) }

  /** Restart Round vote (owner ruling 2026-12-12) — lazy for the same reason as [voteKicks]. */
  val restartVotes: RestartVoteService by lazy { RestartVoteService(FirebaseModule.db, auth) }

  /** S74 — the disconnect-vote callables. Lazy for the same reason as [timeouts]. */
  val disconnectVotes: DisconnectVotePort by lazy { CallableDisconnectVote(FirebaseModule.functions) }

  /**
   * V1 account deletion (owner ruling 2026-12-01 §6) — the `deleteAccount`
   * callable, the ONE door from this process back into the caller's own
   * account teardown. The Admin SDK inside the function is the only writer of
   * the caller's player documents and Auth identity; the frozen rules still
   * deny a client-side delete outright, so this seam exists so the UI's one
   * delete flow runs through the same server-authoritative path every other
   * authority write does.
   *
   * Lazy for the same reason as [timeouts]: it reads
   * [FirebaseModule.functions], a computed getter over the Firebase singleton
   * MainActivity initializes from an Android Context.
   */
  val deleteAccount: DeleteAccountPort by lazy { CallableDeleteAccount(FirebaseModule.functions) }

  /**
   * The Real Lobby's room seam. Lazy for the same reason as [auth]: building
   * a [RoomService] reads [FirebaseModule.db], a computed getter over the
   * Firebase singleton that only [com.estemshan.game.MainActivity]
   * initializes from an Android Context.
   *
   * [matchStarter] is [MatchService.startMatch] — the atomic room↔match
   * write [RoomService]'s own maybeStartMatch() reaches for once every seat
   * is ready and the acting uid is the room's creator. S15 shipped a
   * NotImplementedError here because the lobby only calls create/join/leave
   * and could never reach it; the Room screen (S16) can, so this is now the
   * real thing.
   */
  val rooms: RoomPort by lazy {
    RoomService(
      db = FirebaseModule.db,
      auth = auth,
      matchStarter = matches::startMatch,
      rankDownJoiner = rankDownJoins,
    )
  }
}
