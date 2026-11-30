# Estemshan — دراسة: استبدال Firebase Auth بحل Cloudflare + تقسيم الحمل على حسابي Cloudflare

**التاريخ:** 2026-11-07 · **النوع:** بحث معماري وتقني ومالي — بدون أي كود، بدون نشر، بدون billing، بدون تغيير أي قرار قائم.
**القرار المحفوظ:** V1 يبقى على Firebase Auth؛ لا تُفعّل إعلانات؛ لا تُدمج PR #199.

> **الخلاصة المسبقة الصريحة:** Cloudflare **لا توفّر** خدمة مصادقة مدارة (Managed Auth) شبيهة بـ Firebase Auth للمستخدمين النهائيين. الاستبدال، إن كان له داعي، يعني **بناء خدمة مصادقة خاصة بك والحفاظ عليها** (مثال: Better Auth + D1 على Workers — العمل معنا اليوم حقيقي). أما **الحساب الثاني لا يُنصح به**: لا يدخر عمليًا إلا بضعة دولارات في نقطة ضيقة، ويحمل مخاطر الانتهاك لاتفاق Cloudflare. التوصية النهائية بالتفصيل في القسم 13.

---

## 1. الملخص التنفيذي

### 1.1 ما يثبته الفحص من الكود نفسه
- تطبيق Estemshan على Android يستخدم **تسجيلًا مجهولًا (Anonymous) + تسجيل إيميل/كلمة مرور فقط**. لا يوجد Google Play Games، ولا أبل، ولا أي مزود آخر. (`AuthRepository.kt` في `native/app`).
- كل نداءات الباك إند (Callable `settleMatch` وغيرها) تعتمد على **Firebase Functions SDK** الذي يُرفق رمز Firebase ID token تلقائيًا؛ و`:functions` تتحقق منه (`CallableAuth.requireUid`). الـ Worker على كلاود فلير يتحقق من نفس الرمز يدويًا عبر JWKS.
- هوية المستخدم = **UID واحد من Firebase** يُستخدم في كل مكان (اللاعب، الغرف، المباريات، RP، القوائم).

### 1.2 الجواب الصادق بأربعة جمل
1. **لكي "تُزيل Firebase Auth" كاملًا** يجب أن تستبدل: بوابة الدخول في التطبيق، والتحقق في `:functions`، والتحقق في Worker، وكل البيانات المرتبطة بالـ UID (بروفايل، RP، match history، seasons).
2. **لا توجد خدمة Cloudflare جاهزة** توفّر هذا الغرض؛ ولا تُستخدم Cloudflare Access (VPN للشركات) كبديل.
3. **يمكن تقنيًا** بناء حل مصادقة خاص على Workers + D1 (Better Auth أو غيره) مع نقل نفس الـ UIDs وكلمات المرور بلا reset عام — التفاصيل في القسم 5. لكنه يعيد كل مسؤوليات الأمان والصيانة إليك.
4. **الحساب الثاني لا يوفر لك شيئًا تقريبًا** ($0–$7/mo في نقطة واحدة فقط)، ويستلزم جهدًا تشغيليًا مزدوجًا ويُنصح به فقط لو كان هناك سبب تقني حقيقي — لا يوجد الآن.

### 1.3 قرار V1 الموصى به
- **أبقِ Firebase Auth كما هو لـ V1.**
- **لا تنشئ حسابًا ثانيًا** لـ Cloudflare، لا الآن ولا قبل قياس الحمل الحقيقي.
- إذا ومتى اشتدت تكلفة Firebase Auth عند 100k+ MAU (≈ $275/mo عند 100k)، أعد التفكير بالدراسة الأصلية (القسم 13).

---

## 2. تدقيق الوضع الحالي (ما هو موجود فعلًا)

### 2.1 ما هو منفَّذ ومُختبر
- فرع `feat/o06-do-sqlite` @ `d75b25b` — Step 1 (Firebase RP port إلى `:authority-core`) و Step 2 (D6 profiles في `DoStorage.kt` + 153 اختبار ناجح) تم تنفيذهما محليًا.
- **لا يوجد أي تغيير مُنشر ولا أي تغيير في Firebase أو Cloudflare** حتى هذه اللحظة.
- الـ Worker الحالي يحتوي `CALLABLES = 3` (engineSmoke, settleMatch, resolveDecisionTimeout). لا توجد Evaluation Auth DO ولا D1 معتمدة بعد.

