# Estemshan — خطة V1 FREE-FIRST: تشغيل بتكلفة شبه صفر مع سقف ترقٍّ واضح

**التاريخ:** 2026-11-07 · **الفرع:** `feat/o06-do-sqlite` @ `d75b25b` (متطابق مع origin)
**النوع:** مراجعة وتخطيط فقط — **لا كود، لا نشر، لا إنشاء D1، لا billing، لا ترقٍّ لأي خطة.**
**مرجع الأسعار:** حسابات هذا المستند مبنية على نفس صفحات الأسعار الرسمية الممتدة في `2026-11-07-ranked-architecture-tco.md` (Workers 2026-10-02 · DO 2026-10-18 · D1 2026-10-30 · Firestore/Identity-Platform/Cloud Run 2026-11-07).

> ⚠️ **القاعدة الحاكمة للمالك (لا تُغيّر):** صفر التزام مالي الآن. اللعبة يجب أن تعمل على الخطط المجانية؛ وأي دولار يُدفع لـ Cloudflare لاحقاً يجب أن يُدفع فقط بعد إثبات النجاح التجاري. هذا المستند لا يتخذ أي قرار إنفاق نيابةً عن المالك — يعرض فقط **متى وكم بالضبط** يبدأ الدفع إذا لزمه.

---

## 1. الملخص التنفيذي

1. **نعم، يمكن تشغيل Ranked V1 على Cloudflare Free + Firebase Auth المجاني بتكلفة $0/mo** حتى مقياس **10,000 لاعب بمعدل 10 مباريات مصنفة/لاعب/شهر**، بما لا يكسر أي حد مجاني حقيقي لنسبة المطابق التي تلتزم بها.
2. **Firebase Auth لا يحتاج أي ترقية أو Identity Platform.** التطبيق يستخدم **anonymous + email/password فقط** (مؤكد في الكود: `native/.../AuthRepository.kt`)؛ لا هاتف، لا رسائل SMS، لا Google/Facebook providers. على Spark (الخطة المجانية) هذه الطرق مجانية بـ$0؛ وعلى Identity Platform: Tier-1 المجاني يغطي أول **50,000 MAU** بـ$0 (القسم 3).
3. **حتى Architectural A (الحالية partially) ليست خياراً V1**؛ خطة V1 هي **Architecture B** (Cloudflare authority كاملة، Firebase = auth فقط)، لكن مُشار بأن تكون **على Free** بالكامل قدر الإمكان.
4. **التكلفة الشهرية عند السيناريوهات الخمسة المطلوبة: $0.00–$0.00** في الظروف المعقولة — الجدول في القسم 7.
5. **أفضل طريقة للمضي:** لا تُمكّن أي خطة مدفوعة الآن؛ راقب 3 مقاييس (CPU لكل settle، أسطر/D1 writes/day، requests/day)؛ ابدأ بمعيار قياس واحد (CPU)؛ ثم قرار مالك واحد عند أول threshold حقيقي.
6. **محددان يسحران أولاً بسيناريو 10 آلاف لاعب:** حدود اليوم لـ Worker CPU (settle ≤ 10ms — يحتاج قياس) وLIMITS اليومية لـ DO/D1 Writes (≈66k rows/day مقابل 100k/day — القسم 7.4).
7. **لا مساومة على** الـ settlement atomicity، الـ replay protection، الـ anti-cheat، ولا فقدان نتيجة أي لاعب — أبداً (القسم 8).

---

## 2. القيد التجاري المعلن

- **القيد:** لا يمكن الالتزام بتكاليف بنية تحتية متكررة في هذه المرحلة.
- **الطموح:** معمارية تظل قابلة للنمو إلى لعبة تجارية ناجحة دون إعادة كتابة.
- **النتيجة الطبيعية:** خطة V1 = **إصدار مصغّر من Architecture B** (من التقرير الأخير), مع **مراحل ترقية "trigger-based"** — أي أن الانتقال Free→Paid قرار تجاري، لا شيء يُفعل "احتياطاً".

---

## 3. Firebase Auth — التحقق الفعلي من الكربون واستخدام الخطط المجانية

### 3.1 ما يستخدمه التطبيق فعلاً (مؤكد من الكود)

