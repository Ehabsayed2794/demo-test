# Stage 0 — E13: Play policy for closed testing and account deletion

**Date:** 2026-11-05
**Status:** E13 research complete. This report is the written checklist the plan asks for.
**Question (plan of record):** *What does current Play policy require for closed testing and for
account deletion, and what risk does the V1 deferral carry?*
**Acceptance criterion (plan of record):** *Written checklist with source URLs and access date.*
**Sources accessed:** 2026-11-05. Every policy statement below is quoted or paraphrased from the
Google Play Help / policy pages listed in §11. No Play Console account was touched; no app was
submitted; no billing was enabled.

> **Scope note.** E13 verifies policy and states risk. It does **not** implement account deletion,
> recruit testers, or submit an app. Those are P10/G8 work. It also does not resolve Q6; it updates
> the risk with verified facts and leaves the business decision to the owner.

---

## 1. Verdict in one page

| Question | Answer | Confidence |
|---|---|---|
| Is the closed-testing requirement still **12 testers × 14 continuous days**? | **Yes.** Personal accounts created after **2023-11-13** must run a closed test with at least **12** testers opted in **continuously for the preceding 14 days** before applying for production access. | Primary page, accessed 2026-11-05 |
| Is the old **20-tester** figure still valid? | **No.** The current page says 12. The 20 figure is obsolete and must not be used. | Primary page |
| Does the 12-tester rule apply to organization accounts? | **No.** The rule is written for **personal** accounts created after 2023-11-13. Organization accounts are outside its wording (they have their own D-U-N-S/verification path). | Primary page |
| Is account deletion still **in-app + web**? | **Yes.** If the app allows account creation, it must provide an in-app path **and** a web resource where users can request deletion. | Primary page + User Data policy |
| Can "freeze"/"deactivate" replace deletion? | **No.** The policy says temporary deactivation, disabling, or "freezing" does **not** qualify as account deletion. | User Data policy |
| Is the V1 deferral compliant? | **No.** Q6 is a **recorded risk acceptance**, not an exemption. The policy is now verified and has been enforceable since 2024-05-31. | Q6 record + policy page |
| What is the biggest project risk? | **Tester count.** If the 2026-09-21 note that only **4 testers** were available is still true, G8 cannot be met. The 14-day clock only starts once 12 testers are continuously opted in. | Plan of record note |
| Does E13 close P10/G8? | **No.** It closes the research question. P10/G8 still need implementation, testers, console records, and production access. | — |

---

## 2. Closed testing — current requirements

### 2.1 Who it applies to

> "Google Play requires personal developer accounts created after November 13, 2023, to test their
> apps before those apps are eligible for distribution on Google Play."
> — *App testing requirements for new personal developer accounts* (source S1)

The page is worded **per app**: "test their apps before those apps are eligible", "run a closed test
for their app". Treat the requirement as applying to each app's first production-access application.
If the account already has production access for another app, confirm the current app's status in
Play Console before assuming the requirement is satisfied.

### 2.2 The threshold

> "Developers with personal accounts created after November 13, 2023, must run a closed test for
> their app with a minimum of **12 testers** who have been opted in **continuously for at least
> 14 days**."
> — S1

> "At least 12 testers must be opted in to your closed test when you apply for production access,
> and they must have been opted in continuously for the preceding 14 days."
> — S1

### 2.3 What "continuous" means

> "Testers who opt in, test for fewer than 14 days, and then opt out do not count toward the
> requirement. If a tester opts out and opts back in later, the 14 days must be consecutive to
> count toward the minimum requirement of 12 continuous opted-in testers."
> — S1, FAQ

Consequences:

- A tester who opts out on day 13 does not count; the count can drop below 12.
- A tester who opts out and back in restarts their own 14-day clock.
- Keep a buffer above 12. The project's own G8 wording says "fewer than 12 testers; clock reset" is
  a fail condition.

### 2.4 Tracks and what counts

| Track | Purpose | Access requirement | Counts toward the 12 × 14? |
|---|---|---|---|
| Internal testing | Up to 100 testers; quick QA; can start before app setup is complete | None | **No** — it is a separate track; internal testers are not eligible for closed/open testing while opted in to internal |
| Closed testing | Targeted group you control; the required pre-production test | Complete app setup | **Yes** — this is the track the requirement names |
| Open testing | Public test visible on Play | Only after production access | Not the qualifying track |
| Production | Public release | Closed test with 12 opted-in testers for 14 days, then production-access application | — |