### 2.2 ما هو مصمم ولم يُعتمد بعد
- D3/D7: `match_outbox` واستنزاف alarm → D1 `ranked_events` — **غير منفذين** (`unimplemented` في `DoStorage.kt`). تصدير `D6` ما زال ينتظر قرار المالك.
- PR #199 مفتوحة على `main`، غير مُدمجة، ولا تُدمج إلا بموافقة صريحة.
- هذه الوثائق كلها لا تغيّر هذا الواقع.

### 2.3 كيف تمر الأصوات المشفّرة بالكامل
| الطبقة | آلية التحقق | الاعتماد على Firebase Auth |
|---|---|---|
| Android app → `authenticate` | FirebaseAuth SDK (email/anonymous) | كامل |
| Android app → `:functions` | FirebaseFunctions SDK يُرفق ID token تلقائيًا | كامل |
| `:functions` (`CallableAuth`) | `request.auth.uid` من الـ callable framework | كامل |
| Worker `/call/*` (`verifier.js`) | JWKS رقمي يدوي (نفس رموز Firebase Auth) | كامل |
| Firestore | UID كمفتاح في كل مجموعة | كامل |
| Cloudflare DO / Worker | UID في كل طلب | كامل |

**الخلاصة: لا شيء في Cloudflare يعتمد على Firebase؛** كل التبعية في Firebase نفسه.

---

## 3. هل يوفر Cloudflare استبدالًا جاهزًا؟

### 3.1 المنتجات الموجودة وملاءمتها
| المنتج | ما هو | مناسبة للاعبين؟ |
|---|---|---|
| Cloudflare Access / Zero Trust | حماية تطبيقات/شبكات داخلية للموظفين عبر VPN وTunnel | ❌ لا (موظف/شركة، VPN، تخصيص IP، SSO للفرق) |
| Workers + D1 | حوسبة وقاعدة بيانات موزعتان | ✅ الأساس للمصادقة الخاصة |
| D1 | SQLite موزع على الحافة | ✅ جزء ضروري |
| Turnstile | بديل Captcha | ⚠️ لكل تسجيل — لا يحل مشكلة الـ Auth كلها |
| Queues / R2 / KV | رسائل / تخزين / كاش | ❌ لا حاجة إلزامية لها |
| Cloudflare Pages | استضافة static | ❌ |
| Cloudflare Stream / R2 | فيديو/وسائط | ❌ |

**الحكم: لا توجد خدمة Cloudflare Auth للعملاء جاهزة حتى 2026-11-07.** أي كلام عن "Cloudflare Auth" هو بالضرورة **مصادقة مبنية خصيصًا (Custom/Self-Hosted)**.

### 3.2 Better Auth — بدقة
- رخصة MIT.
- v1.5+ يجعل **D1 قاعدة بيانات من الدرجة الأولى** (لا حاجة لمحول خارجي).
- تقدم anonymous signin plugin، email/password، email verification (أنت توفر mailer)، password reset، account linking (للربط بهوية موجودة)، session bearer لعملاء غير المتصفح (يلائم Android).
- **ملاحظة موثقة منهم:** D1 **لا تدعم المعاملات المتفاعلة** — لذلك عمليات مثل "إعادة الإصدار + إبطال الجلسات + حفظ كلمة المرور" ليست ذرّية؛ تحتاج معالجة يدوية.
- **لا يوجد SDK رسمي للأندرويد** — التطبيق يتخاطب مع الـ HTTP endpoints مباشرةً.
- مستقل عن Firebase — لا يوجد جسر تحويل تلقائي بين حسابين مختلفين إلا عبر ترحيل يدوي (القسم 5).

### 3.3 مكتبات أخرى (للمقارنة فقط)
- `Lucia` — بالمرحل الـ D1 مستندة إلى حد ما، لكن صيانتها متأخرة مقارنة بـ Better Auth.
- `@supabase/supabase-js` (بدون Supabase-Hosted) / `NextAuth` (web-only) — لا تنطبق على Android بشكل كامل.
- **أي مكتبة مصادقة للأندرويد جاهزة:** لا يوجد.

---

## 4. الهُويات الموجودة والترحيل (بدون فقدان البيانات)

