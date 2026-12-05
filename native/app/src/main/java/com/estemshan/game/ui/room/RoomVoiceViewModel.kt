package com.estemshan.game.ui.room

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.estemshan.game.data.FirebaseModule
import com.estemshan.services.voice.RtdbVoiceSignaling
import com.estemshan.services.voice.VoiceRoomPeers
import com.estemshan.services.voice.VoiceRoomSession
import com.estemshan.services.voice.WebRtcVoiceEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Owns the room's voice mesh for as long as the Room destination is alive.
 * No Firebase type reaches the screen; the VM closes the engine and the RTDB
 * listeners on [close] and when the navigation graph drops the ViewModel.
 */
class RoomVoiceViewModel(
  private val context: Context,
  private val database: com.google.firebase.database.FirebaseDatabase = FirebaseModule.database,
) : ViewModel() {

  private val _state = MutableStateFlow<RoomVoiceUiState>(RoomVoiceUiState.Idle)
  val state: StateFlow<RoomVoiceUiState> = _state

  private var session: VoiceRoomSession? = null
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
      val engine = WebRtcVoiceEngine(context.applicationContext)
      val signaling = RtdbVoiceSignaling(database)
      val peers = VoiceRoomPeers.peers(players, selfUid)
      session = VoiceRoomSession(
        engine = engine,
        signaling = signaling,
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
