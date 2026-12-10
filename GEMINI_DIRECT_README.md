# ميزة Gemini AI بعد الإصلاح — v1.7 🔑

## ما الذي كان يحدث؟
عند فتح «مهندس المطابخ الذكي بـ Gemini AI» والضغط على زر التوليد، كان يظهر خطأ أحمر بالإنجليزية:
> Default FirebaseApp is not initialized in this process com.aistudio.kitchendesigner.wovqp. Make sure to call FirebaseApp.initializeApp(Context) first

## السبب الجذري (مؤكد بالفحص)
- ميزة التوليد كانت تستدعي **Firebase AI Logic** (`Firebase.ai.generativeModel("gemini-3.8-flash")`)، وهذا يتطلب تطبيق Firebase مهيأً من ملف `google-services.json`.
- **الملف غير موجود في المستودع أصلاً — وبقرار مقصود** (انظر `.env.example`: «The repo has no google-services.json… Keep the placeholder "not-configured" to build without Google Sign-In»). لذلك لم يتهيأ Firebase أبداً، وفشل التوليد عند كل مستخدم، بينما كان تسجيل الدخول يتخطى المشكلة بهدوء (try/catch في MainActivity) — أما التوليد فكان يعرض نص الخطأ الإنجليزي الخام كما هو.

## الإصلاح (v1.7)
- **لا Firebase إطلاقاً في هذه الميزة**: التوليد الآن يستدعي Gemini REST API مباشرة (`generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`) بمفتاح مجاني من المستخدم.
- **المفتاح**: مجاني من Google AI Studio — افتح `aistudio.google.com` من متصفح الهاتف ← Get API key ← أنشئ مفتاحاً والصقه في حقل المفتاح أعلى النافذة. يُحفظ مشفّراً AES-256/GCM في AndroidKeyStore على الجهاز فقط (`GeminiApiKeyStore.kt`)، ولا يُرسل إلا إلى Google.
- **النماذج**: أسماء النماذج تتقاعد بسرعة (مثلاً `gemini-2.0-flash` صار يعيد 404 منذ منتصف 2026)، لذا يجرّب العميل سلسلة احتياطية بالترتيب: `gemini-2.5-flash` ← `gemini-3.5-flash` ← `gemini-3.8-flash`، وينتقل للتالي فقط عند 404.
- **الأخطاء كلها بالعربية**: مفتاح غير صحيح / انتهاء الحصة / انقطاع الإنترنت / انتهاء المهلة — لا يصل المستخدم أي نص إنجليزي خام بعد الآن.
- **الاعتماد `firebase.ai` أُزيل** من `app/build.gradle.kts` (لم يكن مستخدماً في أي مكان آخر).
- **الاختبارات**: `GeminiDirectClientTest.kt` (7 اختبارات) — استخراج نص الاستجابة، تجريد JSON من أسوار markdown، سلسلة النماذج، واختبار أن المفتاح الفارغ يعيد إرشاداً عربياً دون أي اتصال بالشبكة.

## حدود صادقة
- المفتاح المجاني له حصة (طلبات/دقيقة ويومية) من Google — عند انتهائها يظهر «انتهت حصة المفتاح المجاني» وتعمل بعد الانتظار.
- التوليد يحتاج إنترنت؛ بدونها تظهر رسالة عربية واضحة.
- لا حاجة لأي حساب Firebase أو بطاقة أو ملف `google-services.json` — وهذا هو المقصود أصلاً في هذا المستودع.

---

# المعاينة السريعة بجيميناي — v2.3 🖼️

## الفكرة
زر «معاينة سريعة بجيميناي» في الشريط العلوي (قائمة المزيد) يلتقط لقطة العرض الحي الحالي (Filament) ويرسلها وحدها إلى توليد صور Gemini (Nano Banana) فيعيد صورة واقعية للمطبخ خلال ثوانٍ. معاينة ذكاء اصطناعي سريعة، ليست رندرًا دقيقًا — الحوار يصرّح بذلك نصًا تحت العنوان.