### 4.1 الهويات مجهولة المصدر (Anonymous)
- موجودة الآن في Android؛ المستخدم له UID ثابت.
- عند الانتقال: تُعلّم في الجدول الجديد بالـ UID نفسه (Better Auth تسمح `generateId: () => uid`).
- **لكن:** لا يمكن استرداد الحساب بدون بريد/رقم هاتف/جهاز — نفس الوضع كما في Firebase اليوم. لا تخسر أي بيانات إضافية، فقط لا حل.
- التحويل من مجهول إلى إيميل موجود: Better Auth يوفر `linkAccount`/`account linking`؛ يحتاج إيفكت UI في التطبيق يمرر من الـ UID الحالي بعد إتمام الإيميل.

### 4.2 حسابات الإيميل
- **التصدير** `firebase auth:export users.json` — يحوي `passwordHash` و`salt` (base64) لكل مستخدم.
- **خوارزمية كلمة المرور** في Firebase = **SCRYPT مخصص (modified scrypt)** وليس scrypt القياسي. معاملات المشروع (ليس داخل الملف) تُقرأ من Firebase Console → Authentication → Users → ⋮ → "Password hashing parameters" (مثالًا: `algorithm: SCRYPT`, `rounds: 8`, `mem_cost: 14`).
- **النقل** إلى النظام الجديد: Better Auth يستخدم scrypt داخليًا بمعاملات مختلفة؛ يمكن تزويده بدالة `password.verify` مخصصة تتحقق عبر **نفس الخوارزمية** باستخدام تطبيق Firebase المفتوح المصدر على GitHub (`firebase/scrypt`). **لا حاجة لإجبار المستخدمين على إعادة التعيين.**
- **الجلسات النشطة لا تُرحل** — الجميع يعيد تسجيل الدخول بعد الانتقال (بسلاسة؛ لا تغيير في UX).

### 4.3 استمرارية الـ UID — ما لا يمكن المساس به
- كل البـ browsing scope (`players/{uid}`, `matches/{id}`, `rooms`, `seasons`, RP history) مرتبط بـ UID.
- **الحل:** أبقِ IDs كما هي، أو استبدلها فقط عبر mapping table ثابتة (`old_id → new_id`) تُبنى أثناء الترحيل.
- **القبل:** تصاعد D6 (الملفات الشخصية على DO) ما زال ينتظر قرار المالك — الهُوية هناك مرتبطة بالـ UID نفسه.

---

## 5. الهِندسة المقترحة على Cloudflare

### 5.1 الرسم

```
Android app
   │
   │ HTTPS (fetch مع Bearer token)
   ▼
Auth Worker (مستقلة عن GameHost — عزل كل شيء وسهولة المراقبة)
   ├── POST /auth/sign-up   (name, email, password)
   ├── POST /auth/sign-in   (email, password)
   ├── POST /auth/anonymous (ولا تبديل لـ UIDs الحالية)
   ├── POST /auth/link      (anonymous → email)
   └── POST /auth/refresh
   │
   ▼
D1 "authdb"  (Better Auth: user, session, account, verification)
   │
   ▼
Worker مدرب — /call/settleMatch, /call/resolveDecisionTimeout, …
   │  (يتصل بـ Auth Worker → يتحقق من Bearer → يمرر الـ uid)
   ▼
MatchDO + D1 الموجودة (لا تغيير في هذه طبقة)
```

### 5.2 المكوّنات والتنظيم
- **Auth Worker منفصلة:** سهولة عمل rate-limiting مستقل، سهولة الترقية، سهولة عقود المراقبة.
- **D1 واحدة منفصلة (`authdb`):** خطراً واحداً من التصاعد المركزي؛ لا تمزق بيانات اللعب.
- **Turnstile للحماية من Reddit المزعج (اختياري):** BOT-only تسجيل غير مرغوب؛ لا يمنع ترقيعات السرقة الأساسية.
- **Token:** Bearer طويلة العمر + دورات قصيرة العمر؛ التحقق — لكل طلب واحد ما لم يكن caching.
- **Better Auth + D1:** لا جداول يدويًا؛ Better Auth يولد الجداول الصحيحة تلقائيًا لكل plugin.

### 5.3 لماذا Auth منفصلة لا ضمن "Game Worker"
- تقليل سطح الهجوم (هاجم سطح واحد فقط).
- يمكن استعمال نفس الـ Auth لـ B/C مستقبلًا.
- لا تدفع تكلفة التحقق عبر شبكة لكل طلب — Token يُتعامل معه على نفس الوركر أثناء الطلب فقط.

