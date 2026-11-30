# تقرير بحثي معماري ومالي — Estemshan Ranked System: أفضل معمارية طويلة المدى + التكلفة الإجمالية للملكية (TCO)

**التاريخ:** 2026-11-07 · **الفرع:** `feat/o06-do-sqlite` @ `d75b25b` · **حالة الفرع:** متزامن مع origin (0/0)، شجرة نظيفة (الـ 13 ملف docs الـ untracked كما هي) · **النوع:** بحث معماري ومالي — لا يوجد أي كود أو نشر أو تغيير إعدادات في هذا العمل.

> هذا المستند هو المخرج الوحيد للبحث. لا يحتوي على تغييرات على الكود أو المستندات المعمارية أو الإعدادات أو الفروع. كل أرقام التكلفة مبنية على صفحات الأسعار الرسمية (روابط وتواريخ التحقق في القسم 6) وحسابات صريحة وموثقة بالافتراضات (القسم 6.3). **هذه ليست توصية تسويقية؛ الأرقام تحليل هندسي.**

---

## 1. الملخص التنفيذي (Executive Summary)

1. **المعمارية الحالية (Architecture A — هجين Firebase + Cloudflare مع تصدير outbox إلى Firestore) تفقد أمام أي معمارية صافية.** الأخير هو الأسوأ مالياً من بين الخمسة الأعلى عبئاً في كل سيناريوهات المقياس (القسم 6). تُدفَع فاتورة Cloudflare **وفاتورة** Firebase معاً، وتضيف apply-leg وoutbox وEventual Consistency لا يشتري شيئاً تقنياً من الأطروحة الأساسية.
2. **الخيار الأفضل: Architecture B — Cloudflare يصبح الـ Ranked Authority الكاملة، وFirebase يبقى Authentication فقط، ويخرج Firestore من مسار الـ Ranked بالكامل.** باستخدام D1 كمتجر مشترك للبيانات المشتركة (profiles، seasons، ranked_events، leaderboards) وDurable Objects (MatchDO لكل ماتش) للـ atomic fold والـ replay protection، كما تم بالفعل في Step 1+2.
3. **الأرقام تدعم B بوضوح عند كل مقياس فوق 50 ألف لاعب:** نحو **$281 vs $387** شهرياً عند 100 ألف (مع $275 تكلفة Auth مشتركة بين الجميع)، ونحو **$2146 vs $2677** عند 500 ألف، ونحو **$4536 vs $5540** عند مليون (القسم 6.4). الفرق مصدره الأكبر ليس تكلفة العمليات الرخيصة بل **تكلفة التخزين وتوسّع الكتابة (write amplification)** في Firestore، وضرورة تصميم أرشفة السجلات في R2 لأي معمارية (القسم 6.5).
4. **Firebase Auth يبقى.** لا يدفع ثمنه سوى tier الصغير (أول 50 ألف MAU مجاني؛ بعده ≈ $0.0046 لكل MAU). استبدال Auth تماماً بـ identity ذاتي خارج النطاق والعائد المالي لا يبرره أبداً في هذه المرحلة.
5. **أفضل معمارية تقنية ≠ أفضل معمارية مالية ≠ الأفضل لـ Estemshan.** B هو الثلاثة معاً (القسم 12)، لكن مع حارس صارم: قفل التخزين لكل match يمنع انفجار تكلفة التخزين (القسم 9)، والترحيل خطوة واحدة مصممة مع اختبار end-to-end قبل الفصل على main (القسم 10).
6. **لا تُنفّذ شيئاً بناءً على هذا التقرير وحده.** التالي خطوة واحدة بموافقة صريحة (القسم 13).

---

## 2. الوضع الحالي — تحققات فعلية (مرت على الأقران قبل يوم واحد من اليوم)

الفرع `feat/o06-do-sqlite` @ `d75b25b`، متطابق مع `origin/feat/o06-do-sqlite` (0/0)، وشجرة العمل نظيفة، وملف الـ 13 ملفات docs الـ untracked لم تُمس. PR #199 مفتوح على `main` ولم يُدمج.

### 2.1 القطع المعمارية موجودة فعلاً