`native/app/src/main/java/com/estemshan/game/data/AuthRepository.kt`:
- `signInAnonymously()`
- `signInWithEmailAndPassword(email, password)`

لا يوجد:
- هاتف (SMS — مكلف بالأساس)
- Google Sign-In / Facebook / Apple / Anonymous multi-provider — أي مزوّد آخر
- لا يوجد ربط `IdentityPlatform` مخصص في `firebase.json` (فهو `functions` + `firestore` + `hosting` + emulators فقط) ولا أي إشارة في `.firebaserc` للمشروع على Blaze.

### 3.2 تكلفة الـ Auth على الخطط المجانية

| المكون | الخطة المجانية من Firebase (Spark) | Identity Platform (Tier-1) |
|---|---|---|
| Email/Password | **$0** | **$0 تحت 50k MAU** ثم $0.0055 → $0.0046 → $0.0032/MAU |
| Anonymous | **$0** (anonymous يُحسب كـ MAU) | $0 تحت 50k MAU |
| Phone/SMS | **غير مستخدم** | غير مستخدم (لا يُحتسب) |
| مزودون آخرون | غير مستخدم | غير مستخدم |
| Auth على 5k–10k لاعبين | **$0/mo** | **$0/mo** (أصغر بـ 5× من الحد 50k) |

**الخلاصة:** لا حاجة للـ Blaze، لا Identity Platform، لا تعديل أي Firebase settings. **التحقق الوحيد المطلوب قبل النشر الأول هو أن مشروع Firebase ما زال على Spark** — هذا مُثبت بالـ console وليس بالكود (انظر الأسئلة المفتوحة في القسم 11).

### 3.3 وفرة الخطة المجانية على جانب الإنتاج (Functions/Firestore في الرتبة الحرجة)

مسار Ranked المنتقى (Architecture B على Free):
- **لا تكاليف Firestore** على أي عملية settlement (لا يوجد Firestore في المسار إطلاقاً).
- **لا تكاليف Cloud Functions** على الرتب الحرجة.
- Cloud Functions تبقى لمسارات أخرى (matchmaking, party join, season reset scheduler) — خارج نطاق هذا المستند؛ وقد يكون لها رسوم Spark-مجانية أو تحتاج Blaze لاحقاً — **لا قرار هنا**.

---

## 4. المعمارية المقترحة لـ V1 FREE-FIRST

### 4.1 الرسم

```
Android App
   │  Firebase Auth (email/password + anonymous — مجاني)
   ▼
Cloudflare Worker  (/call/settleMatch — 3/3 callables as today)
   │  verify Firebase ID token (JWKS — مجاني)
   ▼
MatchDO (per match, SQLite)
   │  settle: fold + claim + profiles (نفس Step 1/2 الحالية)
   ▼
ranked_events (D1 free db)  ← عبر alarm drain (نفس D3/D7)
   ▼
(اختياري) R2 Free — سجلات خام للتدقيق، بمساحة ≤10GB مجاناً
```

- **Hard rule ثابتة:** لا دفق للـ RP يُقرأ من Firestore، لا يوجد functions dependency على المسار النقدي.
- **Consistent مع Step 1+2 الحالية** — لا يغيّر المعمارية القائمة؛ هو تشدّد لها على Free plan.

### 4.2 ما يعمل على Free، وما لا يعمل

| الجزء | على Free plan | ملاحظات |
|---|---|---|
| Workers | ✅ | 100k req/day (3M/month) — كافٍ جداً |
| Durable Objects (SQLite فقط) | ✅ | **بالضبط ما نستخدمه؛ لا KV** |
| D1 | ✅ | 5M rows read/day · 100k rows write/day · 5GB · 10 DBs |
| R2 | ✅ | 10 GB/mo تخزين · $0 egress لأول مرة |
| Cron Triggers | ✅ | 5/account مجاني (وليس ضرورياً — alarm cycle كافٍ) |
| Workers Logs | ✅ | 200k events/day، 3 أيام retention |
| Queues | ⚠️ غير لازمة | نكافئ alarm cycle الـ D3؛ لو أضفناها لاحقاً: 10k ops/day مجاني |
| Custom domain | ⚠️ | اختياري — على Free يمكن استخدام الـ workers.dev domain |