Source: S1 (track table) and S2 (setup mechanics).

### 2.5 Production access application

After the 14 days:

1. Open the **Dashboard** in Play Console.
2. Click **Apply for production**.
3. Answer three sections: **About your closed test**, **About your app/game**, **About your
   production readiness**.
4. Submit; review "usually takes seven days or less, but can occasionally take longer".

The form asks for real evidence, not pleasantries:

- how easy it was to recruit testers;
- whether testers used all available features;
- whether usage matched expected production behavior;
- a summary of the feedback and how it was collected;
- target audience, value proposition, estimated first-year install range;
- changes made because of the closed test, and how production readiness was determined.

Source: S1.

### 2.6 What can still go wrong after 14 days

> "If your app requires additional testing, you may need to continue running your closed test.
> Reasons for required continued testing include having fewer than 12 opted-in testers or
> insufficient tester engagement during the testing period."
> — S1

So 12 × 14 is a **minimum**, not a guarantee. The application can be rejected and the test extended.
Plan for a buffer and for real engagement, not just opt-ins.

### 2.7 Setup mechanics that matter

- Closed testers can be managed by **email list** or **Google Group**. Limits: up to **200 lists per
  developer account**, **50 lists per track**, **2,000 testers per list**; Google Groups have no size
  limit. Source: S2.
- Closed-test apps are **not searchable** on Play; share the Play Store URL / opt-in link. Source: S2.
- The opt-in link only displays when the app status is **Published**; draft/pending apps do not show
  it. Source: S2.
- First-time test links can take **several hours** to become available. Source: S2.
- Testers **cannot leave public reviews** on test versions; provide a feedback URL/email and use
  private feedback. Source: S2.

### 2.8 Device verification (prerequisite for new personal accounts)

> "Starting in early 2024, developers with new personal accounts will be required to verify that
> they have access to a real Android mobile device using the Play Console mobile app before they can
> make their app available on Google Play."
> — S3

- Any **non-rooted physical Android device** running **Android 10 or later**.
- Verification takes **less than a minute**.
- The same device can verify multiple accounts.
- This is separate from the 12-tester test; it gates the account, not the app.

---

## 3. Account deletion — current requirements

### 3.1 When it applies

> "If your app allows users to create an account from within your app, our User data policy requires
> that it must also allow users to request for their account to be deleted."
> — *Understanding Google Play's app account deletion requirements* (S4)

> "If your app offers account creation in any part of the app experience, then you still need to
> offer app account deletion even if some features can be accessed without an account."
> — S4, FAQ

An "app account" is a unique user identity provided as a user-facing feature, generally with an
authentication mechanism (password, OTP, 2FA, biometric, SSO). Accounts created and operated
**offline** are not app accounts. Permanently private and enterprise device-management apps are
exempt. Source: S4.

**Project implication:** the native app currently has anonymous and email sign-in to an existing
account, with no Google sign-up (Q5). If V1 ships **any** account creation (email sign-up), the
deletion requirement applies. If V1 ships anonymous-only with no account creation, the requirement
may not apply — but that is a product-scope decision coupled to E11/P6, not a policy exemption to
assume.

### 3.2 The two paths

> "If your app enables account creation, you must:
> - provide users with an **in-app path** to delete their app accounts and associated data; **and**
> - provide a **web link resource** where users can request app account deletion and associated data
>   deletion."
> — S4, Overview

The web link must be entered in the **designated URL form field** in Play Console (Data safety).
Source: S5, Account Deletion Requirement.

### 3.3 Web resource requirements

> "The weblink must be **functional** (for example, loads without error), **relevant in scope** (for
> example, the pathway to request account deletion should be prominently featured and easily
> discoverable on the page) and **reference the app or developer name** (that is, as it appears on
> your store listing in Google Play). The user must be able to request deletion of their account
> through the pathway."
> — S4, FAQ

> "If the user needs to take additional steps before deleting their account (for example, canceling a
> subscription), this must be clearly outlined, and a support flow must be available for users to
> initiate."
> — S4, FAQ

