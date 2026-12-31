# تقرير مرجعي: تحسين الأداء ودعم Mali على أساس `CnCGeneralsZH-Reforged` — إصدار `v6.0.1-mobileclassic-r13`

- **تاريخ التقرير:** 2026-12-31
- **المستودع المرجعي:** `https://github.com/shietgrupe-cpu13/CnCGeneralsZH-Reforged`
  — الوسم `v6.0.1-mobileclassic-r13`، الالتزام `eef3d26b78046d6328ae18cbe9b68d0991c49d61`، `versionCode` 60041
- **مستودعنا:** `redaf12-Decode/Generals-Reforged-Android` — الفرع `security/r8-proguard-native-hardening`، الالتزام `8da07f3`
- **الحالة:** قراءة وتحليل فقط. **لم يُعدَّل أي كود في هذا التقرير.** الملف الذي تقرأه هو التقرير نفسه.

> كل المعرّفات البرمجية مكتوبة بالإنجليزية كما هي في الكود، والشرح بالعربية. الإشارات من الشكل
> `path:line` تعني الملف والسطر في المستودع المرجعي، ما لم يُقل غير ذلك.

---

## 0. الخلاصة التنفيذية

المستودعان ليسا مشروعين مختلفين: كلاهما تفرّع من المنبع نفسه `Zero Hour Reforged v6.0.1`
(`VERSION_MAJOR/MINOR/BUILDNUM = 6/0/1` في `GeneralsMD/Code/CMakeLists.txt` عندنا وفي المرجع).
الفرق أن المرجع أضاف فوق هذا الأساس **طبقة أداء خاصة بالهاتف** مكتوبة كلها تقريبًا داخل
`#ifdef __ANDROID__`، بينما أضاف تفرّعنا **واجهة لمس كاملة + باك-إند GLES أصلي** ولم يضف شيئًا من
طبقة الأداء تلك.

قياس الحجم بين الشجرةين (كود `GeneralsMD/Code` و`Generals/Code`، بلا مكتبات FFmpeg/SDL3):

| البند | عندنا | المرجع |
|---|---:|---:|
| كتل `__ANDROID__` في كود المحرك والجهاز | **14** | **42** |
| منها غير موجود عندنا إطلاقًا | — | **34 سطرًا/كتلة** |

النتيجة العملية: **معظم تحسينات المرجع قابلة للنقل إلى مستودعنا شبه حرفيًا**، لأن ملفات المحرك
متطابقة تقريبًا. مثال قاطع: `sortingrenderer.cpp` — الفرق الكامل بين نسختنا ونسخة المرجع في ذلك
الملف هو **إضافة تباعد عمق الدخان (smoke depth quantization) فقط** (‎`sortingrenderer.cpp:1131-1180`).

الأرقام التي يعلنها المرجع على جهاز Mali (‎`2412DPC0AG`, Mali CSF) في صفحة الإصدار:

| السيناريو | الإصدار | زمن الإطار (mean) | رسومات شفافة/إطار | FPS تقديري |
|---|---|---:|---:|---:|
| `android_stress_crowd` (169 وحدة، 1200 إطار) | `r10` (60037) | 16.11 ms | — | 76.2 |
| `android_stress_crowd` | `r13` (60041) | **10.03 ms** | **32.7** | **107.9** |
| `android_stress_all_factions` (150 وحدة، 900 إطار) | `r10` | 16.89 ms | — | 74.6 |
| `android_stress_all_factions` | `r13` | **13.13 ms** | **117.4** | **86.2** |

أي: **‎-58% إلى -77% في عدد الرسومات الشفافة، و‎-22% إلى -38% في زمن الإطار** (‎crowd:
16.11 ← 10.03 ms = ‎-37.7%؛ ‎all_factions: 16.89 ← 13.13 ms = ‎-22.3%)، مع بقاء عمود «Mali faults»
صفرًا في **كل** صفوف الجدول كما يعلن المرجع — أي أن التحسينات لم تُشترَ بأخطاء GPU. هذه أرقامه هو،
لا قياساتنا (انظر §8).

أهم أربع رافعات، مرتّبة بالفائدة على حالتنا:

1. **إسقاط زمن ترتيب الجسيمات المضافة (additive)** + تجميعها في دفعات: `pointgr.cpp` +
   `W3DParticleSys.cpp` (‎~700 سطر داخل `__ANDROID__`). هذا هو مصدر معظم المكسب المقيس.
2. **تباعد عمق الدخان** في `sortingrenderer.cpp` (‎24 وحدة عالمية افتراضيًا): سطران فعليًا، ومكسب
   مقيس ‎-37%..-42% في الرسومات الشفافة عند المرجع.
3. **سقف سطور الرسم 720** بدل 1080 عندنا + **إزالة الطفرات (hitches)**: إعادة إضاءة التضاريس
   والتنورة (skirt) على شرائح، وميزانية preload، وظل خرائط الظل.
4. **حُرّاس Mali على مسار Vulkan** (‎`SdlGpu*`): لا تفيد مسار GLES عندنا اليوم، لكنها لازمة إن
   شُحن مسار Vulkan إلى أجهزة Mali.

---

## 1. المنهجية

1. استنساخ المرجع (shallow، `--filter=blob:none`) عند الوسم، ثم `sparse-checkout` لمجلدات الكود فقط.
2. مقارنة ملف-بملف لكل ملفات `GeneralsMD/Code` و`Generals/Code` (`cmp`)، ثم `diff -u` للملفات
   ذات الصلة.
3. استخراج مجموعة أسطر `__ANDROID__` من الشجرتين ومقارنتها كمجموعات (`comm`) — هكذا ظهرت الكتل
   34 غير الموجودة عندنا.
4. قراءة كل كتلة `__ANDROID__` في المرجع بسياقها، وتصنيفها: أداء / تصحيح Mali / وظيفة (لمس، JNI،
   سجلات) / تغيير محاكاة.
5. مطابقة كل بند مع حالته عندنا بـ`grep` على الملف المقابل.
6. قراءة صفحة الإصدار (جدول القياسات) وسجل التغييرات لاستخراج الأرقام المعلنة.

