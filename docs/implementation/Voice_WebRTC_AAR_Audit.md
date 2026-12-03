# WebRTC AAR audit (R21) — `io.github.webrtc-sdk:android:150.7871.09`

- **Date:** 2026-12-02
- **Scope:** the one-off supply-chain audit required by **R21** before the V1 voice code
  merges. It checks the exact artifact pinned by `docs/adr/0004-v1-voice-stack.md`; it does
  not test audio between devices.
- **Result:** **PASS** for the artifact itself. Two follow-ups remain outside this audit:
  the two-device audio spike, and shipping the licence notices listed below.
- **Artifact:** `io.github.webrtc-sdk:android:150.7871.09`, packaging `aar`, from Maven
  Central.
- **Upstream release:** `webrtc-sdk/android` tag `v150.7871.09`, published 2026-11-26
  (`https://github.com/webrtc-sdk/android/releases/tag/v150.7871.09`).

## Integrity

| Check | Value |
|---|---|
| AAR size | 49,182,999 bytes (~46.9 MiB) |
| SHA-256 | `a8698a45acc3e796b0a37b1abc89f662527c52093f473320428e55c0ca67c905` |
| SHA-1 | `9bb8c31b48f946125ef3f467ee2f8240a9014ff3` |
| Maven Central SHA-1 | `9bb8c31b48f946125ef3f467ee2f8240a9014ff3` — **matches** |
| Gradle module metadata | none published (`.module` returns 404); plain POM only |
| POM runtime dependencies | **none** (the POM declares no `<dependencies>`) |

The checksum was taken from the `.aar.sha1` file Maven Central publishes beside the
artifact, then compared with a locally computed SHA-1. A matching checksum proves the
download is the file Maven Central recorded; it does not by itself prove the publisher is
trustworthy. The publisher identity is therefore recorded separately below.

## Publisher and licence

- **POM:** `url` and `scm` point to `https://github.com/webrtc-sdk/android`; developer id
  `webrtc-sdk`.
- **POM licence:** **BSD-3-Clause**.
- **Upstream repository `LICENSE`:** **MIT** (Copyright (c) 2023 WebRTC SDKs).
- The AAR's own `AndroidManifest.xml` header says the files are covered by a BSD-style
  licence, and the binary is the WebRTC native stack, which is BSD-3-Clause upstream. The
  repository's MIT licence covers the SDK's build wrapper.
- **Both are permissive.** The safe reading is that the shipped AAR contains BSD-3-Clause
  WebRTC code with an MIT-licensed wrapper, so the app should carry **both** notices.
- **Release gate — DONE for the in-app surface.** The notices are recorded in
  `docs/legal/THIRD_PARTY_NOTICES.md` and shipped as `res/raw/third_party_notices.txt`,
  reachable from `Settings → Third-party notices`. Only the Play Console Data safety
  declaration remains an owner task before publishing.

## What is inside the AAR

`AndroidManifest.xml` (plain XML, 629 bytes):

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="org.webrtc">
  <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="23" />