> "If you plan to use existing privacy or data retention policies to fulfill this requirement, the
> data deletion section should be highlighted and reasonably prominent (for example, through an
> anchor link)."
> — S4, FAQ

The web path must work **without reinstalling the app**:

> "Some users may have already uninstalled your app or not be able to access your in-app experience
> ... your web resource should give users a way to request that their data be deleted without
> sending the user back to the app and requiring them to re-download it."
> — S4, FAQ

### 3.4 What must be deleted

> "When you delete an app account based on a user's request, you must also delete the user data
> associated with that app account."
> — S5, Account Deletion Requirement

> "All user data indicated as **collected** in your data safety section is within scope."
> — S4, FAQ

> "If your app relies on service providers to process user data, you should delete the data from your
> own servers and request the service provider to do the same."
> — S4, FAQ

Legitimate retention is allowed only if disclosed:

> "If you need to retain certain data for legitimate reasons such as security, fraud prevention, or
> regulatory compliance, you must clearly inform users about their data retention practices (for
> example, within your privacy policy)."
> — S5, Account Deletion Requirement

> "Temporary account deactivation, disabling, or 'freezing' the app account does **not** qualify as
> account deletion."
> — S5, Account Deletion Requirement

### 3.5 Timing

> "You should let users know what to expect and complete their requests within a reasonably quick
> period of time. Make sure to check with your legal advisors as laws and regulations in some
> countries impose specific requirements and restrictions concerning data deletion and retention."
> — S4, FAQ

The policy does not set one global number of days. The project should set and publish an SLA (e.g.
"within 30 days") and a confirmation step.

### 3.6 Data safety form and store listing

> "All developers must complete new Data deletion questions in the Data safety form on the App
> content page in Play Console."
> — S4, Overview

> "If there are issues with your answers to the Data deletion questions in your Data safety form, new
> submissions and app updates will be rejected in Play Console."
> — S4, Timeline

> "In order for your app to show the new [data deletion] badge, you must have an approved Data safety
> form, including the Data deletion questions in Play Console."
> — S4, Timeline

So the form is not paperwork after the fact: it gates submissions and updates, and it drives the
store listing's data-deletion area.

### 3.7 Privacy policy (adjacent but gating)

> "All apps must post a privacy policy link in the designated field within Play Console, and a
> privacy policy link or text within the app itself."
> — S5, Privacy Policy

> "Please make sure your privacy policy is available on an **active, publicly accessible and
> non-geofenced URL (no PDFs)** and is **non-editable**."
> — S5, Privacy Policy

The policy must include the developer's **data retention and deletion policy**, and the entity named
in the store listing must appear in the policy (or the app must be named). Source: S5.

### 3.8 Enforcement

> "After May 31, 2024: Non-compliant apps may face additional enforcement actions in the future,
> such as the removal of your app from Google Play."
> — S4, Timeline

The deadline for the Data deletion questions was 2023-12-07, with an extension to 2024-05-31. That
window is closed. The requirement is in force now.

---

## 4. The V1 deferral — what Q6 actually says

The owner's decision is recorded in
`docs/decisions/2026-10-21-server-authority-and-owner-rulings.md` (git commit `8551deb`):

> "### E. Account deletion [D: defer in V1]
> - Deferred, keeping a low-cost store-compliant implementation possible later.
> - **Not claimed compliant.** Google Play's user-data policy for apps with account creation is
>   understood to require an in-app deletion path and a web link; this was **not verified in this
>   session** and must be validated against current Play policy before release. [T/Q6]"

> "**Q6 [D — risk accepted].** The owner chose to **accept the store-policy risk** of deferring
> account deletion and wait for the store's response. This is **not** a compliance claim; the Play
> policy remains unverified."

The old plan's G8 detail says the same thing in its own words:

> "Account deletion | Play requires an in-app path + web resource; **deferred from V1 by owner
> decision (Q6)** | Risk acceptance recorded in the 2026-10-21 decision record (no V1 walkthrough)"
>
> "Deletion risk | The deferral is a **recorded risk, not compliance**; the owner accepted it and
> will wait for the store's response (Q6)"

### 4.1 What changed on 2026-11-05