**حدود المنهجية:** لا يوجد في هذه البيئة Android SDK/NDK ولا جهاز، فلا بناء ولا قياس على جهاز
(انظر §8). وأداة الضغط التي يستعملها المرجع (`android_stress_crowd`, `android_stress_all_factions`)
**ليست في الشجرة العامة**: صفحة الإصدار تذكر "Private CI Run: 53011339459" ولا يوجد أي أثر لاسم
السيناريو في المستودع. أي أن أرقامه غير قابلة لإعادة الإنتاج عندنا كما هي؛ نحتاج سيناريوهاتنا.

---

## 2. خط الأساس عندنا (ما يجب ألّا نُفقده)

تفرّعنا ليس نسخة قديمة من المرجع؛ في عدة نواحٍ هو **أسبق**، ونقل تحسينات المرجع يجب ألّا يلغيها:

| الميزة | موضعها عندنا | ملاحظة |
|---|---|---|
| تنظيم معدّل الإطارات `FramePacer` + `PictureRate` | `Common/FramePacer.h`, `Common/PictureRate.h` | المرجع لا يملكها في هذا الوسم (فرق `SdlGpuFrame.cpp` يُظهر حذفها هناك) |
| مقياس رسم `m_renderScale` 50–100% | `GlobalData.h:577`, `OptionsCatalog.cpp:751` | المرجع لا يملكه |
| ملاءمة العرض مع الأشرطة `Sdl_Present_Fit_Rect` | `SdlDevice/Common/SdlPresentFit.h` | المرجع يمدّد الصورة بلا ملاءمة |
| باك-إند GLES أصلي كامل | `PosixDevice/Render/Gles*.cpp` (44 ملفًا) | المرجع لا يملك GLES إطلاقًا |
| كاش برامج + حلقة تدفّق (stream ring) + كاش حالة | `GlesShaders.cpp`, `GlesDevice9.cpp:1047-1232` | عمل RAW 09 الموثّق في `docs/gles/GLES-RAW09-PERFORMANCE-AUDIT.md` |
| إعدادات جودة الهاتف في المشغّل | `android/.../GraphicsQuality.java`, `GraphicsSettings.java` | يكتب `Options.ini` من أعمدة `TheGraphicsQualityTable` |
| حدّ سطور الرسم | `SdlGameEngine.cpp:1048` = **1080** | المرجع = **720** + متغيّر بيئة |
| سقف الجسيمات على الهاتف | `OptionsCatalog.h:421` = **1500** (ضعيف 750) | المرجع = **800** (ضعيف 500) |
| أقصى أنيزوتروبي | `OptionsCatalog.h:419` = **4** (ضعيف 1) | المرجع = **2** |
| حدّ الحطام (wrecks) | `KeptWreck.h:50` = `MOST_HULKS 150` | المرجع: نفس القيمة + متغيّر بيئة |

---

## 3. كتالوج الفجوات

الرموز: **G** = المكسب المتوقع (على أساس قياسات المرجع وعلى طبيعة البند)، **R** = الخطر،
**E** = الجهد (S: أقل من نصف يوم، M: نصف–يومان، L: 2–5 أيام، XL: أكثر).

### 3.1 المجموعة A — طبقة المحرك: تعمل مع GLES وVulkan معًا (الأولوية)

| # | البند | دليل المرجع | حالته عندنا | G | R | E |
|---|---|---|---|---|---|---|
| A1 | الجسيمات المضافة لا تُرتَّب + تجميع دفعات مباشر | `pointgr.cpp:937,1047` + `W3DParticleSys.cpp` (10 كتل) + `pointgr.cpp:1115 Draw_Direct_Billboards` | **غائب** | عالٍ جدًا | متوسط | XL |
| A2 | تباعد عمق الدخان (24 وحدة) | `sortingrenderer.cpp:1131-1180` | **غائب** | عالٍ | منخفض | S |
| A3 | كسح أشرطة الصحة عن البعيد | `Drawable.cpp:7068-7086` | **غائب** (`Drawable.cpp:7065` يُعيد الوضع فقط) | متوسط | منخفض | S |
| A4 | حدّ الحطام من متغيّر بيئة | `GameClient.cpp:1335-1345` | البنية موجودة، المتغيّر غائب | متوسط | منخفض | S |
| A5 | سقوف الهاتف: جسيمات/ظل/سحب + تعطيل GPU particles | `OptionsCatalog.cpp:2043-2130` | جزئي (سقف 1500، بلا متغيّرات) | متوسط | منخفض | M |
| A6 | Dynamic LOD مُفعَّل افتراضيًا على Android | `W3DDisplay.cpp:2731-2742` | **غائب** (يتبع `isDynamicLODEnabled`) | متوسط | متوسط | S |
| A7 | سقف FPS من متغيّر بيئة | `GameEngine.cpp:4347-4362` | السقف موجود، المتغيّر غائب | منخفض | منخفض | S |
| A8 | سقف سطور 720 + متغيّر بيئة | `SdlGameEngine.cpp:653-675` | 1080 ثابتًا بلا متغيّر | عالٍ | منخفض | S |
| A9 | ميزانية preload + وقت شروق واحد | `GameClient.cpp:2158-2185`, `GameLogic.cpp:2798-2807` | **غائب** | متوسط | متوسط | M |
| A10 | إعادة إضاءة التضاريس/التنورة على شرائح | `HeightMap.cpp:2134-2159`, `BaseHeightMap.cpp:4210-4270` | **غائب** (إعادة بناء كاملة) | متوسط | متوسط | M |
| A11 | خريطة الظل مثبّتة على 1024 على Android | `W3DVolumetricShadow.cpp:4665,4787` | يتبع خيار الجودة (2048 عندنا) | متوسط | منخفض | S |
| A12 | طبقة الوصول (reach overlay): تكسيل أخشن + خطوة شبح أكبر | `W3DReachOverlay.cpp:34-38`, `ReachOverlay.cpp:897-901`, `SdlReachOverlayAdapter.cpp:16-22` | **غائب** | متوسط | منخفض | M |
| A13 | تجاهل أنظمة الجسيمات التافهة عند الازدحام | `ParticleSys.cpp:2329-2336` | **غائب** | منخفض/متوسط | منخفض | S |
| A14 | تأجيل preload الحطام (fracture) | `W3DFractureDraw.cpp:3087-3098` | **غائب** | منخفض (ذاكرة) | منخفض | S |