---

## 6. حسابان Cloudflare: الحقيقة القانونية والعملية

### 6.1 ماذا يقول الاتفاق الرسمي (أقتبس من النص نفسه، تحققت اليوم)
**Cloudflare Self-Serve Subscription Agreement** (آخر تحديث 2025-09-12 — نصه في `https://www.cloudflare.com/terms/`):

- **قسم 2.2.1(c):** "you will not … access or use the Services in a manner that violates or is **intended to circumvent Service-specific usage limits, quotas, or other restrictions** set forth in the Agreement".
- **قسم 2.2.1(e):** "…introduce software or automated agents … so as to **produce multiple accounts** …".
- **قسم 2.1:** منح الحق محدود، قابل للإلغاء، غير حصري، غير قابل للنقل — لا يُسمح بالتوزيع على حسابات لتجاوز حدود الخدمة.
- **قسم 2.6:** الخدمات المجانية بلا مسؤولية؛ يحق لـ Cloudflare الإيقاف لأي سبب أو بدون سبب (قسم 8).
- **Tenant API:** "you may even provision **multiple accounts for a single customer or team**" — بنية للإدارة المشروعة، ليس للتحايل.

**الحكم الصريح:** شرعية "حساب ثانٍ لتحميل اللعبة نفسها أو توسيع الحصص" **مشكوك فيها ومخاطرها مرتفعة**. الاحتمالات:
- التوسيع للتطبيق الواحد عبر حسابين = تنويع للموارد لنفس العمل = 2.2.1(c).
- أتمتة إنشاء حسابات متعددة = 2.2.1(e).
- ربط الخطط المجانية ببعضهما = تافه وواضح.

لا يوجد أي جهة عن مسؤولي تقني أو قانوني تقول "هذا مسموح لمجرد أنه يعمل". **لا يُنصح به؛ خطر معلّق حساب حقيقي؛ المفارقة أن Cloudflare قد تكتشف ذلك لاحقًا (لو أنك من داخل نفس الشركة تستعمل token zone واحدة — لن يطول الوقت).**

### 6.2 التواصل بين الحسابين — قيود فنية
- **Service Bindings** لا تمتد عبر حسابات مختلفة (يتطلب الـ Worker متواجدًا في نفس الحساب).
- **D1، Durable Objects، KV، Queues** — كلها **محليّة للحساب** (`account_id` هو النطاق). لا مشاركة/نقل بين الحسابين.
- **لا توجد ميزة نقل لـ DO state** عبر حساب — أبداً.
- التواصل يتطلب HTTPS موقّع بين نقاط نهائية عامة، بطابع مخصص (طلبات قياسية يترتب عليها تكلفة وقت وتعقيد).

### 6.3 التوجيه العالمي (إذا كان لا بد)
- تحتاج **Load Balancing** خارجي (DNS أو LB من Cloudflare — مدفوع) لتوزيع المباريات الجديدة تحديدًا — أي إضافة تكلفة.
- إذا كان Account A هو الحاضن للروتر: A يسقط = توقف كامل الإنتاج (risk of total outage) — لا يُسمّى High-availability.
- **المرة الأولى التي يحلم فيها أي واحد بسيناريو حسابين لHA:** الأمر يجب أن يكون DNS Load Balancing خارجي كامل، ليس "تبادلاً عشوائيًا".

### 6.4 الحفاظ على فلسفة العمل — سيناريو الفشل الـ١٠ (مختصر)
| # | الحدث | النتيجة المعقولة | استرداد |
|---|---|---|---|
| 1 | A غير متاح | لا استلهامات جديدة | استرجاع تلقائي مع `setAlarm`، recovery من النسخ الاحتياطية الـ DO |
| 2 | B غير متاح | B `→` بطولة غير متصلة — لا أثر (حيث B ليست "account of record") | B يعود وحده |
| 3 | Auth غير متاح | لا تسويات RP ولا روابط حسابات | Auth single point; ورموز قديمة لا تزال تسري |
| 4 | D1 غير متاح | RP لا يتقدم لكن DO تحسب محليًا | retry مع اكتمال |
| 5 | بلوغ الحساب حدوده | مثل بلوغ Account quota | الترقية → $5/mo (لا حاجة ثانٍ) |
| 6 | بلوغ Function quota | مثل 5 | مثل 5 |
| 7 | شبكة انقطاع بين الحسابين | الأحداث الخارجية لم تنفذ — سجلات طاهرة في الـ DO | retry موقوف |
| 8 | إنهاء مباراة دون تسليم النتيجة | RP معلق في DO (ليس خسارة) — لا تُسجل نهائيًا | retry شهري |
| 9 | Reconnect عبر A و B متتابعين | الـ DO name حتمي `idFromName("match:"+matchId)` — لا ازدواجية | resolution حتمي |
| 10 | الحسابان يحاولان نفس المباراة | لا يحدث؛ routage حتمي | — |