The policy is no longer "unverified". It is verified, current, and has been enforceable since
2024-05-31. The Q6 risk acceptance therefore stands as a **business decision to ship a known
non-compliance**, not as an open research question.

That is a materially different position from 2026-10-21:

| 2026-10-21 | 2026-11-05 |
|---|---|
| Policy "understood" but not verified | Policy verified against primary sources |
| Risk framed as unknown | Risk is known and quantified |
| "Wait for the store's response" | The store's rule is already published; the response may be rejection or removal |

### 4.2 The realistic failure modes

1. **Data safety form rejection.** If the app enables account creation and the form cannot truthfully
   declare deletion support, new submissions and updates can be rejected. Source: S4.
2. **Store listing mismatch.** The data-deletion badge/area will not show deletion support; users who
   expect it may report the app.
3. **Enforcement after launch.** "Non-compliant apps may face additional enforcement actions ...
   such as the removal of your app from Google Play." Source: S4.
4. **Reviewer credentials.** If the reviewer cannot exercise the deletion path because there isn't
   one, the review can fail on policy grounds even if the build is otherwise good. G8 already
   requires reviewer credentials verified by a second person.

### 4.3 The two honest options

| Option | What it means | Cost | Risk |
|---|---|---|---|
| **A. Implement deletion before production** | In-app settings path + public web resource + Data safety declaration + privacy policy retention/deletion section | Small: one settings screen, one confirmation flow, one deletion endpoint/Cloud Function, one public page, one policy update | Removes the policy risk; adds build and review work |
| **B. Keep the Q6 deferral** | Ship V1 without deletion; declare the truth in Data safety; accept the store's response | Zero build cost now | Known non-compliance; rejection/removal risk; the deferral must be re-affirmed in the current tree (see §4.4) |

**Recommendation:** Option A. The implementation is small compared with the cost of a rejected
submission or a removal after launch. If the owner keeps Option B, the decision record must be
restored to the current tree and re-affirmed with today's verified facts, because G8's fail condition
includes "deletion deferral not recorded as owner-accepted".

### 4.4 Documentation gap

The Q6 record is **not in the current tree**. `docs/decisions/` contains only
`2026-10-16-open4-open5-owner-closure.md`. The Q6 file exists in git history at commit `8551deb`
(`docs/decisions/2026-10-21-server-authority-and-owner-rulings.md`). The old plan cites it, but a
reader of the current tree cannot open it. If G8 is to pass with the deferral, restore the record or
write a new one that quotes the original and adds the 2026-11-05 verification.

---

## 5. What this means for P10 and G8

### 5.1 P10 — store readiness and real-people testing

The old plan defines P10 as:

> "Listing, Data safety, credentials, **12 testers × 14 days** | M9; build is RC | **14 continuous
> days complete; production access granted** | M10 | 72–136 [h]"

Checklist:

| # | Item | Current evidence | Status |
|---|---|---|---|
| P10-1 | Store listing complete and accurate | `docs/release/play-listing.md` draft exists | Partial |
| P10-2 | Data safety form complete, including Data deletion questions | Not evidenced in the repo | Open |
| P10-3 | Privacy policy published at an active, public, non-geofenced, non-editable URL | Skeleton exists; no published URL | Open |
| P10-4 | Reviewer credentials + instructions, verified by a second person | Not evidenced | Open |
| P10-5 | Closed testing track configured with 12+ testers | Not evidenced; last note says 4 testers | **At risk** |
| P10-6 | 14 continuous days with 12+ opted-in testers | Not started | Open |
| P10-7 | Production-access application submitted and approved | Not started | Open |
| P10-8 | Device verification for the new personal account | Not evidenced | Open |

### 5.2 G8 — store policy gate

The old plan's G8 criterion:

> "12 testers opted in **continuously for 14 days**; production access granted; reviewer credentials
> verified by a second person; Data safety declarations live; listing accurate."

Fail conditions include: "Fewer than 12 testers; clock reset; no working credentials; deletion
deferral not recorded as owner-accepted; an ad/voice permission shipped without a declaration".

Today's E13 verification changes the G8 picture in two ways:

1. **The 12 × 14 requirement is confirmed, not relaxed.** The old "20 testers" figure is obsolete;
   12 is correct. But 12 is a minimum, and engagement matters.
