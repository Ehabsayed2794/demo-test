# ADR 0004 — V1 voice stack: pinned WebRTC AAR, Realtime Database signaling, no Firestore writes

- **Status:** **ACCEPTED** on scope, vendor and billing by the owner (2026-12-02; O-12 closed in
  `docs/decisions/OPEN_QUESTIONS.md` and `docs/decisions/2026-12-01-owner-scope-and-stage0-rulings.md`,
  voice follow-up). The WebRTC artifact below is the **selected implementation choice** for R21;
  the Firebase plan was verified **Spark** by the owner on 2026-12-02, and the one-off AAR audit
  passed on 2026-12-02 (`docs/implementation/Voice_WebRTC_AAR_Audit.md`). The two-device audio
  spike and the licence-notice surface remain before release.
- **Date:** 2026-12-02
- **Decides:** which WebRTC Android artifact V1 voice uses, where its signaling lives, and what
  voice is forbidden to write. It does **not** re-open provider, scope or billing: those were
  settled in 2026-09-21 (V1–V5) and re-confirmed on 2026-12-02.
- **Related:** R21 in `docs/NATIVE_V1_PLAN_AND_ESTIMATE.md` lines 1158/1292; O-12 / Q42 in
  `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md`; research report
  `docs/research/2026-12-02-voice-provider-search.md`; R21 audit record
  `docs/implementation/Voice_WebRTC_AAR_Audit.md`; 2026-12-02 D6 service-identity follow-up
  (no static shared secret).

## Context

The owner re-confirmed the 2026-09-21 voice decisions of record: **push-to-talk only, muted by
default; casual rooms and matches started from them only, never Ranked; at most four speakers;
hard $0 with pure WebRTC on Android, free public STUN and signaling over the existing Firebase
stack; no recording, transcription or server-side audio storage; no paid voice vendor.** The
remaining technical task was R21: pin and audit a WebRTC artifact.

The 2026-12-02 research (primary sources only) found that:

1. Every managed vendor (Agora, Twilio, Daily, LiveKit Cloud, Stream, 100ms) is metered and
   relays media through its own servers, so each fails hard $0 and peer-to-peer simultaneously.
2. The open-source P2P PTT project Voxal proves the architecture but is a Capacitor/JavaScript
   application with PeerJS signaling, not a Kotlin library or Firebase signaling. It is a
   reference, not a dependency.
3. Three `org.webrtc` AARs are available on Maven Central; the most current is
   `io.github.webrtc-sdk:android:150.7871.09`, published continuously through 2026-11-26.
4. The app currently declares Firestore, Auth, Functions and Crashlytics but **no Realtime
   Database** dependency (`native/app/build.gradle.kts` lines 203–213). Firestore rules are frozen
   by owner ruling, so the official Firebase WebRTC codelab's Firestore-based signaling cannot be
   copied. Enabling Realtime Database is an owner/console action.
5. Firebase's own limits: Spark Firestore = 50,000 document reads/day and 20,000 writes/day;
   Spark Realtime Database = 1 GB stored, 10 GB/month downloaded and **100 simultaneous
   connections, which cannot be raised on Spark**. Realtime Database charges storage and outbound
   traffic, not per-document reads, so voice signaling there does not consume the Firestore quota.

## Decision