</manifest>
```

- **No permissions**, **no services**, **no receivers**, **no providers**, **no activities**.
  The app's own manifest declares `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS` and
  `ACCESS_NETWORK_STATE`; none of them come from this AAR.
- `minSdkVersion="21"`, below the app's `minSdk 26`, so no manifest merge conflict.

Native libraries (`jni/`):

| ABI | `libjingle_peerconnection_so.so` | ELF class | `PT_LOAD` alignment |
|---|---:|---|---|
| `arm64-v8a` | 12,298,352 bytes | 64-bit | `0x4000` (16 KiB) |
| `armeabi-v7a` | 6,813,356 bytes | 32-bit | `0x1000` (4 KiB) |
| `x86` | 12,825,448 bytes | 32-bit | `0x1000` (4 KiB) |
| `x86_64` | 16,173,840 bytes | 64-bit | `0x4000` (16 KiB) |

- All four Android ABIs are present, so the app will not fail to load `libjingle` on a
  normal phone or either emulator architecture.
- The 64-bit libraries' **loadable segments are 16 KiB-aligned**, which is the Android 15+
  / Play 16 KiB page-size requirement. (The 32-bit libraries use 4 KiB, which is correct for
  32-bit devices.)
- The ELF `DT_NEEDED` entries are only the normal Android system libraries:
  `libEGL.so`, `libdl.so`, `libm.so`, `liblog.so` and `libc.so`. No unexpected
  third-party `.so` is bundled and no non-public platform library is a hard dependency.
  (Printable strings also mention `libandroid.so` and `libnetd_client.so`; neither is in
  the dynamic dependency list, so neither must resolve at load time.)

Java classes (`classes.jar`, 1,070,498 bytes):

- Only two package roots: `org/webrtc` and `org/jni_zero`.
- The APIs the V1 code uses are present: `PeerConnectionFactory`, `PeerConnection`,
  `AudioSource`, `AudioTrack`, `MediaConstraints`, and
  `org.webrtc.audio.JavaAudioDeviceModule`.
- No `R.txt`, `proguard.txt`, consumer rules or licence file is packaged in the AAR.

## How it was checked

1. Download the AAR and its `.sha1` from Maven Central.
2. Compute SHA-256 and SHA-1 locally; compare SHA-1 with Maven Central.
3. Unpack the AAR and inspect every file.
4. Read `AndroidManifest.xml` directly (it is plain XML, not binary).
5. List `classes.jar` entries and confirm the expected `org.webrtc` APIs exist.
6. Parse each ELF file's program headers and check `PT_LOAD` alignment.
7. Parse each ELF file's `.dynamic` section and list its `DT_NEEDED` entries.
8. Read the POM, the upstream release, and the repository `LICENSE`.

The commands used are ordinary downloads, `tar` extraction, `Get-FileHash`, `aapt`/XML
inspection and a small ELF header reader. No device, Firebase project or credential was
needed.

## Packaging check (debug APK)

The dependency is wired through `:services`, which `:app` already consumes, so this also
checks that the AAR survives Android packaging:

- `:app:assembleDebug` — **BUILD SUCCESSFUL**.
- APK size: **68,603,531 bytes** (~65.4 MiB), a debug universal APK with all four ABIs.
- `aapt dump badging`: `native-code: 'arm64-v8a' 'armeabi-v7a' 'x86' 'x86_64'`.
- `zipalign -c -P 16 -v 4`: all four `libjingle_peerconnection_so.so` entries report
  **`(OK)`**, and the APK reports **`Verification succesful`** — the packaged libraries keep
  their 16 KiB alignment.
- The manifest declares `RECORD_AUDIO` but marks the microphone as
  **not required** (`uses-feature-not-required`), so a device without a microphone can still
  install the game and play text-only rooms.

The debug APK is large because it is universal. A Play App Bundle splits native libraries by
ABI; direct universal APKs and CI artifacts remain large.

## Device check (single emulator)

A headless AVD was created on `D:\AndroidAvd` (`estemshan_demo_d`, Pixel 6, Android 16 /
API 36, `x86_64`) because the C: drive did not have the required ~7.4 GB. The single-device
instrumented test `WebRtcVoiceEngineDeviceTest` then ran on it:

- `:services:connectedDebugAndroidTest` with that class only — **1 test, 0 failures,
  0 errors, 0 skipped** (suite 3.279 s, test 0.846 s).
- Logcat evidence: `NativeLibrary: Loading native library: jingle_peerconnection_so`,
  `JavaAudioDeviceModule: createAudioDeviceModule`, and the factory's signaling, network and
  worker threads all reported ready.
- The test asserts the microphone starts closed, opens only while push-to-talk is held, and
  closes again on release.

This proves the pinned AAR's native library loads and its audio device module can be created
on a real Android runtime, and that the PTT mute is mechanical. It does **not** prove audio
capture, playback, or that two devices can hear each other. The emulator overrides the audio
sample rate to 8 kHz, which is an emulator limitation, not production behaviour. The
two-device spike remains the gate before room integration.

A second instrumented test, `VoiceSessionLoopbackDeviceTest`, then ran two real WebRTC legs
in that same process using the production `VoiceSession` negotiation code:

- **1 test, 0 failures, 0 errors, 0 skipped** (2.812 s).
- Real offer → answer → trickled ICE; both peer connections reached `CONNECTED`; the callee
  received a remote `AudioTrack`.
- After push-to-talk was held, WebRTC reported `bytesSent > 0` on the offerer and
  `bytesReceived > 0` on the callee, and the microphone recorded for the duration.
- Logcat: `WebRtcAudioRecordExternal: verifyAudioConfig: PASS`, record START → STOP.

This verifies the audio path and the negotiation code end to end **within one device**.
Firebase signaling and two physical devices were still separate gates at that point; no
claim about cross-device audio was made there.

## Signaling check (Firebase emulators)

`RtdbVoiceSignalingDeviceTest` then ran two **signed-in Firebase users** against the local
Auth and Realtime Database emulators, with the published UID-scoped rules loaded by
`firebase-tools` into the emulator's default namespace:

- **1 test, 0 failures, 0 errors, 0 skipped** (6.515 s).
- Caller and callee exchanged real SDP and ICE through
  `voice/{roomId}/peers/{uid}`; both peer connections reached `CONNECTED`; the callee got
  a remote audio track; `bytesSent > 0` and `bytesReceived > 0` were asserted; logcat shows
  record START → `verifyAudioConfig: PASS` → STOP.
- No Firestore document was written by the voice path.

Two real defects were found by this gate and fixed in the production code:

1. All-digit candidate keys (`"0"`, `"1"`) are coerced into a JSON **array** by Realtime
   Database, which then crashes `getValue(Map::class.java)`. `VoiceSignal.isPublishable()`
   now refuses such keys, and the test uses `c0`, `c1`, …
2. Firebase's bean mapper treated `isPublishable()` as a writable `publishable` property
   and emitted meaningless fields. `RtdbVoiceSignaling` now writes an explicit map and reads
   known children explicitly, and logs a cancelled read instead of silently ignoring it.

The debug database URL was also corrected to the emulator's default namespace
`demo-test-ci-default-rtdb`; using a custom namespace silently loads **no rules** and
would make the local auth check meaningless.

The remaining gate is **two physical Android devices**. All signaling, negotiation and
audio-path gates have now passed locally; no claim of cross-device audio is made here.

## Room integration (2026-12-03)

- The waiting room now owns one `RoomVoiceSession`: a push-to-talk control, muted by default,
  open only while held. `VoiceRoomPeers` picks the local user plus at most three others; a
  fifth speaker sees "voice unavailable now". Ranked never reaches this screen.
- Signaling is now **directed** — `voice/{room}/peers/{from}/to/{to}` — so each of up to four
  speakers has a distinct signal node. `DirectedVoiceSignalingDeviceTest` verified delivery
  to the addressed peer against the emulator's published rules (1 test, 0 failures).
- Runtime `RECORD_AUDIO` is requested from the room; denial shows an honest unavailable
  state, never a mic open. Permission is checked before the engine is created.
- The three earlier voice instrumented tests still pass after the refactor, and the full
  CI-equivalent Gradle build is green.
- `ThreePeerVoiceDeviceTest` then ran the **full three-speaker mesh** on the emulator: six
  WebRTC peer connections, all three offer/answer exchanges, all six legs `CONNECTED`, and
  `bytesSent > 0` / `bytesReceived > 0` on every pair. **1 test, 0 failures** (3.25 s).
- **CI gate (2026-12-03):** PR #204's `instrumented` job was cancelled at the 35-minute cap
  because the workflow started only `firestore,auth,functions`: the new voice tests pointed
  `FirebaseDatabase.useEmulator` at port 9000, so `await()` blocked with no server. Fixed by
  adding `database` (port 9000, `database.rules.json` = the published UID-scoped voice rules)
  to `firebase.json` and to the `--only` list and readiness probe of the Android emulator jobs,
  bounding the awaits with `withTimeout(10_000)` and each voice test with a 90 s timeout, and
  limiting the Gradle step to 25 minutes. All five voice device tests pass locally against the
  repo's own `firebase.json` emulator set.
- **Not yet verified:** two physical devices and carrier/NAT behaviour. Everything that can
  be checked locally is now green; the devices remain the release gate.

## Risks and limits

- **Size:** the AAR is ~47 MiB and contains four ABIs. A universal APK grows accordingly;
  Play App Bundle splits by ABI, but direct APKs and CI artifacts stay large. Revisit ABI
  filters only if the size becomes a real distribution problem.
- **Supply chain:** this is a community republish, not an official Google Maven artifact.
  The exact version is pinned and checksum-verified, and the fallbacks are documented in
  ADR 0004. A future upgrade must repeat this audit rather than float the version.
- **No audio proof:** this audit says the binary is the expected, complete, correctly
  aligned WebRTC build. It does **not** prove that two devices can hear each other. That is
  the separate spike.
- **No TURN:** symmetric-NAT pairs will fail to connect in V1; this is the accepted
  ADR 0004 state, not an artifact defect.
- **Licence ambiguity:** the POM and repository `LICENSE` disagree (BSD-3 vs MIT); both are
  permissive and both notices should ship, as recorded above.

## Decision

Keep `io.github.webrtc-sdk:android:150.7871.09` pinned. R21's artifact audit is satisfied;
the remaining gates are the two-device audio spike and the licence-notice surface before
release.