2. **The deletion deferral is a known non-compliance, not an unverified risk.** G8 cannot honestly be
   marked PASS while the app enables account creation and has no deletion path, unless the owner
   explicitly re-accepts the risk in the current tree and the Data safety form tells the truth.

### 5.3 The tester problem is the critical path

The old plan's note is blunt:

> "If the 2026-09-21 note that only **4 testers** were available is still true, G8 is the project's
> hardest external gate and should start before the RC exists."

That is still the right conclusion. The 14-day clock is calendar time; it cannot be compressed by
engineering. Recruit **14–16** testers (buffer above 12), confirm they are real Google accounts on
physical Android devices, and start the closed test before the RC is otherwise ready. A tester who
opts out on day 13 can reset the count; the buffer is not optional.

---

## 6. Implementation checklist (if Option A is chosen)

### 6.1 In-app path

- [ ] Entry point in **Account settings** (prominent, not buried).
- [ ] Explain what will be deleted and what will be retained (if anything) and why.
- [ ] Require an explicit confirmation (not a single accidental tap).
- [ ] Re-authenticate if the account has sensitive data (optional but recommended).
- [ ] Delete the Firebase Auth user, the Firestore profile, gameplay/room membership, leaderboard
      entries, and any server-side copies.
- [ ] Request deletion from service providers (Firebase/Google) where the project relies on them.
- [ ] Sign the user out and show a confirmation with a support contact.
- [ ] Handle anonymous/guest accounts and linked accounts (E11) explicitly.
- [ ] Do not delete other players' data; anonymize shared match records if they must remain.

### 6.2 Web resource

- [ ] Public, active, non-geofenced URL; no PDF; not editable by the public.
- [ ] Names the app/developer exactly as the store listing does.
- [ ] Prominent "delete my account" path; works without reinstalling the app.
- [ ] Explains any additional steps (e.g. cancel a subscription) and offers a support flow.
- [ ] States the expected completion time (SLA) and what is retained, if anything.
- [ ] Links to the privacy policy's deletion/retention section.
- [ ] Tested from a logged-out browser and from a different device.

### 6.3 Play Console and policy

- [ ] Complete the **Data deletion** questions in Data safety.
- [ ] Enter the web deletion URL in the designated field.
- [ ] Ensure the Data safety declarations match the privacy policy and the actual build.
- [ ] Publish the privacy policy at an active, public, non-geofenced, non-editable URL.
- [ ] Include the developer's retention/deletion policy in the privacy policy.
- [ ] Provide reviewer credentials and a deletion walkthrough; have a second person verify them.
- [ ] Keep the deletion evidence (screenshots, request logs, confirmation emails) for the review.

### 6.4 Closed testing

- [ ] Complete app setup before starting the closed test.
- [ ] Create the closed track and the tester list/Google Group.
- [ ] Recruit 14–16 real testers; confirm physical Android devices and distinct networks where
      possible.
- [ ] Share the opt-in link; confirm each tester is opted in.
- [ ] Keep a daily opt-in/engagement log for the 14 days.
- [ ] Collect feedback through a real channel; keep a record for the production-access form.
- [ ] Apply for production access only after 12+ testers have been continuously opted in for 14 days.
- [ ] Prepare answers for the three application sections before applying.

---

## 7. What E13 closes, and what it does not

**Closes:**

- The research question: current Play policy for closed testing and account deletion is verified
  against primary sources, with URLs and an access date.
- The "20 vs 12 testers" ambiguity: **12** is current; 20 is obsolete.
- The "is the deferral compliant?" ambiguity: **no**; Q6 is a risk acceptance, not an exemption.
- The "what does the web link need?" ambiguity: functional, relevant, named, no reinstall, support
  flow, retention disclosed.

**Does not close:**

- Account-deletion implementation (product work).
- Tester recruitment and the 14-day clock (P10).
- The production-access application (P10).
- The Q6 business decision (owner).
- The missing Q6 record in the current tree (documentation).
- E11 (anonymous→registered linking), which determines whether the app has app accounts at all.

---

## 8. Owner summary (Egyptian Arabic)

**الخلاصة:**

