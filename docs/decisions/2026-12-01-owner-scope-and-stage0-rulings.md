# Owner rulings of 2026-12-01 — Stage 0 gates and V1/V2 scope

- **Date:** 2026-12-01
- **Status:** DECIDED (owner answers given in chat on 2026-12-01, one question at a time)
- **Change class:** documentation only. No code, rules, configuration, cloud resource,
  deployment, commit or push accompanies this record.
- **Language:** English, matching the plan and the other decision records. Arabic user-facing
  strings remain a separate app concern.
- **Purpose:** resolve the remaining owner questions that block Stage 0 / V1 scope. Earlier
  records are left verbatim; where a ruling below changes them, that is stated explicitly.

## Rulings, in the order asked

| # | Question (plain language) | Owner ruling | Effect on earlier records |
|---|---|---|---|
| 1 | Create the real Cloudflare database now? | **Wait.** Do not provision D1 or touch a live Cloudflare account yet. | Confirms the owner-gated provisioning step in `Stage0_O06_PreLaunch_Checklist.md` item 2. |
| 2 | Must the "server forgets a match mid-game" check run on real Cloudflare before launch? | **Yes, it must.** Local evidence is not enough for that gate. | Keeps `Stage0_E9_Recovery_Report.md` §1.3's platform eviction leg open and required before launch. |
| 3 | Close the "do not merge the O-06 path" note now? | **No. Keep it open until ruling 2's real check passes.** | `Stage0_O06_PreLaunch_Checklist.md` item 7 stays open. Code already merged through PR #200 is not a substitute for the gate. |
| 4 | Fix R25 (post-settlement corrections) before launch? | **Yes.** The authority path must be taught to read corrections before launch. | Supersedes the "fail closed / owner waiver for V1" option in `Stage0_O06_PreLaunch_Checklist.md` item 3. |
| 5 | Link the new server's result to the player's profile screen before launch? | **Yes.** Approve the seed/export linking work before launch. | Approves the previously "recommended, not approved" D6 seed/export topology in `Stage0_O06_Profile_Snapshot_Design.md` and the export leg in `Stage0_O06_Export_Leg_Design.md`. |
| 6 | Add account deletion in V1? | **Yes.** Provide the in-app path and the web resource in V1. | Supersedes the Q6 "deferred / risk accepted" position in `docs/decisions/2026-10-20-profile-story-s75-and-firebase-free-plan.md` and the E13 risk note. |
| 7 | Resolve voice in rooms? | **Choose and approve a voice provider** so the original V1 voice plan can proceed. | Resolves the open O-12 question by requiring an owner-selected provider; no provider is named in this record. |
| 8 | Keep rule documents in English? | **Yes.** Rule documents stay English; Arabic remains in the app only. | Confirms the recommended option for O-18. |
| 9 | Is the cosmetic Shop in V1? | **No. The Shop moves to Version 2**, together with the already-deferred 3D characters. | **Supersedes for scope** `docs/decisions/2026-11-17-shop-3d-character-v1-scope.md`, which placed the cosmetic Shop in V1. All Shop economy/payment questions (X-2…X-5, S-1…S-12) become V2 questions. |
| 10 | Is profile editing (name/avatar) in V1? | **No. Deferred to Version 2.** | Closes S75 as a V2 story rather than a V1 one. The V1 profile remains name + avatar display only. |

## What this does not do

- It does **not** change the 2026-10-30 runtime decision (Cloudflare remains the chosen
  authority runtime). It only gates provisioning, the platform eviction check, corrections,
  and the profile link.
- It does **not** approve a voice vendor, a Shop currency, a Shop price, or an Egypt payout
  route. Those still need their own decisions in V2 (and voice needs one before V1 work starts).
- It does **not** deploy anything, create a Cloudflare database, run the emulator, open a PR,
  merge a PR, or change code, rules, strings or configuration.
- It does **not** revive Ranked in V1: `docs/decisions/2026-11-13-ranked-deferred-from-v1.md`
  still governs product scope.

## Consequences to be planned, not performed here

1. Before launch: run E9's real platform eviction check (ruling 2), keep the O-06 merge gate
   closed until it passes (ruling 3), wire R25 corrections (ruling 4), and link the authority
   result into the player profile (ruling 5).
2. In V1: add account deletion (ruling 6) and select a voice provider (ruling 7).
3. In V2: the cosmetic Shop, its economy/payment decisions, 3D characters, and profile editing.
4. Register rows O-12, O-18 and Q6 in `docs/decisions/OPEN_QUESTIONS.md` when the register is
   next updated; this record is the authority for those answers.

## Follow-up ruling, 2026-12-02 — service identity for the D6 substrate

The owner chose **option 2** of `docs/implementation/Stage0_O06_Profile_Snapshot_Design.md`
§"The auth question": the seed/export/ack routes accept a Firebase ID token minted for a
dedicated service account, verified through the Worker's existing RS256/JWKS verifier, with a
subject allow-list. **No static shared secret** is used for these routes. Implementation and
hermetic tests are in `native/worker`; the actual service-account identity and allow-list are
still an owner provisioning step, and no credential is stored in this repository.

## Follow-up ruling, 2026-12-02 — voice (O-12)

The owner re-confirmed the **2026-09-21 voice decisions of record** in
`docs/NATIVE_V1_PLAN_AND_ESTIMATE.md` §"Voice chat decisions of record":
**push-to-talk only**, muted by default; casual rooms (and matches started from them) only,
never Ranked; at most four speakers; **hard $0** with pure WebRTC on Android, free public STUN
and signaling over the existing Firebase stack; **no recording, transcription or server-side
audio storage**; no paid voice vendor. O-12 is therefore closed on vendor/billing/scope; the
remaining technical task is the pinned WebRTC artifact source (R21 of the current plan), not a
new provider decision. **Implementation record, 2026-12-02:** `docs/adr/0004-v1-voice-stack.md`
pins `io.github.webrtc-sdk:android:150.7871.09`, places signaling in Firebase Realtime Database
with its own rules, forbids voice writes in Firestore, and records the Spark 100-connection
ceiling as an accepted V1 limit. Enabling Realtime Database and verifying the Firebase plan
(Spark vs the older Cloud Functions/Blaze note) remain owner checks.
