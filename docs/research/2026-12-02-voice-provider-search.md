# Voice provider search — deep pass against the owner's V1 voice conditions

- **Date:** 2026-12-02 (all external accesses below are this date).
- **Revision:** this is the **deep-pass replacement** of the first draft of this file. Corrections to that draft are collected in §"What changed from the first pass".
- **Scope:** research only. No production code, rules, gradle or configuration were changed; no commit, push or deploy was made. Unrelated untracked files under `docs/design/` were not touched.
- **Question source:** `docs/NATIVE_V1_PLAN_AND_ESTIMATE.md` lines 97–104 (V1–V5), 1158 and 1292 (R21); `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` O-12 / Q42; `docs/decisions/2026-12-01-owner-scope-and-stage0-rulings.md` (ruling 7 + 2026-12-02 voice follow-up + 2026-12-02 D6 follow-up); `docs/decisions/OPEN_QUESTIONS.md` O-12.

---

## Question

Find a voice provider / stack that **literally** matches all seven owner conditions, from **primary sources only** (official docs, pricing pages, Maven Central metadata/POMs, project repositories), with 2026-12-02 information.

| # | Condition | Repo quote / authority |
|---|---|---|
| 1 | Android Kotlin, audio-only, push-to-talk only, muted by default | `docs/NATIVE_V1_PLAN_AND_ESTIMATE.md`: "V1 — Push-to-talk ONLY. Hold/touch-to-speak; **muted by default.** No open mic, no always-on" [S2] |
| 2 | Casual rooms and matches started from them only; never Ranked; max 4 speakers, one mesh | same: "V2 — Casual rooms only … **Ranked play ships with no voice**" and "V3 — Max 4 speakers per room" [S2]; re-confirmed for V1 in [S3] |
| 3 | HARD $0 — no paid SDK, no metered minutes, no card/billing activation, no usage charges | same: "V4 — Hard $0 constraint. No paid SDK, no metered minutes, no credit card on file, no usage-based billing" [S2] |
| 4 | No recording, transcription or server-side audio storage; audio peer-to-peer; signaling carries only connection metadata | [S3] (2026-12-02 voice follow-up) |
| 5 | Signaling should reuse the existing Firebase stack; Spark, no Blaze; Firestore rules frozen | [S2] V4 "signaling over existing Firebase"; [S3]; frozen-rules constraint is a standing owner ruling |
| 6 | Free public STUN acceptable; TURN deferred to v1.1; symmetric-NAT pairs may show "unreachable" | [S2] V4, [S3] |
| 7 | No static shared secret for service auth | [S3] 2026-12-02 D6 follow-up; `SEED_SERVICE_TOKEN` replaced by Firebase service identity + allow-list |

---

## Method

1. Re-read the conditions of record in the repo (quoted above).
2. Checked every named managed vendor's **official** pricing/billing page for per-minute charges and card requirements.
3. Checked open-source/self-hosted candidates' **own repositories** for their actual architecture (media plane, signaling server, runtime stack, licence).
4. Checked **Maven Central metadata and POMs directly** for all three WebRTC AAR candidates, not a secondary blog.
5. Checked the **actual app build file** (`native/app/build.gradle.kts`) to see which Firebase products are really present.
6. Checked **Firebase's own FAQ** for Spark-plan RTDB limits.

Primary sources are quoted in §Sources. Unverified claims are labelled, never guessed.

---

## Literal PASS / FAIL table

Legend: **PASS** = the primary source literally satisfies the condition. **FAIL** = contradicted by a primary source. **N/A** = not applicable. "Partial" is not a PASS.

### A. Self-built: pinned WebRTC AAR + Firebase Realtime Database signaling + public STUN

| # | Verdict | Evidence |
|---|---|---|
| 1 | **PASS** | AAR exposes the `org.webrtc` native API used from Kotlin; audio-only tracks are supported. App is Kotlin (`native/app`). |
| 2 | **PASS** | Mesh of at most four peers is an application-level choice; no Ranked code path is involved. |
| 3 | **PASS** | AAR is a published binary on Maven Central with a permissive licence and no account/key/billing. Firebase Spark is "No payment method needed" [S1]. Public STUN is a published address, not a service subscription. |
| 4 | **PASS** | WebRTC media is peer-to-peer; signaling we write carries SDP/ICE only. Nothing records or stores audio. |
| 5 | **PASS with owner action** | Firebase Auth + RTDB rules are the intended signaling channel. **But see §Firebase reality check: RTDB is not currently enabled in this app** — enabling it is an owner step, and Firestore cannot be used because its rules are frozen. |
| 6 | **PASS** | `stun:stun.l.google.com:19302` appears in official WebRTC docs; no TURN in V1. |
| 7 | **PASS** | Firebase ID tokens + RTDB rules; no static secret. |