#### A1 — الجسيمات المضافة: إسقاط الترتيب + دفعات مباشرة (أكبر بند)

**المشكلة التي يحلّها المرجع.** كل بيلبوردات الجسيمات الشفافة كانت تدخل حوض الترتيب
(`SortingRendererClass`) فتُفرَّغ مجموعة واحدة لكل نظام/نسيج/شيدر. الجسيمات **المضافة**
(`DSTBLEND_ONE`) جمعُها تبادُلي (A+B = B+A)، فترتيبها الخلفي-الأمامي عملٌ بلا مقابل.

**ما فعله المرجع:**

1. `pointgr.cpp:937-942` و`:1047-1049` — استثناء `DSTBLEND_ONE` من الشرط، فصار
   `Would_Sort_Billboards()` يُعيد `false` للجسيمات المضافة.
2. `W3DParticleSys.cpp:2818-2848` — الأنظمة المضافة غير المرتّبة تُحجز في مخزن مباشر
   (`s_androidDirectVerts`) بدل حوض الترتيب (`fill.directBatch`, `fill.directOffset`).
3. `W3DParticleSys.cpp:3035-3100` — تجميع كل نظام حسب (نسيج، شيدر) في `AndroidDirectBatch`، ثم
   رسمها دفعة واحدة عبر `PointGroupClass::Draw_Direct_Billboards()` (`pointgr.cpp:1115`).
4. `W3DParticleSys.cpp:2979-3060` — نفس الفكرة لأنظمة النقاط (`AndroidPointBatch`: نسيج، نوع شيدر،
   flipbook، billboard) لتقليل تبديل الحالة.
5. `W3DParticleSys.h:119-122` — حقلان جديدان في `BillboardFill` داخل `#ifdef __ANDROID__`.

**ما يقيسه المرجع:** الرسومات الشفافة لكل إطار هبطت من 143.1 (r10) إلى 32.7 (r13) في `crowd`، ومن
279.5 إلى 117.4 في `all_factions`، وزمن الإطار من 16.11 إلى 10.03 ms.

**النقل إلى مستودعنا.** البند كله في كود المحرك (WW3D2 + W3DDevice) لا في الجهاز، لذا يعمل مع
باك-إند GLES عندنا كما يعمل مع SDL_GPU. لكن:

- كود المرجع يضع المنطق كله تحت `__ANDROID__` بلا مفتاح تشغيل. الأفضل عندنا وضعه خلف مفتاح
  (‎`ZH_PARTICLE_DIRECT_BATCH` أو خيار في `OptionsCatalog`) افتراضيًا **مغلق** حتى يُقاس على جهازنا،
  لأن GLES عندنا يرسل `glDrawElements` واحدة لكل نداء رسم (‎`GlesApi.h:429`) بلا تجميع، فالفائدة
  متوقعة لكن غير مقيسة، والتكلفة هي ترتيب مختلف للجسيمات المضافة (يجب أن يكون بصريًا غير ملحوظ،
  لكنه **مرئي** في تراكب الشفافية عند تقاطع جسيمات بألوان مختلفة — يحتاج مقارنة صور).
- ‎`Draw_Direct_Billboards` يستعمل `DX8Wrapper::Set_Index_Buffer(Quads, 0)` — مسار موجود عندنا
  (`pointgr.cpp`)، فلا حاجة لتعديل الجهاز.

#### A2 — تباعد عمق الدخان (أرخص مكسب في القائمة)

المرجع يقصّ عمق كل بيلبورد على شبكة من 24 وحدة عالمية **قبل** الترتيب:

```cpp
// sortingrenderer.cpp (المرجع) داخل __ANDROID__ فقط
tis_ptr->z = std::floor(tis_ptr->z / s_smokeSortQuant) * s_smokeSortQuant;  // s_smokeSortQuant = 24
```

الأثر: البيلبوردات التي تقع في الشريحة نفسها تصير «متساوية العمق»، فيتجمّع الترتيب ويقلّ عدد
الرسمات؛ المرجع ينسب إليه ‎-41.6% (‎`all_factions`) و‎-36.9% (‎`crowd`) في الرسومات الشفافة، بصفر
أخطاء.

**عندنا:** الملف متطابق تمامًا ما عدا هذه الكتلة: `diff -u` كامل = **3 كتل، 20 سطرًا مضافًا، صفر
سطر محذوف** (`#include <cmath>/<cstdlib>` + قراءة المتغيّر + سطر `floor`). النقل حرفي تقريبًا، لكن
يجب: (1) مفتاح تشغيل، (2) قيمة قابلة للضبط، (3) اختبار بصري على دخان كثيف وماء، لأن التباعد يخلط
ترتيب البيلبوردات المتقاربة (خطأ ترتيب بصري محدود، وهو ما يقبله المرجع صراحة).

#### A3 — كسح أشرطة الصحة

المرجع يمنع رسم شريط الصحة لوحدة غير محدَّدة، سليمة (‎`health >= maxHealth*0.99`)، ليست مبنى،
والكاميرا أعلى من 520 وحدة:

```cpp
// Drawable.cpp:7068
if( s_cullHealthBars != 0 && !isSelected() && ... && TheTacticalView->getHeightAboveGround() > 520.0f )
    return FALSE;
```

عندنا: `Drawable.cpp:7065` يُعيد `Drawable_healthBarModeShows(...)` بلا أي كسح. كل شريط صحة هو
رسمة واجهة إضافية على كل وحدة على الشاشة؛ في معارك 150–200 وحدة هذا رقم معتبر على TBDR.

#### A4 — حدّ الحطام

عندنا `KeptWreck.h:50 MOST_HULKS = 150` بلا مفتاح. المرجع يقرأ `ZH_ANDROID_WRECK_LIMIT`
(‎`GameClient.cpp:1335-1345`) ويقصّ العدد. المكسب: كل حطام = كائن مشهد كامل يُرسم ويُضاء. الجهد
صغير جدًا (نقل 10 أسطر + ربطه بمشغّلنا).

#### A5 — سقوف الهاتف

