package com.estemshan.game.data

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.estemshan.game.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

/** UI-facing auth state. Mirrors the web login flow (anonymous + email). */
sealed interface AuthUiState {
  data object SignedOut : AuthUiState
  data object SigningIn : AuthUiState
  /** [uid] is the stable identity used everywhere; [label] is display-only. */
  data class SignedIn(val uid: String, val label: String = uid) : AuthUiState
  data class Error(val message: String) : AuthUiState
}

/** What a credential flow knows about the account it just created or used. */
data class AuthIdentity(
  val uid: String,
  val displayName: String? = null,
  val email: String? = null,
)

/** Display label, in priority order: displayName → email local-part → uid. */
fun accountLabel(displayName: String?, email: String?, uid: String): String {
  val name = displayName?.trim()?.takeIf { it.isNotEmpty() }
  if (name != null) return name
  val localPart = email?.trim()?.substringBefore('@')?.takeIf { it.isNotEmpty() }
  if (localPart != null) return localPart
  return uid
}

/**
 * Q5: the Google ID-token source, separate from Firebase Auth so JVM tests
 * can inject a fake and never open a credential UI or touch the network.
 */
interface GoogleCredentialPort {
  suspend fun getIdToken(): Result<String>
}

/**
 * Production credential source: Credential Manager + the Google ID option.
 * [serverClientId] is the Web OAuth client id, never the Android client id.
 */
class AndroidGoogleCredentialPort(
  private val context: Context,
  private val serverClientId: String = BuildConfig.FIREBASE_WEB_CLIENT_ID,
) : GoogleCredentialPort {
  override suspend fun getIdToken(): Result<String> = runCatching {
    if (serverClientId.isBlank()) {
      error("Google sign-in is not configured: the Web client id is missing")
    }
    val option = GetGoogleIdOption.Builder()
      .setServerClientId(serverClientId)
      .setFilterByAuthorizedAccounts(false)
      .build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val credential = CredentialManager.create(context).getCredential(context, request).credential
    if (credential is CustomCredential &&
      credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
      GoogleIdTokenCredential.createFrom(credential.data).idToken
        .takeIf { it.isNotBlank() }
        ?: error("Google sign-in returned no ID token")
    } else {
      error("Google sign-in returned no Google ID credential")
    }
  }
}

/**
 * Default for production only: resolves the Context from the initialized
 * Firebase app lazily, so constructing the repository in a JVM test never
 * reaches Android or Firebase.
 */
private object DefaultGoogleCredentialPort : GoogleCredentialPort {
  override suspend fun getIdToken(): Result<String> = runCatching {
    // FirebaseModule.auth throws when Firebase was never initialized;
    // runCatching turns that into the same Error state as a failed prompt.
    val context = FirebaseModule.auth.app.applicationContext
    AndroidGoogleCredentialPort(context).getIdToken().getOrThrow()
  }
}

/** Seam behind the repository so unit tests run without Firebase. */
interface AuthBackend {
  suspend fun signInAnonymously(): Result<String>
  suspend fun signInWithEmail(email: String, password: String): Result<String>
  /** Owner ruling Q5: create a new email/password account via the same auth seam. */
  suspend fun createUserWithEmailAndPassword(email: String, password: String): Result<AuthIdentity>
  /**
   * Q5: exchange a Google ID token for a Firebase session. V1 does NOT link
   * into an existing guest account — no linkWithCredential anywhere in V1.
   */
  suspend fun signInWithGoogleToken(idToken: String): Result<AuthIdentity>
  /** Persisted session, if any (Firebase Auth restores it across launches). */
  fun currentUid(): String?
  fun signOut()
}