- **`:authority-core`** (Kotlin Multiplatform، بدون أي `firebase-*` imports؛ التبعيات: `:engine` + kotlinx-coroutines-core فقط): منطق التسوية `settleOnce(db, uid, data)` ودورة `reclaimOnce` و`resolveTimeoutOnce` بتوقيعات `(uid, data)` جديدة — منقولة حرفياً من main (PR #198 / RP Port Step 1) ومُغطاة بـ 151 اختباراً على بيئة JS/Node.
- **`DoSchema.kt` / `DoStorage.kt`** (Step 2, `b44796c`): جدول `profiles` (uid PK, data JSON, updated_at) داخل MatchDO، كتابة merge-write للحقول الـ contract- فقط والباقي محفوظ؛ `readProfile/writeProfile` داخل نفس الـ synchronous stretch. **ملاحظة نقدية:** الـ profiles الآن لكل match على حدة، وهو ما يجعل انتقال الـ progression بين الماتشات مستحيلاً بدون طبقة مشتركة (انظر 2.3).
- **`:functions`** adapter بتحويل استثناءات فقط (AuthorityError → HttpsError) — لا منطق منقول. الـ bundle نفسه يعالج أي callable له `__trigger`/`__endpoint` بعد إصلاح Step-1-layered port.
- **Worker** (`native/worker`): `CALLABLES = 3` (`engineSmoke`, `settleMatch`, `resolveDecisionTimeout`)، Router عبر `/call/*` ثم `MatchDO` بـ `stub.fetch("/rpc/settle|timeout")`، DO لكل ماتش، و`DO_SCHEMA` نفسه المصدر الوحيد في `DoSchema.kt`. إصلاح العقد (subset containment بدل equality) أُقر واختُبر: **55/55 خضراء**.

### 2.2 ما تم تحقيقه في هذا الفرع

- Step 1 (RP settlement port, S47–S51+ timeout) — مُختبر: `:authority-core` 151/151، `:functions` 631/631، Worker 55/55، صفر skipped.
- Step 2 (D6 profiles substrate) — 153/153، مع إصلاح fail-closed pins.
- دمج PR #199 لم يحصل؛ كل القطع المذكورة فوق مُثبتة محلياً فقط.
- الـ migration من main إلى هذا الفرع موجود في `5c2b07a`.

### 2.3 نقاط الضعف المُثبتة (وموثقة بالفعل في الريبو نفسه)

1. **تصفير الانتقال عبر الماتشات (D6 gap):** الـ `profiles` table داخل MatchDO يعني أن fold الخاص بماتش N لا ينتقل إلى ماتش N+1 — التقرير `Stage0_O06_Profile_Authority_Gap.md` يسميها "documented blocker" بتوصية Topology A (Firestore تبقى authority + outbox تصدير). هذه مشكلة تُحل بقرار مالك (القسم 11)، ولا يحلها كود واحد بمفرده.
2. **`match_outbox` غير منشأة بعد** (تصدير Step 3 غير منفذ) — لا توجد أي قناة تصدير خارج DO حالياً.
3. **العقد الأولي للـ Worker كان ينفجر عند أي توسيع للحوسبة من main** (manifest pins تساوي equality) — أُصلح Stream contract، لكن أي مالك/مستشار مستقبلي يمكنه كسره بسهولة دون Guardian (التوصية في القسم 9).
4. **توسّع المفاتيح ("14-64KB لكل عمل لعب"):** الاحتفاظ بسجلات اللعب الكاملة في أي مخزن ينتج ميغابايتات شهرياً بلا رؤية للنمو (القسم 6.5 و9.1).
5. **مسار الإنتاج الحالي Firebase-only مكلف للقراءة**: `settleMatch` في الـ Kotlin Function تقرأ الوثيقة + ~13 archives + 4 بروفايلات + claim + season قبل الكتابة ≈ 20 قراءة/وثيقة لكل تسوية (القسم 6.3).
6. **لا يوجد onCreate trigger** داخل Functions — كل إنشاء match يمر عبر العميل (native/services's `startMatch` داخل عملية الأندرويد) أو server-side (matchmaking/pool). أي تصميم seed يحتاج القرار هذا علانيةً (القسم 10).
7. **Firebase Auth نفسه مجاني تقريباً تحت 50 ألف MAU** لكنه يصبح بنداً حقيقياً ($275 @100k → $4,415 @1M) — القسم 6.4.

### 2.4 ما يبدو "مقبولاً مؤقتاً" لكنه ليس تصميماً خالصاً

- Topology A في الـ gap note = حالة انتقال فقط إذا قررها المالك؛ ليست وجهة.

---

## 3. المعماريات الأربع قيد البحث (+baseline)

### Architecture A — هجين Firebase + Cloudflare (الموجود جزئياً الآن)

**الفكرة:** Firestore يبقى الـ authoritative لبيانات الحساب والبروفايل؛ Cloudflare (Worker → MatchDO → SQL) ينفذ الـ fold والـ claim (replay protection)؛ `match_outbox` → alarm drain → `D1 ranked_events`؛ Firebase apply-leg تقرأ الأحداث من D1 وتطبقها على Firestore (`update()` — مطلق، idempotent) بشكل periodical.

**أين تقع authority حساب اللاعب؟** في Firestore. الـ DO هو VM تحليلية لكل ماتش لا أكثر.

**من يقرأ من ماذا؟** التطبيق يبقى يقرأ `players/{uid}` من Firestore (لا تغيير على UI). الـ DO هرگز لا يقرأ Firestore. Firebase يبقى داخل مسار كتابة الـ progression — هذه هي مشكلته.

**الإيجابيات:** أصغر تغيير على الكود الحالي (الـ production ما زال Firebase-only؛ الفرع الحالي يجمع كل الواجهات)؛ لا يلمس UI؛ مرحلة ترحيل "بديهية".

**السلبيات (مع الأدلة):**
- **أعلى تكلفة تشغيلية عند كل مقياس** (القسم 6 — كل سيناريو) لأنه يدفع Cloudflare **و** Firestore معاً + apply-leg (Function + دفق events) + تكلفة التخزين `players/{uid}` المكتوبة داخل Firestore (write amplification: 4 updates/match) بدون أي مكسب.
- **Eventual Consistency إضافية** عبر apply-leg: اللاعب الذي يسجل ماتش جديد أثناء تأخر التصدير يرى بروفايله بأرصدة قديمة — لا يمنع الخطأ في الـ fold لكنه يصعّد احتمال رفض تسوية واحدة على الأقل للحالات الحدية.
- **Flight recorder مزدوج:** `settlement_claim` في الـ MatchDO و`ranked_events` في D1 والبروفايل في Firestore — ثلاثة أماكن لنفس الحقيقة، بصحاح 3 مسار خطأ، بثقة 0 مسار تصحيح.
- **Engineering budget** يعطي نتائج صفرية على الـ product (المستخدم لا يرى شيئاً من هذا).

### Architecture B — Cloudflare تصبح الـ Ranked Authority بالكامل (الموصى به)

**الفكرة:** كل شيء متعلق بالرانك يعيش داخل Cloudflare:
- **D1** (قاعدة `ranked`): `ranked_profiles` (uid, rp, tier, division, season_id, placement_state, demotion_shield, games/king/second/third/koz, highest_rank, version)، `ranked_seasons`، `ranked_events` (audit)، `ranked_matches` (settlement records + corrections)، `ranked_leaderboards` (materialized أو مع index على rp).
- **MatchDO** (أو DO بأدوار أوسع later): الـ synchronous fold، الـ once-only claim، الـ timeout arbitration — كما هو موجود في Step 1/2 (لا إعادة كتابة منطق — مجرد topology جديدة).
- **Firebase Auth تبقى فقط للهوية:** الـ Worker يتحقق من الـ ID token عبر JWKS (كما هو موجود في `native/worker/src/verifier.js`). لا وجود لـ Firestore ولا Functions في مسار Ranked.

**أين تقع authority حساب اللاعب؟** في D1. الـ MatchDO ينفذ الطيّ حرفياً (Step 1/2 كما هو) ويعيد البيانات إلى D1 بدل Firestore — عبر نفس الـ outbox-staged route أو مرات ranked_events مباشرةً (القسم 3.5 بسيناريوهين).

**من يقرأ من ماذا؟** التطبيق (أو خدمة الـ API) يقرأ البروفايل والـ leaderboard من Worker endpoint (`/call/getRankedProfile`, `/call/getRankedLeaderboard` — متروك للمستقبل) الذي يقرأ من D1 بـ index (<<1ms). UI يبقى على Firestore لبقية البيانات، ما لم يُنقل القسم 11 لاحقاً.

**الإيجابيات:**
- ملكية واحدة لبيانات Ranked — أسهل في النسخ الاحتياطي (D1 Time Travel, 30 يوم)، والـ restores، والـ exits.
- **Atomicity بالمبدأ:** الـ DO's reads→writes في stretch واحد + `claim` (once-only) — تتحقق A17 كما هو مصمم، بدون وسيط خارجي.
- **أرخص عند المقياس** — القسم 6.4 ($5-6/mo عند 1-10k, $5-6/mo عند 50k، $282 عند 100k، $4536 عند 1M بما فيها auth المشترك).
- **صافي البساطة التشغيلية للأمد البعيد** — منصة واحدة للحداثة للـ Ranked يعني Monitoring/Logs/Alerts/Deploy/Rollback/PITR واحدة.

**السلبيات:**
- ترحيل بحجم متوسط (القسم 10): backfill بروفايلات، إعادة توجيه قراءات التطبيق (PlayerService/ProfileScreen)، استراتيجية rollback (القسم 10.7).
- D1 single-writer لكل قاعدة (حقيقة موثقة) — أحجام الكتابة ~4 rows per match؛ لا problem على مقياسنا، لكن يجب دعمها بـ shards لو تجاوزنا ~1,000 write/s على نفس الـ row pattern (القسم 9.2).
- تحتاج حزمة عمل واحدة معقولة الحجم للـ UI + التطبيق (القسم 9, 10).

### Architecture C — Firebase Auth للهوية وأي بيانات بعد ذلك على Cloudflare (توسع B)

**الفكرة:** احذف كل شيء من Firestore — ليس فقط Ranked — بل الغرف، الماتشات، العقود، التصويت، النشر، كل شيء، وانقله إلى Cloudflare (D1/DO).

**لماذا تُعتبر:** لأن Firestore نفسه يصبح مجرد واجهة جامدة بلا Firebase Functions للميزات الأخرى (غير Ranked)؛ تبقي مشروع Firebase فقط للـ Auth. الفائدة: **صفر اعتماد على Google Cloud** للبيانات (فقط Auth، وAuth تسعيره بسيط)، وربط كامل للـ infra ونفس الـ verifier.

**السلبيات:** نطاق ترحيل أكبر بكثير من B — "كل الميزات" بما فيها المناطق الأقل اختياراً للعبة حالياً. الفائدة المالية أقل من المنطق الأساسي لـ B لأن B بالفعل تحبس 80% من التكلفة. القرار المضاد: يغطي النطاق لكن يستهلك الـ execution capacity بـ 3-4 أضعاف architecture B بلا مكسب مالي محوري. **Architecture C = الوجهة طويلة الأجل لـ B وليست مهمة اليوم.**

### Architecture D — D1-الكاملة بدون Durable Objects ("D1-Only Ranked")

**الفكرة:** احذف MatchDO من المسار بالكامل. الـ settlement يصبح معاملة D1 واحدة:
```
قراءة الوثيقة (match) + قراءة الـ archives مرة
→ إعادة الحساب
→ batch(): [
    INSERT INTO ranked_claims (match_id, data) VALUES (?, ?) ON CONFLICT DO NOTHING,
    UPDATE ranked_profiles SET ... WHERE uid = ? AND version = ?,
    INSERT INTO ranked_events ... ]
```
`batch()` هو معاملة حقيقية (all-or-nothing، sequential) — موثقة رسمياً (القسم 6.1 – D1 batch). الـ once-only claim يصير constraint بسيط، والـ fold يكتب مطلق القيم مباشرةً في D1 literature.

**الإيجابيات:** أبسط معمارية على الإطلاق — مخزن واحد، معاملات batch، indexes للاختيار مرة بـ where uid = …, قراءة نسخ الرجوع بـ D1 Time Travel (30 يوم PITR). لا Durable Objects، لا outbox، لا alarm، لا حاجتها.

**السلبيات (الحقيقية):**
- **لا مرة `await` ممنوع هنا بالمبدأ —** المعاملة كلها كتلة واحدة متتابعة (batch)، وهكذا يتحقق شرط الـ atomicity بدون الـ DO. لكن الطيّ نفسه (Kotlin recompute لعبا 55 بطاقة، ~130ms للـ CPU على متوسط الكائنات) يجري خارج أي معاملة خلال قراءة البيانات — حاجة للنيابة عن كل القديم synchronous (الحساب ممنوع أن يكون في DO sync points)، أي كل شيء يصبح async/Cloudflare-style dependencies، وبذلك يُفقد ميزة "لا await بين أول قراءة وآخر كتابة" — يجب إعادة تصميم طبقة المطابقة بحيث كل جزء مربوط بـ batch واحد مرتب. قابل للتنفيذ لكنه **إعادة تصميم** وليس انتقالاً.
- **single-writer per D1**: الـ 1000 write/s لكل قاعدة — حملنا الحالي ~0.5-1 conflicting write/s عند 5 آلاف match/يوم، لا مشكلة. لكن الـ lock precision: D1 تحتجز كل batch كمعاملة كاملة، أي الـ fold كله بمعاملة واحدة لـ 4 بروفايلات معاً — جيد، لكن لو تنافستان settlement لنفس اللاعب في نفس الثانية يمران بنفس الـ batch (retry واحد — الـ `where version = ?` pattern ﻷا يستبعد الازدواجية إلا عبر `"claim exists"` check محلي أولاً). يجب تصميم كولومب `match_claim` كـ version CAS — يعمل، لكنه أكثر تعقيداً وأقل ضماناً من الـ once-only DO.
- **التخلي عن الـ DO لحذف الـ timeout arbitration المعروفة standing-in** (`resolveTimeoutOnce`, `reclaimOnce`) المكتوبة بالفعل بلغة Kotlin متكاملة مع MatchDO — هذه كبيرة: لا يمكن إعادة كتابتها بدون التكلفة.

**الخلاصة لـ D:** حقيقية ومريحة مالياً (أرخص بقدر تحدي DO requests — فرق ~$3/মাসياً بـ scale الحالي) لكنها **إعادة تصميم بعد التنفيذ** ولا تشتري ما لا تكفي B عليه. تُذكر كخيار أصلي، يُستبعد الآن، لكن يبقى fallback إن ظهرت مشاكل أداء DO لاحقاً.

### جدول مقارنة سريع (تفصيله في القسم 4 والقسم 6)

| المربع | البروفايل | الـ atomicity | التكلفة عند 50k | التكلفة عند 1M (Auth المشترك) | ملاحظة |
|---|---|---|---|---|---|
| **A** هجين | Firestore (autorité) + CF DO (fold) + outbox + D1 | جيدة لكن 3 نسخ لنفس الحقيقة | $70/mo | ~$5,860/mo | **أسوأ مثال** |
| **B** CF-Authority | **D1** + MatchDO (مؤقت) | **أفضل** (same transaction, once-only claim) | **$5.77/mo** | **$4,536/mo** | **الموصى به** |
| **C** Auth-Only | مثل B لكن بلا Firestore إطلاقاً | مثل B | $5.77/mo | $4,536/mo | الوجهة طويلة الأجل؛ نطاق أكبر |
| **D** D1-Only | **D1** فقط | جيدة عبر batch() (لكن غير احترافية على حالات التنافس) | $5.50/mo | $4,530/mo | أبسط مالياً؛ إعادة تصميم |
| **E** baseline: Firebase-only | Firestore + Functions | جيدة (runTransaction) | $55.86/mo | $5,540/mo | **الـ production الحالي** |

---

## 4. المقارنة التقنية التفصيلية

| المعيار | A — Hybrid | B — CF Authority | C — Auth-only CF | D — D1-only | E — FB-only |
|---|---|---|---|---|---|
| **authority للبروفايل** | Firestore + نسخة DO | **D1** | **D1** | **D1** | Firestore |
| **authority للمطالبة (once-only)** | MatchDO | MatchDO | MatchDO | constraint claim CAS في D1 | Firestore claim doc |
| **construct atomicity** | DO sync stretch + outbox + apply-leg (عابر ثلاثي الأطراف) | **DO stretch + D1 batch (مباشرةً)** | مثل B | D1 `batch()` (all-or-nothing حقيقي) | Firestore runTransaction |
| **retry protection** | event_key في outbox + idempotent apply | absolute-values writes + claim re-read | مثل B | claim CAS + absolute writes | claim doc + runTransaction |
| **coround reads per settle** | ~20 docs (Functions reads match + archives) | ~20 صفّ DO/D1 | مثل B | ~20 صف D1 (in batch) | ~20 docs |
| **concurrent same-player settles** | تُحدث تنافس؛ تُحيد عبر claim واحد فقط لكل matchId | **محظورة بالمبدأ** (قراءة البروفايل داخل المعاملة) | مثل B | مثل B مع CAS على `version` | مثل A (winner-takes-all بحد الوثيقة) |
| **D1 single-writer risk** | لا مشكلة | غير مؤثرة الآن؛ تحتاج sharding بعد >1k writes/s | مثل B | مؤثرة | لا مشكلة |
| **تكلفة الجهاز/المراقبة** | مختلطة (GCP + CF) | **تكوين واحد (CF)** | **تكوين واحد (CF)** | تكوين واحد (CF) | GCP فقط |
| **الـ deployment footprint** | Firebase proj + DB + CF Worker + MatchDO + D1 | CF Worker + MatchDO + D1 + (Firebase Auth) | مثل B | CF Worker + D1 (بدون MatchDO) | Firebase |
| **الملفات الجديدة المتطلبة** | apply-leg + outbox + D1 + trigger seed | D1 schema + apply/route refactor | B + باقي الميزات (نطاق كبير) | batch refactor + CAS redesign | — |
| **الـ benchmark الابتدائي (جاهز)** | محمول | **موجود (Step 1/2)** | موجود + ترحيل إضافي | يحتاج إعادة كتابة | إنتاجي |
| **قابلية الدمج مع PR #199** | حل مؤقتي | **هادف الـ PR** | قيد بعد B | يحتاج تفعيلها | — |
| **كتابات Firebase لكل match (إضافية)** | 4 | **0** | **0** | **0** | 0 |
| **قراءات Firebase لكل match** | ~0 عند الطرف | **0** | **0** | **0** | ~20 |

---

## 5. تحليل المعاملات والنزاهة (الشرط الأهم على اللاعب والمال)

### 5.1 ما يحكم كل الأطروحات في هذا الباب (لا مساومة)

- **عدم تطبيق أي تقدم مرتين:** claim مرة واحدة لكل ماتش (`INSERT claim` مرة واحدة لكل `matchId`)، absolute-values writes للـ profiles، retry هو replay بلا أثر.
- **بروفايل غير موجود ≠ بروفايل فارغ:** فشل مغلق شامل قبل أي كتابة؛ البروفايل التالف يرفض المعاملة كلها بـ `failed-precondition`.
- **الوثيقة لا تتغير بتسوية مزورة:** الـ recompute يكذّب الادعاء للحُكم الـ claim نفسه (تصحيح + كتابة الفائز الصحيح).
- **المطالبة واحرزها ذرّة تعنى كل اللاعبين الأربعة:** لا نصف جلسة ملفات بدون الـ claim مقابل الحُكم الكامل.

### 5.2 مربع-مربع

**Architecture A:**
- الـ settlement داخل DO واحد = ذرية واحدة داخل الـ DO.
- التصدير عبر `match_outbox` → alarm → `D1.ranked_events` = ذرية ثانية منفصلة تُفصل إلى وجهتين: Firebase و D1. الـ apply-leg هي الحلقة الوصل الخارجية. لا يوجد ضمان "ذرية الـ pipeline كله"، فقط عدم فقدان البيانات عبر retries (at-least-once).
- **الخطر:** Firestore قد تقرأ نسخة قديمة للبروفايل قبل تطبيق الحدث في النافذة الزمنية — لا يكسر الـ RP (المعالجة مرة واحدة) لكنه يكسر UX لبروفايل اللاعب الجديد.

**Architecture B:**
- الـ sync stretch كامل يحدث داخل الـ MatchDO كوحدة واحدة: قراءة الوثيقة والـ archives والـ 4 بروفايلات من الـ DO's SQLite + كتابة الـ claim + كتابة تقدم الـ 4 بروفايلات — كلها قبل أي `await`. هذي ذرية حقيقية على كل البيانات المعنية.
- التاريخ للـ audit يسير في نفس الـ stretch إن أردتها (وجود `ranked_events` مكررة مرة واحدة لكل لاعب داخل الـ DO).
- إحداث التغيير إلى D1 يأتي عبر `match_outbox` + drain كحلقة مستقلة **لا يمكن أن تضيّع event غير committed** — تُحذَف فقط بعد الوصول إلى D1، والـ `event_key` unique constraint يمتص التكرارات.
- **النقطة الدقيقة:** لكي يعمل هذا يجب أن يكون الـ MatchDO قادراً على الكتابة على D1 (عبر binding) — هذا افتراضية "من التصميم الموجود في D3" لكن يجب التحقق منها فنياً قبل التنفيذ (القسم 11.2).

**Architecture D:**
- `batch()` في D1 = معاملة واحدة (all-or-nothing، متتابعة غير متوازية) — موثقة رسمياً. الحساب (الطيّ) لا يمكن أن يكون داخل `batch()`؛ هي فقط للتخزين. الحساب قبل أي استدعاء وُضعه خارج المعاملة. هذا يكسر مقتضى "لا فاصل await بين القراءات والكتابات" — الطريق الآمن نقل كل الـ حكم داخل batch واحد عبر الـ claim CAS، لكنه إعادة تصميم وليس انتقالاً.

**Architecture E (الإنتاج الآن):**
- `runTransaction` في Firebase = كتابة ذرية واحدة في Firestore. جيد تقنياً لكنه مخزّن في منطقة واحدة مع كل القيود السابقة والمواد على القرص.

### 5.3 السيناريو الحرج: لاعبان بنفس الشخصية Settle في نفس الوقت (نفس الحساب في ماتشين مختلفتين)

- **A:** `MatchDO-A` و`MatchDO-B` يقرآن نفس البروفايل من Firestore في نفس اللحظة → كلاهما يطوي → كلاهما يكتب في Firestore. Firestore تحسم التنافس (refresh/commit على حد الوثيقة)، لكن النتيجة تنافس بلا CAS على نسخة — لا أحد يرى أي بروفايل هو الأحدث لللاعب في لحظة القراءة التالية.
- **B:** نفس السيناريو عبر D1، لكن كل batch تحسم على القيم المطلقة؛ الـ claim يقع في نفس الـ batch؛ تنافس اثنين يعطي من يفوز بالكتابة الأحدث. **لا يوجد حل كامل لأي أطروحة هنا — الفائز يُحدده الـ commit order، وكلها winner-takes-all. الحل الكامل يتطلب Account-DO واحد لكل لاعب مسلسل — غير مستحق الآن.**
- **D:** أقوى على المستوى الصريح — `batch()` + `WHERE version = ?` CAS يمنعان أي تحديث لبروفايل قديم الضعف؛ هذا هو الـ CAS الأوقع للحالتين.

### 5.4 exactly-once (ثلاثة مستويات)

1. **إعادة تسوية نفس الماتش** = replay = `claim exists → رد بالنتيجة المحفوظة، لا تُكتب أي شيء` (مُختبرة عبر الـ goldens في كل الأطروحات).
2. **زر التمرير مرة ثانية (retry على الشبكة)** = replay = نفس الجواب، صفر كتابات.
3. **موت جزئي أثناء الكتابة** (DO crash بين الـ claim وملف واحد من الـ profiles): @ architecture B، الـ claim موجودة في نفس المعاملة مع ملفات البروفايل → أي فشل يترك claim ثابتة بلانشر، والماتش "لا نتيجة" حتى retry — لكن لا يمكن أن يكون "نصف تطبيق". الـ `batch()` هنا مهم: كل الكتابة عبر بروفايلات الأربعة + الـ claim داخل batch واحد — هو نفس الـ transaction نفسه.

### 5.5 التصدير خارج الـ DO — بـ D1 دائماً

حتى بعد B، `ranked_events` على D1 (كما هو موجود في التصميم) تبقى مخزن unified لـ (a) الـ audit، (b) الـ corrections window بعد التعديل الإداري، (c) الـ export للتحليلات. تبقى مخزن audit لكنها ليست authority — لا أحد يبني قراراً منها، كما موعود بـ D3/D7.

### 5.6 Seasons والـ leaderboards (تحتفظ بنفس المخزن)

- **Season reset** (lazy reset): يُنفّذ خلال الـ settlement نفسه لكل لاعب (في الـ stretch) بلا أي bulk sweep — أو sweep واحد على D1 مجمّع (`UPDATE ... WHERE season_id < ?` مقسّمة batches 1,000 صفوف). architecture B تجعل هذه صفقة واحدة مخزنة — بدل عمليات 10,000 reset sweep على Firebase (التي يعملها production الآن في Function landscape).
- **Leaderboards:** D1 `ranked_profiles` + index على `(season_id, rp DESC)` = `ORDER BY rp DESC LIMIT 100` في <1ms حتى مع مليون لاعب. على Firestore ممكنة مع cursor pagination لكن **القراءات المتزايدة (كل لاعب يفتح القائمة) تصبح تكلفة متراكمة** — وهذا الفرق يضرب بشكل مباشر في القسم 6.

## 6. الأمان ومنع التلاعب والغش

### 6.1 ما لا يحلّه زحزحة قاعدة البيانات

- **تزوير نتائج اللاعب:** منع التزوير قائم على الطرف خادم (recompute مقابل الحُكم) في كل الأطروحات — ليس على التخزين.
- **إساءة استخدام الـ RP على التوزيعة:** الحل مشروط بالتواقيع (Server Clock + claim doc + absolute values) وموجود في كل الأطروحات باستثناء لا شيء.

### 6.2 ما تكشفه الأطروحات

| المعيار الأمني | A | B | C | D | E |
|---|---|---|---|---|---|
| Auth verification | JWKS على Worker (كما هو موجود) | **JWKS على Worker (كما هو موجود)** | مثل B | مثل B | Firebase على الطرف |
| توافق مسار الكتابة على الخادم | نعم | **نعم (same stretch)** | مثل B | **ضعيف (خارج batch الحساب)** | نعم |
| ضمان عدم التعرض لنسخة مزورة | claim + recompute | claim + recompute | مثل B | claim CAS + recompute | claim + recompute |
| مساواة التخزين بين اللاعبين | غير متطابق | **لا (كل واحد يقرأ فقط ما له)** | مثل B | مثل B | متطابق |
| تتبع الأعضاء (cross-uid writes) | DO أدمن (مقيّد بالتصميم) | مثل A خارج المسار | مثل B | مثل B | أدمن |
| إمكانية إضافة لاعب للجلسة بعد التوفيق | لـ | l | مثل B | مثل B | مثل B |
| Rate-limiting على RPC | — | يحتاجون bucket محدود على handler | مثل B | مثل B | لا |
| حاجة للمؤسسات/الافتراضات الكبيرة للتكيف | — | **لا** | مثل B | مثل B | لا |
| مناعة الـ Worker surface | CALLABLES=3 (V1 مُجمّد) | **CALLABLES=3** | مثل B | مثل B | لا يوجد Worker |

### 6.3 ما يميز الإنتاج غير الآمن في هذه العائلة

- **لا تبدأ بـ callable جديدة بدون توثيق عقدها** — الحصر الحالية (`CALLABLES=3`) هو صمام دفاعي حقيقي يحمي من "تصدير أي شيء" في الإنتاج. تغييرها قرار موثّق لا ترقيات وقتي.
- **لا يوجد استدعاء Firestore مقيّد على الـ DO path** — هذا التموضع نفسه حماية من حقن بيانات عبر الكتابة من العميل إلى البروفايل داخل المعاملة (أو الاستعانة بالبيانات القديمة).
- **الحسابات بين الخدمات:** الـ poller/drain يحتاج token خدمة محدود السكوب — القرار موثّق في `Stage0_O06_Profile_Snapshot_Design.md §auth` (موصى به) وتحتاج موافقة قبل أي ترقية.

### 6.4 الـ cheat surfaces الحقيقية المتبقية

- **seeding flow** — أي تصميم seed المستقبلي يجب ألا يثق بأي شيء من العميل لمصدر البروفايل؛ القيم تخرج من claim السيرفر أو فقط من firestore server-side (لا شيء).
- **Firebase ID token verification JWKS** — يجب تثبيت الـ issuer (`https://securetoken.googleapis.com/<project>`) وaudience على حدود صارمة؛ الموجود يفعل ذلك بالفعل وثابت مغطى بـ tests.

---
## 7. الأسعار الرسمية الحالية (تحققت منها بنفسي بتاريخ 2026-11-07)

### 7.1 Cloudflare (UTC, USD, us-central1/Iowa ما لم يُذكر)

| الخدمة | Free | Paid/Workers Standard ($5/mo)
|---|---|---|---|
| Workers | 100k req/يوم, CPU 10ms/req | **$5/mo** يشمل **10M req/mo** + **30M CPU ms/mo**؛ يضاف **$0.30 لكل مليون req إضافية** + **$0.02 لكل مليون CPU ms**؛ **لا رسوم egress أو bandwidth** |
| Durable Objects (SQLite) | 100k req/يوم؛ 13k GB-s/يوم؛ 5GB مخزنة | **1M req/mo** مشمولة + **$0.15/M req إضافية** (يشمل alarm invocations)؛ **400k GB-s/mo** مشمولة + **$12.50/M GB-s**؛ CPU ~128MB allotment |
| DO SQLite storage | — | **25G read rows/mo** مشمولة + **$0.001/M** بعدها؛ **50M write rows/mo** مشمولة + **$1.00/M**؛ **5GB مخزنة مشمولة** + **$0.20/GB-mo**؛ تحصيل التخزين يبدأ 2026-01-07 |
| D1 | 5M rows read/يوم؛ 100k write/يوم؛ 5GB؛ 10 DBs | نفس البيز: **25G read rows/mo** مشمولة + $0.001/M؛ **50M writes/mo** مشمولة + **$1.00/M**؛ **5GB** مشمولة + **$0.75/GB-mo**؛ **لا egress**؛ أقصاه **1M DBs**؛ 100k DBs مشمولة (+$0.10/DB/mo فوقها)؛ **أقصى DB = 10GB (صارم ولا يطال)** |
| Queues | 10k ops/يوم | 1M ops/mo مشمولة + **$0.40/M** |
| R2 | 10GB-mo؛ $4.50/M Class A (write)؛ $0.36/M Class B (read) | نفس بعد الحد المجاني؛ **$0.015/GB-mo** standard؛ **لا egress** |
| Workers Logs | — | 20M events/mo؛ تبدأ تُحصَّل تحت نموذج Observability من 2026-12-01 |

روابط: `workers/platform/pricing` (2026-10-02) · `durable-objects/platform/pricing` (2026-10-18) · `d1/platform/pricing` (2026-10-30) · `d1/platform/limits` (2026-10-30) · `r2/pricing` · `queues/platform/pricing`.

### 7.2 Firebase / Google Cloud (us-central1)

| الخدمة | Free | Blaze (الدفع حسب الاستخدام)
|---|---|---|---|
| Firestore | 1GiB مخزنة؛ 50k read/يوم؛ 20k write/يوم؛ 20k delete/يوم؛ 10GiB egress/mo | **$0.03 لكل 100k قراءة** (=$0.30/M)؛ **$0.09 لكل 100k كتابة** (=$0.90/M)؛ **$0.01 لكل 100k delete**؛ التخزين **≈$0.15/GB-mo**؛ egress بعد أول 10GiB/mo: **$0.12/GB** عالمي ($0.19/GB أستراليا)؛ القراءة تتجاوز Fair 1GiB + 50k/20k يوم إذا فعّلت الـ billing |
| Identity Platform / Firebase Auth (Tier 1: Email, Phone, Anonymous, Social) | **50k MAU مجاني** | من 50k MAU: **$0.0055/MAU** (50-100k) ثم **$0.0046/MAU** (100k-1M) ثم **$0.0032/MAU** (1M-10M)؛ هاتف/SMS حسب الدولة ($0.01 US) |
| Cloud Run functions (=Firebase Functions v2) | 2M req/mo مجاني؛ 180k vCPU-sec؛ 360 GiB-sec | **$0.40 لكل مليون** بعد المجاني؛ CPU: **$0.000024/vCPU-sec**؛ الذاكرة: **$0.0000025/GiB-sec**؛ عزل جيد لكن التكلفة لا تزال سجلات The active invocation window |
| Cloud Billing (Blaze) | — | أي استخدام تجاوز الحد المجاني يفرض Billing؛ لا توجد رسوم شهرية ثابتة إضافية على Blaze ذاتها |

روابط: `cloud.google.com/firestore/pricing` · `cloud.google.com/identity-platform/pricing` · `cloud.google.com/run/pricing` · `firebase.google.com/pricing` (كلها 2026-11-07).

### 7.3 ملاحظات حاسمة على القراءة

- **Auth منفصلة عن Firestore وFunctions.** الاحتفاظ بـ Firebase Auth لا يعني البقاء على Firestore/Cloud Functions — القراءة عن S tier هي مجانية فقط للبكيل 50k MAU ثم رخيصة نسبياً ($4,415/mo عند 1M MAU).
- **لا egress من CF (Workers / D1 / DO) إطلاقاً** — Firestore يفرض $0.12/GB بعد أول 10GiB/mo وهذا ما يجعل استضافة ملايين من المستخدمين على Firebase مكلفة في الـ reads الخام خارج server-only.
- **Workers Paid ($5) هو "الإيجار" بلا إجابة** — به تبدأ كل المعماريات بـ Cloudflare في الميزانية (وFirebase E يبقى بمجانيته عند الحجم الصغير).
- **R2 أرخص بـ 10× من Firestore للتخزين و100× من D1 ($0.015/GB مقابل $0.15/$0.75)** — أرشفة السجلات القديمة على R2 هي حجر أساس أي معمارية عاقلة (القسم 9.1).

---
## 8. نموذج استخدام وتكلفة الست سيناريوهات

### 8.1 افتراضات النموذج (معدّلة بوضوح)

| الافتراض | القيمة | المصدر/المسوغ |
|---|---|---|
| نسبة ranked matches لكل active player شهرياً | **10** (MID)، مع حساسية عند **6** (LOW) و **15** (HIGH) | تقدير هندسي — لا توجد telemetry دقيقة (اللعبة قبل V1)؛ يغطي حالة: لاعب تنافسي يتلعب 3-4 ranked matches يومياً |
| الحجم لكل ماتش (4 لاعبين) | تسوية واحدة لكل match | موثق من الكود (`settleOnce` مرة واحدة) |
| القراءات في مسار Detect-only (FB Function) | ~20 document reads/match | الأرشيف ~13 + بروفايلات 4 + الوثيقة 1 + claim 1 + season 1 (مُحقَّق من الكود) |
| الكتابات في مسار Detect-only | ~6/match (claim + 4 بروفايل + corrections/ledger عند التصحيح) | معتدل |
| Row ops على DO/D1 لكل settlement | reads ~20؛ writes ~10 (claim + 4 profile upserts + outbox 4 + 1 ledger) | Step 2 implementation + D3 outbox model |
| Storage لكل match (سجلات كاملة) | ~35KB (match 1-2KB + archives ~25KB + ranked archive state) | تقدير هندسي متوسط |
| D1 events retention (قبل المسح) | 90 يوم | منطقي — الحاجز هو القدرة لا التكلفة |
| Revenue ما زلت أقدر (Auth) مشتركة | $0 حتى 50k MAU؛ $0.0055/MAU حتى 100k؛ $0.0046/MAU حتى 1M | موثق |
| Interior reads للـ leaderboards للـ Firebase | 100 وثيقة × 5 مشاهدات/شهر × 30% مستخدمين | تقدير |

**أين تتغير الأرقام بافتراضات مختلفة؟**
- لو الـ players لعبوا 15 ranked matches بدلاً من 10، الأقساط تتضخم بنسبة ~50% (القسم 8.6).
- لو الـ archiving وصف تخزين Firebase R2 بدلاً من Firestore hot (القسم 8.5).
- لو الـ unique seasons كانوا 12 بدلاً من "موسم كل 90 يوم" — small.

### 8.2 الاستخدام الشهري

| MAU | المباريات/الشهر (LOW/MID/HIGH) | profile operations/الشهر |
|---|---|---|
| 1,000 | 6k / **10k** / 15k | 24k / **40k** / 60k |
| 10,000 | 60k / **100k** / 150k | 240k / **400k** / 600k |
| 50,000 | 300k / **500k** / 750k | 1.2M / **2M** / 3M |
| 100,000 | 600k / **1M** / 1.5M | 2.4M / **4M** / 6M |
| 500,000 | 3M / **5M** / 7.5M | 12M / **20M** / 30M |
| 1,000,000 | 6M / **10M** / 15M | 24M / **40M** / 60M |

### 8.3 ملخص المصادر/المنضّدات

- Arithmetic workload per match: نفس الحساب المُشار له في كل التومبولات (20 reads, ~6 writes في A/E، ~20 rows + 10 rows في B/C/D).
- Firebase-only baseline (Architecture E — الـ production الحالي، جدول مرجعي فقط): correlation مرتفعة مع سعر Firestore الحالي: `reads 20/match × $0.30/M + writes 6/match × $0.90/M + invocation 1/match × $0.40/M-عند-المقياس + Auth MAU`.
- Outbox + drain من/إلى D1 (مستخدمة في B/C): ~2 D1 writes/match + retention 90 يوم.
- الحساب الكامل في الجداول؛ كل قيمة $ محسوبة، لا مُخمّنة.

### 8.4 التكلفة الشهرية لكل سيناريو (MID=10)

| MAU | Matches | E — FB-only (Hot) | E+ R2 Archive | A — Hybrid (Hot) | A+ R2 | **B/C — CF Authority** | D — D1-only* |
|---|---:|---:|---:|---:|---:|---:|---:|
| 1,000 | 10k | **$0.88** | $0.43 | $5.81 | $5.35 | **$5.02** | ~$5.00 |
| 10,000 | 100k | $10.98 | **$4.29** | $15.23 | $8.54 | **$5.15** | ~$5.10 |
| 50,000 | 500k | $55.86 | $21.45 | $70.23 | $35.83 | **$5.77** | ~$5.70 |
| 100,000 | 1M | $386.96 | $317.90 | $414.86 | $345.80 | **$281.93**† | ~$280 |
| 500,000 | 5M | $2,677 | $2,331 | $2,813 | $2,466 | **$2,146**† | ~$2,144 |
| 1,000,000 | 10M | $5,540 | $4,847 | $5,860 | $5,167 | **$4,536**† | ~$4,533 |

\* تكلفة D تقريبية: D تدفع مثل B ناقص DO requests (~2/match × $0.15/M ⇒ $0.30/كل مليون) لكن عددها لا يزال مدموجاً بسهولة في الحسابات المعتادة. الجدول لا يدّعي دقة أكثر من ~1%.
† Auth المشتركة مشمولة ($275 @100k, $2,115 @500k, $4,415 @1M) وهي متطابقة في E/A/B/C/D — كلهم يحتفظون بـ Firebase Auth.

### 8.5 ملاحظات على الجدول

1. **عند 1–10 آلاف لاعب (1-10k)، Firebase أبخص من Cloudflare** لأن Workers Paid بـ $5 ثابتة، والمجانية لـ Firebase تفي بالحدود. عند ≥50k لاعب هذه المعادلة تنقلب تماماً — وهذا وحده ليس سبب الاختيار، فقط نبض مبكر.
2. **التكلفة يهيمن عليها التخزين لا العمليات** — عند 100k+ MAU، $0.30/M reads متوافر يصلح تقريباً أي اقتصادية العمليات، لكن $0.15/GB-mo مع indexing ×1.6 إلى 4200GB عند 1M MAU = $1,008/شهر.
3. **الأرشفة على R2 إلزامية** أياً كان الشيء الذي تختاره لـ architecting — الاستئصال من Firestore/D1 عند 90% من البيانات إلى R2 بـ $0.015/GB-mo يترك $60/yr عند 4TB.
4. **Architecture A هو الأسوأ مالياً في كل السيناريوهات** (لكنه الأقرب للـ assets الحالية)؛ المضرة تنمو مع الحجم.
5. **الحساسية للاعبيه matches/player/month=10/6/15 في سيناريو 1M MAU لـ B:** $4,536 → $4,463 → $4,647.
6. Cost per 1,000 MAU (full): E $0.88/$1.10/$1.12/$3.87/$5.35/$5.54 | A $5.81/$1.52/$1.40/$4.15/$5.63/$5.86 | **B** **$5.02/$0.52/$0.12/$2.82/$4.29/$4.54**.

### 8.6 التكلفة لكل 100,000 مباراة (العملية فقط، بدون تخزين — تخزين الماضي عندهم $0.15/Firestore vs $0.015/R2)

| النسبة | E | A | B | D |
|---|---:|---:|---:|---:|
| Ops/100k matches | **$1.14** | **$2.65** | **$0.07** | ~$0.04 |
| Storage/100k matches/نيار | $1.98 (12-mo, indexed) | $1.98 | $1.76 | $1.76 |

## 9. قابلية التوسع والمخاطر التشغيلية طويلة المدى

### 9.1 التخزين ينمو مع الوقت — هذا هو الخطر، لا الفواتير

كل ماتش جديد = ~35KB من السجلات الخام (my archives + hands + المطالبات). عند 10 ملايين match/سنة، هذا **4.2TB** من البيانات. جدول التخزين الحالي (12-mo احتفاظ في أي مخزن مع index):

| MAU | السجل/year | Firestore hot ($0.15+1.6×) | D1 ($0.75) | DO SQLite ($0.20) | R2 ($0.015) |
|---:|---:|---:|---:|---:|---:|
| 100k | 35GB | ~$84/mo | $26 | — | **$0.53** |
| 500k | 210GB | ~$504/mo | $158 | — | **$3.15** |
| 1M | 4,200GB | ~$1,008/mo | $3,150 | — | **$63/mo** |

**التوصية التصميمية:** سجلات اللعب الخام تُختم على R2 (أرشفة غير قابلة للتعديل)، ويبقى في D1/DO فقط: `claim` + `ranked_events` (توزيع، claim، تفاصيل التصحيح) + subset من logs (≤10% للتدقيق). لا تعيين هذه السياسة يعني أن حتى أفضل معمارية تموت مالياً عند الـ success.

### 9.2 حدود المنظومة (موثقة)

| البند | الحد | متطلبات الحمل عند 1M MAU | القراءة |
|---|---|---|---|
| D1 single-threaded writes | ~1,000 writes/s بثقة | ~200/s (4 بروفايل + 1 claim لكل match ≈ 50/15s ساعة ذروة) | مريح |
| D1 max database size | **10GB صارم لا يطال** | بيانات ranked فقط: ~2GB @ 1M uid | مريح |
| D1 read replication | متاحة (Sessions API) | يمكن تشغيل نسخة قراءة مع bookmarks إذا احتاجت القراءات | اختياري |
| DO per-match سرس limit (adilation المحاكمة) | غير محدود | كل match على حدة | يعمل |
| Workers subrequests ≤ 1,000/inset | 1000 | 2-6 لكل تسوية | مريح |
| D1 batch() all-or-nothing | موثق | يستخدم في D لو ذهبنا D | يعتمد |

**نقاط الضغط الحقيقية لاحقاً:** season reset sweeps و leaderboard snapshots و migration. كلها مهام batch مقسمة جيداً (1,000-10,000 صف لكل حزمة، counter تراكمي)، لا منافسة لملفات الـ settlement المباشرة.

### 9.3 النشر والترقية والعمليات

- **تحديث قواعد الحساب لكل لاعب مرة واحدة:** من خلال الـ lazy reset داخل الـ settlement أو D1 batch sweeps. لا حاجة لـ Cloud Function لكل reباول مرة واحدة.
- **Rollback:** D1 Time Travel (30 يوم PITR) يعطي نقطة استعادة حقيقية على مستوى قاعدة كاملة. لا يوجد هذا حالياً للـ Firestore إن لم تفعّل الـ backups (يكلف).
- **المراقبة:** Workers Logs + D1 `meta` (rows_read/written لكل query) + DO analytics — مصدر موحد للمراقبة، مقارنة بـ GCP+Firebase+console مختلفين.

### 9.4 خرائط الطريق (roadmap)

- **الآن (مع PR #199):** Step 1 + 2 + Worker pin (صادق بما يخصه).
- **بعد B اختيارها:** Step 3 (export→D1-apply-leg أو مباشرة batch commit) + migration الأدوات + E2E واحد.
- **لاحقاً:** أرشفة R2، D1 read replicas إن احتجنا، Season sweep distribution reset كـ Worker Cron مرة واحدة أسبوعياً.

### 9.5 المخاطر التقنية المرتبة

1. **أصبح الـ DO غير مقترن بما فيه الـ binding الصحيح لـ D1** عند لحظة R4 — خطر مستقبلي 0، لكن يجب إغلاق الـ D1 binding verifier في اختباراته أولاً (القسم 11.2).
2. **ترتيب الـ export batch** عند نضوب Order ← لا مشكلة في التصميم، لكن يجب إضافة test على الصحة spot.
3. **Season_id عند ترحيل البيانات** — يجب أن تُثبَّط بهذا قوام قبل استخدامها في production على أي branch.
4. **فقدان السياق أثناء دقيقة واحدة timeout لعبا واحد** — غير مرتبط بالتصميم هذا، تم التوثيق في Architecture E.
5. **Deadlock على row بروفايل عند نفسه** — بحدود معدد التطبيقات (int version + claim) — يمتصه التطبيق.

---

## 10. خطة الترحيل (architecture B) — عملية و"مأمونة"

### 10.1 ماذا يوجد وكيف يُنقل

| الأصل | المصدر | الهدف | الكمية | الخطة |
|---|---|---|---|---|
| `players/{uid}` | Firestore | D1 `ranked_profiles` | # كل لاعب | **Backfill عبر export كامل**، batches 500 صف (D1 bound parameters=100 → 50 صف لكل جملة)، idempotent `INSERT OR REPLACE` على uid؛ صف uid==uid دائماً |
| `players/{uid}` displayName/properties | Firestore (جزء من authoritative今天ك) | يبقى Firestore (يُعاد لكل شيء عدا الـ ranked fold — البروفايل بالكامل) | — | **Firestore يبقى لمادة غير Ranked. لا نحتاج نقلها.** |
| `ranked matches` المهملة | Firestore | D1 `ranked_matches` أو R2 | — | **لا ترحيل** — تاريخاً product-level Firestore يثبته؛ نشحن فقط ما يخدم Ranked |
| Ranked القائمة القيادية للموسم الحالي | Firestore ranked_* | D1 `ranked_leaderboards` (materialized) | من 0 للدقيقة | **حساب مرة واحدة** عند النشر |
| Matches المكتملة (in progress) | Firestore | لا شيء | — | **مكتمل عبر Firebase**؛ مرحلة انتقالية |
| PITR/Time Travel نقطة على D1 | — | تُنشأ بعد أول deploy | — | نقطة الاستعادة النظيفة قبل أي backfill |

### 10.2 ترتيب منع الكتبات المكررة أثناء الترحيل

1. **خلال الترحيل، Firebase settlement يبقى متشغلاً — ولا أحد يكتب من الطرفين على نفس البروفايل في نفس الوقت.**
2. التبديل يحدث في deployment واحد: الـ client يستبدل channel الإصدار القديم بـ B؛ قبلها لا يوجد كتابة من B. فقط تابتات rollback على مستوى dataset.
3. Backfill يقرأ من نسخة لحظة وليكن consistent snapshot بعد قرار مالك بمحطة تاريخية — PITR على D1 بالفعل يعطيها.

### 10.3 كيف تتعامل مع المطابقات غير المكتملة

- Offline/Abandoned: لا تمثل مشكلة؛ simple.
- Departed player أثناء backfill: يستأنف Firestore بنفس الأداة الأسبوعية؛ D1 تبدأ Import فقط بعد الحث النهائي.
- RP مسرود من Firebase (موحود قبل migration): يُنقل كما هو بكامله. التعارضات غير موجودة لأن migration endpoint يقرأ كل البروفايلات once قُمة وواحدة ثم يطوي (INSERT OR REPLACE إلى D1).

### 10.4 rollback

1. نشر B هو نشر للـ worker + binding D1 فقط؛ Firebase غير متأثر.
2. في كل لحظة: **إطفاء مسار B** (env var/soft flag) يرجع كل العمليات الأttached إلى production الحالي (Firebase Functions + Firestore) بتوافق محفوظ.
3. D1 PITR نقطة واحدة متاحة دائماً وقت الحاجة (30 يوم).

### 10.5 قياس النجاح (Definition of done)

- Release واحد يُقنع: كل الـ end-to-end (create → seed → settle → export → انظر بروفايل محدث) بالـ production Firebase و B يظهران على كلا المخزنين متوازي للثلاثة أشهر الأولى مع تطابق تام لحساب الـ RP. بمرة واحدة.
- صفر تحاوير بعد مرور 30 يوم على B في production.
- PITR restoration test بشكل شهري.

### 10.6 ما الذي لا ينقل

- Firestore rules غير متعلقة Ranked.
- SDKs وAndroid app: لا تغيير مطلوب في V1.
- Storage surface داخل التطبيق غير متغيّر.

### 10.7 ما الذي يبقى من Firebase فعلاً

Auth (Google/Apple/Email/Anonymous)، Firestore لغير Ranked (عند رغبتكم لاحقاً يُضاف)، Cloud Functions إن كانت مستخدمة لمهام أخرى. لا تغيير مطلوب على هذا المستوى في هذه المرحلة.

---
## 11. Vendor lock-in والخروج

| البند | A | B | C | D | E |
|---|---|---|---|---|---|
| **عدد الموردين** | 2 (GCP + CF) | 2 (CF + Firebase Auth) | 1.5 (CF + Auth صغير) | 2 (CF + Auth) | 1 (GCP) |
| **vendor lock-in على Auth** | Firebase (إجبارية) | **Firebase (خيارية)** | **Firebase (خيارية لكن ضرورية)** | Firebase (خيارية) | إجبارية |
| **لا يحتاج Auth إلا إذا** | — | غير مطلوب | غير مطلوب | غير مطلوب | — |
| **صعوبة الخروج من CF** | صدورية (split baseline) | **ملفات unification** | مثل B | **أسهل** | صعبة |
| **صعوبة الخروج من GCP** | قراءة + موارد | +فصل Firebase Auth = أخف | ذاته | ذاته | أصعب |
| **طباعة الخروج الكامل (إلى غير CF)** | ~6-10 أشهر | ~4-8 أشهر | ~3-6 أشهر | ~4-8 أشهر | ~6-12 أشهر(*) |

\* Firebase Auth يحمل بيانات المستخدمين — تجاوزها تتطلب migrating الـ auth IDs وأعيدت توجيهها لكل مستخدمين (صادم) أو أي دعم IDs بالانضمام (لكن phone/uid ورثوا من الـ auth الـ uid). أي اتجاه آخر يعني كتابة Auth ثانية أي Firebase والأفضل بمراحل dispersion.

### الخروج من CF: بعد B

1. **D1 → SQL dump** متاحة دفق Stream ZIP عبر Cloudflare REST API أو `wrangler d1 export` — يُعاد محمله في SQLite أي PostgreSQL بـ `.dump` مشابهة.
2. **MatchDO SQLite** — لكل match مستقل؛ dump داخلي متصاعد عبر Storage API مباشرة + أي TLC.
3. **Worker code** = JS مفتوح المصدر التكامل (mingw load via `workerd` للتشغيل المحلي).
4. **القيمة الحقيقية الوحيدة:**، الروابط الاجتماعية من Firebase Auth لا تُنقل إلى CF (Auth أي منصة أخيراً تشتريها). هذا طبيعي للـ competitive مع Auth signing ملائمة نقاط terminal.

### 11.2 أين تكمن المعضلة الحقيقية

- **`wrangler.toml`** يحتوي D1 binding + MatchDO binding للمرحلة B ذاتها — مطلوب مجموعة خطوة ثانية للموافقة (لكن لا نشر).
- **D1 لا يقرأها DO تلقائياً.** DO تتكلم `ctx.storage.sql` فقط؛ للوصول إلى D1 تُحتاج Worker binding في الـ DO class — **يجب التحقق منها قبل التنفيذ** (القسم 12.2) أو الاعتماد على شكل D3 الأصلي (alarm → D1 batch من الـ DO نفسه عبر `env.DB` — نقطة التحقق مطلوبة قبل deploy).
- **`DO_SCHEMA` مصدر واحد** (`DoSchema.kt`) — أي تصميم جديد للـ D1 schema يجب أن يبقى مثله (`ranked.sql` واحد يبنى بوحدة واحدة).

---

## 12. المخاطر والأسئلة المفتوحة

### 12.1 المخاطر مرتبة

1. **D1 single-writer per DB** — يتم تلبيسها بتقسيم البيانات (ranked_writes separate من ranked_reads)؛ لا يُحسم اليوم.
2. **رجوع Test double للـ DO bindings أثناء الـ CI** — شهود archive في `TIER` مجلد معمول له (توثيق فقط).
3. **توثيق عدم قبول event دوماً** — عند full TB عليه trigger تصطدم قبل الـ Worker؛ يجب وحدها `billing` alerting لكل 10k match على tier المشترك.
4. **المعالجة الصرف للـ Auth نفسها في RL** — black-box auth سيخلق بعض الاقتضاءات مع OAuth providers (Apple/Google) — ميزة لا ترتبط بالاختيار هنا.
5. **تعقيد pamping backups** — D1 Time Travel اجنحة 30 يوم فقط؛ backup يشمل الحقبة كلها متوقع للاستعادة 6 أشهر — يتطلب export شهري من D1 لمخزن مستقل.

### 12.2 أسئلة مفتوحة

1. **هل تُنشأ منشئات `ranked` لـ D1 بافتراض كل الأرقام بالفعل PITR** — من يَثبت الـ binding point.
2. **هل يُظهر workers bIL يومياً?** (تكلفة logs بأمر 200k فقط في الـ free — ok بامتلاك، غير واضح للعقد).
3. **من يمتلك حقاً تفعيل Firestore Blaze** — مالي: غير مرتبط تقني؛ القرار داخل المالك.
4. **time-of-day reset** — lazy vs hot sprint مفعّل eagerly للاعبين المليونيرات — اختيار منتجي غير تقني.
5. **الرهان على Worker `cookies` acceleration** — cluster/`fetch` cost — غير مرتبط بالاختيار.

### 12.3 تحقق pre-flight قبل أي تنفيذ B

1. **DO → D1 binding** — اختبار صريح: `db.exec("CREATE TABLE IF NOT EXISTS check_do_d1 (id INTEGER PRIMARY KEY)")` من داخل MatchDO على محلّ workerd — يثبت أن B قابل للبناء بـ view صغيرة.
2. **D1 بفر المتجهات ranked DB 10GB cutoffs** — كيف تصل إلى 10GB؟ (real-field tests).
3. **حساب الـ leaderboards زمنياً** — تشغيل واحد عند طرح B لضمان أن الـ index exists قبل أي استعراض.
4. **HCales B alternatives doesn't actually create work** — متطلبات قائمة الانتهاء من الـ sprints.

---

## 13. التوصية النهائية + مصفوفة القرار

### 13.1 التوصية: **Architecture B — Cloudflare Ranked Authority، Firebase Auth فقط، Firestore خارج الـ Ranked path**

**لماذا B وليس غيرها:**
- **الأقوى مالياً عند كل مقياس فوق 50 ألف لاعب** — الفرق يتعاظم مع الحجم ($282 vs $387 @100k → $4,536 vs $5,540 @1M).
- **الأرخص هندسياً على المدى** — مخزن واحد معدّل، monitor واحد، deploy واحد؛ حذف outbox كامل سياقات He kit.
- **أفضل تقنية في الأرقام** — atomic مباشر داخل الـ DO sincle-point؛ لا وسيط؛ لا Public outbox لا cloud apply-leg لا writeup contradiction.
- **أفضل خروج vendor lock-in** — مسارات البيانات الـ CF-friendly تصنع التكرار على أي مزود وما تحتوى على أي Google-specific format.
- **PR #199 هو بالضبط هذا** — أنا لست أخترع رئيس جديد؛ هذه مواصلة التصميم التي بدأت عمل الفقرات sub-architecture هنا.

**لماذا A لا يُقبل ولو تكملة:** يدفعه prompt Architecture A في الـ I>Ek لكن B يشتري كل مزاياه بتكلفة الهندسة، بدون تكالم حتى الهندسة متكاملة للتعديد من %20 من الـ cost.

**لماذا C ليست المرحلة الآن:** نفس الوجهة لـ B لكن مع نطاق "كل Firestore" — 3-4 أضعاف العمل بلا مكسب مالي/تقني إضافي اليوم. C تأتي اختيارياً بكونها المرحلة الثالثة لـ B.

**ما الذي يجب دفعه حقاً:** Workers Paid ($5)، D1 paid ($0.75/GB مخزنة فوق 5GB)، ربما Queues (إن استخدمت ـ $0.40/M — غير ضرورية لـ V1)، R2 ($0.015/GB للـ 90-day hotlogs archive — إلزامي). لا تكاليف S2/VO/Anything else لازمة.

**كم ستدفع الشهر عندما ينمو اللعب:** أقل من $6 عند 50k لاعب، ~$282 عند 100k، ~$2,146 عند 500k، ~$4,536 عند 1M (القيم مشمولة فيها $275/$2,115/$4,415 لـ Firebase Auth المشتركة). للدخول فقط: الأول $5 ثابتة، التكلفة الحقيقية تظهر فقط في Realm-20k+ موظّف.

**المخاطر التقنية الرئيسية المحتملة:** (1) تصفير الـ binding DO↔D1 غير مثبت بعد — مطلوب اختبار (القسم 12.3)، (2) D1 single-writer فقط ~1k writes/s — مريح حالياً، (3) D1 10GB حد أقصى/DB صارم — صفر مشاكل لـ 2M profiles @ 2KB لكن ليس لـ raw 4.2TB logs (R2 مطلوب)، (4) D1 لا تتعامل مع الـ time-travel على مستوى الآلية — يجب أي design جديد لـ migration te-test على النسخ المحلية.

**ما يجب تنفيذه أولاً:** (1) تفقد DO↔D1 binding verification (تحت `task-wide` test)، (2) نشر B في **مرحلة** (backfill أولاً، ثم Worker rewrite، ثم migration end-to-end واحد)، (3) نشر test واحد متكامل end-to-end (create → seed → settle → يطبع الـ RP) في staging-less CI، (4) merge PR #199 مع تحديث الـ describe، (5) إلغاء Firestore من الـ Ranked path معاقبة read-only flag على production.

### 13.2 مصفوفة القرار

| المعيار | الأفضل تقنية ً | الأفضل مالياً | الأفضل لـ Estemshan |
|---|---|---|---|
| **أفضل معمارية** | **Architecture B** (sync-atomic) | **Architecture B** (لا double-pay) | **Architecture B** |
| **Best technical** | B (ultra simple) / D (minimalist but big rewrite) | B | B |
| **بديل** | A (انتقالي) | C (execution cost 4×) | A (قاصر الاستجابة الآن) |
| **دون منازع** | Worker/Auth على CF | D1 + Worker + R2 | نفس المطلوب لـ PR #199 |

### 13.3 ما أقطع التصميم الحالي (ومش تقليص!)

- **الوجود Architecture A = حظ أعلى تكلفة وأقل قيمة يدفعها هذا السيناريو** — القفز بالترحيل الآن مباشرةً إلى B أرخص هندسياً وأسرع بـ weeks.
- **Firebase Auth يبقى** — إلغاء Auth يعني migration 100k+ أو أكثر — لا مكسب.
- **عدم إشراك أي تغييرات في `native/worker/**` أو `firestore.rules` أو أي Workflow — لنكسين الـ researcher. فقط التوصية الموجودة هنا.**

---

## 14. المراجع (محدّد التاريخ، روابط رسمية)

- Cloudflare Workers Pricing — https://developers.cloudflare.com/workers/platform/pricing/ (verified 2026-10-02)
- Cloudflare Durable Objects Pricing — https://developers.cloudflare.com/durable-objects/platform/pricing/ (verified 2026-10-18)
- Cloudflare D1 Pricing — https://developers.cloudflare.com/d1/platform/pricing/ (verified 2026-10-30)
- Cloudflare D1 Limits — https://developers.cloudflare.com/d1/platform/limits/ (verified 2026-10-30)
- Cloudflare D1 API (batch, Sessions) — https://developers.cloudflare.com/d1/worker-api/d1-database/ (verified 2026-06-22)
- Cloudflare Queues Pricing — https://developers.cloudflare.com/queues/platform/pricing/ (verified 2026-10-02)
- Cloudflare R2 Pricing — https://developers.cloudflare.com/r2/pricing/ (verified 2026-10-02)
- Firestore Pricing — https://cloud.google.com/firestore/pricing (verified 2026-11-07)
- Identity Platform Pricing (Firebase Auth) — https://cloud.google.com/identity-platform/pricing (verified 2026-11-07)
- Cloud Run Pricing (=Firebase Functions v2) — https://cloud.google.com/run/pricing (verified 2026-11-07)
- الإنجازات الموثقة محلياً في هذا الفرع — `docs/implementation/Stage0_O06_RP_Port_Design.md`, `Stage0_O06_Profile_Authority_Gap.md`, `Stage0_O06_Export_Leg_Design.md`, `Stage0_O06_Profile_Snapshot_Design.md`, `Stage0_O06_DO_D1.md`, `Stage0_O06_Authority_Storage_Design.md` (الجميع في المستودع نفسه)

---

## 15. الخطوات التالية المقترحة (لا تُنفذ قبل الموافقة)

1. **تأكيد الاختيار: Architecture B** — هذا الحافلة فيديو فقط، لا كود.
2. **إثبات DO↔D1 binding** في بيئة `node:sqlite` + workerd محلياً (test يُثبت ما في D3).
3. **تحديث `Stage0_O06_Export_Leg_Design.md` إلى Architecture B** (إزالة Firestore write-back) و`Stage0_O06_Profile_Snapshot_Design.md` بما يراه المنفذ مناسباً بشكل مطابق.
4. **Spike صغير (غير مرتبط بالإنتاج)** — `spike/d1-migration/` أو `scripts/` يُصممه الـ owner أولاً ثم يحرس لكل migration.
5. **التسليم إلى PR #198/#199 نفسه** مع قائمة المراجعة المحدّثة لسياسة B.
6. **لا تحريك قدم** على أي ملف آخر قبل الموافقة الصريحة.


