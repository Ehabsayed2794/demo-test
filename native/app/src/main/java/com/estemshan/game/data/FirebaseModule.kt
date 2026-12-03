package com.estemshan.game.data

import android.content.Context
import android.util.Log
import com.estemshan.game.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.ktx.auth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ktx.database
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.ktx.functions

/**
 * Firebase bootstrap. No google-services.json is committed and no
 * google-services plugin is applied: options are built in code.
 *
 * Debug builds talk to the Firebase Emulator Suite (10.0.2.2 = host loopback
 * from an Android emulator) against a dummy project. Release builds talk to
 * the REAL project, from BuildConfig fields injected by
 * app/build.gradle.kts (firebase-release.properties, CI secrets, or the
 * committed defaults — see the resolution order documented there).
 *
 * S3 fixed here: previously every build type initialized the dummy
 * "demo-test-ci" project, and this comment claimed release talked to the
 * real one. It did not. Release now builds real options, and if the Android
 * app id was never supplied it fails loudly (see PLACEHOLDER_APP_ID) instead
 * of silently pointing at a project that does not exist.
 */
object FirebaseModule {

  const val EMULATOR_HOST = "10.0.2.2"
  const val AUTH_EMULATOR_PORT = 9099
  const val FIRESTORE_EMULATOR_PORT = 8080

  /** V1 voice signaling (ADR 0004). Not started by the existing emulator script. */
  const val DATABASE_EMULATOR_PORT = 9000

  /**
   * S61 — the Functions emulator's HTTP port (firebase.json). Debug only:
   * release talks to real Cloud Functions, and S61's Spark constraint forbids
   * ever deploying them, so the callable is only ever exercised through this.
   */
  const val FUNCTIONS_EMULATOR_PORT = 5001

  /**
   * S61 — a placeholder that is still a *well-formed* Firebase web API key
   * (`A` + 38 [A-Za-z0-9_-] chars, the shape `Utils.isValidApiKeyFormat`
   * requires). The Emulator Suite never checks this value, but the client
   * SDKs check its FORMAT: every `FirebaseFunctions` call carries a
   * Firebase-Instance-ID-Token, and `FirebaseInstanceId`'s required-options
   * check rejects a malformed key with "Please set a valid API key" before
   * the request is ever sent. The id is minted locally (firebase-iid's Store
   * is SharedPreferences only), so this costs no network round trip, and the
   * emulator ignores that header in any case. Never a real key.
   */
  private const val EMULATOR_API_KEY = "AIza00000000000000000000000000000000000"

  // Correctly-shaped but obviously unpopulated: the project number is real
  // (261597513798), the Android app id is all zeros. The owner replaces it
  // via native/firebase-release.properties or a CI secret.
  private const val PLACEHOLDER_APP_ID =
    "1:261597513798:android:00000000000000000000000000000000"
  private const val TAG = "FirebaseModule"

  @Volatile
  private var initialized = false

  @Synchronized
  fun init(context: Context, useEmulator: Boolean = BuildConfig.USE_EMULATOR) {
    if (!initialized) {
      if (FirebaseApp.getApps(context).isEmpty()) {
        val options = if (useEmulator) {
          // Debug: dummy project; the Emulator Suite ignores credentials,
          // but the API key still has to be well-formed or the Functions
          // SDK rejects every callable client-side (see EMULATOR_API_KEY).
          FirebaseOptions.Builder()
            .setApplicationId("1:000000000000:android:0000000000000000000000")
            .setApiKey(EMULATOR_API_KEY)
            .setProjectId("demo-test-ci")
            // Realtime Database needs an explicit URL before useEmulator can
            // run. The namespace must be the emulator's default
            // (`demo-test-ci-default-rtdb`): that is where firebase-tools
            // loads database.rules.json, so a custom namespace would run with
            // open rules and silently defeat the auth check.
            .setDatabaseUrl(
              "http://$EMULATOR_HOST:$DATABASE_EMULATOR_PORT?ns=demo-test-ci-default-rtdb",
            )
            .build()
        } else {
          if (BuildConfig.FIREBASE_APP_ID == PLACEHOLDER_APP_ID) {
            Log.w(
              TAG,
              "Release Firebase appId is the PLACEHOLDER. Populate " +
                "native/firebase-release.properties (firebase.applicationId) " +
                "or the FIREBASE_APP_ID CI secret with the Android app id " +
                "from the Firebase console. Auth/Firestore calls will fail " +
                "until then — this warning exists so it cannot be silent.",
            )
          }
          FirebaseOptions.Builder()
            .setApplicationId(BuildConfig.FIREBASE_APP_ID)
            .setApiKey(BuildConfig.FIREBASE_API_KEY)
            .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
            // Voice signaling only (ADR 0004) — Firestore is untouched.
            .setDatabaseUrl(BuildConfig.FIREBASE_DATABASE_URL)
            .build()
        }
        FirebaseApp.initializeApp(context, options)
      }
      initialized = true
    }
    if (useEmulator) {
      Firebase.auth.useEmulator(EMULATOR_HOST, AUTH_EMULATOR_PORT)
      Firebase.firestore.useEmulator(EMULATOR_HOST, FIRESTORE_EMULATOR_PORT)
      // S61: the timeout resolver's callable. useEmulator must be called once
      // before any getHttpsCallable, the same as the other two.
      Firebase.functions.useEmulator(EMULATOR_HOST, FUNCTIONS_EMULATOR_PORT)
      // V1 voice signaling. Debug only; qa/release use the real database.
      Firebase.database.useEmulator(EMULATOR_HOST, DATABASE_EMULATOR_PORT)
    }
  }

  val auth: FirebaseAuth get() = Firebase.auth
  val db: FirebaseFirestore get() = Firebase.firestore

  /** V1 voice signaling (ADR 0004). Realtime Database, never Firestore. */
  val database: FirebaseDatabase get() = Firebase.database

  /** S61 — the Functions instance the timeout resolver's callable hangs off. */
  val functions: FirebaseFunctions get() = Firebase.functions
}