**Overall: the only literal all-7 match.**

### B. Voxal (open-source P2P PTT project) — new candidate examined in this pass

| # | Verdict | Evidence |
|---|---|---|
| 1 | **FAIL as a library for us** | Mobile shell is **Capacitor 8** running a vanilla-JS frontend in a WebView, not a native Kotlin WebRTC implementation. Kotlin usage would mean embedding its whole app shell, not using a library [S11]. |
| 2 | **Partial** | Room/mesh concept fits, but the app is a standalone product with its own UI/rooms. |
| 3 | **PASS (no media server for audio)** | "Pure P2P voice (WebRTC full-mesh audio) — never routed through a media server, under any setting"; MIT licence [S10]. Optional Cloudflare Realtime SFU is **video-only** and would not be enabled. |
| 4 | **PASS** | "Audio is encrypted between devices (DTLS-SRTP) and never passes through a media server"; its optional SFU "never touches voice" [S10][S11]. |
| 5 | **FAIL** | Signaling is **PeerJS with a PeerServer** ("public server by default (self-hostable)"), not Firebase RTDB [S11]. |
| 6 | **Partial** | It does support TURN/STUN; TURN credentials are "short-lived … minted for anonymous users" — a backend function we do not want in V1. |
| 7 | **PASS** | No static shared secret is described for the basic setup. |

**Verdict: NOT a provider and NOT a usable Android library for this app.** It is valuable as an **architecture proof**: a maintained, MIT-licenced project showing that push-to-talk, full-mesh audio, no media server and no account actually work in production. Its signalling role (PeerJS server) is exactly the role our Firebase RTDB would fill; its host-migration protocol is useful reading, but it is not a dependency we should add.

### C. Managed vendors — Agora, Twilio, Daily, LiveKit Cloud, Stream (GetStream), 100ms

| Vendor | HARD $0 | P2P / no media server | No recording/transcription by default | Card / billing activation |
|---|---|---|---|---|
| Agora | **FAIL** — "First 10,000 combined RTC minutes free every month", then "$0.59 per 1,000 minutes" [S12] | **FAIL** — managed RTC media service | **FAIL** — recording is a metered product | Paid account = card/top-up/contract; free minutes still metered [S12] |
| Twilio | **FAIL** — trial credit, then metered usage [S13] | **FAIL** | **FAIL** | Trial needs no card; usage is billed |
| Daily | **FAIL** — metered minutes [S14] | **FAIL** | **FAIL** | **Unverified** — official pricing page did not state the card policy; not claimed either way |
| LiveKit Cloud | **FAIL** — metered minutes [S15] | **FAIL** — SFU media service | **FAIL** | Free tier says no card required, still not $0 |
| Stream | **FAIL** — metered [S16] | **FAIL** | **FAIL** | Free tier says no card required, still not $0 |
| 100ms | **FAIL** — metered [S17] | **FAIL** | **FAIL** | **Requires a Stripe payment method** — directly contradicts "no credit card on file" |

**Every managed vendor fails conditions 3 and 4.** No further comparison is needed.

### D. Self-hosted / other open-source — Jitsi, MiroTalk, PeerJS

| Candidate | Verdict | Reason |
|---|---|---|
| Jitsi | **FAIL** | Requires a JVB/SFU backend of its own, outside Firebase Spark; media is not a native Android mesh we control [S18]. |
| MiroTalk | **FAIL** | Web app needing its own server; a paid one-time licence applies for closed-source use [S18]. |
| PeerJS | **FAIL for native Kotlin** | JavaScript library + a PeerServer. It is the signaling layer used by Voxal, not an Android audio SDK [S11]. |

---

## Firebase reality check (new in this pass)

The app **does not currently use Realtime Database**. `native/app/build.gradle.kts` lines 203–213 declare:

```kotlin
implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
implementation("com.google.firebase:firebase-auth-ktx")
implementation("com.google.firebase:firebase-firestore-ktx")
implementation("com.google.firebase:firebase-functions-ktx")
implementation("com.google.firebase:firebase-crashlytics")
// no com.google.firebase:firebase-database-ktx
```

Consequences:

1. "Signaling over the existing Firebase stack" needs a **new product enabled**: Firebase Realtime Database in the `made---estimation-card-game` project, plus its own rules. This is an **owner/console action**, not something code alone can do. (It is a Firebase console change, not a Cloudflare change — still, no change is made here without approval.)
2. Firestore **cannot** be reused for signaling: its rules are frozen by owner ruling. Copying the official Firebase WebRTC codelab (which uses Firestore) is therefore forbidden.
3. On the **Spark plan, RTDB has a hard limit of 100 simultaneous connections that cannot be raised** [S1]; 1 GB stored and 10 GB/month downloaded. A four-person room uses four connections, so ~25 such rooms concurrently is the ceiling. This must be measured before launch and surfaced in the UI if hit. Blaze is forbidden by the owner, so there is no paid fallback.
4. RTDB rules must scope signaling writes to the signed-in user (Firebase Auth UID), consistent with condition 7 — no static secret.
5. **Does this cost Firestore "reads"? No.** Firestore's Spark quota is 50,000 document reads and 20,000 writes **per day** [S24]; Realtime Database is charged as storage (1 GB free) plus outbound traffic (10 GB/month free), **not per document read** [S23]. Firebase also states that no-cost quotas apply per product and that exceeding one product's quota shuts off **that specific product** [S25]. Voice signaling in RTDB therefore consumes **zero** Firestore reads, and its own metadata is a few KB per player — far below 10 GB/month. The binding limit remains the 100 simultaneous connections, not reads or cost. If the project turns out to be on Blaze rather than Spark (the older Cloud Functions/D5 conflict), this must be re-read before launch.

---

## Verdict

**The only stack that literally matches all seven conditions remains the self-built one:** a pinned WebRTC Android AAR (`org.webrtc` API) + Firebase Realtime Database with its own rules on Spark + free public `stun:stun.l.google.com:19302`, no media vendor, no recording, no transcription, no audio storage, TURN deferred to v1.1.

This is not a new provider — it is the 2026-09-21 decision of record (V1–V5), re-confirmed by the owner on 2026-12-02 (O-12 closed). This deep pass confirms that no managed vendor satisfies HARD $0 and no open-source alternative satisfies native-Kotlin + Firebase-signalling at the same time. The artifact choice, the "no Firestore writes" rule and the accepted connection ceiling are recorded in `docs/adr/0004-v1-voice-stack.md`.

**Two owner actions are attached to the verdict:**

- **A1 — enable Realtime Database** in the Firebase project and define its rules (Firestore rules untouched). Without this, the chosen stack cannot be built.
- **A2 — accept the Spark 100-connection ceiling** as a V1 launch limit, with a UI/telemetry path for "room full / signalling unavailable". This is an acceptance of a known limit, not a new scope decision.

---

## WebRTC artifact recommendation (corrected in this pass)

**Primary — RECOMMENDED:**

```kotlin
dependencies {
    implementation("io.github.webrtc-sdk:android:150.7871.09")
}
```

- Coordinates: `io.github.webrtc-sdk:android:150.7871.09`, packaging `aar`, on Maven Central [S6][S7].
- Currency: Maven metadata lists a continuous release line from `104.5112.03` up to `150.7871.09`, `<lastUpdated>20261126052758</lastUpdated>` — i.e. explicitly numbered modern WebRTC milestones, last refreshed 2026-11-26 [S6]. This is materially newer than the two artifacts named in the historical R21 text.
- Licence: the published POM declares **The 3-Clause BSD License** [S7]; the repository's own `LICENSE` file says **MIT** [S8]. Both are permissive; the discrepancy is between the build scripts (repo MIT) and the published binary (POM BSD-3-Clause). **The ADR must record that the published AAR is governed by the POM's BSD-3-Clause declaration** and that the one-off audit checks the AAR's actual embedded notice.
- No account, API key, licence server, card or billing is involved.
- Use the plain `android` artifact: the `android-prefixed` / `android-prefixed-stripped` variants only matter when another dependency also ships `org.webrtc` [S8], which is not the case today.
- Pin the exact version — no floating `+` — and record the choice in an ADR (R21) [S2].

