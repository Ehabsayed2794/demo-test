package com.estemshan.game

import com.estemshan.game.data.AuthBackend
import com.estemshan.game.data.AuthIdentity
import com.estemshan.game.data.AuthRepository
import com.estemshan.game.data.AuthUiState
import com.estemshan.game.data.GoogleCredentialPort
import com.estemshan.game.data.accountLabel
import androidx.credentials.exceptions.GetCredentialCancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fake backend so these JVM tests never touch Firebase. */
private class FakeBackend(
  var anonymousResult: Result<String> = Result.success("uid-anon"),
  var emailResult: Result<String> = Result.success("uid-mail"),
  var signUpResult: Result<AuthIdentity> = Result.success(AuthIdentity("uid-new")),
  var googleResult: Result<AuthIdentity> = Result.success(AuthIdentity("uid-google")),
  var persistedUid: String? = null,
  var signOutCalls: Int = 0,
) : AuthBackend {
  var lastEmail: String? = null
  var lastSignUpEmail: String? = null
  var lastSignUpPassword: String? = null
  var lastGoogleToken: String? = null
  var googleTokenCalls: Int = 0

  override suspend fun signInAnonymously(): Result<String> = anonymousResult

  override suspend fun signInWithEmail(email: String, password: String): Result<String> {
    lastEmail = email
    return emailResult
  }

  override suspend fun createUserWithEmailAndPassword(
    email: String,
    password: String,
  ): Result<AuthIdentity> {
    lastSignUpEmail = email
    lastSignUpPassword = password
    return signUpResult
  }

  override suspend fun signInWithGoogleToken(idToken: String): Result<AuthIdentity> {
    lastGoogleToken = idToken
    googleTokenCalls++
    return googleResult
  }

  override fun currentUid(): String? = persistedUid

  override fun signOut() {
    signOutCalls++
  }
}

/** Fake ID-token source: no Credential Manager, no network, no Firebase. */
private class FakeGooglePort(
  var result: Result<String> = Result.success("google-id-token"),
) : GoogleCredentialPort {
  var calls: Int = 0

  override suspend fun getIdToken(): Result<String> {
    calls++
    return result
  }
}

/**
 * players/{uid} in memory: the cold-start label read only needs displayName,
 * and the rest of the port stays inert so this fake never pretends to be a
 * match or heartbeat.
 */
private class FakePlayerPort(
  var name: String? = null,
  var throws: Boolean = false,
) : com.estemshan.services.PlayerPort {
  var nameReads: Int = 0

  override suspend fun currentMatchId(uid: String): String? = null
  override suspend fun setCurrentMatchId(uid: String, matchId: String?) = Unit
  override suspend fun markActive(uid: String) = Unit

  override suspend fun displayName(uid: String): String? {
    nameReads++
    if (throws) throw RuntimeException("profile unreadable")
    return name
  }

  override suspend fun setDisplayName(uid: String, name: String): Boolean = true
}

class AuthRepositoryTest {

  @Test
  fun startsSignedOut() = runTest {
    val repo = AuthRepository(FakeBackend())
    assertEquals(AuthUiState.SignedOut, repo.state.value)
  }

  @Test
  fun anonymousSuccessSignsIn() = runTest {
    val repo = AuthRepository(FakeBackend())
    repo.signInAnonymously()
    assertEquals(AuthUiState.SignedIn("uid-anon"), repo.state.value)
  }

  @Test
  fun anonymousFailureSurfacesError() = runTest {
    val repo = AuthRepository(FakeBackend(anonymousResult = Result.failure(RuntimeException("nope"))))
    repo.signInAnonymously()
    val state = repo.state.value
    assertTrue(state is AuthUiState.Error)
    assertEquals("nope", (state as AuthUiState.Error).message)
  }

  @Test
  fun emailSuccessSignsInAndForwardsAddress() = runTest {
    val backend = FakeBackend()
    val repo = AuthRepository(backend)
    repo.signInWithEmail("a@b.c", "pw")
    assertEquals(AuthUiState.SignedIn("uid-mail", "a"), repo.state.value)
    assertEquals("a@b.c", backend.lastEmail)
  }

  @Test
  fun signOutResetsToSignedOut() = runTest {
    val backend = FakeBackend()
    val repo = AuthRepository(backend)
    repo.signInAnonymously()
    repo.signOut()
    assertEquals(AuthUiState.SignedOut, repo.state.value)
    assertEquals(1, backend.signOutCalls)
  }

  @Test
  fun checkSessionRestoresPersistedUid() = runTest {
    val repo = AuthRepository(FakeBackend(persistedUid = "uid-kept"))
    repo.checkSession()
    assertEquals(AuthUiState.SignedIn("uid-kept"), repo.state.value)
  }