## ما تم التحقق منه من مستندات Google الرسمية (2026-12-10)
- الواجهة الحالية هي **Interactions API**: `POST https://generativelanguage.googleapis.com/v1beta/interactions` مع ترويستي `x-goog-api-key` و`Api-Revision: 2026-05-20`، والجسم `{model, input:[{type:"text",text},{type:"image",data:base64,mime_type:"image/jpeg"}], response_format:{type:"image", aspect_ratio:"16:9", image_size:"1K"}}`. الصورة تعود في `steps[]` من نوع `model_output` ككتلة `image` (أو `interaction.output_image.data`).
- **لا يوجد مستوى مجاني لأي نموذج صور Nano Banana عبر API**: صفحة أسعار `gemini-2.5-flash-image` تقول Free Tier «Not available» (مدفوع 0.039 دولار/صورة)، و`gemini-3.1-flash-lite-image` كذلك (0.0336 دولار/صورة)، وصفحة حدود Nano Banana 3 تقول Free «Not supported». التوليد المجاني موجود فقط داخل تطبيق Gemini للمستهلك / Flow، لا عبر مفتاح API. **المفتاح نفسه مجاني الإنشاء، لكن كل معاينة عبر API مدفوعة (~0.034 دولار مع Nano Banana 2.1) وتتطلب تفعيل الفوترة في Google Cloud.** الحوار يقول هذا صراحة قبل أن يلصق المستخدم مفتاحه، وخطأ الفوترة (400/403 يذكر billing) له رسالة عربية خاصة.
- `gemini-2.5-flash-image` صار النموذج القديم (legacy) وسيتوقف 2027-03-15؛ يُستخدم هنا كملاذ أخير فقط عبر `generateContent` الكلاسيكي. السلسلة: `gemini-nano-banana-2.1` ← `gemini-nano-banana-3` (Interactions) ← `gemini-2.5-flash-image` (generateContent)، والانتقال للتالي فقط عند 404.
- مخرجات 1K افتراضيًا، وكل صورة مولّدة تحمل علامة SynthID المائية. قد تستغرق الصورة المعقدة دقائق — مهلة القراءة 300 ثانية كما توصي المستندات.

## التنفيذ
- `GeminiImagePreviewClient.kt` (`com.example.core.ai`): بناء جسمي الطلبين، استخراج الصورة من الاستجابتين (مع فحص احتياطي شامل يبحث عن أي كتلة `image` في JSON)، وترجمة رموز HTTP إلى `AiImageFailure`. المفتاح في ترويسة `x-goog-api-key` فقط، ولا يظهر في أي جسم طلب ولا في أي سجل.
- `GeminiQuickPreviewDialog.kt` (`com.example.presentation.ui`): إدخال المفتاح وحفظه عبر `AiApiKeyStore` (نفس مخزن AES-256/GCM)، التقاط العرض الحي بـ PixelCopy (بدون إعادة رندر) وتقليصه إلى 1024px وJPEG 85، عرض الصورة بملء الحوار مع زر «حفظ في التنزيلات» (MediaStore عبر `ShareExportHelper.copyToDownloads`) وزر توليد جديد. كل النصوص عربية حرفية (لا مفاتيح strings جديدة — اختبار التكافؤ يتطلب 11 لغة).
- الالتقاط: `FilamentLiveView` يمرّر SurfaceView عبر `onSurfaceViewReady` إلى `Viewport3D` (`onLiveSurfaceViewReady`) ثم إلى `KitchenStudioScreen`؛ إن كان العرض الحي Filament مغلقًا تظهر رسالة عربية تطلب تفعيله.
- الزر في `TopBarActions.kt` (العمل رقم 37: 4 أساسية + 33 في القائمة)، واختبار `TopBarActionsTest` حُدّث (37/33) مع اختبار وجود الزر.
- **الاختبارات**: `GeminiImagePreviewClientTest.kt` (10 اختبارات) — بناء الجسمين وغياب المفتاح عنهما، استخراج الصورة من `steps` ومن `output_image` ومن `inlineData`، استجابة نصية بلا صورة، JSON خطأ ومدخلات تالفة دون انهيار، وترجمة كل رموز الخطأ. الاختبار الحي للـ API غير ممكن على هذا الجهاز (لا مفتاح ولا فوترة) — يحتاج مفتاح عبد على هاتفه.

## حدود صادقة
- كل معاينة تكلف نحو 0.034 دولار وتحتاج فوترة مفعّلة؛ مفتاح مجاني بلا فوترة سيعيد رسالة عربية واضحة بدل الصورة.
- الصورة مولّدة بالذكاء الاصطناعي وقد تغيّر تفاصيل وأبعادًا — ليست بديلاً عن الرندر السحابي الدقيق بـ Blender.
- يلزم إنترنت، ويلزم العرض الحي Filament مفعّلاً وقت الضغط على الزر.