**المجموع الشهري المطلوب: $0.00.**

---

## 5. استخدام الموارد لكل match (الموديل)

`ranking-type ملاحظة:` كل الأرقام "لكل عملية settlement واحدة" (match بـ 4 لاعبين مختلطين).

| العملية | الاستخدام | يضرب ضد حد Free يوم
|---|---|---|
| Worker: `/call/settleMatch` (outer) | **1 request** | 100,000/day |
| DO: resolveTimeout / settle RPC | **1 DO request** (stub.fetch) + **1 alarm** (إن تم تفعيل outbox) | ضمن حصته 100k/day |
| DO SQLite rows | **reads ≈17** (13 archive rows + 4 profiles) + **writes ≈10** (claim 1 + 4 profile upserts + outbox/ledger ~2 + match doc) | 100k writes/day |
| D1 rows (لو كانت ranked مش Docteur D1-authoritative) | **6 writes** (4 upserts + claim + event) | 100k writes/day |
| CPU per settle (المخاطر الرئيسية) | **يجب قياسها** — المستهدف ≤ 5ms، المقبول على Free ≤ 10ms | 10ms/invocation |
| Storage per match | **~35KB** (archives+hands)؛ ~2KB hot (claim+profiles) | 5GB DO / D1 |
| Logs | **~2 log events per settle** | 200k/day |

**ملاحظة صدق:** الأرقام أعلاه نموذج حساب هندسي، لا قياس production نهائي. يجب تثبيته عبر قياس حقيقي (القسم 9.4) قبل إطلاق V1 — تحديب CPU أعمد لازم خاصتاً.

---

## 6. حدود الخطط المجانية الرسمية (تحققت منها بنفسي 2026-11-07)

| الخدمة | الحد المجاني اليومي | الحد الشهري الضمني |
|---|---|---|
| Workers requests | **100,000 / day** | ~3,000,000 |
| Workers CPU time | **10 ms per invocation** | لا يوجد حد شهري — 10ms صارم |
| DO requests (SQLite) | **100,000 / day** | ~3,000,000 |
| DO duration | **13,000 GB-s / day** | ~390,000 GB-s |
| DO SQLite reads | **5,000,000 / day** | ~150,000,000 |
| DO SQLite writes | **100,000 / day** | ~3,000,000 |
| DO SQLite storage | **5 GB إجمالي** | — |
| D1 rows read | **5,000,000 / day** | ~150,000,000 |
| D1 rows written | **100,000 / day** | ~3,000,000 |
| D1 storage | **5 GB إجمالي** | **10 DBs** · **500MB/DB** |
| R2 storage | **10 GB-mo** | — |
| R2 operations | 1M Class A + 10M Class B / شهر | — |
| Queues | 10,000 ops / day | ~300,000 |
| Cron Triggers | 5 / account | — |
| Workers Logs | 200,000 events/day (3 أيام احتفاظ) | — |
| D1 Time Travel (PITR) | **7 أيام** | 30 يوم على المدفوعة |
| Firebase Auth | **$0** لأول 50k MAU | — (لا يُحتسب phone إلا إن أُضيف) |
| Firestore (غير مستخدم) | — | — |
| Cloud Functions (غير مستخدم) | — | — |

---

## 7. السيناريوهات المطلوبة (مع افتراضات معلّمة)

**الافتراضات:**
- 10 مباريات مصنفة لكل active player/شهر (MID، بحساسية 6/15 في 9).
- كل match = حالياً تسوية واحدة (4 لاعبين).
- الأرشفة: السجلات الخام تنشأ على R2 (أو تُترك على DO SQLite) — حدود التحويل موضحة.

### 7.1 الجدول الرئيسي

| اللاعبون | matches/mo | matches/day | Outer req/day | DO req/day (RPC+alarm) | DO/D1 writes/day | تكلفة الشهر |
|---:|---:|---:|---:|---:|---:|---:|
| **100** | 1,000 | 33 | 33 | 66 | 660 | **$0.00** |
| **500** | 5,000 | 167 | 167 | 333 | 3,333 | **$0.00** |
| **1,000** | 10,000 | 333 | 333 | 667 | 6,667 | **$0.00** |
| **5,000** | 50,000 | 1,667 | 1,667 | 3,333 | 33,333 | **$0.00** |
| **10,000** | 100,000 | 3,333 | 3,333 | 6,667 | 66,667 | **$0.00**† |