  @Test
  fun checkSessionWithoutPersistedUidStaysSignedOut() = runTest {
    val repo = AuthRepository(FakeBackend(persistedUid = null))
    repo.checkSession()
    assertEquals(AuthUiState.SignedOut, repo.state.value)
  }

  // --- Cold-start label: own displayName read through the profile seam ------

  @Test
  fun checkSessionLoadsSavedDisplayNameThroughTheSeam() = runTest {
    val repo = AuthRepository(
      FakeBackend(persistedUid = "uid-kept"),
      players = { FakePlayerPort(name = "Khaled_X") },
    )
    repo.checkSession()
    assertEquals(AuthUiState.SignedIn("uid-kept", "Khaled_X"), repo.state.value)
  }

  @Test
  fun checkSessionFallsBackToUidLabelWhenNameIsMissingBlankOrUid() = runTest {
    // The uid fallback is what both identity surfaces render as Guest/ضيف;
    // the point is that a blank or uid-equal stored value is never a name.
    listOf(null, "", "   ", "uid-kept").forEach { stored ->
      val repo = AuthRepository(
        FakeBackend(persistedUid = "uid-kept"),
        players = { FakePlayerPort(name = stored) },
      )
      repo.checkSession()
      assertEquals("stored=$stored", AuthUiState.SignedIn("uid-kept"), repo.state.value)
    }
  }

  @Test
  fun checkSessionUnreadableProfileIsFailOpen() = runTest {
    val repo = AuthRepository(
      FakeBackend(persistedUid = "uid-kept"),
      players = { FakePlayerPort(throws = true) },
    )
    repo.checkSession()
    assertEquals(AuthUiState.SignedIn("uid-kept"), repo.state.value)
  }

  @Test
  fun checkSessionNeverReadsTheProfileWhenSignedOut() = runTest {
    val players = FakePlayerPort(name = "Sara")
    val repo = AuthRepository(FakeBackend(persistedUid = null), players = { players })
    repo.checkSession()
    assertEquals(0, players.nameReads)
  }

  @Test
  fun applyLabelReplacesTheSignedInLabel() = runTest {
    val repo = AuthRepository(FakeBackend())
    repo.signInAnonymously()
    repo.applyLabel("  Khaled_X  ")
    assertEquals(AuthUiState.SignedIn("uid-anon", "Khaled_X"), repo.state.value)
  }

  @Test
  fun applyLabelKeepsUidFallbackForBlankOrUid() = runTest {
    val repo = AuthRepository(FakeBackend())
    repo.signInAnonymously()
    repo.applyLabel("   ")
    assertEquals(AuthUiState.SignedIn("uid-anon", "uid-anon"), repo.state.value)
    repo.applyLabel("uid-anon")
    assertEquals(AuthUiState.SignedIn("uid-anon", "uid-anon"), repo.state.value)
  }

  @Test
  fun applyLabelIsNoOpWhenSignedOut() = runTest {
    val repo = AuthRepository(FakeBackend())
    repo.applyLabel("Sara")
    assertEquals(AuthUiState.SignedOut, repo.state.value)
  }

  // --- Q5: email/password sign-up -------------------------------------------------

  @Test
  fun signUpSuccessEntersExistingSignedInState() = runTest {
    val backend = FakeBackend(
      signUpResult = Result.success(AuthIdentity("uid-new", "Sara", "sara@example.com")),
    )
    val repo = AuthRepository(backend)
    repo.signUpWithEmail("sara@example.com", "pw123456")
    assertEquals(AuthUiState.SignedIn("uid-new", "Sara"), repo.state.value)
    assertEquals("uid-new", (repo.state.value as AuthUiState.SignedIn).uid)
    assertEquals("sara@example.com", backend.lastSignUpEmail)
    assertEquals("pw123456", backend.lastSignUpPassword)
  }

  @Test
  fun signUpFailuresSurfaceHumanReadableMessages() = runTest {
    val cases = listOf(
      "The password must be at least 6 characters." to "weak password",
      "The email address is already in use by another account." to "email already in use",
      "The email address is badly formatted." to "invalid email",
      "A network error (such as timeout or unreachable host) has occurred." to "network",
    )
    cases.forEach { (message, scenario) ->
      val repo = AuthRepository(FakeBackend(signUpResult = Result.failure(RuntimeException(message))))
      repo.signUpWithEmail("a@b.c", "pw")
      val state = repo.state.value
      assertTrue("$scenario must surface AuthUiState.Error", state is AuthUiState.Error)
      assertEquals(message, (state as AuthUiState.Error).message)
    }
  }

  @Test
  fun signUpFailureWithoutMessageUsesFallback() = runTest {
    val repo = AuthRepository(FakeBackend(signUpResult = Result.failure(RuntimeException())))
    repo.signUpWithEmail("a@b.c", "pw")
    assertEquals(AuthUiState.Error("Sign-up failed"), repo.state.value)
  }

