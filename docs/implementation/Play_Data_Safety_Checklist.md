# Play Console Data safety — V1 owner checklist

> **What this is:** a short form in Play Console where you tell Google and the player what
> data the app collects, why, who receives it, and how the player can delete it. It appears
> on the store listing before download. A wrong answer can block release or get the app
> removed. This file is a reading of the **current V1 code**, not legal advice — the final
> answers are the owner's.

**Date:** 2026-12-03 (reviewed after an independent checklist critique) ·
**Branch:** `docs/v1-scope-reconciliation`

## 0. Two blockers before you submit the form

1. **The account-deletion URL in the app is dead.** `SettingsScreen.kt` points to
   `https://ehabsayed2794.github.io/demo-test/account-deletion/`. On 2026-12-03 both that
   URL and `https://ehabsayed2794.github.io/demo-test/` returned **HTTP 404**, and GitHub's
   Pages API returned 404 (no Pages site). The file exists at
   `docs/account-deletion/index.html` and was committed as `247de69`, but nothing is serving
   it. **Decide and publish a live URL before release**, then update `SettingsScreen.kt` if
   the URL changes. Options: enable GitHub Pages on `main` with `/docs` as source, or serve
   it from the existing Firebase Hosting / Vercel site. Do not put a 404 URL in Play Console.
2. **No published privacy-policy URL exists.** `docs/release/play-listing.md` has a skeleton
   and `docs/implementation/Stage0_E13_Play_Policy_Report.md` lists it as an open item; a
   draft page is now at `docs/privacy/index.html`, but it still needs the owner's legal
   entity/contact details and must be published at a stable public URL.

## 1. What the app actually does (source of truth)

| Area | Behaviour in code |
|---|---|
| Sign-in | Anonymous sign-in, or email + password. Firebase Auth stores a UID and, for email users, the email address. The password is handled by Firebase Auth; the app never stores it. |
| User ID | A Firebase Auth UID is created for **every** player, anonymous or not. The Room screen prints player ids, so other members of the same room see them. |
| Device / installation ID | `com.google.firebase:firebase-installations:18.0.0` is on the release classpath (via Auth and Crashlytics). Firebase generates an installation id used by Crashlytics and the callable auth path; the app never reads or displays it. |
| Game data | Firestore stores rooms, ready flags, matches, profile and stats, keyed by UID. |
| Voice | Push-to-talk **only in casual rooms and matches started from them, never Ranked**. The mic is closed until the player holds the control. Opus/WebRTC audio goes device-to-device (peer-to-peer). No recording, no transcription, no server-side audio storage, no paid voice vendor, no TURN in V1. |
| Voice signaling | SDP/ICE metadata under `voice/{roomId}/peers/{uid}/to/{uid}` in Firebase Realtime Database. ICE candidates can contain IP addresses. The node is removed on a normal leave and via `onDisconnect` if the app drops. |
| Crash reports / diagnostics | Crashlytics is on in `qa`/`release`, off in `debug`. It sends crash logs and diagnostic/device data to Firebase. |
| Analytics / ads / purchases | No Firebase Analytics, no ad SDK, and no Play Billing/IAP in this build. Do **not** declare these until they actually ship. |
| Other permissions | `INTERNET`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `ACCESS_NETWORK_STATE`. The microphone is declared **not required** for install — text-only play still works. |
| Deletion | In app: Settings → Delete account. Public page intended, currently **not live** (see §0). |

## 2. Suggested answers by category

`Optional?` means: can a player use the app without providing it? `Shared?` follows Play's
distinction between **service providers** (Google/Firebase processing on our behalf) and
**other third parties**.

| Play Console item | Collected? | Optional? | Shared? | Purpose / wording |
|---|---|---|---|---|
| **Email address** | **Yes** — email sign-in users only | **Yes** — anonymous sign-in exists | Service provider: Firebase Auth | Authentication / account sign-in. Anonymous players have no email. |
| **User ID** | **Yes** — every player | **No** — required for play | Visible to other players in the same room; Google/Firebase as service provider | Authentication, room roster, game state, voice signaling. |
| **Device or other IDs** | **Yes** | **No** — generated automatically | Service provider: Firebase / Google | Firebase Installation ID used by Crashlytics and callable auth; never shown to the player. |
| **App activity / User-generated content** | **Yes** | **No** for players; room data is required to play | Other players in the same room; Firebase as service provider | Room codes, ready flags, bids/plays, stats — running multiplayer games and leaderboards. |
| **Audio** | **Yes** | **Yes** — text-only play works without granting the mic | Other players in the same room (peer-to-peer), not a vendor | "Microphone audio is used only while the player holds the talk control, is sent directly to the other players in the room, and is not recorded, transcribed, or stored on our servers." |
| **IP address / Network info** | **Yes** | **No** for online play | Other players in the same room via signaling; Firebase as service provider | WebRTC ICE candidates in voice signaling can contain IP addresses; they are removed when the room session ends. No analytics SDK collects IPs. |
| **Crash logs** | **Yes** — qa/release | **No toggle in-app** — always on in those builds | Service provider: Firebase Crashlytics | Diagnosing crashes and app stability. |
| **Diagnostics** | **Yes** — qa/release | **No toggle in-app** | Service provider: Firebase Crashlytics | Device/app diagnostic data for stability. |
| **Location, contacts, photos, phone number, purchase history** | **No** | — | — | Nothing in this build reads them. Update the form if cosmetics/IAP ships. |
| **Shared with third parties** | See rows above | — | **No independent ad/analytics vendor.** Firebase/Google is a service provider. Player-to-player visibility is your call when you read the exact form wording. | Google's classification of "other players seeing UIDs" is not something this file can decide. |
| **Encrypted in transit** | **Yes** | — | — | Firebase Auth/Firestore/RTDB use HTTPS/TLS; WebRTC media uses DTLS-SRTP. The only `http://` endpoints are the **debug emulator** (`10.0.2.2`), which is not the shipped release build. Verified against release Firebase options in `FirebaseModule.kt` and `app/build.gradle.kts`. |
| **Deletion available** | **Yes** once §0 is fixed | — | — | In-app Settings → Delete account + a live public deletion page. Voice signaling nodes are removed on leave/disconnect. |

## 3. Steps in Play Console (do them yourself)

1. Fix §0 first: publish the deletion page and the privacy policy, then copy their live URLs.
2. Open **Play Console → the app → Policy and programs → Data safety**.
3. For each category above, choose **Collected / Not collected** and **Shared / Not shared**,
   then pick the purpose from the dropdown (or "Other" with our wording).
4. Enter the retention explanation from section 2. Keep it short and factual.
5. Set **Data deletion**: in-app path = Settings → Delete account; web URL = the **live** URL
   from §0 (do not paste the current 404).
6. Add the privacy-policy URL in the store-listing policy field.
7. Answer **Yes** for encryption in transit after confirming the release build.
8. Save, then open the store-listing preview and read the generated Data safety section as a
   player would. If anything sounds wrong, fix the answers before publishing.
9. Revisit this form if TURN, recording/transcription, ads, IAP or an analytics SDK is added.

## 4. Owner confirmation before publishing

- [ ] Deletion page is live and returns HTTP 200; `SettingsScreen.kt` uses that URL.
- [ ] Privacy policy is live at a stable public URL and linked in Play Console.
- [ ] The account-deletion callable really removes the Auth identity and game data.
- [ ] I checked the exact Play Console wording for Audio, IP address and player visibility.
- [ ] I saved the declaration and reviewed the store-listing preview.