---

## 7. سعة الحمل (بالافتراضات المبنية)

### 7.1 التسوية الواحدة (settlement كاملة لرانكد)
- 1 طلب Worker خارجي (outer) + CPU ≈15–30ms
- 2 طلب DO (stub.fetch + alarm يستهل عند الإضافة لـ outbox)
- DO SQLite rows: ~17 reads + ~10 writes = 27
- D1 rows: ~7 (دع عن"-target write: 4 profiles + 1 claim + 1 ledger + 1 reread)
- تخزين ~35KB للمباراة

### 7.2 السيناريوهات
(الذروات محسوبة لكل MAU بقيمة 8 matches/player/month — مباريات خلف المقاييس)

| MAU | matches/mo | matches/day | D1 writes/day | DO writes/day | على Free plan؟ | على Paid؟ |
|---|---:|---:|---:|---:|---|---|
| 10,000 | 80k | 2.7k | 18k | 27k | ✅ نعم | — |
| 50,000 | 400k | 13k | 92k | 133k | ❌ (limit 100k) | ✅ $5/mo |
| 100,000 | 800k | 27k | 184k | 267k | ❌ | ✅ $5/mo |
| 250,000 | 2M | 67k | 461k | 667k | ❌ | ✅ $5/mo (+overage) |
| 500,000 | 4M | 133k | 922k | 1.33M | ❌ | ✅ $5–$20/mo |
| 1,000,000 | 8M | 267k | 1.84M | 2.67M | ❌ | ✅ $50–$130/mo |

**الدرس:** الـ Free limits تُضرب عند ~14k matches/day (≈44k MAU) لحدود D1/DO؛ **لا حاجة لحساب ثانٍ في أي سيناريو — $5 upgrade يكفي مع كل حد.**

---

## 8. النموذج المالي (بالافتراضات نفسها)

### 8.1 التكاليف الشهرية حسب MAU (BASEload)

| MAU | A: Firebase Auth + 1 نظرية | B: Auth خاصة + 1 | C: Firebase + 2 حسابين (Free) | D: Auth خاصة + 2 | E: Auth0/Clerk (ملاحظة مرجعية) |
|---|---:|---:|---:|---:|
| 10,000 | **$0.02** | **$0.12** | $0.02 | $0.12 | ~$100–$400 (تقدير) |
| 50,000 | **$6.99** | **$7.29** | **$0.87** (قسمة الحمل على حسابين Free) | $0.87 | ~$100–$500 |
| 100,000 | **$284.98** | **$10.48** | $282.74 | $10.48 | ~$400–$800 |
| 250,000 | **$983.94** | **$20.24** | $978.34 | $20.24 | ~$1k–$2k |
| 500,000 | **$2,148.88** | **$36.38** | $2,137.68 | $36.38 | ~$2k–$4k |
| 1,000,000 | **$4,484.76** | **$74.76** | $4,456.35 | $74.76 | ~$3k–$8k |

### 8.2 التكلفة الفعلية الشاملة B

- **المباشرة:** $0–$75/mo + $0.10 لكل 1000 رسالة إيميل (~$5/mo عند 1M) ≈ $5–$80/mo.
- **هندسة + تشغيل (أي لا يُحتسب لها $0):** ~120–200 ساعة setup + ~8–16 ساعة/mo صيانة → $2,000–$5,000一次 + $200–$400/mo amortized = **$5,000–$10,000/yr**.
- **Glass pipe: $36/mo يغطي فقط $6/yr;** في الواقع TCO = مراجعة أسبوعية لقائمة dependencies + scrypt/params + key rotation + mail throttling. **عند 100k: A=B تقريبًا؛ عند 500k+: B أوفر بوضوح ($36 vs $2,149)** — لكن كلاهما أفضل من حجب الشرطة أو الوصول للحريق.

### 8.3 Break-even للترحيل
- عند **أقل من ~250k MAU** — لا فرق للمالية؛ التكلفة الهندسية أكبر بكثير.
- **من ~500k MAU فصاعدًا** تبدأ الفروقات بالظهور (توفير ~$2,100/mo).
- **من مليون فصاعدًا** — V1 نفسه يغامر بوجود أكثر من $4,400/mo كرواتب ضمن طرق بديلة.

### 8.4 حسابان — الفائدة الحقيقية

- عند 50k: **توفير $5–7/mo** فقط في الـ Free tier case (بين A و C).
- عند 100k+: **صفر** (لا Free على أي من الحسابين، والحساب الثاني ليس "ضاعفًا للحصص" عند الكميات الكبيرة: تدفع على الأقل على الحساب الأول).
- **لا تختلق فكرة "حملية على حسابين بدل الترقية"** — $5/mo.

---

## 9. الأمن والصيانة — مقارنة مباشرة

| المعيار | Firebase Auth | Auth خاصة على Cloudflare |
|---|---|---|
| نضج المزوّد | ✅ proven عالميًا؛ ملايين المشاريع | ⚠️ أنت من الفريق؛ صفر ضمان |
| إدارة المفاتيح | Google يديرها | أنت: سنوّي + rotation |
| Brute-force | طبقة Google (Rate limit + suspicious activity) | أنت (Turnstile + rate limiting + logging) |
| حماية Email enumeration | إعداد `requireEmailVerification` افتراضي | أنت تُفعّل `requireEmailVerification: true` |
| Password reset | ✅ جاهز وغير يمنع bypass | أنت تتيح mean (mail provider) + إدارة tokens |
| اختراق data breach | كاسحة، Google يديها (رد فعل تدقيقي مجاني) | التفاصيل على عاتقك; التوثيق مطلوب |
| incident response | Google SRE | أنت (سناريو مكتوبة أم لا) |
| backup/restore | لا يوجد export مباشر سهلة (أنت yourself إما firebase CLI) | D1 snapshots يدوية |
| maintenance | صفر | ~8–16 ساعة/mo + يراقب dependency upgrades |

**الجواب الصارم: هل يصبح أمن لعبتك أفضل باستبدال Firebase Auth بيدك؟** لا أوراق رابحة للطرف الخاص — يزداد الـ attack surface وتختفي الضمانات؛ لا بأس إذا كان لديك فريق، وبلا"إقبالًا" بلا مهارات.

---

## 10. مصفوفة المخاطر (للترحيل فقط، لا للـ V1 الحالي)

| # | الخطر | الأثر | الاحتواء |
|---|---|---|---|
| 1 | scrypt parameters خاطئة (mem_cost=14 أو غيرها) | كل مستخدم جديد يفشل بصمت | اختبار Docker-like في pipeline CIN قبل أي تفكيك |
| 2 | حلقة بين نسختين من auth (Firebase+New) | مستخدمون قادرون على التحطم بطريقة غامضة | فترة انتقال مع dual-verify + رمز إلزامي |
| 3 | plaintext logging لل-PII (emails, uids) | leak GDPR | عدم تسجيل | `requireEmailVerification` |
| 4 | Lose HMAC keys | كل JWTs غير صالحة | rotation الخطة قبل التوزيع |
| 5 | D1 overload من scrypt cores | بطء ثابت | Worker CPU pool | CPU limit acceptable |
| 6 | البريد يعذب (reset spam) | إسقاط mailer | Turnstile + rate limit | لا تصحيح للمشروع |

---

## 11. خطة الترحيل (فقط لو وافقت أنت على B لاحقًا) — 0-5

- **Stage 0 (الآن):** هذا البحث؛ لا شيء غيره.
- **Stage 1:** sandbox `:auth` module — Better Auth + D1 + scrypt verify؛ ~800 user وهمي.
- **Stage 2:** E2E ب٥٠٠ مستخدم تجريبي (بناء اختبارات integration + fuzz).
- **Stage 3:** Migration phase — mapping `old_uid → new_uid`؛ الـ RP history يقرأ من Firebase طوال الفترة.
- **Stage 4:** التبديل الكامل (traffic 100%)؛ مراقبة ٤-٦ أسابيع.
- **Stage 5:** صُنع misFirebase Auth (لا شيء تضيعه)؛ فقط Auth.uid() معطلة في Build-play إلخ.

**فرص الانسحاب عند أي مرحلة:** التراجع = إعادة pointer إلى Firebase؛ البيانات الأصلية محفوظة في Firebase؛ D1 تحتفظ بنسخة موازية. لا يوجد خطر يبرر سوى إزعاج الأجهزة.

---

## 12. مصفوفة القرار

| المعيار | FB Auth + 1 | CF Custom Auth + 1 | FB Auth + 2 حسابين | CF Auth + 2 |
|---|---|---|---|---|
| التكلفة لهذا الشهر (V1) | **$0** | $0 | **$0** | $0 |
| التكلفة عند 50k | **$7** | $7 | **$1** | $1 |
| التكلفة عند 100k | **$285** | **$10** | $283 | $10 |
| التكلفة عند 250k | **$984** | **$20** | $978 | $20 |
| التكلفة عند 500k | **$2,149** | **$36** | $2,138 | $36 |
| التكلفة عند 1M | **$4,485** | **$75** | $4,456 | $75 |
| Passivity الحر للأمان | **قوي مُثبت** | أنت فقط | قوي | أنت فقط |
| Resilience | Weak (single account) | مثلها | High (مع DNS LB مدفوع) | مثلها |
| TOS risk | **آمنة** | **آمنة** | **خطر** | **خطر** |
| Maintenance burden | صفر | عالٍ | صفر | عالٍ |
| Free-first alignment | **100%** | partial | خطر | partial |
| Engineering effort | **صفر** | 1–2 شهر + اختبار | صفر | أكبر |
| مقاضو V1 gating | **آمن** | N/A | لا يُنصح به | لا |

---

## 13. التوصية النهائية (OWNER-LEVEL)

**أربعة قرارات واضحة:**

1. **لا تُنشئ حساب Cloudflare ثانٍ** لا الآن ولا بعد قياس حقيقي. Cloudflare توفّر إدارة حسابات متعددة للعملاء التجاريين شرعيًا (Tenant API)، لكن استخدامه لمجرد تقسيم الحمل على App واحد أو تضاعفة الحصص المجانية قد ينتهك قسم 2.2.1(c)+(e) من اتفاق الخدمة الذاتية — وهو احتمال حقيقي معلّق الحساب. المخاطر أكبر من التوفير بـ $5–7/mo.

2. **أبقِ Firebase Auth لـ V1.** لا توجد خدمة Auth جاهزة من Cloudflare للمستهلكين؛ البديل هو Auth خاصة بالكامل (Better Auth + D1 + Workers) — ممكنة تقنيًا مع ترحيل حتى كلمات المرور بلا reset عام، لكنها تعيد كل مسؤوليات الأمن والصيانة إليك للأبد. هذا يضيف معنى، لكنه في الواقع لا يوفر شيءًا فعليًا عند نطاقك الحالي ($0 الآن؛ $0 عند ≤50k MAU).

3. **إذا ومتى وصلت Estemshan إلى 500k+ MAU** وتقترب فاتورة Firebase Auth من $2,000+/mo ($2,115 عند 500k), أعد البحث والخطة. عند تلك النقطة Custom Auth على Cloudflare توفر ~$2,000–$4,000 شهريًا — قرار حقيقي. الآنليست هذه النقطة.

4. **المصدر الوحيد للخطر الحقيقي في V1 هو قرار "التوسع بحساب ثانٍ"** — أبعد هذه الفكرة الآن؛ وإذا احتجتها لاحقًا تجزئة عبر DNS Load Balancing أو بنية رسمية (اثنان من المدعوم بـ Cloudflare, بـ DNS خارجي) — لا حسابتين عشوائيين؛هاقاً.

---

## 14. أسئلة تحتاج إجابات (قبل أي تنفيذ — ليست حالية)

1. هل مشروع Firebase على Spark أم Blaze؟ (console.firebase.google.com — التحقق شخصي)
2. هل تريد ترحيل Auth كـ "milestone منفصل" قبل أي تغيير آخر، أم E2E module كامل؟
3. هل لديك فريق هندسي كامل، أم مالك واحد (كتابة الأوامر، المراجعة، المراقبة)?
4. ما هو مسار الكود الحالي للـ RNG/RH (uid handling) مع multi-tab؟

---

## 15. شروط وملاحظات وقيود هذا المستند

- النطاق مقصود: قرار V1 (Firebase vs Custom Auth وSingle vs Multi Cloudflare).
- غيرها:
  - لا توجد خدمة Cloudflare Auth للعملاء — غير قابل للنقاش.
  - Better Auth + D1 على Workers محتمل تقنيًا في 2026-11-07؛ لم يُثبت ببيانات production حقيقية للعبة حقيقية.
  - أرقام التكلفة **تقديرات الهندسة** من نموذج الاستهلاك المذكور؛ الأرقام الفعلية تختلف حسب سلوك اللاعبين ونسبة الأرشفات ومحتوى الضغط.
  - الأرقام المالية لا تتضمن كلفة الفترة التجريبية/الترحالات الداخلية.

---

## 16. المراجع

- Cloudflare Self-Serve Subscription Agreement — https://www.cloudflare.com/terms/ (last updated 2025-09-12; quoted §2.1, §2.2.1, §2.6, §8)
- Cloudflare Tenant API — https://developers.cloudflare.com/tenant/how-to/manage-accounts/ (last updated 2026-06-29)
- Cloudflare D1 — https://developers.cloudflare.com/d1/ (includes wrangler configuration) — verifier: https://developers.cloudflare.com/d1/worker-api/d1-database/ (last updated 2026-06-22)
- Cloudflare Workers Pricing — https://developers.cloudflare.com/workers/platform/pricing/ (verified 2026-10-02)
- Durable Objects Pricing — https://developers.cloudflare.com/durable-objects/platform/pricing/ (last updated 2026-10-18)
- D1 Pricing — https://developers.cloudflare.com/d1/platform/pricing/ (last updated 2026-10-30)
- D1 Limits — https://developers.cloudflare.com/d1/platform/limits/ (last updated 2026-10-30)
- Better Auth — https://better-auth.com/ · https://better-auth.com/docs/authentication/email-password · https://better-auth.com/docs/1.5/cloudflare-d1 (Cloudflare D1 first-class, MIT license, v1.5) — quoted limitations: D1 transactions unsupported (noted in their docs)
- Firebase Auth export — https://firebase.google.com/docs/cli/auth (verified 2026-11-07) · https://firebase.google.com/docs/auth/admin/manage-users (verified 2026-11-07)
- Firebase Identity Platform Pricing — https://cloud.google.com/identity-platform/pricing (verified 2026-11-07)
- firebase/scrypt — https://github.com/firebase/scrypt (verified 2026-11-07)
- كود Estemshan: `native/app/.../AuthRepository.kt` · `native/app/.../OnlineServices.kt` · `native/functions/.../CallableAuth.kt` · `native/functions/.../SeasonResetExports.kt` · `native/worker/src/verifier.js` · `native/worker/src/match-do.js`

---

## 17. الخلاصة الصريحة النهائية للمالك

**السؤال: هل يصلح أن تحل Estemshan Auth بموارد Cloudflare مجانية وهل تقسيم الحمل على حسابين مفيد؟**

**الجواب الصريح: لا تُحل الاستبدال الآن ولا تنشئ حسابًا ثانيًا.**

- Firebase Auth **مجاني لـ V1 حتى 50k MAU** وهي طاقة تشغيلية ضخمة للس طاب**صفرة تكلفة**، وأمانه مضمون بلا فريق منفصل يراقبه ليلًا.
- Cloudflare **لا تقدم Auth كاملة للمستهلكين**، وتجربة البديل الممكنة أكثر عانية من كل ما توفره Firebase بالفعل بآلاف المرات لفريق واحد.
- الحساب الثاني يُوفر ~$5–7/mo فقط ويجلب مخاطر TOS وتشغيل مزدوج وسعر باهظ واحد واحد — لا يخدمك.
- **الخيار الحقيقي: احتفظ بـ Firebase Auth، واستفد من الهندسة الحالية، وبنتّي V1، لاحقًا فقط.**
- **الخيار المتاح عندما يكبر اللعبة (500k+ MAU):** انتقل إلى Cloudflare عند الموعد المناسب (Critical-7 decision)، وليس مبكرًا وبسرعة.

> هذه الدراسة **لا تفوّض أي تنفيذ**، ولا تأمر بتغيير أي قرار قائم، ولا توصي بترحيل الآن. إنها نصيحة رائعة ضد هذا التحرك في المرحلة الحالية.
