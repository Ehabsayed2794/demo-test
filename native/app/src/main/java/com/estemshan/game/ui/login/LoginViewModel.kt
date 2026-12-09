package com.estemshan.game.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.estemshan.game.data.AuthRepository
import com.estemshan.game.data.AuthUiState
import com.estemshan.game.data.OnlineServices
import com.estemshan.game.data.RoomNameBoard
import com.estemshan.game.data.FirebaseAuthBackend
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class LoginViewModel(
  private val repo: AuthRepository = AuthRepository(FirebaseAuthBackend()),
) : ViewModel() {

  val state: StateFlow<AuthUiState> = repo.state

  fun signInAnonymously() {
    viewModelScope.launch { repo.signInAnonymously() }
  }

  fun signInWithEmail(email: String, password: String) {
    viewModelScope.launch { repo.signInWithEmail(email, password) }
  }

  /** Q5: account creation rides the same repo/state flow as sign-in. */
  fun signUpWithEmail(email: String, password: String) {
    viewModelScope.launch { repo.signUpWithEmail(email, password) }
  }

  /** Q5 (owner 2026-12-06): Google credential → Firebase session, no linking. */
  fun signInWithGoogle() {
    viewModelScope.launch { repo.signInWithGoogle() }
  }

  /** Apply the name typed in Profile to the same state the whole app observes. */
  fun applyLabel(label: String) = repo.applyLabel(label)

  /**
   * Re-seed the label from the signed-in player's own profile after a restored
   * session. The splash screen has its own repository instance, so this is the
   * one read the UI-observed repository needs; normalization stays in the
   * shared [RoomNameBoard] helper, not duplicated in AppNav.
   */
  suspend fun applySavedName(uid: String) {
    val name = runCatching { OnlineServices.players.displayName(uid) }.getOrNull()
    if (!name.isNullOrBlank()) repo.applyLabel(name)
  }

  fun signOut() = repo.signOut()
}