المرجع يخفض في `OptionsCatalog.h` (‏`PHONE_MAX_PARTICLE_COUNT 1500 → 800`،
`WEAK_PHONE_MAX_PARTICLE_COUNT 750 → 500`، `PHONE_MAX_ANISOTROPY 4 → 2`) ويضيف في
`OptionsCatalog.cpp:2043-2130`:

- `ZH_ANDROID_PARTICLE_CAP` (200–2000) فوق سقف الهاتف؛
- `ZH_ANDROID_SHADOW_MODE` (0 = بلا ظلال، 1 = decals فقط)؛
- `ZH_ANDROID_CLOUD_SHADOWS=0`؛
- **تعطيل GPU particles افتراضيًا على Android** (‎`m_gpuParticleCapacity = 0`) إلا بمفتاح،
  مع إبقاء السقف على غير Android.

عندنا: السقوف موجودة بأرقام أعلى، وبلا أي متغيّر بيئة. الأرقام ليست «صحيحة/خطأ» — تحتاج قياسًا
على أجهزتنا؛ لكن 1500 جسيم على Mali في معركة مزدحمة رقم كبير (كل جسيم بيلبورد شفاف).

#### A6 — Dynamic LOD

```cpp
// W3DDisplay.cpp:2731 (المرجع)
const Bool dynamicLodActive = (TheGlobalData->isDynamicLODEnabled() || s_androidDynamicLod != 0);
```

أي: على Android يُفعَّل تلقائيًا إلا إذا `ZH_ANDROID_DYNAMIC_LOD=0`. عندنا يبقى تابعًا لإعداد
اللاعب. ملاحظة: هذا يغيّر ما يُرسم (LOD) مع الـFPS، فاختلافه بين جهازين لا يمسّ المحاكاة (عميل
فقط) لكنه يمسّ تناسق الصورة بين اللاعبين — مقبول.

#### A7–A8 — سقف الإطارات وسقف السطور

- `ZH_ANDROID_FPS_CAP` (‎`GameEngine.cpp:4347`): عندنا السقف موجود (`renderCapFramesPerSecond`)
  لكن بلا تجاوز من البيئة؛ إضافته تجعل القياس على الجهاز ممكنًا (تشغيل بلا سقف لقياس السقف
  الحقيقي).
- **سقف السطور:** المرجع `ANDROID_RENDER_LINES = 720` + `ZH_ANDROID_RENDER_LINES` (480–1080)،
  عندنا ثابت 1080. على شاشة 1440 سطرًا يعني المرجع رسم 720 سطرًا ثم تكبيرًا (‎0.25 من البكسلات)،
  أي **ربع تكلفة التظليل** تقريبًا في المسار المكثّف. هذا أكبر مكسب «مجاني» بعد A1/A2، لكنه يخفض
  حِدّة الصورة؛ المرجع يعتبره افتراضيًا والمشغّل يضبطه.

#### A9 — الطفرات عند بداية المباراة

المرجع: `GameClient::preloadAssets` بميزانية زمنية (‎6000 ms افتراضيًا، `ZH_ANDROID_PRELOAD_MS`)
تتوقف عند تجاوزها بدل إكمال كل القوالب، و`GameLogic.cpp:2799` يُحمّل **وقت شروق واحد** بدل كل
أوقات اليوم على Android. عندنا: `GameClient.cpp:1973-2060` يزن العمل (‎`PRELOAD_*_WEIGHT`) لكن بلا
ميزانية زمنية، و`GameLogic` يُحمّل حسب `m_preloadEverything`.

#### A10 — تضاريس: إعادة الإضاءة والتنورة

- `HeightMap.cpp:2134-2159`: على Android إعادة إضاءة السطور تجري **كل إطارين على الأكثر**
  (`curSpreadFrame - s_lastSpreadFrame >= 2`)، وبمقدار **1/20** من السطور بدل **1/8**. عندنا:
  `HeightMap.cpp:2182` = 1/8 كل إطار بلا فاصل.
- `BaseHeightMap.cpp:4210-4270`: التنورة تُعاد إضاءتها **شريحتين لكل إطار** (`relightSkirtChunks(2)`)
  بدل إعادة بناء كاملة عند كل تغيّر إضاءة (شروق/غروب)، ومشهد التنورة يُعاد بناؤه كل 450 إطارًا بدل
  150. عندنا: لا فرع Android — نسختنا تستدعي `buildSkirt()` كاملة عند `m_skirtLightStale`
  (قارن `BaseHeightMap.cpp:4703-4722` في المرجع: فرع Android مقابل `buildSkirt()` في `#else`).

هذه هي الطفرات الكلاسيكية في هذا المحرك عند تغيّر وقت اليوم؛ على هاتف تعني 50–200 ms في إطار واحد.

#### A11 — خريطة الظل

المرجع يثبّت `mapLevel = 0` على Android (‎1024×1024 بدل 2048/4096) في
`W3DVolumetricShadow.cpp:4665` و`:4787`، أي أن خيار الجودة لا يرفع الحجم على الهاتف. عندنا
`SHADOW_MAP_TEXELS 2048` ويتبع الخيار (سقف الهاتف عندنا 2048).

#### A12 — طبقة الوصول (reach overlay)

ثلاثة تغييرات مترابطة:

1. `W3DReachOverlay.cpp:34-38`: التكسيل المخبوز `MaxBakedSide 512 → 128`، و`BakedTexel 0.75 → 2.0`
   (‎«تكسيل أخشن على الهاتف: خبز CPU أسرع 16 مرة عند تحريك دفاع»).
2. `ReachOverlay.cpp:897-901`: خطوة الشبح `0.5 → 2.0` من `GHOST_STEP`، فلا يُعاد حساب الشبكة مع
   كل حركة صغيرة.
3. `SdlReachOverlayAdapter.cpp:16-22`: تعطيل مسار الحقل الكامل (‎32 تكرارًا في شيدر الشدفة + دقة
   عمق وسط الإطار) والعودة إلى decal المخبوز على Android — **تعليق المرجع يذكر صراحة أن المشكلة
   TBDR (‎Adreno 618) وليس Mali فقط**، وهذه معلومة تخصّنا مباشرة.

#### A13 — تجاهل الأنظمة التافهة

```cpp
// ParticleSys.cpp:2329 (المرجع)
if( priority <= DUST_TRAIL && getParticleCount() <= 1 &&
    TheParticleSystemManager->getParticleSystemCount() > 250 )
    return NULL;
```