  // --- Display label: displayName → email local-part → uid ------------------------

  @Test
  fun accountLabelHonoursFallbackOrder() {
    assertEquals("Sara", accountLabel("Sara", "sara@example.com", "uid-1"))
    assertEquals("sara", accountLabel(null, " sara@example.com ", "uid-1"))
    assertEquals("uid-1", accountLabel(null, null, "uid-1"))
    assertEquals("uid-1", accountLabel("  ", "@example.com", "uid-1"))
  }

  @Test
  fun signUpLabelPrefersDisplayName() = runTest {
    val repo = AuthRepository(
      FakeBackend(signUpResult = Result.success(AuthIdentity("uid-2", "Sara", "sara@example.com"))),
    )
    repo.signUpWithEmail("sara@example.com", "pw")
    val signedIn = repo.state.value as AuthUiState.SignedIn
    assertEquals("Sara", signedIn.label)
    assertEquals("uid-2", signedIn.uid)
  }

  @Test
  fun signUpLabelFallsBackToEmailLocalPart() = runTest {
    val repo = AuthRepository(
      FakeBackend(signUpResult = Result.success(AuthIdentity("uid-3", null, "sara@example.com"))),
    )
    repo.signUpWithEmail("sara@example.com", "pw")
    val signedIn = repo.state.value as AuthUiState.SignedIn
    assertEquals("sara", signedIn.label)
    assertEquals("uid-3", signedIn.uid)
  }

  @Test
  fun signUpLabelFallsBackToUidAsLastResort() = runTest {
    val repo = AuthRepository(FakeBackend(signUpResult = Result.success(AuthIdentity("uid-4"))))
    repo.signUpWithEmail("sara@example.com", "pw")
    val signedIn = repo.state.value as AuthUiState.SignedIn
    assertEquals("uid-4", signedIn.label)
    assertEquals("uid-4", signedIn.uid)
  }

  // --- Q5: Google sign-in (no account linking) -----------------------------------

  @Test
  fun googleSignInSuccessEntersSignedInWithLabel() = runTest {
    val google = FakeGooglePort()
    val backend = FakeBackend(
      googleResult = Result.success(AuthIdentity("uid-google", "Sara", "sara@gmail.com")),
    )
    val repo = AuthRepository(backend, google)
    repo.signInWithGoogle()
    assertEquals(AuthUiState.SignedIn("uid-google", "Sara"), repo.state.value)
    assertEquals("google-id-token", backend.lastGoogleToken)
    assertEquals(1, google.calls)
  }

  @Test
  fun googleSignInFailureSurfacesError() = runTest {
    val repo = AuthRepository(
      FakeBackend(),
      FakeGooglePort(Result.failure(RuntimeException("Google credential failed"))),
    )
    repo.signInWithGoogle()
    assertEquals(AuthUiState.Error("Google credential failed"), repo.state.value)
  }

  @Test
  fun googleSignInCancellationSurfacesError() = runTest {
    val repo = AuthRepository(
      FakeBackend(),
      FakeGooglePort(Result.failure(GetCredentialCancellationException())),
    )
    repo.signInWithGoogle()
    assertEquals(AuthUiState.Error("Google sign-in was cancelled"), repo.state.value)
  }

  @Test
  fun googleSignInMissingTokenSurfacesErrorWithoutCallingBackend() = runTest {
    val backend = FakeBackend()
    val repo = AuthRepository(backend, FakeGooglePort(Result.success("")))
    repo.signInWithGoogle()
    assertEquals(AuthUiState.Error("Google sign-in returned no ID token"), repo.state.value)
    assertEquals(0, backend.googleTokenCalls)
  }

  @Test
  fun googleSignInAfterGuestGetsANewUid() = runTest {
    // Owner ruling 2026-12-06 (T7): linking is UNSUPPORTED. A guest exchanging
    // a Google token is signed in as a NEW Firebase user; guest progress is
    // not carried over. The backend has no linking API at all (test below).
    val backend = FakeBackend(
      anonymousResult = Result.success("uid-guest"),
      googleResult = Result.success(AuthIdentity("uid-registered", null, "sara@gmail.com")),
    )
    val repo = AuthRepository(backend, FakeGooglePort())
    repo.signInAnonymously()
    assertEquals("uid-guest", (repo.state.value as AuthUiState.SignedIn).uid)
    repo.signInWithGoogle()
    val signedIn = repo.state.value as AuthUiState.SignedIn
    assertEquals("uid-registered", signedIn.uid)
    assertEquals("sara", signedIn.label)
    assertFalse(signedIn.uid == "uid-guest")
  }

  @Test
  fun authBackendHasNoAccountLinkingApi() {
    assertFalse(
      "V1 must not expose account linking",
      com.estemshan.game.data.AuthBackend::class.java.methods.any {
        it.name.contains("link", ignoreCase = true)
      },
    )
  }
}