† $0 بشرط: storage تحت 5GB في DO/D1 (~4 أشهر من 100k matches بـ 35KB/storage = 3.5GB)، وCPU < 10ms لكل settle، وقناة أرشفة السجلات القديمة لـ R2 مفعّلة بعد الشهر الأول.

### 7.2 استهلاك التخزين (متوقف علي R2 أو بدونه)

| اللاعبون | logs/year | بدون أرشفة R2 (stored في DO/D1) | مع أرشفة R2 |
|---:|---:|---:|---:|
| 100 | 350 MB | 350 MB — OK | 350 MB ≤ 10GB |
| 500 | 1.75 GB | 1.75 GB — OK | 1.75 GB ≤ 10GB |
| 1,000 | 3.5 GB | 3.5 GB — OK (قرب الحد) | 3.5 GB ≤ 10GB |
| 5,000 | 17.5 GB | **تجاوز Free (5GB) خلال ~3.5 أشهر** | 17.5 GB ≤ 10GB؟ **تجاوز في R2 أيضاً** → لا بد من مسح قديم |
| 10,000 | 35 GB | **تجاوز خلال 6 أسابيع** | **تجاوز R2 10GB خلال السنة الأولى** |

**التوصية:** أرشفة دورية (مثال: مسح شهري للوثائق الأقدم من 90 يوم — مطابقة للسياسة في Document Set) مطلوبة لعمق V1; تلقائياً يضمن `<= 10GB` عبر 5k لاعبين.

### 7.3 استهلاك الـ requests تحت الـ Free — مؤشر صحة

- Workers requests/day @ مقياس 10k لاعبين: **3,333 / 100,000 يومياً (3.3%)**
- DO requests/day: **6,667 / 100,000 (6.7%)**
- D1 rows read/day: **~45,000 / 5,000,000 (0.9%)**
- D1 rows write/day: **~20,000 / 100,000 (20%)** — آمن
- DO SQLite writes/day: **~66,667 / 100,000 (67%)** — **السبب الأقرب لبلوغ الحد عند ~15k لاعب بنفس النمط**؛ الحل: تقليص archive writes أو Upgrade
- Workers Logs: **~6,700 / 200,000 (3%)** — آمن
- Cron triggers: **1/5 — آمن**

### 7.4 ترتيب حدود بلوغها أولاً (سيناريوهات 5k–10k)

1. **DO SQLite writes/day** — 66,667 الآن عند 10k؛ تقطع 100k/day عند نحو **15k لاعب** بنفس النمط.
2. **CPU لكل settle > 10ms** — خطر من اليوم الأول؛ يحتاج قياس (انظر القسم 9.4).
3. **DO SQLite storage 5GB** — عند ~1,500 matches (500 لاعبين/سنة) بدون أرشـفة.
4. **DO requests/day** — عند ~150k match/day (≈450k لاعبين بهذا النمط)؛ كله مبالغ فيه.
5. **Workers requests/day** — عند ~270k لاعبين للـ MID؛ غير محتمل الآن.
6. **Workers Logs 200k/day** — غير محتمل.

### 7.5 حساسية (6 vs 10 vs 15 matches/player/month)

| اللاعبون | 6 م/لاعب/شهر (matches/day) | **MID** | 15 م/لاعب/شهر |
|---:|---:|---:|---:|
| 5,000 | 1,000/day → 40k DO-writes/day | **1,667/day → 66k** | 2,500/day → 100k |
| 10,000 | 2,000/day → 40k DO-writes | **3,333/day → 67k** | 5,000/day → **100k (حد Free)** |

**الخلاصة:** الحل ARCH-B على Free آمن تقنياً في كل السيناريوهات الخمسة **بشرط أرشفة التقارير القديمة والقياس المستمر للـ CPU**.

---

## 8. عندما يبلغ حد Free — ماذا يحدث ولمــاذا البيانات لن تُفقد