عندنا: غير موجود. المكسب: عدد أنظمة صغيرة لا نهائي في معارك متأخرة؛ كل نظام = نداء رسم على الأقل.

#### A14 — الحطام (fracture)

`W3DFractureDraw.cpp:3087-3098`: على Android يُلغى تثبيت (pin) مجموعات الحطام المشتركة ويُؤجَّل
بناؤها إلى أول ضربة، بدل بناء كل مجموعات المباني في `preloadAssets`. مكسب ذاكرة/زمن تحميل، وليس
مكسب إطار.

### 3.2 المجموعة B — حُرّاس Mali على مسار Vulkan/SDL_GPU فقط

هذه لا تفيد مسار GLES عندنا (§4 يشرح لماذا)، لكنها **لازمة** إن شُحن مسار Vulkan إلى أجهزة Mali
كما هي اليوم في المرجع.

| # | البند | دليل المرجع | ما يمنعه |
|---|---|---|---|
| B1 | `DepthSampleable = false` على Android | `SdlGpuFrame.cpp:299-306` | خطأ `DATA_INVALID_FAULT` عند أخذ عينات من D24S8/D32S8 وR32_FLOAT، مع وميض ووقفات 20–40 ms |
| B2 | تعطيل هدف ظل الشمس | `SdlGpuFrameSunShadow.cpp:12-19` | عينات من D32_FLOAT داخل المسار الرئيسي: وميض، تضاريس سوداء، إعادة تهيئة طابور 10–22 ms |
| B3 | تعطيل خريطة دخان الشمس + sampler `NEAREST` | `SdlGpuFrameSmoke.cpp:54-60, 116-123` | Mali CSF لا يدعم الترشيح الخطّي على `R32G32B32A32_FLOAT` |
| B4 | تعطيل GPU particles افتراضيًا + `R32_FLOAT` بـ`NEAREST` | `SdlGpuParticles.cpp:205-214, 258-266` | أخطاء compute/storage على Mali CSF |
| B5 | تعطيل محيط FFT على GPU افتراضيًا + RGBA32F بـ`NEAREST` | `SdlGpuFrame.cpp:626-632, 650-660` | خطأ 6×RGBA32F MRT |
| B6 | sampler الماء النظيف `NEAREST` | `SdlGpuFrame.cpp:1638-1650` | نفس قيد الترشيح على float |
| B7 | وضع العرض `MAILBOX` افتراضيًا + `ZH_ANDROID_PRESENT_MODE` | `SdlGpuFrame.cpp:388-440` | وقفات FIFO/VSync (‎«present stalls») |
| B8 | `BatchDrawLimit 2048 → 4096` على Android | `SdlGpuFrame.cpp:145-149` | تفريغ دفعات أكثر من اللازم |
| B9 | نسخ العباءة (cloak) داخل ترتيب الأوامر بدل `Flush` | `SdlGpuFrame.cpp:987-1000` | كان يُفرّغ command buffer لكل نموذج عباءة |
| B10 | `ZH_ANDROID_MIP_BIAS` (0–2) على الأنسجة ذات المِمّات فقط | `SdlPipelineCache.cpp:479-495` | ضجيج/تكلفة أخذ عينات على شاشة عالية الكثافة |
| B11 | `BlurPasses ≤ 2` على Android | `SdlPostProcess.cpp:280-284` | تمريرات bloom إضافية |
| B12 | `Flush(reason)` مع عدّادات لكل سبب | `SdlGpuFrame.cpp:1035-1055` | ليست تحسينًا: **أداة قياس** ناقصة عندنا |

ملاحظة مهمة عن B9: هذا البند **تحسين أداء حقيقي لا حُرّاس Mali** (كان `Flush()` كامل لكل عباءة).
إن كان مسار Vulkan عندنا يعاني مشاهد العباءة، فالنقل مفيد بغض النظر عن Mali.

### 3.3 المجموعة C — تغييرات تمسّ المحاكاة (خطر تناسق)

| # | البند | دليل المرجع | الخطر |
|---|---|---|---|
| C1 | تراجع أسّي لإعادة حساب المسار عند الانسداد (1→2→4→8 ثانية) **عندما `TheNetwork == NULL`** | `AIStates.cpp:1954-1985` | يغيّر سلوك الوحدات في اللعب الفردي؛ لا يمسّ الشبكة عند المرجع، لكنه **يكسر تطابق التسجيلات** (replay) بين إصدارين |
| C2 | إلغاء تصعيد عمق طلبات المسار في اللعب الفردي | `AIPathfind.cpp:9180-9184` | نفس الخطر: يغيّر توقيت قرارات المسار |
| C3 | تجاهل الأنظمة التافهة (A13) | `ParticleSys.cpp:2329` | الجسيمات عميل فقط، فلا تمسّ المحاكاة — لكنها تمسّ ما يراه اللاعب |

توصيتي: C1 وC2 **لا تُنقلان** إلا بقرار صريح منك، وبعد قياس يثبت أن المسار هو العنق. أثرهما على
تجربة اللعب (وحدات «غبية» تتوقف) أكبر من مكسبهما، وهما خارج نطاق «دعم Mali» أصلًا.

---

## 4. Mali: ما ينكسر فعليًا، وما يعنينا نحن

### 4.1 الحقائق التي يوثّقها المرجع (مقيسة على Mali CSF)

1. **لا ترشيح خطّي على أنسجة float 32-بت.** المرجع كرّر هذا التعليق في أربعة مواضع
   (‎`SdlGpuFrameSmoke.cpp:56`, `SdlGpuParticles.cpp:260`, `SdlGpuFrame.cpp:652`, `:1640`).
   هذه سمة معروفة لعائلات Mali (‎`OES_texture_float_linear` غائب)، لا علاقة لها بـVulkan وحده.
2. **أخذ عينات من العمق/العمق-ستنسل يُطلق أخطاء قاتلة** (‎`GROUP_ERROR_FATAL` /
   `DATA_INVALID_FAULT`) مع وقفات طابور عشرات الميلي-ثانية.
3. **MRT من ستة أهداف RGBA32F** يُطلق خطأً كذلك (محيط FFT).
4. **compute/storage** في GPU particles يُطلق أخطاءً.