class FirebaseAuthBackend(
  private val auth: FirebaseAuth = FirebaseModule.auth,
) : AuthBackend {
  override suspend fun signInAnonymously(): Result<String> = runCatching {
    auth.signInAnonymously().await().user?.uid
      ?: error("Anonymous sign-in returned no user")
  }

  override suspend fun signInWithEmail(email: String, password: String): Result<String> =
    runCatching {
      auth.signInWithEmailAndPassword(email.trim(), password).await().user?.uid
        ?: error("Email sign-in returned no user")
    }

  override suspend fun createUserWithEmailAndPassword(
    email: String,
    password: String,
  ): Result<AuthIdentity> = runCatching {
    val user = auth.createUserWithEmailAndPassword(email.trim(), password).await().user
      ?: error("Email sign-up returned no user")
    AuthIdentity(uid = user.uid, displayName = user.displayName, email = user.email)
  }

  override suspend fun signInWithGoogleToken(idToken: String): Result<AuthIdentity> = runCatching {
    val credential = GoogleAuthProvider.getCredential(idToken, null)
    val user = auth.signInWithCredential(credential).await().user
      ?: error("Google sign-in returned no user")
    AuthIdentity(uid = user.uid, displayName = user.displayName, email = user.email)
  }

  override fun currentUid(): String? = auth.currentUser?.uid

  override fun signOut() {
    auth.signOut()
  }
}

class AuthRepository(
  private val backend: AuthBackend,
  private val googleCredential: GoogleCredentialPort = DefaultGoogleCredentialPort,
) {

  private val _state = MutableStateFlow<AuthUiState>(AuthUiState.SignedOut)
  val state: StateFlow<AuthUiState> = _state.asStateFlow()

  suspend fun signInAnonymously() {
    _state.value = AuthUiState.SigningIn
    _state.value = backend.signInAnonymously().fold(
      onSuccess = { AuthUiState.SignedIn(it) },
      onFailure = { AuthUiState.Error(it.message ?: "Sign-in failed") },
    )
  }

  suspend fun signInWithEmail(email: String, password: String) {
    _state.value = AuthUiState.SigningIn
    _state.value = backend.signInWithEmail(email, password).fold(
      onSuccess = { uid -> AuthUiState.SignedIn(uid, accountLabel(null, email, uid)) },
      onFailure = { AuthUiState.Error(it.message ?: "Sign-in failed") },
    )
  }

  /** Owner ruling Q5: email/password account creation through the auth backend. */
  suspend fun signUpWithEmail(email: String, password: String) {
    _state.value = AuthUiState.SigningIn
    _state.value = backend.createUserWithEmailAndPassword(email, password).fold(
      onSuccess = { identity ->
        AuthUiState.SignedIn(
          uid = identity.uid,
          label = accountLabel(identity.displayName, identity.email, identity.uid),
        )
      },
      onFailure = { AuthUiState.Error(it.message ?: "Sign-up failed") },
    )
  }

  /**
   * Q5: Google sign-in. A guest who uses this path gets a NEW uid — V1 does
   * not support uid-preserving anonymous→registered linking (T7).
   */
  suspend fun signInWithGoogle() {
    _state.value = AuthUiState.SigningIn
    _state.value = googleCredential.getIdToken().fold(
      onSuccess = { idToken ->
        if (idToken.isBlank()) {
          AuthUiState.Error("Google sign-in returned no ID token")
        } else {
          backend.signInWithGoogleToken(idToken).fold(
            onSuccess = { identity ->
              AuthUiState.SignedIn(
                uid = identity.uid,
                label = accountLabel(identity.displayName, identity.email, identity.uid),
              )
            },
            onFailure = { AuthUiState.Error(it.message ?: "Google sign-in failed") },
          )
        }
      },
      onFailure = { failure ->
        AuthUiState.Error(
          if (failure is GetCredentialCancellationException) {
            "Google sign-in was cancelled"
          } else {
            failure.message?.takeIf { it.isNotBlank() } ?: "Google sign-in failed"
          },
        )
      },
    )
  }

  fun signOut() {
    backend.signOut()
    _state.value = AuthUiState.SignedOut
  }

  /** Splash entry: restore a persisted session, if the backend holds one. */
  fun checkSession() {
    val uid = backend.currentUid()
    _state.value = if (uid != null) AuthUiState.SignedIn(uid) else AuthUiState.SignedOut
  }

  /** The signed-in user, or null when signed out. The source of truth
   *  [checkSession] reads, and the services layer's view of the session. */
  fun currentUid(): String? = backend.currentUid()
}
