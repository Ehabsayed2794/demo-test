// Phase 3 services module: RoomService + MatchService (Firestore
// transactions) + MatchAdapter (pure read-side sync interpreter).
//
// Layering per docs/specs/02-engine-api.md §6:
//   Engine → GameSession → MatchAdapter → MatchService → UI
// This module owns MatchAdapter + MatchService + RoomService and CONSUMES
// the engine (project(":engine")) and a GameSession seam (interfaces in
// session/, implemented elsewhere — see GameSessionPort). It is not yet a
// dependency of :app: the services are greenfield and nothing wires them
// into a screen yet, so an issue here cannot break the app build.
plugins {
  id("com.android.library")
  id("org.jetbrains.kotlin.android")
}

@Suppress("UnstableApiUsage")
android {
  namespace = "com.estemshan.services"
  compileSdk = 36
  buildToolsVersion = "35.0.0"

  defaultConfig {
    minSdk = 26
    targetSdk = 36
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // The debug/release BuildConfig fields below need the feature on —
  // AGP 8.7 defaults it off for library modules. Same as :app.
  buildFeatures {
    buildConfig = true
  }

  buildTypes {
    debug {
      // 10.0.2.2 is the host loopback as seen from the Android emulator,
      // matching :app's FirebaseModule. Instrumented tests run against a
      // Firestore emulator the CI job starts on the host.
      buildConfigField("boolean", "USE_EMULATOR", "true")
    }
    release {
      buildConfigField("boolean", "USE_EMULATOR", "false")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  kotlinOptions {
    jvmTarget = "17"
  }
}

dependencies {
  implementation(project(":engine"))

  // Firebase (BOM-managed, same versions as :app; no google-services
  // plugin — options are built in code).
  implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
  implementation("com.google.firebase:firebase-firestore-ktx")
  // V1 voice signaling (ADR 0004): SDP/ICE metadata only, never audio.
  // Deliberately Realtime Database, never Firestore — Firestore rules are
  // frozen and its 50k reads/day stay reserved for login and the game.
  implementation("com.google.firebase:firebase-database-ktx")
  // S61: the resolveDecisionTimeout callable. BOM-managed like the rest.
  implementation("com.google.firebase:firebase-functions-ktx")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

  // ADR 0004 / R21: pinned WebRTC AAR. Never float this version.
  implementation("io.github.webrtc-sdk:android:150.7871.09")

  testImplementation("junit:junit:4.13.2")
  testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

  androidTestImplementation("androidx.test:core:1.6.1")
  androidTestImplementation("androidx.test:runner:1.6.2")
  androidTestImplementation("androidx.test.ext:junit:1.2.1")
  androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

  // S20: firestore.rules requires request.auth != null on every match
  // write, so the instrumented suite signs four real anonymous users in
  // against the Auth emulator. Test-only — the library itself never
  // touches Auth (that is :app's job at wiring time).
  androidTestImplementation("com.google.firebase:firebase-auth-ktx")
}
