package com.estemshan.game.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.estemshan.game.data.AuthRepository
import com.estemshan.game.data.AuthUiState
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

  fun signOut() = repo.signOut()
}