**Plan-named fallback 1:**

```kotlin
implementation("com.infobip:google-webrtc:1.0.48246t")
```

- Maven Central metadata: `<latest>1.0.48246t</latest>`, `<lastUpdated>20260729094115</lastUpdated>` [S9]; POM declares the **Apache Software License, Version 2.0** and `aar` packaging [S9b].
- Its version line (`1.0.35502` … `1.0.48246t`) is an older WebRTC revision series and does not carry explicit modern milestone numbers; keep it as a fallback, not the default.

**Plan-named fallback 2:**

```kotlin
implementation("io.getstream:stream-webrtc-android:1.3.10")
```

- Metadata: `<latest>1.3.10</latest>`, `<lastUpdated>20250911112714</lastUpdated>` [S20]; POM says "Stream WebRTC pre-built core library for Android", **Apache-2.0** [S21].
- Coordinate correction: the repo's shorthand "GetStream's `webrtc-android`" is the **GitHub project**; on Maven Central the artifact is `stream-webrtc-android`. `io.getstream:webrtc-android` does not exist (404) [S20].

**Do not use:** `org.webrtc:google-webrtc` — the historical `1.0.32006` coordinate is "no longer resolvable from Google's Maven (Bintray sunset)" per R21 [S2]; the metadata URL returns 404 [S22].

---

## What changed from the first pass

1. **Artifact recommendation changed.** First pass recommended `com.infobip:google-webrtc:1.0.48246t`. The direct Maven Central check found `io.github.webrtc-sdk:android:150.7871.09` — a current, actively published, permissively licensed `org.webrtc` AAR. Infobip and GetStream are retained as audited fallbacks.
2. **New Firebase finding.** First pass treated RTDB as "existing Firebase stack". The actual `build.gradle.kts` shows Firestore, not RTDB; enabling RTDB and accepting the 100-connection Spark ceiling are now explicit owner actions.
3. **New candidate assessed.** Voxal was examined as a possible ready-made solution and rejected as a dependency (Capacitor/JS + PeerJS), while credited as an architecture proof.
4. **Licence detail.** The webrtc-sdk POM (BSD-3-Clause) and repo LICENSE (MIT) disagree; recorded rather than smoothed over.
5. **Firestore-read question answered.** Voice signaling in Realtime Database consumes zero Firestore reads; the two products have separate quotas. Verified against Firebase's own billing, Firestore quota and pricing-plan pages [S23–S25].

---

## Open risks (not resolved by this research)

1. **NAT traversal.** Without TURN, direct sockets often cannot be established; symmetric-NAT pairs show `unreachable`. Accepted for V1 by the owner; must be a UI state, not a bug. TURN stays v1.1.
2. **Spark connection ceiling.** 100 simultaneous RTDB connections, not raisable on Spark [S1]. Measure before launch; no paid fallback is permitted.
3. **Firestore rules frozen.** Do not copy the Firestore-based Firebase codelab.
4. **Artifact audit (R21).** Audit the AAR once, verify its embedded licence notice, pin checksum/version, record in an ADR; swap to a fallback if it fails.
5. **No support SLA.** A self-built stack has no vendor support. The plan's "two devices, one audio track" day-1 spike remains the right first integration step [S2].
6. **Play Console data safety.** `RECORD_AUDIO` and the privacy declaration must match actual behaviour; PTT and "muted by default" must be demonstrably true.
7. **Public STUN best-effort.** No SLA or rate-limit guarantee is published for `stun:stun.l.google.com:19302`.
8. **Free-tier terms can change.** Vendors' "no card" allowances are contractual, not permanent; revisiting them needs a new owner ruling.
9. **Credentials.** Winning stack uses Firebase Auth ID tokens + RTDB rules — no static shared secret, consistent with the D6 follow-up. Managed vendors would each add their own key/token surface.
10. **Unverified item.** Daily.co's official pricing page did not state whether its free tier requires a card; not claimed either way. Agora's main and RTC-detail pages quote different per-minute figures; both are quoted as published, not reconciled.

---

## Sources

