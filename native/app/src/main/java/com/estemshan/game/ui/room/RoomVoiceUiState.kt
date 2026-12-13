package com.estemshan.game.ui.room

/** What the room's voice control can honestly show (ADR 0004). */
sealed interface RoomVoiceUiState {
  /** Not in a room yet, or waiting for the roster. */
  data object Idle : RoomVoiceUiState

  /**
   * A voice mesh is open; the microphone starts closed.
   *
   * @param peerMicOn mic-open state per OTHER player, already filtered of
   *   self by the view model layer; an absent uid means unknown/off.
   * @param ownMicOn true only while push-to-talk is currently held.
   * @param muteAllActive LOCAL output mute on this device only: no remote
   *   audio plays here. Peers are not signalled and keep transmitting.
   */
  data class Ready(
    val peerMicOn: Map<String, Boolean> = emptyMap(),
    val ownMicOn: Boolean = false,
    val muteAllActive: Boolean = false,
  ) : RoomVoiceUiState

  /** RECORD_AUDIO has not been granted — show the request, never a mic. */
  data object PermissionNeeded : RoomVoiceUiState

  /** More than four speakers, no ranked match, or not a room member. */
  data object Unavailable : RoomVoiceUiState

  /** The engine or signaling could not start. */
  data class Failed(val message: String) : RoomVoiceUiState
}
