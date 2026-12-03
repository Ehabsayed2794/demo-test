# Play Console Data safety — V1 owner checklist

> **What this is:** a short form in Play Console where you tell Google and the player what
> data the app collects, why, who receives it, and how the player can delete it. It appears
> on the store listing before download. A wrong answer can block release or get the app
> removed. This file is a reading of the **current V1 code**, not legal advice — the final
> answers are the owner's.

**Date:** 2026-12-03 · **Branch:** `docs/v1-scope-reconciliation`

## 1. What the app actually does (source of truth)

| Area | Behaviour in code |
|---|---|
| Sign-in | Anonymous sign-in, or email + password. Firebase Auth stores a UID and, for email users, the email address. The password is handled by Firebase Auth; the app never stores it. |
| Game data | Firestore stores rooms, ready flags, matches, profile and stats, keyed by UID. Room codes and UIDs are visible to the other players in the same room (the Room screen prints player ids). |
| Voice | Push-to-talk **only in casual rooms and matches started from them, never Ranked**. The mic is closed until the player holds the control. Opus/WebRTC audio goes device-to-device (peer-to-peer). No recording, no transcription, no server-side audio storage, no paid voice vendor, no TURN in V1. |
| Voice signaling | SDP/ICE metadata under `voice/{roomId}/peers/{uid}/to/{uid}` in Firebase Realtime Database. ICE candidates can contain IP addresses. The node is removed on a normal leave and via `onDisconnect` if the app drops. |
| Crash reports | Crashlytics is on in `qa`/`release`, off in `debug`. It sends diagnostic/device data to Firebase. |
| Analytics / ads / purchases | No Firebase Analytics, no ad SDK, and no Play Billing/IAP in this build. Do **not** declare these until they actually ship. |
| Other permissions | `INTERNET`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `ACCESS_NETWORK_STATE`. The microphone is declared **not required** for install — text-only play still works. |
| Deletion | In app: Settings → Delete account. Public page: `https://ehabsayed2794.github.io/demo-test/account-deletion/` |

## 2. Suggested answers by category

Use these as the starting point; check the exact wording in the current Play Console UI.

| Play Console item | Answer | Why / wording to use |
|---|---|---|
| **Email address** | **Collected** (only for email sign-in users) | Purpose: authentication / account sign-in. Sent to Firebase Auth. Anonymous users have no email. |
| **User ID** | **Collected** | Firebase Auth UID. Purpose: authentication, game data, room roster, voice signaling. Visible to other players in the same room. |
| **App activity / User-generated content** | **Collected** | Room codes, ready state, bids/plays, stats. Purpose: running multiplayer games and leaderboards. Stored in Firestore. |
| **Audio** | **Collected** | Purpose: push-to-talk voice chat in casual rooms. Wording: "Microphone audio is used only while the player holds the talk control, is sent peer-to-peer to the other players in the room, and is not recorded, transcribed, or stored on our servers." |
| **IP address / Network info** | **Declare with care** | WebRTC ICE candidates in signaling can contain IP addresses; they are sent to the other players through Firebase Realtime Database and removed when the room session ends. The app has no analytics SDK collecting IPs. Ask the Play Console form how it wants this transient peer-to-peer use classified. |
| **Crash reports / Diagnostics** | **Collected** (qa/release builds) | Purpose: app stability. Handled by Firebase Crashlytics. |
| **Location, contacts, photos, phone number, purchase history** | **Not collected** | Nothing in this build reads them. If cosmetics/IAP ships later, update the form. |
| **Data shared with third parties** | **Yes — service providers** | Firebase Auth, Firestore, Realtime Database and Crashlytics process data on Google's infrastructure. Other players receive the room roster, game state and the peer-to-peer audio. Confirm whether Play wants service providers listed separately. |
| **Encrypted in transit** | **Yes** | Firebase uses HTTPS/TLS; WebRTC media uses DTLS-SRTP. |
| **Deletion available** | **Yes** | In-app Settings → Delete account plus the public deletion page above. Voice signaling nodes are removed on leave/disconnect. |
| **Delete on request / account deletion** | Point both URLs at the public page and the in-app path | Make sure the callable really removes the Auth identity and its Firestore data before publishing this claim. |

## 3. Steps in Play Console (do them yourself)

1. Open **Play Console → the app → Policy and programs → Data safety**.
2. For each category above, choose **Collected / Not collected** and **Shared / Not shared**, then
   pick the matching purpose from the dropdown (or "Other" with our wording).
3. Enter the retention explanation from section 2. Keep it short and factual.
4. Set **Data deletion**: in-app path = Settings → Delete account; web URL =
   `https://ehabsayed2794.github.io/demo-test/account-deletion/`.
5. Answer **Yes** for encryption in transit only after confirming with the release build.
6. Save, then open the store-listing preview and read the generated Data safety section as a
   player would. If anything sounds wrong, fix the answers before publishing.
7. Revisit this form if any of these change: TURN, recording/transcription, ads, IAP, or an
   added analytics SDK.

## 4. Owner confirmation before publishing

- [ ] I confirmed the release build's Firebase options point at the real project.
- [ ] I confirmed the account-deletion callable removes the Auth identity and game data.
- [ ] I confirmed the public deletion page is live.
- [ ] I checked the exact Play Console wording for Audio and IP address.
- [ ] I saved the declaration and reviewed the store-listing preview.