### 4.2 ما ينطبق على مسار GLES عندنا

فحصت مسار GLES عندنا، والنتيجة أوضح مما توقّعت:

1. **لا أنسجة float 32-بت في مسار GLES.** جدول الصيغ في `GlesTexture.cpp:110-270` لا يحتوي أي صيغة
   float (‎A8R8G8B8، A4R4G4B4، A1R5G5B5، R5G6B5، A8، L8، A8L8، DXT1–5 فقط). فحوص `GL_R32F` /
   `GL_RGBA32F` موجودة في `GlesApi.h:172-173` لكنها غير مستعملة في مسار الأنسجة.
   ⇒ **B3/B4/B5/B6 (أخطاء الترشيح على float) لا يمكن أن تقع على مسار GLES عندنا.** لا حاجة لنقلها.
2. **مسار GLES لا يأخذ عينات من العمق إطلاقًا**: كل تأثيرات ما بعد المعالجة وظل الشمس والجسيمات
   على الـGPU و`TakeSceneDepth` (الجسيمات الناعمة) **مُستبدلة بدوال «غير متاح»** في
   `GlesEffectStubs.cpp` (‎السطر 22-27 يشرح السياسة، و`:143` هو `TakeSceneDepth`).
   ⇒ **B1/B2** (أخطاء أخذ عينات العمق) غير واقعة عندنا، لكن السبب أن الميزة غير منفَّذة أصلًا، لا أن
   المسار محصَّن.
3. **الدرس المتبقّي لنا من Mali هو TBDR، لا float:** المرجع نفسه يوثّق في
   `SdlReachOverlayAdapter.cpp:16-22` أن الوقفات سببها «‎mid-frame depth resolves, extra GPU flushes,
   و32 تكرارًا في شيدر الشدفة» على **Adreno 618**، أي أن المشكلة معمارية TBDR عامة. وهذا يخصّنا
   مباشرة: عدّادات `GlesFrameStats` عندنا (`GlesProfiler.h:42-80`) فيها بالفعل
   `TargetSwitches`, `Blits`, `Readbacks` — ولم أجد أي مكان يفرض حدًّا عليها أو يراقبها.
4. **سياسة المشغّل عندنا تمنع الاستدلال من اسم الشركة**: `GpuInfo.java:28-32` ينصّ صراحة «لا شيء
   يُستنتج من `Build.MODEL` أو الشركة أو عائلة SoC». أي حلٍّ يبدأ بـ`if (renderer.contains("Mali"))`
   يخالف قاعدة قائمة في المستودع. البديل: قرارات مبنية على **قدرات** (‎extensions/limits) وعلى
   **قياس** (عدّادات الإطار)، وهو ما يفعله المرجع فعليًا في كل مكان عدا تعليقاته.

### 4.3 ما يحتاج قياسًا على جهاز Mali قبل أي قرار

| القياس | الأداة الموجودة عندنا | ما يقرّره |
|---|---|---|
| عدد الرسومات/الإطار، تبديل الهدف، التفريغات | `ZH_GLES_PROFILE` + `GlesFrameStats` | هل العنق في عدد الرسومات (‎A1/A2) أم في الحالة/التفريغ |
| توزيع زمن الإطار (‎p50/p95/p99) | `PosixDevice9Timing.cpp` (`ZH_GPU_TIMING`) + `FramePacer` | هل المشكلة معدّل أم طفرات (‎A9/A10/A11) |
| زمن التحميل وخطواته | سجل بدء التشغيل (`AndroidStartupStage`) | قيمة A9 |
| استجابة الشاشة (‎present) | `SdlPresentMode.h` / `FramePacer_NotePresent` | قيمة B7 على مسار Vulkan |

---

## 5. خطة تنفيذ مقترحة (مراحل مستقلة، كل مرحلة قابلة للتراجع)

**المرحلة 0 — القياس أولًا (قبل أي تحسين).**
هدف: رقم مرجعي عندنا نحن. المطلوب: سيناريوهان مكافئان لسيناريوَي المرجع (ازدحام وحدات، وكل
الفصائل)، تشغيل آلي، وجمع عدّادات الإطار. لا يوجد عندنا سيناريو مكافئ اليوم؛ أقرب ما لدينا تسجيل
معاد (‎`replay-check.ps1` نموذج) أو خريطة اختبار مع وحدات مولّدة.
**البوابة:** جدول مثل جدول §0 لكن بأرقامنا، على جهاز واحد على الأقل (Mali إن أمكن).

**المرحلة 1 — إسقاط رسومات الجسيمات (A2 ثم A1).**
A2 أولًا لأنه 20 سطرًا ومكسبه مقيس: يسمح بالتحقق من صحة المنهجية قبل الدخول في 700 سطر.
**البوابة:** عدد الرسومات الشفافة لكل إطار قبل/بعد، ومقارنة صور (دخان، حريق، انفجارات) للتحقق من
أن التباعد لا يُنتج خطأ ترتيب مرئي.

**المرحلة 2 — الكسح الرخيص (A3, A4, A13, A8).**
كلها صغيرة ومستقلة، وكل واحدة قابلة للقياس منفردة. A8 (‎720 سطرًا) يحتاج قرارًا منك على الجودة
البصرية.

**المرحلة 3 — الطفرات (A9, A10, A11, A12, A14).**
هذه لا ترفع متوسط الـFPS كثيرًا، لكنها تزيل إطارات 50–200 ms (شروق/غروب، بداية مباراة، تحريك
دفاع). قياسها يجب أن يكون p99/worst، لا المتوسط.

**المرحلة 4 — حُرّاس Vulkan/Mali (B1–B11).**
فقط إن كان مسار Vulkan سيُشحن إلى أجهزة Mali. تُنقل كما هي (مع تعليقات المرجع نفسها)، وكل واحدة
خلف مفتاح لتسهيل التشخيص.

**المرحلة 5 — (اختياري، بقرارك) C1/C2.**
لا أوصي بها الآن.

---

## 6. خطة التحقق (ما يمكن إثباته هنا، وما يحتاج جهازًا)

**قابل للتنفيذ في هذه البيئة (بلا جهاز):**

