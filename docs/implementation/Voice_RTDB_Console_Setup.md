# V1 voice — owner steps to enable Realtime Database

- **Date:** 2026-12-02
- **Status:** **DONE 2026-12-02 (owner).** Database created in `europe-west1` (Belgium) on the
  Spark plan, the Step 2 rules published, and anonymous access verified as denied. Firestore
  rules were not touched and no billing change was made. The assistant performed only the
  documented read-only check.
- **Authority:** `docs/adr/0004-v1-voice-stack.md` (ADR 0004), O-12 closed in
  `docs/decisions/OPEN_QUESTIONS.md`, 2026-10-21 ruling H ("No Blaze").
- **Project:** `made---estimation-card-game` (`native/firebase-release.properties.template:21`,
  `native/app/build.gradle.kts:79`).
- **Goal:** give voice signaling its own Firebase Realtime Database, so **Cloud Firestore rules
  stay frozen** and Firestore's 50,000 reads/day stay available to login and the game.

## Completion record (owner, 2026-12-02)

- Plan confirmed in the console: **Spark / No-cost ($0/month)**.
- Database created in **`europe-west1` (Belgium)**; location cannot be changed later.
- Database URL: `https://made---estimation-card-game-default-rtdb.europe-west1.firebasedatabase.app`
- Initial mode: **locked**; the Step 2 rules were published.
- Read-only verification: `GET /voice.json` with no credentials returned **HTTP 401**
  `{"error":"Permission denied"}` — unauthenticated access is denied, as intended.
- Firestore location remains `me-central2` (Dammam) and its rules were **not** opened or edited.

---

## Step 0 — Confirm the plan (read only)

1. Open <https://console.firebase.google.com/> and select `made---estimation-card-game`.
2. Bottom-left: **Project settings** → **Usage and billing** (or the plan badge in the sidebar).
3. Expected: **Spark / No-cost plan**, "No payment method needed".

- If it says **Blaze**, **stop** and tell the owner. Do not change plans, do not add a card.
  The ADR's 100-connection ceiling was written for Spark and must be re-read before launch.
- Do not enable or disable anything on this screen.

## Step 1 — Create the database

1. Left menu: **Build** → **Realtime Database** → **Create Database**.
2. **Location:** choose the **same region as the existing Firestore database**. Look at
   **Build → Firestore Database → details/geography** first.
   - If you cannot tell which region Firestore uses, **stop and ask**. The location cannot be
     changed after creation.
   - Do **not** create a second database instance; Spark allows only one per project.
3. When asked about initial rules, choose **Start in locked mode** (do **not** choose test mode —
   test mode expires after 30 days and would leave the database public).
4. Press **Enable**.

## Step 2 — Paste the rules

1. Open **Realtime Database → Rules**.
2. Replace the entire editor content with the rules below, then press **Publish**.

```json
{
  "rules": {
    "voice": {
      "$roomId": {
        "peers": {
          "$uid": {
            ".read": "auth != null",
            ".write": "auth != null && auth.uid === $uid"
          }
        }
      }
    }
  }
}
```

What these rules mean, in plain terms:

- Only **signed-in** Firebase users can read or write voice signaling.
- A user can write **only their own** `$uid` node — they cannot forge another player's offer.
- There is deliberately **no** `.read` on the `voice` or `peers` root: a client reads each peer
  node by its known uid (uids come from the existing room membership), not by listing the tree.
- No rule anywhere grants access to Cloud Firestore. Its rules file is **not opened, not edited**.

## Step 3 — Send back two values

From **Realtime Database** overview, copy and send to the assistant:

1. the **database URL** (looks like `https://made---estimation-card-game-default-rtdb.<region>.firebasedatabase.app`);
2. the **region** shown for the database.

These are public configuration values (not secrets) and will be wired into the client. **Do not
send any token, password or service-account key.**

## Step 4 — Confirm the meters (read only)

Open **Realtime Database → Usage** and confirm you can see:

- **Connections** (Spark ceiling: 100),
- **Storage** (Spark: 1 GB),
- **Downloads** (Spark: 10 GB/month).

Nothing to configure here — this is just the dashboard we will watch later.

---

## What NOT to touch in this step

- Do not edit `firestore.rules` or any Firestore collection — frozen by owner ruling.
- Do not upgrade to Blaze, add a payment method, or enable billing.
- Do not enable test mode, anonymous public writes, or a second database instance.
- Do not enable TURN or any paid voice vendor.
- Do not deploy Cloud Functions as part of this step.

---

## How the app will use it (implementation note, not part of the console step)

Expected data shape — metadata only, never audio:

```
voice/{roomId}/peers/{uid}/
    sdp        : string   (offer / answer)
    candidates/{id} : string   (ICE candidate)
    updatedAt  : number
```

- The app must add `com.google.firebase:firebase-database-ktx` (the Firebase BOM `33.7.0`
  already manages the version) — code change, not part of this owner step.
- The client must attach `onDisconnect().removeValue()` to its own node, so a crashed or leaving
  player stops consuming one of the 100 connections' worth of room state immediately.
- The client must disconnect from Realtime Database when it leaves the voice room.
- **No SDP, ICE, room or audio data may be written to Firestore** (ADR 0004).

## Open items / risks recorded here

- **Region resolved 2026-12-02:** Firestore is in `me-central2` (Dammam); Realtime Database
  supports only `us-central1`, `europe-west1` and `asia-southeast1`, so it was created in
  `europe-west1` (Belgium), the closest of the three to Egypt and the Gulf. The two locations are
  independent by Firebase's own documentation. The `us-central1` mentions in
  `docs/research/2026-11-07-ranked-architecture-tco.md` are costing assumptions, not a recorded
  deployment region.
- **Abuse:** these rules allow any signed-in user to create signaling nodes under arbitrary room
  ids. That is acceptable for an invite-only launch; rate limiting / App Check is a later
  hardening item, not V1 scope.
- **Spark limits:** the connection ceiling and the "voice unavailable now" UI consequence are
  accepted in ADR 0004; exceeding a Spark storage/download quota shuts that product off until the
  next billing cycle, with no bill.

---

## ملخص بالعربية المصرية

الخطوة دي **إعداد بس** — أنا ما عملتش أي حاجة في Firebase.

1. افتح الكونسول → المشروع `made---estimation-card-game` → تأكد إن الخطة **Spark** (لو Blaze قف).
2. **Build → Realtime Database → Create Database**، واختار **نفس منطقة Firestore** (لو مش عارف قف واسألني)، واختار **Start in locked mode** مش test mode.
3. في تبويب **Rules** الصق القواعد اللي فوق واضغط **Publish**. القواعد بتسمح للمستخدم المسجّل يكتب **في بياناته هو بس**، ومفيش أي لمسة لـ Firestore.
4. ابعتلي **رابط الداتابيز والمنطقة** (مش أي كلمات سر).

بعد كده أقدر أبدأ الكود: المكتبة المثبّتة + اختبار "جهازين، صوت واحد".