### 8.1 المبدأ المقاسيقي (غير قابل للمساومة)

- **لا يُكتب أي RP أو نتيجة match إذا لم تكتمل المعاملة كاملة.** المعمارية الحالية بإنفاذ ذلك دائماً: الـ claim في نفس الـ stretch مع كتابة الـ profiles؛ لو فشلت أي مرحلة، لا شيء يوقع — الماتش لا نتيجة له، ويعتبر مباراة "بلا نتيجة" (للمراجعة).
- **ما معنى "Free limit" عملياً؟**
  - **Workers 100k/day** بتجاوزه: Cloudflare رفض الـ invocation قبل تشغيل الكود = **صفر عمل** = لا RP/نتيجة مطبقة، لا claim مكتوبة.
  - **DO 100k/day**: مثلها.
  - **DO/D1 100k writes/day**: المعاملة الثانية (ملفات Profiles) ترفض = RPC تعيد error = المعالجة تنكسر **قبل أن يحذف claim**؛ يعيد المحاولة لاحقاً، ولا يوجد أثر نصف تطبيق.
  - **DO 13k GB-s/day**: الحد نادر جداً (وقت فعال لكل settlement ~10–25ms، لا يقترب من 13k).
  - **Workers CPU 10ms/invocation**: الـ invocation يفشل فوراً = صفر عمل = لا شيء يُطبق.

كل هذه **مسؤولية مكانية**: تنفيذ اليوم التالي (midnight UTC) يعفي تلقائياً؛ أو ترقية إلى Workers Paid لحظتها (لا حاجة لتغيير سطر واحد).

### 8.2 ما يؤدي بالنظام تحديداً نحو الفشل الجزئي؟

- `alarm()` محدود (counts ضمن DO requests): يحد من الـ drain محدود — غير خطير، عند التخطي يعيد المزامنة لاحقاً (outbox يظل صحيحا، RP لا يُفقد).
- D1 Time Travel 7 أيام مجاني — يمنحك نافذة إنقاذ واحدة على الأقل.

### 8.3 عندما يقترب حد Free — خطة الاستجابة

1. **100% استشعار:** Worker يعرف مسبقاً أنه على Free؛ يمكنه (اختياري) إرجاع `UNAVAILABLE` على `settleMatch` بصوت `SETTLEMENT_CAPACITY_LIMIT` عندما يقترب من الحد — قبل أن ينفجر (soft cap).
2. **المباريات غير المكتملة عند الانفجار** ستبقى "لم تسوَّ بعد" — **لا RP ولا نتيجة**؛ اللاعبون يعيدون المحاولة بعد منتصف الليل أو بعد ترقية — **نفس البيانات**.
3. **التصميم يستلزم تصحيحاً واحداً (موصى به لاحقاً):** limit alert على `requests/day` عند 80% → email/log.

### 8.4 ما لا يحدث

- ❌ **لن يُدَّعى أن RP صحيح** إذا اكتملت المعاملة جزئياً.
- ❌ **لن يُطبق RP مرتين** — الـ claim مرة واحدة فقط (قبلاً أو لاحقاً).
- ❌ **لن تفشل حدود Firestore** كتخفيف لـ fallback (أي fallback إلى Firestore للـ RP سيُكتب لاحقاً بقرار من المالك، لا افتراضي).
- ❌ **لن يُفعّل أي billing تلقائياً** — Cloudflare ترفض الكود، ولا تخصخص لنفسها.

---

## 9. مسار Free → Paid (بدون تغيير المعمارية)

### 9.1 الترقية بنقرة واحدة

| الخطوة | ما يتغير | التكلفة/mo |
|---|---|---|
| Workers Free → **Workers Paid** | كل الحدود اليومية تختفي (DO, D1, كل Storage, CPU 10ms → دقائق)؛ 30 يوم Time Travel بدل 7 | **$5** |
| لا تغيير على الكود | لا شيء — نفس `wrangler.toml` بما فيها bindings | $0 |
| لا تغييرات على Firebase | لا تغيير؛ Auth Tier-1 tier كما هو (=$0 عند ≤50k) | $0 |
| لا تغيير على `firestore.rules` | محفوظ | — |
| لا تغيير على `firestore.indexes` | غير مطلوب | — |

