package com.estemshan.game.ui.room

/** What the room's voice control can honestly show (ADR 0004). */
sealed interface RoomVoiceUiState {
  /** Not in a room yet, or waiting for the roster. */
  data object Idle : RoomVoiceUiState

  /** A voice mesh is open; the microphone is still closed. */
  data object Ready : RoomVoiceUiState

  /** RECORD_AUDIO has not been granted — show the request, never a mic. */
  data object PermissionNeeded : RoomVoiceUiState

  /** More than four speakers, no ranked match, or not a room member. */
  data object Unavailable : RoomVoiceUiState

  /** The engine or signaling could not start. */
  data class Failed(val message: String) : RoomVoiceUiState
}
