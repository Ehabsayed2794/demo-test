package com.estemshan.game.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.estemshan.engine.GameType
import com.estemshan.engine.MatchMode
import com.estemshan.engine.ScoringMode
import com.estemshan.game.R
import com.estemshan.game.data.AuthUiState
import com.estemshan.game.data.OnlineServices
import com.estemshan.game.ui.chooselevel.ChooseLevelScreen
import com.estemshan.game.ui.chooselevel.ChooseLevelViewModel
import com.estemshan.game.ui.creategame.CreateGameScreen
import com.estemshan.game.ui.creategame.CreateGameViewModel
import com.estemshan.game.ui.lobby.CreatedRoomDialogDesign
import com.estemshan.game.ui.lobby.LobbyDesignScreen
import com.estemshan.game.ui.lobby.LobbyDesignUiState
import com.estemshan.game.ui.lobby.copyRoomCode
import com.estemshan.game.ui.lobby.LobbyScreen
import com.estemshan.game.ui.lobby.LobbyViewModel
import com.estemshan.game.ui.lobby.UiLanguage
import com.estemshan.game.ui.lobby.defaultCards
import com.estemshan.game.ui.login.LoginBusy
import com.estemshan.game.ui.login.LoginMode
import com.estemshan.game.ui.login.LoginScreen as DesignLoginScreen
import com.estemshan.game.ui.login.LoginUiState
import com.estemshan.game.ui.login.LoginViewModel
import com.estemshan.game.ui.onlinematch.ONLINE_MATCH_GRAPH
import com.estemshan.game.ui.onlinematch.onlineMatchGraph
import com.estemshan.game.ui.onlinematch.onlineMatchRoute
import com.estemshan.game.ui.profile.ProfileScreen
import com.estemshan.game.ui.quickmatch.QUICKMATCH_GRAPH
import com.estemshan.game.ui.quickmatch.QuickMatchViewModel
import com.estemshan.game.ui.quickmatch.quickMatchGraph
import com.estemshan.game.ui.room.RoomScreen
import com.estemshan.game.ui.room.RoomVoiceUiState
import com.estemshan.game.ui.room.RoomVoiceViewModel
import com.estemshan.game.ui.room.RoomViewModel
import com.estemshan.game.ui.room.UiLanguage as RoomUiLanguage
import com.estemshan.game.ui.room.WaitingRoomDesignScreen
import com.estemshan.game.ui.room.WaitingRoomSeatUiState
import com.estemshan.game.ui.room.WaitingRoomUiState
import com.estemshan.game.ui.room.resolveSeatLabel
import com.estemshan.game.ui.settings.DeleteAccountRoute
import com.estemshan.game.ui.settings.SettingsRoute
import com.estemshan.game.ui.settings.ThirdPartyNoticesRoute
import com.estemshan.game.ui.sound.LocalSfx
import com.estemshan.game.ui.sound.ProvideSoundManager
import com.estemshan.game.ui.splash.SplashScreen
import com.estemshan.game.ui.splash.SplashViewModel
import com.estemshan.game.ui.theme.EstemshanTheme

/**
 * App shell: Splash gate → Login → Lobby → Room → Profile / Settings. The
 * remaining spec-01 routes (Bidding, Table) land here as their
 * screens are built. Standings has no destination in this shell: it is
 * shown only from the match flows, which pass real results — no dead
 * buttons, no placeholder destination.
 */