1. **شرط الـclosed testing زي ما هو: 12 tester × 14 يوم متواصلين**، لحسابات personal اتعملت بعد
   13 نوفمبر 2023. رقم 20 القديم مابقتش صالح. الـ14 يوم وقت تقويمي، مش بيتعوّض بشغل هندسي.
2. **لو عندك 4 testers بس** (زي ملاحظة 2026-09-21)، يبقى G8 هو أصعب gate في المشروع. اجمع
   **14–16** tester بدل 12، وابدأ قبل الـRC. أي واحد يخرج في اليوم 13 ممكن يرجّع العدد تحت 12.
3. **حذف الحساب مش اختياري لو التطبيق بيسمح بإنشاء حساب:** لازم **in-app path + web link**،
   والويب لازم يشتغل من غير ما المستخدم ينزّل التطبيق تاني. "تجميد" الحساب مش حذف.
4. **قرار Q6 (تأجيل الحذف في V1) هو risk acceptance مش امتثال.** السياسة اتأكدت النهاردة وسارية من
   31 مايو 2024. لو التطبيق فيه account creation، ده مخالف معروف، والنتيجة ممكن تبقى رفض تحديثات
   أو إزالة التطبيق.
5. **التوصية:** نفّذ الحذف قبل الإنتاج (Option A). التكلفة صغيرة: شاشة إعدادات + تأكيد + endpoint/
   Cloud Function + صفحة ويب + تحديث الـprivacy policy. أرخص بكتير من رفض المتجر.
6. **لو المالك متمسك بالتأجيل:** لازم سجل Q6 يترجع للشجرة الحالية (مش موجود دلوقتي؛ موجود في git
   commit `8551deb`) ويتأكد تاني بالحقائق الجديدة، وإلا G8 ما ينفعش يتحسب PASS.
7. **الـData safety form مش ورقة بعدية:** أسئلة الـData deletion بتتحكم في القبول والتحديثات وفي
   ظهور badge الحذف في المتجر.

---

## 9. Sources

| ID | Page | URL | Accessed | Used for |
|---|---|---|---|---|
| S1 | App testing requirements for new personal developer accounts | https://support.google.com/googleplay/android-developer/answer/14151465?hl=en | 2026-11-05 | 12 testers × 14 days; production access; review; tracks; FAQ |
| S2 | Set up an open, closed, or internal test | https://support.google.com/googleplay/android-developer/answer/9845334?hl=en | 2026-11-05 | Tester lists/Groups; limits; opt-in link; feedback; closed-test mechanics |
| S3 | Device verification requirements for new developer accounts | https://support.google.com/googleplay/android-developer/answer/14316361?hl=en | 2026-11-05 | Device verification prerequisite; Android 10+; non-rooted |
| S4 | Understanding Google Play's app account deletion requirements | https://support.google.com/googleplay/android-developer/answer/13327111?hl=en | 2026-11-05 | In-app + web; web-link requirements; data scope; timing; Data safety; enforcement timeline |
| S5 | User Data (policy) — Account Deletion Requirement, Privacy Policy, Data safety | https://support.google.com/googleplay/android-developer/answer/10144311?hl=en | 2026-11-05 | Policy text; freezing not deletion; retention disclosure; privacy policy URL rules |
| S6 | Plan of record: E13, P10, G8 | `docs/NATIVE_V1_IMPLEMENTATION_PLAN_V2.md` at git `7c106049…` (removed from the tree) | 2026-11-05 | E13 question/criterion; P10/G8 definitions; 4-tester note |
| S7 | Q6 owner ruling | `docs/decisions/2026-10-21-server-authority-and-owner-rulings.md` at git `8551deb…` (not in the current tree) | 2026-11-05 | Verbatim Q6 risk acceptance; "not claimed compliant" |

**Note on source hierarchy:** S1–S5 are Google's own pages. S6–S7 are the project's plan and owner
record. Blog posts and tester-marketplace pages were used only to locate the primary pages and were
not relied on for any requirement.

---

## 10. Re-verification note

Play policy changes. The old plan's G8 detail says the facts were verified on 2026-10-22 and must be
re-verified before submission. This report re-verified them on 2026-11-05. Re-verify again immediately
before the production-access application, and record the new access date. The two facts most likely
to move are the tester threshold (it changed from 20 to 12; the current page says 12) and the
account-deletion enforcement posture.