1. **اختبارات وحدة للمحرك** في `GeneralsMD/Code/Tests`: مثلاً اختبار أن
   `PointGroupClass::Would_Sort_Billboards()` يُعيد `false` لشيدر `DSTBLEND_ONE` و`true` لغيره،
   واختبار أن تباعد العمق يُنتج نفس القيمة لعمقين داخل الشريحة نفسها (بعد استخراج التباعد في دالة
   صغيرة قابلة للاختبار بدل بقائه سطرًا مدفونًا في `Flush_Sorting_Pool`).
2. **تشغيل GLES على سطح المكتب**: باك-إند GLES عندنا يعمل على GL سطح المكتب
   (`CMakeLists.txt:1077-1080`: «the desktop GLES backend asks for desktop GL, which SDL maps to its
   GLX/EGL path»). أي أن A/B لعدد الرسومات ممكن على حاسوب قبل الهاتف، عبر
   `ZH_GRAPHICS_BACKEND=gles` + `ZH_GLES_PROFILE`.
3. **سكربتات القياس القائمة**: `Tests/run_gles_draw_path_cost_test.sh`,
   `run_gles_frame_cost_test.sh` — تقيس تكلفة مسار الرسم على المعالج، لا على الـGPU؛ صالحة لكشف
   تراجع CPU بعد إضافة التجميع.
4. **مقارنة الصور**: `ZH_GPU_DUMP_FRAMES` (‎`PosixDevice9.cpp:747`) موجود، ويمكن مقارنة إطار قبل/بعد
   لسيناريو ثابت.

**يحتاج جهازًا (ولا يمكن في هذه البيئة):** كل الأرقام الحقيقية، وأخطاء Mali، وأداء TBDR.
البيئة هنا بلا Android SDK/NDK وبلا Gradle cache — أي أن بناء الـAPK غير ممكن أصلًا هنا، وهذا
موثّق في `AGENTS.md` وفي ذاكرة المشروع.

---

## 7. المخاطر

| الخطر | البند | التخفيف |
|---|---|---|
| تغيّر بصري في ترتيب الشفافية | A1, A2 | مفتاح افتراضي مغلق + مقارنة صور ثابتة + قيم تباعد قابلة للضبط |
| انخفاض حِدّة الصورة | A8 (‎720) | قرار منك + خيار في المشغّل (المرجع يفعله) |
| تراجع على GLES بسبب نفقات CPU للتجميع | A1 | قياس على سطح المكتب أولًا (‎§6.2) |
| كسر تطابق التسجيلات | C1, C2 | لا تُنقل |
| اختلاف سلوك GLES/Vulkan | B | الحرّاس تحت `#ifdef` ومسارات منفصلة؛ لا تُدخل في الكود المشترك |
| تعارض مع عملنا السابق | A6, A7, A10 | دمج يدوي على `FramePacer`/`PictureRate`/`renderScale`، لا نسخ أعمى |

---

## 8. ما لم يُتحقق منه في هذا التقرير

1. **لا قياسات على جهاز.** كل الأرقام في §0 هي أرقام صفحة إصدار المرجع على جهازه (‎`2412DPC0AG`،
   Mali CSF)، وليست قياساتنا.
2. **لا بناء.** لا NDK ولا SDK هنا؛ لم يُتحقق أن أي بند يُبنى عندنا قبل نقله.
3. **أداة الضغط المرجعية غير متاحة**: `android_stress_crowd` / `android_stress_all_factions` غير
   موجودة في الشجرة العامة (بحث نصي في كل المستودع)، وصفحة الإصدار تسمّي «Private CI Run:
   53011339459» فقط.
4. **مسار GLES لم يُختبر على Mali إطلاقًا** — التوثيق عندنا يذكر Adreno 810 كجهاز التحقق الوحيد
   (‎`docs/gles/GLES-RAW03-PERFORMANCE-OPTIMIZATION.md:11,227`).
5. **أرقام مكسب كل بند منفردًا** غير معروفة: المرجع ينشر سلاسل إصدارات مجمّعة (‎r10→r13) لا تجزئة
   لكل تغيير؛ ونسبة البنود إلى تغييراتها أعلاه استنتاج من نص صفحة الإصدار (‎r13 = smoke sort
   صراحةً؛ الباقي تراكمي).

---

## 9. المراجع

**المستودع المرجعي**

- الوسم: `https://github.com/shietgrupe-cpu13/CnCGeneralsZH-Reforged/releases/tag/v6.0.1-mobileclassic-r13`
- الالتزام: `eef3d26b78046d6328ae18cbe9b68d0991c49d61`
- التزام تحسين الدخان المذكور في صفحة الإصدار: `cb05e882298f92c514ef22d354aca0a7eea209bf`

**ملفات المرجع (‎`path:line`)**