- **S1** — Firebase, "Realtime Database FAQ and troubleshooting" — https://firebase.google.com/docs/database/faq-and-troubleshooting (accessed 2026-12-02). Quoted: "The Spark pricing plan limit is 100 and cannot be raised"; "Each Realtime Database instance has limits on the number of write operations per second … approximately 1000 write operations per second."
- **S2** — Repo: `docs/NATIVE_V1_PLAN_AND_ESTIMATE.md` lines 97–104, 1158, 1292 (accessed 2026-12-02). Quoted V1–V5, R21: "`org.webrtc:google-webrtc:1.0.32006` is **no longer resolvable from Google's Maven** … Use a Maven Central republish such as `com.infobip:google-webrtc` … pin an exact version, audit the artifact once, and record the choice in an ADR."
- **S3** — Repo: `docs/decisions/2026-12-01-owner-scope-and-stage0-rulings.md` (ruling 7, voice follow-up 2026-12-02, D6 follow-up 2026-12-02); `docs/decisions/OPEN_QUESTIONS.md` O-12 (accessed 2026-12-02).
- **S4** — Repo: `native/app/build.gradle.kts` lines 203–213 (read 2026-12-02). Firebase BOM 33.7.0, auth, firestore, functions, crashlytics; no `firebase-database-ktx`.
- **S6** — Maven Central metadata, `io/github/webrtc-sdk/android/maven-metadata.xml` — https://repo1.maven.org/maven2/io/github/webrtc-sdk/android/maven-metadata.xml (accessed 2026-12-02). Quoted: `<latest>150.7871.09</latest>`, `<lastUpdated>20261126052758</lastUpdated>`.
- **S7** — Maven Central POM, `io/github/webrtc-sdk/android/150.7871.09/android-150.7871.09.pom` — https://repo1.maven.org/maven2/io/github/webrtc-sdk/android/150.7871.09/android-150.7871.09.pom (accessed 2026-12-02). Quoted: `<name>WebRTC Android SDK</name>`, `<name>The 3-Clause BSD License</name>`.
- **S8** — GitHub `webrtc-sdk/android` README and LICENSE — https://github.com/webrtc-sdk/android, https://raw.githubusercontent.com/webrtc-sdk/android/main/LICENSE (accessed 2026-12-02). Quoted: `implementation 'io.github.webrtc-sdk:android:150.7871.09'`; "MIT License, Copyright (c) 2023 WebRTC SDKs"; prefixed/stripped variants described.
- **S9** — Maven Central metadata, `com/infobip/google-webrtc/maven-metadata.xml` — https://repo1.maven.org/maven2/com/infobip/google-webrtc/maven-metadata.xml (accessed 2026-12-02). Quoted: `<latest>1.0.48246t</latest>`, `<lastUpdated>20260729094115</lastUpdated>`.
- **S9b** — Maven Central POM, `com/infobip/google-webrtc/1.0.48246t/google-webrtc-1.0.48246t.pom` (accessed 2026-12-02). Quoted: `<name>Google's WebRTC Android library</name>`, `<name>The Apache Software License, Version 2.0</name>`.
- **S10** — GitHub `ErwannRobin/Voxal` README — https://raw.githubusercontent.com/ErwannRobin/Voxal/main/README.md (accessed 2026-12-02). Quoted: "Pure P2P voice (WebRTC full-mesh audio) — never routed through a media server, under any setting"; "Push-to-talk first UX"; "No mandatory backend (optional presence only)"; "MIT".
- **S11** — Voxal `docs/architecture.md` — https://raw.githubusercontent.com/ErwannRobin/Voxal/main/docs/architecture.md (accessed 2026-12-02). Quoted: "Signaling topology: star (host ↔ peers via PeerJS DataConnection)"; "Signaling server: PeerJS public server by default (self-hostable)"; "Mobile shell | Capacitor 8 (iOS + Android)"; "Frontend | Vanilla HTML/CSS/JS"; "an SFU … never applied to audio".
- **S12** — Agora, "Billing policies" and "Pricing" — https://docs.agora.io/en/introduction/billing/billing-policies, https://www.agora.io/en/pricing/ (accessed 2026-12-02). Quoted: "10,000 free minutes every month"; "$0.59 per 1,000 minutes"; "Paid accounts … Added a credit card …".
- **S13–S17** — Official pricing/billing pages for Twilio, Daily, LiveKit Cloud, Stream and 100ms (accessed 2026-12-02), as quoted in the first pass of this research; 100ms explicitly requires a Stripe payment method. Daily's card policy remained unverified.
- **S18** — Official project documentation for Jitsi, MiroTalk and PeerJS (accessed 2026-12-02), as summarised in the first pass: each requires a server outside Firebase Spark; MiroTalk additionally has a paid licence for closed-source use.
- **S20** — Maven Central metadata, `io/getstream/stream-webrtc-android/maven-metadata.xml` — https://repo1.maven.org/maven2/io/getstream/stream-webrtc-android/maven-metadata.xml (accessed 2026-12-02). Quoted: `<latest>1.3.10</latest>`, `<lastUpdated>20250911112714</lastUpdated>`.
- **S21** — Maven Central POM, `io/getstream/stream-webrtc-android/1.3.10/stream-webrtc-android-1.3.10.pom` (accessed 2026-12-02). Quoted: "Stream WebRTC pre-built core library for Android"; "The Apache Software License, Version 2.0".
- **S22** — Google Maven metadata check for `org.webrtc:google-webrtc` returned 404 (accessed 2026-12-02), consistent with R21 [S2].
- **S23** — Firebase, "Understand Realtime Database billing" — https://firebase.google.com/docs/database/usage/billing (accessed 2026-12-02). Quoted: "When your project is on the no-cost Spark pricing plan, then you're not billed for your usage of Realtime Database. You get no-cost usage that includes 1 GB of data storage and 10 GB/month of data downloads"; "Firebase bills for the data you store in your database and all outbound network traffic at the session layer (layer 5) of the OSI model".
- **S24** — Firebase, "Usage and limits | Firestore" — https://firebase.google.com/docs/firestore/quotas (accessed 2026-12-02). Quoted: "Document reads | 50,000 per day"; "Document writes | 20,000 per day"; "Cloud Firestore allows exactly one free database per project".
- **S25** — Firebase, "Firebase pricing plans" — https://firebase.google.com/docs/projects/billing/firebase-pricing-plans (accessed 2026-12-02). Quoted: "No-cost usage quotas apply at the project-level, not at the app-level or for individual resources"; "your project's usage of that specific product will be shut off for the remainder of that month".