> **DECIDED — V1 voice is built, not bought.**
>
> - [x] **WebRTC artifact:** `io.github.webrtc-sdk:android:150.7871.09` — pinned exactly, on
>   Maven Central, `org.webrtc` API, `aar`. No floating `+`.
> - [ ] Fallback 1: `com.infobip:google-webrtc:1.0.48246t` (Apache-2.0, older WebRTC revision).
> - [ ] Fallback 2: `io.getstream:stream-webrtc-android:1.3.10` (Apache-2.0).
> - [ ] A managed voice vendor — **rejected**: metered billing and non-P2P media.
> - [ ] `org.webrtc:google-webrtc` — **rejected**: no longer resolvable from Google Maven (R21).
>
> **Signaling:** Firebase **Realtime Database** with its own security rules, scoped by the
> signed-in Firebase Auth UID. It carries SDP/ICE connection metadata only.
>
> **Forbidden:** no voice signaling document, SDP, ICE candidate or audio metadata in **Cloud
> Firestore**; Firestore rules are frozen and its free read quota must stay available to login
> and the game. No recording, no transcription, no server-side audio storage. No TURN in V1.
>
> **Transport:** free public STUN `stun:stun.l.google.com:19302`; audio peer-to-peer only.
>
> **Accepted ceiling:** the Spark limit of 100 simultaneous Realtime Database connections is a
> V1 launch constraint (~25 rooms of four). Exceeding it yields a "voice unavailable now" UI
> state, not a bug and not a billing event. Blaze is not an option under this decision.
>
> **Decided by:** the owner (2026-12-02 scope/vendor/billing); artifact and signaling placement
> recorded here under R21.

## Consequences

### Owner actions before implementation

- **A1 — enable Realtime Database — DONE by the owner, 2026-12-02.** Database created in
  `europe-west1` (Belgium) on Spark; the ADR's UID-scoped rules were published. Anonymous
  `GET /voice.json` returned **HTTP 401 `Permission denied`**. Firestore rules were not touched.
  Setup record: `docs/implementation/Voice_RTDB_Console_Setup.md`.
- **A2 — verify the plan — DONE, 2026-12-02.** The console shows **Spark / No-cost ($0/month)**.
  The older Cloud Functions/Blaze note (D5,
  `docs/decisions/2026-10-21-server-authority-and-owner-rulings.md`) remains a deployment item for
  S42, not a voice blocker. No billing change was made.

### Engineering consequences

- Pin the exact AAR version; the R21 one-off audit **passed on 2026-12-02** — checksum matches
  Maven Central, all four ABIs are present, the 64-bit `PT_LOAD` segments are 16 KiB-aligned, the
  manifest declares no permissions/components, and the expected `org.webrtc` APIs are present.
  Record: `docs/implementation/Voice_WebRTC_AAR_Audit.md`.
- Licence note: the published POM declares **BSD-3-Clause**, while the `webrtc-sdk/android`
  repository's `LICENSE` file says **MIT**. Both are permissive; the audit treats the native
  WebRTC code as BSD-3-Clause and the build wrapper as MIT, so **both notices must ship** in a
  user-accessible licences/notices surface before release. That surface now exists at
  `Settings → Third-party notices`; the exact notices are in
  `docs/legal/THIRD_PARTY_NOTICES.md`. The Infobip and GetStream fallbacks declare Apache-2.0.
- The app must add `com.google.firebase:firebase-database-ktx` and disconnect from Realtime
  Database when the player leaves the room, so the 100-connection budget is not wasted.
- Push-to-talk and "muted by default" must be demonstrably true at runtime; the Play Console
  `RECORD_AUDIO` disclosure must match actual behaviour.
- Symmetric-NAT pairs will show "unreachable" without TURN. This is an accepted V1 state, to be
  surfaced in the UI, not treated as a defect.
- The self-built stack has no vendor support SLA. The local legs of the "two devices, one
  audio track" spike have passed (one-device two-peer audio, then Firebase-authenticated
  signaling through Realtime Database emulators — see
  `docs/implementation/Voice_WebRTC_AAR_Audit.md`). The waiting room is now wired with a
  muted-by-default push-to-talk control and directed per-peer signaling. **Two physical
  devices remain** before room voice can be called proven; local tests now cover a full
  three-peer mesh but cannot prove carrier/NAT behaviour.

### What this ADR does not change

- Ranked stays voiceless; there is no recording, no transcription, no audio storage.
- No managed vendor, no credit card, no usage-based voice billing.
- No static shared secret: signaling uses Firebase Auth identity, consistent with the 2026-12-02
  D6 follow-up.