- `GeneralsMD/Code/Libraries/Source/WWVegas/WW3D2/sortingrenderer.cpp:1131-1180` — تباعد عمق الدخان
- `GeneralsMD/Code/Libraries/Source/WWVegas/WW3D2/pointgr.cpp:937-942`, `:1044-1052`, `:1115-1160`
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/W3DParticleSys.cpp:2818-2848`,
  `:2949-3100`, `:3271-3300`, `:3407-3430`, `:3527-3532`
- `GeneralsMD/Code/GameEngineDevice/Include/W3DDevice/GameClient/W3DParticleSys.h:119-122`
- `GeneralsMD/Code/GameEngine/Source/GameClient/Drawable.cpp:7068-7086`
- `GeneralsMD/Code/GameEngine/Source/GameClient/GameClient.cpp:1335-1345`, `:2158-2185`
- `GeneralsMD/Code/GameEngine/Source/GameClient/System/ParticleSys.cpp:2329-2336`
- `GeneralsMD/Code/GameEngine/Source/Common/OptionsCatalog.cpp:2043-2130`
- `GeneralsMD/Code/GameEngine/Source/Common/GameEngine.cpp:4347-4362`
- `GeneralsMD/Code/GameEngine/Source/GameLogic/System/GameLogic.cpp:2798-2807`
- `GeneralsMD/Code/GameEngine/Source/GameLogic/AI/AIStates.cpp:1954-1985`
- `GeneralsMD/Code/GameEngine/Source/GameLogic/AI/AIPathfind.cpp:9180-9184`
- `GeneralsMD/Code/GameEngine/Source/GameClient/ReachOverlay.cpp:897-901`
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/W3DReachOverlay.cpp:33-39`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlReachOverlayAdapter.cpp:16-22`
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/HeightMap.cpp:2134-2159`
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/BaseHeightMap.cpp:2739-2743`,
  `:4037-4175`, `:4210-4270`, `:4703-4727`
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/Shadow/W3DVolumetricShadow.cpp:4664-4668`,
  `:4786-4790`
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/Drawable/Draw/W3DFractureDraw.cpp:3087-3098`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlGpuFrame.cpp:145-149`, `:299-306`,
  `:388-440`, `:626-660`, `:987-1000`, `:1035-1055`, `:1638-1650`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlGpuFrameSmoke.cpp:54-60`, `:116-123`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlGpuFrameSunShadow.cpp:12-19`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlGpuParticles.cpp:205-214`, `:258-266`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlPipelineCache.cpp:479-495`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlPostProcess.cpp:280-284`
- `GeneralsMD/Code/GameEngineDevice/Source/SdlDevice/Common/SdlGameEngine.cpp:652-676`
- `GeneralsMD/Code/GameEngine/Include/Common/OptionsCatalog.h:445-458`
- `GeneralsMD/Android/app/src/main/java/io/github/olcayseygan/zerohourreforged/ZeroHourActivity.java:155-195`
- `GeneralsMD/Android/app/src/main/java/io/github/olcayseygan/zerohourreforged/LauncherActivity.java:1288-1310`

**ملفاتنا (‎`path:line`)**

- `GeneralsMD/Code/GameEngineDevice/Source/SdlDevice/Common/SdlGameEngine.cpp:1038-1067` — سقف 1080
- `GeneralsMD/Code/GameEngine/Include/Common/OptionsCatalog.h:418-435` — سقوف الهاتف
- `GeneralsMD/Code/GameEngine/Include/GameClient/KeptWreck.h:50` — `MOST_HULKS`
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/HeightMap.cpp:2177-2190` — 1/8 كل إطار
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/W3DReachOverlay.cpp:33-34` — 512/0.75
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/Shadow/W3DVolumetricShadow.cpp:4732-4733`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/GlesTexture.cpp:110-270` — صيغ GLES
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/GlesProfiler.h:42-80` — عدّادات الإطار
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/GlesApi.h:428-431` — نداءات الرسم
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/GlesEffectStubs.cpp:22-27,143` — سياسة «غير متاح» و`TakeSceneDepth`
- `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlGpuFrame.cpp` — 2048 دفعة، بلا حرّاس
- `android/app/src/main/java/com/ports/zerohourreforged/GpuInfo.java:28-32` — سياسة عدم الاستدلال من الشركة
- `docs/gles/GLES-RAW09-PERFORMANCE-AUDIT.md` — عمل الأداء السابق عندنا
- `docs/android-port/GRAPHICS-BACKEND-CAPABILITY.md` — الباك-إند المثبّت وقت البناء

---

## 10. ما نُفِّذ في الفرع `perf/android-mali-low-risk`

نُفِّذت البنود التي لا تمسّ المحاكاة ولا تعتمد على قياس على جهاز. **لا شيء منها يغيّر سلوك اللعبة**
(لا ذكاء اصطناعي، لا مسار، لا شبكة)، وكل بند له مفتاح تشغيل يعيد السلوك القديم:

| البند | الملف | الافتراضي | الإيقاف | الأثر |
|---|---|---|---|---|
| A2 تباعد عمق الدخان | `Libraries/Source/WWVegas/WW3D2/sortingrenderer.cpp` | 24 وحدة على Android، 0 على سطح المكتب | `ZH_SMOKE_SORT_QUANT=0` | عدد الرسومات الشفافة |
| A3 كسح أشرطة الصحة | `GameClient/Drawable.cpp` | مفعّل على Android | `ZH_HEALTHBAR_CULL=0` | رسمات الواجهة |
| A4 حدّ الحطام | `GameClient/GameClient.cpp` | 150 (بلا تغيير) | `ZH_WRECK_LIMIT=0..150` | كائنات المشهد |
| A5 سقف الجسيمات | `Common/OptionsCatalog.cpp` | سقف الهاتف (1500/750) | `ZH_PARTICLE_CAP=<أقل>` | الجسيمات |
| A5 GPU particles | `Common/OptionsCatalog.cpp` | كما كان | `ZH_GPU_PARTICLES=0` | مسار الجسيمات على الـGPU |
| A6 Dynamic LOD | `W3DDevice/GameClient/W3DDisplay.cpp` | مفعّل على Android | `ZH_DYNAMIC_LOD=0` | تفاصيل النماذج |
| A7 سقف الإطارات | `Common/GameEngine.cpp` | خيار اللاعب | `ZH_FPS_CAP=<0..1000>` | معدّل الصورة فقط |
| A8 سقف السطور | `SdlDevice/Common/SdlGameEngine.cpp` | 1080 (بلا تغيير) | `ZH_RENDER_LINES=<480..1080>` | دقّة الصورة |
| A13 الأنظمة التافهة | `GameClient/System/ParticleSys.cpp` | مفعّل على Android | `ZH_PARTICLE_TINY_CULL=0` | الدخان/الغبار |

**لم تُنقل بعد** (تحتاج قرارًا أو قياسًا أو عملًا أكبر): A1 (دفعات الجسيمات، ~700 سطر)،
A9 (ميزانية preload)، A10 (شرائح التضاريس/التنورة)، A11 (خفض خريطة الظل — قرار جودة)،
A12 (طبقة الوصول)، A14 (حطام مؤجّل)، والمجموعة B كلها (Vulkan/Mali)، والمجموعة C (محاكاة).

**التحقق المتاح في هذه البيئة:** حِزمة مضيف `g++` تتحقّق من تحليل كل متغيّر بيئة وقيمه الحدّية
ومن حساب التباعد (‎`floor`)، وتوازن `#ifdef/#endif` والأقواس في كل ملف معدَّل، ووجود كل رمز جديد
بـ`grep`. **لا بناء ولا جهاز هنا**؛ الحكم النهائي للبناء المحلي عندك ولمقارنة الصور.