---

## ملخص بالعربية المصرية

النتيجة بعد بحث أعمق: **مفيش مزوّد تجاري يطابق شروطك حرفيًا** — كلهم بيحسبوا دقائق أو بيطلبوا كارت، وبيمرّروا الصوت على سيرفراتهم. وحتى **Voxal** (تطبيق مفتوح المصدر بيعمل P2P وPTT فعليًا) مش ممكن نستخدمه كمكتبة: هو تطبيق كامل بيشتغل بـ Capacitor/JavaScript وPeerJS، مش كوتلن أصيل ولا Firebase. بس هو دليل إن الفكرة شغالة.

**الستاك الوحيد المطابق:** WebRTC عادي على أندرويد + Firebase Realtime Database للوساطة + STUN مجاني — من غير أي مزوّد ميديا، من غير تسجيل، ومن غير Blaze.

**تصحيح مهم عن التقرير الأول:** أحسن مكتبة مش `com.infobip` (دي قديمة)، لكن **`io.github.webrtc-sdk:android:150.7871.09`** — حديثة (M150)، على Maven Central، مرخّصة BSD-3-Clause في الـ POM (وMIT في المستودع)، من غير حساب ولا كارت. نثبّت النسخة بالاسم ونعمل ADR.

**حاجتين لازم تعملهم قبل أي كود:** (1) تفعّل Realtime Database في مشروع Firebase وتعمل لها قواعدها — التطبيق دلوقتي بيستخدم Firestore بس وقواعد Firestore مجمدة؛ (2) تقبل إن Spark بيسمح بـ **100 اتصال متزامن بس** (≈25 غرفة من 4 لاعبين) ومفيش Blaze كبديل — نعرض ده كحالة "الغرفة ممتلئة/الوساطة مش متاحة" مش كـ bug.

مستني إذنك أدفع التقرير أو أبدأ خطوات المالك.

وسؤال "الميك هيأكل قراءات Firestore؟": **لا** — Firestore كوتاها ٥٠ ألف قراءة/يوم، والـ Realtime Database بتحسب تخزين وتنزيل مش قراءات، والكوتا بتاعة كل منتج مستقلة. يعني بيانات الصوت مش هتلمس دفتر المباريات خالص. ومسجّل كده في `docs/adr/0004-v1-voice-stack.md`.