**الملاحظة الأكثر أهمية:** الترقية تنعكس تلقائياً؛ لا كود يُلمس. لا "migration" ضرورية ولا export/import (طالما كانت D1 نفسها).

### 9.2 متى تضرب بـ Free limits أولاً؟ — Triggers للقرار الواحد

| Trigger | الحد | ماذا أنصح
|---|---|---|
| DO SQLite writes/day > 80k لثلاثة أيام متتالية | 80% من 100k/day | **احتاج upgrade بالأشهر التالية فقط عندما يصل ذلك** |
| CPU per settle > 10ms بشكل منتظم أو production error | Workers Free hard limit | **العمل على $5 — قرار المالك** |
| "هذا وُمقف ترحيل حقيقي لـ production" (iskilled hype) | — | $5 على القل |
| لاعبون بـ 10k+ مستمر | — | $5 |
| R2 > 8GB أو storage > 4GB في DO/D1 | 80% من Free storage | تدوير vault أسبوعي؛ لو استمر النمو → $5 (لا بديل مجاني أفضل) |
| Copy failed migration / recoverability | 7-day PITR غير كافية | افحص، ثم ترقّي لاحقاً |

**إذا لم يصل أي trigger — تبقى على Free مجاناً للأبد.**

### 9.3 ما لا يزال Free بعد الترقية B ≠ يطالب Firebase Blaze

- Firebase Auth: يظل على Spark؛ لا Blaze مطلوب.
- Firestore في المسار النقدي للـ Ranked: **غير مستخدم على الإطلاق** — Blaze غير مطلوب للرانك.
- Functions السيارية بحاجة Blaze لأي use case غير Free (matchmaking إلخ) — خارج نطاق هذا المستند وقرار منفصل.

### 9.4 الخطوات المطلوبة قبل أي إطلاق إنتاج V1 (أقترحها دون اتخاذ قرار)

1. **قياس absolute CPU** لكل `settleMatch` — تشغيل 10,000 settles وVધر الأقصى والمتوسط المئوي (p50, p90, p99, max) — على جهاز مهارات عادلة.
2. **قياس DO RPC → ACK alarm** لـ outbox في production-like.
3. **سقف logging** — Workers Logs على  Free retention 3 أيام كافية لـ V1؛ إن أردنا persistence للـ audit طويل → يمكنول لـ R2 سرد من الـ outbox (decision مالك لاحق).
4. **إغلاق التوافق بشكل نهائي مع PR #199** — لا merge طالما خارج شروط #8.

---

## 10. مصفوفة المخاطر في Free-first

| # | الخطر | الاحتواء | من يملك القرار |
|---|---|---|---|
| 1 | CPU > 10ms kills production settle | قياس مسبق (9.4)؛ لو فشل → $5 فوراً | المالك فقط |
| 2 | DO writes exhaust at ~15k players | archiving إلى R2 شهرياً (غير إدراك للـ hot path) | هندسي |
| 3 | بعض المباريات لا تُسوّى (limit) | fail-closed + retry؛ لا RP تُفقد أبداً | لا يحتاج قراراً — موجود بالتصميم |
| 4 | لاعبون Tide-over-storage خفي | daily prune direction إلى R2 | هندسي |
| 5 | Firebase Spark لغي التكلفة عند زيادة Auth | +50k MAU مجاني؛ لا شيء يُفعّل تلقائياً | لا قرار حتى يتجاوز الحد |
| 6 | كونه يبقى عرضة لـ limits uncited يومياً | Slack/Log alerts على 80% من كل limit — يحتاج مراقب (blocked) | قرار مالك + فريق |

---

## 11. الأسئلة المفتوحة التي تحتاج المالك

