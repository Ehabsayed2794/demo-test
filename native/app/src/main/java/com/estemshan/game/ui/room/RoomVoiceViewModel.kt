package com.estemshan.game.ui.room

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.estemshan.game.data.FirebaseModule
import com.estemshan.services.voice.RtdbVoiceSignaling
import com.estemshan.services.voice.VoiceRoomPeers
import com.estemshan.services.voice.VoiceRoomSession
import com.estemshan.services.voice.WebRtcVoiceEngine
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The slice of a live voice session the view model drives. The production
 * implementation wraps a `VoiceRoomSession`; unit tests substitute a fake, so
 * the permission/roster state machine can run on the JVM with no Android, no
 * WebRTC engine and no Firebase.
 */
internal interface VoiceSessionHandle : AutoCloseable {
  fun setPushToTalk(held: Boolean)
  fun isMuted(): Boolean
}

/**
 * Creates a [VoiceSessionHandle] for one room roster. Production builds the
 * WebRTC engine + RTDB signaling + `VoiceRoomSession` (see
 * [productionVoiceStarter]); tests supply a fake that only records calls.
 */
internal fun interface VoiceSessionStarter {
  fun start(
    roomId: String,
    selfUid: String,
    peerUids: List<String>,
    onError: (String) -> Unit,
  ): VoiceSessionHandle
}

/**
 * Owns the room's voice mesh for as long as the Room destination is alive.
 * No Firebase type reaches the screen; the VM closes the engine and the RTDB
 * listeners on [close] and when the navigation graph drops the ViewModel.
 */
class RoomVoiceViewModel internal constructor(
  private val starter: VoiceSessionStarter,
) : ViewModel() {

  /**
   * Production wiring: each session is a fresh [WebRtcVoiceEngine] over
   * [RtdbVoiceSignaling] on [database]. The default database keeps the
   * historical `FirebaseModule.database` owner; the engine is only created
   * when [start] actually opens a session, exactly as before.
   */
  constructor(
    context: Context,
    database: FirebaseDatabase = FirebaseModule.database,
  ) : this(productionVoiceStarter(context, database))

  private val _state = MutableStateFlow<RoomVoiceUiState>(RoomVoiceUiState.Idle)
  val state: StateFlow<RoomVoiceUiState> = _state

  private var session: VoiceSessionHandle? = null
  private var currentKey: Pair<String, List<String>>? = null
  private var micPermanentlyDenied = false

  fun permissionNeeded() {
    // A permanent denial must not be re-offered on every recomposition.
    if (session == null && !micPermanentlyDenied) {
      _state.value = RoomVoiceUiState.PermissionNeeded
    }
  }

  /**
   * @param permanent true when the player denied and Android says we should
   *   not ask again — the control is hidden until the player changes the
   *   permission in system settings.
   */
  fun permissionDenied(permanent: Boolean = false) {
    if (permanent) micPermanentlyDenied = true
    if (session == null) _state.value = RoomVoiceUiState.Unavailable
  }

  fun start(roomCode: String, selfUid: String, players: List<String>) {
    if (micPermanentlyDenied) {
      _state.value = RoomVoiceUiState.Unavailable
      return
    }
    val key = roomCode to players
    if (session != null && currentKey == key) return
    if (session != null) close()
    currentKey = key
    if (!VoiceRoomPeers.canSpeak(players, selfUid, isRanked = false)) {
      _state.value = RoomVoiceUiState.Unavailable
      return
    }
    try {
      val peers = VoiceRoomPeers.peers(players, selfUid)
      session = starter.start(
        roomId = roomCode,
        selfUid = selfUid,
        peerUids = peers,
        onError = { message ->
          _state.value = RoomVoiceUiState.Failed(message)
        },
      )
      _state.value = RoomVoiceUiState.Ready
    } catch (error: Exception) {
      close()
      _state.value = RoomVoiceUiState.Failed(error.message ?: "voice unavailable")
    }
  }

  fun setPushToTalk(held: Boolean) {
    session?.setPushToTalk(held)
  }

  fun close() {
    session?.close()
    session = null
    currentKey = null
    _state.value = RoomVoiceUiState.Idle
  }

  override fun onCleared() {
    close()
    super.onCleared()
  }

  companion object {
    fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T =
        RoomVoiceViewModel(context.applicationContext) as T
    }
  }
}

/** Delegates the handle surface onto the production session, unchanged. */
private class ProductionVoiceSessionHandle(
  private val session: VoiceRoomSession,
) : VoiceSessionHandle {
  override fun setPushToTalk(held: Boolean) = session.setPushToTalk(held)

  override fun isMuted(): Boolean = session.isMuted()

  override fun close() = session.close()
}

/**
 * The production starter the public constructor is built from: a fresh
 * WebRTC engine and RTDB signaling per session, joined as a
 * [VoiceRoomSession]. Nothing is created until [VoiceSessionStarter.start]
 * runs, so constructing the view model stays as cheap as it was before.
 */
private fun productionVoiceStarter(
  context: Context,
  database: FirebaseDatabase,
): VoiceSessionStarter = VoiceSessionStarter { roomId, selfUid, peerUids, onError ->
  ProductionVoiceSessionHandle(
    VoiceRoomSession(
      engine = WebRtcVoiceEngine(context.applicationContext),
      signaling = RtdbVoiceSignaling(database),
      roomId = roomId,
      selfUid = selfUid,
      peerUids = peerUids,
      onError = onError,
    ),
  )
}