@Composable
fun EstemshanNav() {
  val nav = rememberNavController()
  val vm: LoginViewModel = viewModel()
  val authState by vm.state.collectAsStateWithLifecycle()
  val qvm: QuickMatchViewModel = viewModel()

  val signedIn = authState as? AuthUiState.SignedIn
  // The name typed in Profile is applied to the same AuthRepository the app
  // observes, so there is no second cache to go stale. On a restored session
  // re-seed it from the player's OWN profile; the normalization lives with the
  // repository seam, not here.
  LaunchedEffect(signedIn?.uid) {
    val uid = signedIn?.uid ?: return@LaunchedEffect
    vm.applySavedName(uid)
  }
  val accountLabel = signedIn?.label ?: ""

  EstemshanTheme {
    // S27: one app-scoped SoundManager for every screen below (toggle-aware).
    ProvideSoundManager {
    // Edge-to-side (targetSdk 36): keep every screen clear of the status
    // bar, gesture nav bar, and any display cutout. Applied once at the
    // root so individual screens stay written against the full window.
    NavHost(
      navController = nav,
      startDestination = Routes.SPLASH,
      modifier = Modifier
        .fillMaxSize()
        .safeDrawingPadding(),
    ) {
      composable(Routes.SPLASH) {
        val splashVm: SplashViewModel = viewModel()
        val ready by splashVm.ready.collectAsStateWithLifecycle()
        // Brand moment: the redesigned splash animation runs a fixed
        // 5.2s timeline (matching the reference). Hold navigation until
        // that timeline has played, but never add time beyond it when
        // the session restore itself is the slower half.
        val splashStartMs = remember { SystemClock.elapsedRealtime() }
        SplashScreen()
        val target = ready
        if (target != null) {
          LaunchedEffect(target) {
            val remainingMs = 5200L - (SystemClock.elapsedRealtime() - splashStartMs)
            if (remainingMs > 0) delay(remainingMs)
            // S18's cold-start resume: a live currentMatchId on the profile
            // routes the player straight into the match — the same call shape
            // as the lobby's onResumeMatch and the room→match handoff — with
            // splash popped so there is no lobby stop on the way through. A
            // blank or absent id falls through to the lobby as it did before.
            val resume = target.resumeMatchId
            if (target.auth is AuthUiState.SignedIn && !resume.isNullOrBlank()) {
              nav.navigate(onlineMatchRoute(resume)) {
                popUpTo(Routes.SPLASH) { inclusive = true }
              }
            } else if (target.auth is AuthUiState.SignedIn) {
              nav.navigate(Routes.LOBBY) { popUpTo(Routes.SPLASH) { inclusive = true } }
            } else {
              nav.navigate(Routes.LOGIN) { popUpTo(Routes.SPLASH) { inclusive = true } }
            }
          }
        }
      }
      composable(Routes.LOGIN) {
        // Approved S02 login (ui/login/LoginScreen.kt): local form
        // state here, auth truth stays in LoginViewModel/AuthRepository.
        // The auth state is mirrored into the form (busy / error /
        // signed-in) and the designed Enter button performs the
        // navigation — the same manual-enter step the S02 mock shows.
        var loginForm by remember {
          mutableStateOf(
            LoginUiState(
              googleEnabled =
                com.estemshan.game.BuildConfig.FIREBASE_WEB_CLIENT_ID.isNotBlank(),
            ),
          )
        }
        LaunchedEffect(authState) {
          loginForm = when (val s = authState) {
            is AuthUiState.SigningIn ->
              loginForm.copy(
                busy =
                  if (loginForm.mode == LoginMode.CREATE) LoginBusy.CREATING
                  else LoginBusy.SIGNING_IN,
                errorMessage = null,
              )
            is AuthUiState.SignedIn ->
              loginForm.copy(
                busy = LoginBusy.NONE,
                errorMessage = null,
                signedInLabel = s.label,
              )
            is AuthUiState.Error ->
              loginForm.copy(busy = LoginBusy.NONE, errorMessage = s.message)
            is AuthUiState.SignedOut ->
              loginForm.copy(busy = LoginBusy.NONE, errorMessage = null, signedInLabel = null)
          }
        }
        DesignLoginScreen(
          state = loginForm,
          onStateChange = { loginForm = it },
          onSignIn = vm::signInWithEmail,
          onCreateAccount = vm::signUpWithEmail,
          onGoogleClick = vm::signInWithGoogle,
          onGuestClick = vm::signInAnonymously,
          onEnter = { nav.navigate(Routes.LOBBY) { popUpTo(Routes.LOGIN) { inclusive = true } } },
        )
      }
      composable(Routes.LOBBY) {
        val lobbyVm: LobbyViewModel = viewModel()
        val lobbyState by lobbyVm.state.collectAsStateWithLifecycle()
        val uid = (authState as? AuthUiState.SignedIn)?.uid
        // S27: tap sounds on the lobby's primary buttons (toggle-aware).
        val sfx = LocalSfx.current
        // The reconnect read, seeded once per signed-in arrival: a live
        // currentMatchId is what turns the lobby's Resume entry on.
        LaunchedEffect(uid) { uid?.let { lobbyVm.loadResume(it) } }
        // A create or join is the lobby's one trigger to open the room
        // screen. Navigating from the state (not the callback) keeps a single
        // owner for "which room am I in": the view model. The two keys matter:
        // a CREATE sets roomCode AND createdCode, and the created-code dialog
        // is the host's chance to read the code out — navigating on roomCode
        // alone would skip it. So this fires only once createdCode is clear,
        // which a join never sets and a create clears on the dialog's Done.
        LaunchedEffect(lobbyState.roomCode, lobbyState.createdCode) {
          val code = lobbyState.roomCode
          if (code != null && lobbyState.createdCode == null) {
            nav.navigate(Routes.roomPath(code))
          }
        }
        EstemshanTheme {
          // Redesigned lobby (ui/lobby/LobbyDesignScreen.kt) is the open
          // lobby surface, with the redesigned created-code dialog
          // (CreatedRoomDialogDesign) overlaid when a code lands. The
          // functional LobbyScreen remains as the fallback only for
          // states the new design has no surface for — a resumable
          // match or being seated in a room — so those flows keep
          // working exactly as before, with the same single owner (VM).
          if (lobbyState.resumableMatchId != null || lobbyState.roomCode != null) {
            LobbyScreen(
              state = lobbyState,
              uid = uid,
              onCreateRoom = { sfx.tapped(); nav.navigate(Routes.CREATE_GAME) },
              onJoinRoom = { code -> sfx.tapped(); uid?.let { lobbyVm.joinRoom(it, code) } },
              onLeaveRoom = { uid?.let { lobbyVm.leaveRoom(it) } },
              onDismissCreatedCode = lobbyVm::dismissCreatedCode,
              onClearJoinError = lobbyVm::clearJoinError,
              onQuickMatch = {
                sfx.tapped()
                // S69: explicit FULL + NORMAL — S68's config screen supplies
                // real values here when it exists.
                qvm.startMatch(gameType = GameType.FULL, scoringMode = ScoringMode.NORMAL)
                nav.navigate(QUICKMATCH_GRAPH)
              },
              onPlayVsAi = { sfx.tapped(); nav.navigate(Routes.CHOOSE_LEVEL) },
              // The resume entry's one navigation — the id comes from the
              // state, and the view model forgets it so backing out of the
              // match does not immediately re-offer it.
              onResumeMatch = {
                val matchId = lobbyState.resumableMatchId ?: return@LobbyScreen
                sfx.tapped()
                lobbyVm.clearResume()
                nav.navigate(onlineMatchRoute(matchId))
              },
              onProfile = { nav.navigate(Routes.PROFILE) },
              onSettings = { nav.navigate(Routes.SETTINGS) },
              onSignOut = {
                vm.signOut()
                nav.navigate(Routes.LOGIN) { popUpTo(Routes.LOBBY) { inclusive = true } }
              },
            )
          } else {
            val language =
              if (LocalConfiguration.current.locales[0].language == "ar") UiLanguage.AR else UiLanguage.EN
            val lobbyContext = LocalContext.current
            Box(modifier = Modifier.fillMaxSize()) {
              LobbyDesignScreen(
                state = LobbyDesignUiState(
                  language = language,
                  playerName = (authState as? AuthUiState.SignedIn)?.label?.takeIf { it != uid }
                    ?: stringResource(R.string.app_name),
                  cards = defaultCards(
                    language,
                    com.estemshan.game.R.drawable.ranked_art,
                    com.estemshan.game.R.drawable.friends_art,
                    com.estemshan.game.R.drawable.ai_art,
                  ),
                ),
                onFriendsClick = { sfx.tapped(); nav.navigate(Routes.CREATE_GAME) },
                onAiClick = { sfx.tapped(); nav.navigate(Routes.CHOOSE_LEVEL) },
                // No shop route exists in v1 (shop deferred); wired when it lands.
                onShopClick = {},
                onProfileClick = { nav.navigate(Routes.PROFILE) },
                onSettingsClick = { nav.navigate(Routes.SETTINGS) },
              )
              // S06 created-code dialog (redesigned): overlays the lobby
              // until dismissed; dismissing clears createdCode, which is
              // the existing trigger that navigates into the room.
              lobbyState.createdCode?.let { code ->
                CreatedRoomDialogDesign(
                  code = code,
                  busy = lobbyState.busy,
                  onCopyClick = { copyRoomCode(lobbyContext, code) },
                  onDismiss = lobbyVm::dismissCreatedCode,
                )
              }
            }
          }
        }
      }
      composable(
        route = Routes.ROOM_PATH,
        arguments = listOf(navArgument(ROOM_CODE_KEY) { type = NavType.StringType }),
      ) {
        val roomCode = it.arguments?.getString(ROOM_CODE_KEY)
        val roomVm: RoomViewModel = viewModel()
        val roomState by roomVm.state.collectAsStateWithLifecycle()
        val uid = (authState as? AuthUiState.SignedIn)?.uid
        // V1 voice (ADR 0004): the room owns one push-to-talk mesh. The
        // microphone is never touched until the player has granted it.
        val context = LocalContext.current
        val activity = context.findActivity()
        val showMicRationale = remember { mutableStateOf(false) }
        val voiceVm: RoomVoiceViewModel = viewModel(factory = RoomVoiceViewModel.factory(context))
        val voiceState by voiceVm.state.collectAsStateWithLifecycle()
        val micGranted = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val requestMic = rememberLauncherForActivityResult(
          ActivityResultContracts.RequestPermission(),
        ) { granted ->
          if (granted) {
            val code = roomCode
            val me = uid
            val players = roomState.room?.players
            if (code != null && me != null && players != null) voiceVm.start(code, me, players)
          } else {
            // Denied with "don't ask again" => stop offering the control.
            val permanent = activity?.let {
              !ActivityCompat.shouldShowRequestPermissionRationale(
                it,
                Manifest.permission.RECORD_AUDIO,
              )
            } ?: false
            voiceVm.permissionDenied(permanent)
          }
        }
        // S27: tap sound on the ready toggle (the room's start).
        val sfx = LocalSfx.current
        // The room's code arrives as a nav arg, so this is the one place that
        // seeds the screen: open() sets roomCode, and the view model's own
        // guard on it makes a recomposition a no-op instead of a restart. The
        // poll then keys off roomCode in RoomScreen, so it lives and dies with
        // the screen rather than with this destination.
        // The VM owns the free-tier board: it publishes this player's name and
        // observes the other seats. Passing the identity here keeps that
        // lifecycle with the room instead of adding a second side-effect.
        LaunchedEffect(roomCode, uid, accountLabel) {
          if (roomCode != null && uid != null) {
            roomVm.open(roomCode, uid, accountLabel)
          }
        }
        // The room↔match handoff: RoomService.setReady's atomic start lands a
        // matchId on the room document, which every seat's poll then sees.
        // Leaving the room behind (popUpTo inclusive) is what makes backing
        // out of the match return to the LOBBY, not to a room whose match is
        // already underway.
        LaunchedEffect(roomState.room?.matchId) {
          val matchId = roomState.room?.matchId ?: return@LaunchedEffect
          nav.navigate(onlineMatchRoute(matchId)) {
            popUpTo(Routes.ROOM_PATH) { inclusive = true }
          }
        }
        LaunchedEffect(roomCode, uid, roomState.room?.players, micGranted) {
          val code = roomCode
          val me = uid
          val players = roomState.room?.players
          if (code == null || me == null || players == null) return@LaunchedEffect
          if (!micGranted) voiceVm.permissionNeeded()
          else voiceVm.start(code, me, players)
        }
        // One permission-request behavior shared by both room surfaces: the
        // old screen's Allow button and the redesign's own-mic press both
        // funnel through the rationale dialog below.
        val requestVoicePermission: () -> Unit = {
          if (
            activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(
              activity,
              Manifest.permission.RECORD_AUDIO,
            )
          ) {
            showMicRationale.value = true
          } else {
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
          }
        }
        EstemshanTheme {
          val room = roomState.room
          if (room != null && uid != null && roomCode != null) {
            // S08 redesign (WaitingRoomDesignScreen) is the open room surface
            // once the room has loaded; the old RoomScreen remains the
            // fallback for loading/gone, which the redesign has no surface
            // for (same fallback pattern as the lobby redesign). Mic state
            // is truthful since 0562649: Ready carries peerMicOn/ownMicOn/
            // muteAllActive (LOCAL output mute only).
            val voiceReady = voiceState as? RoomVoiceUiState.Ready
            val guestName = stringResource(R.string.guest_name)
            val designLanguage =
              if (LocalConfiguration.current.locales[0].language == "ar") {
                RoomUiLanguage.AR
              } else {
                RoomUiLanguage.EN
              }
            fun seatOf(player: String) = WaitingRoomSeatUiState(
              name = resolveSeatLabel(
                uid = player,
                currentUid = uid,
                ownName = accountLabel,
                otherNames = roomState.playerNames,
                guestName = guestName,
              ),
              ready = room.isReady(player),
              isHost = player == room.creator,
              micOn = voiceReady?.peerMicOn?.get(player) ?: false,
            )
            WaitingRoomDesignScreen(
              state = WaitingRoomUiState(
                language = designLanguage,
                roomCode = roomCode,
                you = WaitingRoomSeatUiState(
                  name = resolveSeatLabel(
                    uid = uid,
                    currentUid = uid,
                    ownName = accountLabel,
                    otherNames = roomState.playerNames,
                    guestName = guestName,
                  ),
                  ready = room.isReady(uid),
                  isHost = uid == room.creator,
                  micOn = voiceReady?.ownMicOn ?: false,
                ),
                others = room.players.filter { it != uid }.take(3).map { seatOf(it) },
                youMicEnabled = voiceReady != null,
                muteAllActive = voiceReady?.muteAllActive ?: false,
                starting = room.canStart,
                busy = roomState.busy,
              ),
              onLeaveClick = {
                voiceVm.close()
                roomVm.leave(uid)
                nav.navigate(Routes.LOBBY) { popUpTo(Routes.ROOM_PATH) { inclusive = true } }
              },
              onCopyClick = { copyRoomCode(context, roomCode) },
              onShareClick = {
                sfx.tapped()
                runCatching {
                  context.startActivity(
                    Intent.createChooser(
                      Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, roomCode),
                      null,
                    ),
                  )
                }
              },
              onMuteAllClick = {
                sfx.tapped()
                voiceVm.setMuteAllActive(!(voiceReady?.muteAllActive ?: false))
              },
              // S27: the ready toggle IS the room's start — the primary tap.
              onReadyToggleClick = { sfx.tapped(); roomVm.toggleReady(uid) },
              onPushToTalk = { held ->
                when {
                  voiceReady != null -> voiceVm.setPushToTalk(held)
                  // Not Ready because permission is still needed: pressing
                  // the own mic asks for it, like the old Allow button.
                  held && voiceState is RoomVoiceUiState.PermissionNeeded ->
                    requestVoicePermission()
                  else -> Unit
                }
              },
              onRefresh = roomVm::refresh,
              pollMatchId = room.matchId,
            )
          } else {
            RoomScreen(
              state = roomState,
              uid = uid,
              onRefresh = roomVm::refresh,
              // S27: the ready toggle IS the room's start — the primary tap.
              onToggleReady = { sfx.tapped(); uid?.let { roomVm.toggleReady(it) } },
              onLeave = {
                voiceVm.close()
                uid?.let { roomVm.leave(it) }
                nav.navigate(Routes.LOBBY) { popUpTo(Routes.ROOM_PATH) { inclusive = true } }
              },
              // Part 2 (owner ruling 2026-12-09): the one name this client can
              // read by rule. Other seats come from the server-side name source.
              ownName = accountLabel,
              voiceState = voiceState,
              onVoicePermission = requestVoicePermission,
              onPushToTalk = voiceVm::setPushToTalk,
            )
          }
          if (showMicRationale.value) {
            AlertDialog(
              onDismissRequest = { showMicRationale.value = false },
              title = { Text(stringResource(R.string.room_voice_rationale_title)) },
              text = { Text(stringResource(R.string.room_voice_rationale_body)) },
              confirmButton = {
                TextButton(
                  onClick = {
                    showMicRationale.value = false
                    requestMic.launch(Manifest.permission.RECORD_AUDIO)
                  },
                ) { Text(stringResource(R.string.room_voice_allow)) }
              },
              dismissButton = {
                TextButton(
                  onClick = {
                    showMicRationale.value = false
                    voiceVm.permissionDenied()
                  },
                ) { Text(stringResource(R.string.room_voice_rationale_cancel)) }
              },
            )
          }
        }
      }
      composable(Routes.CHOOSE_LEVEL) {
        val chooseVm: ChooseLevelViewModel = viewModel()
        val state by chooseVm.state.collectAsStateWithLifecycle()
        EstemshanTheme {
          ChooseLevelScreen(
            state = state,
            onPresetSelected = chooseVm::onPresetSelected,
            onTierSelected = chooseVm::onTierSelected,
            onPersonalitySelected = chooseVm::onPersonalitySelected,
            // The roster the player just edited goes straight into the match:
            // the driver is armed off it, so this is where a tuned chair
            // becomes an opponent that actually plays that way.
            onStartMatch = {
              // S69: explicit FULL + NORMAL — S68's config screen supplies
              // real values here when it exists.
              qvm.startMatch(
                roster = chooseVm.roster(),
                gameType = GameType.FULL,
                scoringMode = ScoringMode.NORMAL,
              )
              nav.navigate(QUICKMATCH_GRAPH)
            },
          )
        }
      }
      composable(Routes.CREATE_GAME) {
        // S36 shares the LOBBY's own view model rather than a second
        // instance: createRoom is the lobby's action and the created-code
        // handoff (S06) is keyed on its state, so "which room am I in" keeps
        // exactly one owner. Scoping to the lobby's back-stack entry — not
        // the nav host — keeps that state's lifetime tied to the lobby, so a
        // sign-out that pops it still clears it.
        val lobbyVm: LobbyViewModel = viewModel(
          viewModelStoreOwner = nav.getBackStackEntry(Routes.LOBBY),
        )
        val lobbyState by lobbyVm.state.collectAsStateWithLifecycle()
        val createVm: CreateGameViewModel = viewModel()
        val createState by createVm.state.collectAsStateWithLifecycle()
        val uid = (authState as? AuthUiState.SignedIn)?.uid
        // The room the player was already seated at when they opened this
        // screen, if any. A create sets a different code, so this is what
        // separates a real create from having arrived already seated.
        val initialRoomCode = remember { lobbyState.roomCode }
        // A create that landed puts a roomCode in the lobby state, so pop
        // back to the lobby: its created-code dialog is the host's chance to
        // read the code out (S06), and its own effect then opens the room.
        // Until a create lands the player stays here, selections intact.
        LaunchedEffect(lobbyState.roomCode) {
          if (lobbyState.roomCode != null && lobbyState.roomCode != initialRoomCode) {
            nav.popBackStack()
          }
        }
        EstemshanTheme {
          CreateGameScreen(
            state = createState,
            busy = lobbyState.busy,
            createError = lobbyState.createError,
            onGameType = createVm::onGameType,
            onScoringMode = createVm::onScoringMode,
            onBotTier = createVm::onBotTier,
            onBotPersonality = createVm::onBotPersonality,
            onDecisionTimerSeconds = createVm::onDecisionTimerSeconds,
            onCreateRoom = {
              uid?.let {
                // S43: explicit ROOM + not-rank-down — no Ranked creation
                // UI exists yet (E6b future). RD21: the S36 trio rides the
                // room to the match, so the configured match is the one
                // that starts.
                lobbyVm.createRoom(
                  it, createState.gameType, createState.scoringMode,
                  MatchMode.ROOM, false,
                  createState.botTier, createState.botPersonality,
                  createState.decisionTimerSeconds,
                )
              }
            },
            onCancel = { nav.popBackStack() },
          )
        }
      }
      quickMatchGraph(nav, qvm)
      // The online match flow. Leaving it is the one way back to the lobby —
      // the graph scopes the view model and its subscription, so both drop.
      onlineMatchGraph(nav) {
        nav.navigate(Routes.LOBBY) { popUpTo(ONLINE_MATCH_GRAPH) { inclusive = true } }
      }
      composable(Routes.PROFILE) {
        val uid = signedIn?.uid ?: ""
        ProfileScreen(
          uid = uid,
          label = accountLabel,
          onSaveName = { name ->
            if (uid.isEmpty()) {
              false
            } else {
              // The port is best-effort and returns false instead of throwing;
              // the outer runCatching keeps a broken seam from crashing the UI.
              runCatching { OnlineServices.players.setDisplayName(uid, name) }
                .getOrDefault(false)
                .also { saved -> if (saved) vm.applyLabel(name) }
            }
          },
        )
      }
      composable(Routes.SETTINGS) {
        SettingsRoute(
          uid = signedIn?.uid ?: "",
          label = accountLabel,
          onSignOut = {
            vm.signOut()
            nav.navigate(Routes.LOGIN) { popUpTo(Routes.SETTINGS) { inclusive = true } }
          },
          onDeleteAccount = { nav.navigate(Routes.DELETE_ACCOUNT) },
          onNotices = { nav.navigate(Routes.THIRD_PARTY_NOTICES) },
        )
      }
      composable(Routes.THIRD_PARTY_NOTICES) {
        ThirdPartyNoticesRoute(onBack = { nav.popBackStack() })
      }
      composable(Routes.DELETE_ACCOUNT) {
        DeleteAccountRoute(
          onDeleted = {
            // V1 (owner ruling 2026-12-01 §6): the callable removed the
            // identity, so this process has to stop being that identity. Sign
            // out and return to the login gate — nothing client-side deletes.
            vm.signOut()
            nav.navigate(Routes.LOGIN) { popUpTo(Routes.SPLASH) { inclusive = true } }
          },
        )
      }
    }
    }
  }
}


/** The nav-arg key [Routes.ROOM_PATH] declares; the lobby passes the code here. */
private const val ROOM_CODE_KEY = "roomCode"

/** Compose's LocalContext is a wrapper; permission rationale needs the Activity. */
private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}