1. **هل مشروع Firebase لا يزال على Spark (غير Blaze)؟** هذا يمكن التحقق من console.google.com — **أنا لا أقرأ token ولا أملك الوصول** — يجب أن تؤكد أو تفيد.
2. **هل كانت بعض الخدمات الأخرى (matchmaking, party join, season reset scheduler) تحتاج Blaze؟** — خارج نطاق مستندي؛ توثيق قرار منفصل.
3. **هل تريد إشعار مجاني بنسبة 80/100% منFree limits** (Workers Logs → R2؟) أم mawtch تشغيل فحسب غير خطير؟
4. **هل الأرشفة على R2 ضرورية للـ V1 أم تُترك SQL بسيط؟** — R2 يحتاج binding+مروّع effiect (لكن R2 Free مجاني؛ لا قرار مهم).
5. **متى يكون $5 مبلغاً مقبولاً ، أو يمكن انتظاره حتى trigger؟**
6. **PR #199 يدخل في V1 أم تؤجله لمرحلة handle الإصدار قبل shipping؟**

---

## 12. الموارد والروابط المستخدمة

- Workers Pricing — https://developers.cloudflare.com/workers/platform/pricing/ (verified 2026-10-02)
- Durable Objects Pricing — https://developers.cloudflare.com/durable-objects/platform/pricing/ (verified 2026-10-18)
- D1 Pricing — https://developers.cloudflare.com/d1/platform/pricing/ (verified 2026-10-30)
- D1 Limits — https://developers.cloudflare.com/d1/platform/limits/ (verified 2026-10-30)
- D1 API — https://developers.cloudflare.com/d1/worker-api/d1-database/ (verified 2026-06-22)
- Cron Triggers — https://developers.cloudflare.com/workers/configuration/cron-triggers/ (verified 2026-11)
- R2 Pricing — https://developers.cloudflare.com/r2/pricing/ (verified 2026-10-02)
- Queues Pricing — https://developers.cloudflare.com/queues/platform/pricing/ (verified 2026-10-02)
- Identity Platform Pricing (Firebase Auth) — https://cloud.google.com/identity-platform/pricing (verified 2026-11-07)
- Firestore Pricing — https://cloud.google.com/firestore/pricing (verified 2026-11-07) — لا توجد أهمية له هنا؛ مدرج لمقارنة فقط
- كود الإنتاج في هذا الفرع — `native/app/src/.../AuthRepository.kt` (anonymous + email/password فقط)
- الوثائق المثبتة محلياً — `docs/implementation/Stage0_O06_RP_Port_Design.md` · `Stage0_O06_Profile_Authority_Gap.md` · `Stage0_O06_Export_Leg_Design.md` · `Stage0_O06_Profile_Snapshot_Design.md`

---

## 13. الخطوات التالية المقترحة (لا تُنفذ قبل موافقتك)

1. **التأكيد المطلوب منك أولاً:** تأكيد أن مشروع Firebase على Spark (لا Blaze) + إجابة على الأسئلة في القسم 11.
2. **قياس CPU** لكل `settleMatch` على 10k تسويات (يُنفَّذ بـ `node` + الـ bundle الحالي، أو بـ `workerd` — كلاهما في الردم، بلا CI/deploy).
3. **إذا Free كافية:** لا يتم أي إجراء — ننتقل للمرحلة التالية (implementation steps as documented سابقاً في Export/Leg plan مع Free assumptions).
4. **لو Free غير كافية:** قرار المالك: إما $5/mo والاستمرار، أو بنية مختلفة (غير مرغوبة وتتنازل عن Step 1/2).
5. **عند أول تجاوز حقيقي لحد Free** (e.g., DO writes @ 80k): افعل الآن ما هو مكتوب بالتصميم (R2 pruning / $5) — لا قرار "ماذا بعد؟" إلا مالكك.

> **الخلاصة الختامية الصادقة للمالك:** نعم، هذه السيناريوهات الخمسة (100–10,000 لاعب) تتحمل التشغيل على Free Cloudflare + Free Firebase Auth بتكلفة **$0/month**، بشرط (1) أرشفة السجلات إلى R2 أو مسحها بعد 90 يوم، (2) أن CPU لكل settle < 10ms (يحتاج قياس)، (3) أن تبقى D1/DO داخل الليمتس (موضح فوق) — **ولا يُمس أي من ذلك جودة settlement أو consistency**. Firebase Auth ستظل $0 أبداً في هذا النطاق. الانتقال إلى Paid حالة مكتملة بنقرة واحدة ($5/mo) عندما يكبر اللعب رسمياً بما يكفي للاستثمار — وهو قرارك وحدك، وليس لي.
