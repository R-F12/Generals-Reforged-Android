# تقرير مرجعي: طبقة Vulkan الأصلية مقابل `olcayseygan/CnCGeneralsZH-Reforged` v5.1.0 و`shietgrupe-cpu13` r17

- **تاريخ التقرير:** 2027-01-01
- **المرجع الأول:** `https://github.com/olcayseygan/CnCGeneralsZH-Reforged`
  — الوسم `v5.1.0`، الالتزام `389d4cb852648d65198c371afe0316c6e014abd2`، 2026-12-14،
  `VERSION_MAJOR/MINOR/BUILDNUM = 5/1/0`
- **المرجع الثاني:** `https://github.com/shietgrupe-cpu13/CnCGeneralsZH-Reforged`
  — الوسم `v6.0.1-mobileclassic-r17`
- **مستودعنا:** `R-F12/Generals-Reforged-Android` — الفرع `1A-Workspace` عند `d953a99`، ثم `2A-WORKSPACE`
  — `VERSION_MAJOR/MINOR/BUILDNUM = 6/0/1`
- **نطاق المقارنة:** `GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render` كاملًا (طبقة SDL_GPU
  التي تُنفَّذ على Vulkan وMetal وD3D12)، و`Libraries/Source/WWVegas/WW3D2/sdl3shadercompile.cpp`
  (الواجهة الوحيدة التي تُسمّي مُترجم HLSL).

> كل المعرّفات البرمجية مكتوبة بالإنجليزية كما هي في الكود، والشرح بالعربية. الإشارات `path:line` تعني
> الملف والسطر في مستودعنا ما لم يُقل غير ذلك.

---

## 0. الخلاصة التنفيذية

**v5.1.0 ليس مصدرًا لأي إصلاح في هذه الطبقة: هو متأخر عنّا فيها.** قياس الملفات المشتركة يقول إن عندنا
**807 سطرًا وظيفيًا** لا وجود له عنده مقابل **174 سطرًا** عنده لا وجود لها عندنا، وأن الملفين الموجودين
عنده فقط ليسا مكوّنين مفقودين بل **نقلًا** لمكوّن موجود عندنا في مكان مشترك.

**r17 هو المرجع الذي يملك فعلًا مكوّنًا ينقصنا:** ذاكرة مؤقتة على القرص لبرامج SPIR-V المُترجَمة
(`ZH_SHADER_CACHE_DIR`)، مع فحص مجموع تحقّقي وسحر SPIR-V عند القراءة. على الهاتف يُترجَم كل برنامج HLSL
من جديد في كل تشغيل، وهذا أطول ما بين اللمسة وأول إطار. **نُقل هذا المكوّن في هذا الفرع**، مع اختبار
host لا يحتاج جهازًا ولا مُترجمًا.

وأثناء المقارنة ظهر خلل في **ربطنا** لا في المرجع: صيغة مرفق العمق كانت تُختار من أجل sampler ترفضه
سياسة السواقة بعد ذلك. أُصلح، وأُضيف الاختبار الذي يثبته.

| البند | v5.1.0 | r17 | عندنا |
|---|---:|---:|---:|
| ملفات `PosixDevice/Render` | 67 | 65 | **113** |
| ملفات مشتركة | 65 | 65 | — |
| ملفات عنده فقط | 2 | **0** | — |
| ملفات عندنا فقط | — | — | 48 (باك-إند GLES كامل) |
| أسطر وظيفية عنده فقط (الملفات المشتركة) | 174 | 791 | — |
| أسطر وظيفية عندنا فقط | **807** | 838 | — |

---

## 1. الطريقة

```bash
git clone --depth 1 --branch v5.1.0 https://github.com/olcayseygan/CnCGeneralsZH-Reforged
git clone --depth 1 --branch v6.0.1-mobileclassic-r17 https://github.com/shietgrupe-cpu13/CnCGeneralsZH-Reforged
diff -u <ref>/…/Render/<file> <ours>/…/Render/<file>
```

عُدّت الأسطر **الوظيفية** فقط: سطر `+` أو `-` ليس فارغًا وليس تعليقًا. لا تُعرض هنا أسطر `#include`
المختلفة ترتيبًا، ولا المسافات.

---

## 2. v5.1.0: الملفات التي تختلف، ولماذا نحن أحدث

الملفات الـ22 التي تختلف، بترتيب حجم الفرق:

| الملف | عنده فقط | عندنا فقط | ما الذي عندنا |
|---|---:|---:|---|
| `SdlGpuFrame.cpp` | 84 | 197 | مراحل بدء التشغيل `ZHF_STAGE`، إزالة نسخة الواجهة، اختيار وضع العرض، حرّاس الالتقاط |
| `PosixDevice9.cpp` | 11 | 148 | `Backend_Name()`/`Backend_Details()` بدل `Set_Renderer_Name`، مراحل بدء أندرويد |
| `PosixResources9.cpp` | 21 | 101 | سجل مستمعين للإصدار/التحرير بدل خطّاف واحد (يحتاجه باك-إند GLES كمستهلك ثانٍ) |
| `PosixResources9.h` | 4 | 74 | عمر المورد وتسجيل المستمع |
| `PosixDirect3D9.cpp` | 11 | 60 | أوضاع العرض من `RenderSizes.h` + حجم اللوحة في الاتجاهين |
| `PosixDevice9Draw.cpp` | 4 | 56 | — |
| `PosixD3D9Caps.cpp` | 4 | 55 | — |
| `SdlConstants.h` | 3 | 36 | `PointSize[4]` (+float4) و25 `static_assert` إزاحة |
| `PosixDevice9.h` | 5 | 24 | `Set_Card_Look(RenderParticles::CardLook)` بدل `Set_Fire_Look(bool)`، `Constants_Serial` |
| `SdlHazardCloudShared.cpp` | 14 | 5 | `model.slab()` و`wake.moveDomain` (أحدث من `wake.setDomain` عنده) |
| `SdlGpuFrame.h` | 6 | 8 | — |
| `PosixDevice9Lighting.cpp` | 0 | 11 | — |
| `SdlGpuDepthFormat.h` | 3 | 4 | اختيار الصيغة حسب سياسة السواقة (§4) |
| `SdlGpuFrameSmoke.cpp` | 1 | 6 | `ANDROID_GPU_FLOAT_FILTER` |
| `SdlGpuFrameSunShadow.cpp` | 0 | 6 | `ANDROID_GPU_SUN_SHADOW_DEPTH` |
| `PosixDevice9Resources.cpp` | 0 | 5 | — |
| `PosixDevice9Timing.cpp` | 2 | 2 | — |
| `SdlGpuParticles.cpp` | 0 | 4 | — |
| `PosixDevice9Post.cpp` | 1 | 1 | — |
| `PosixDevice9SunShadow.cpp` | 0 | 2 | — |
| `SdlPostProcess.cpp` | 0 | 2 | — |

أمثلة على ما هو **عنده** وليس عندنا، وهو في كل حالة إمّا خاص بحزمته أو شيء أزلناه بوعي:

1. **أسماء JNI خاص بحزمته** في `SdlGpuFrame.cpp`:
   `Java_io_github_olcayseygan_zerohourreforged_ZeroHourActivity_nativeSurfaceGoing`. حزمتنا
   `com.ports.zerohourreforged`، والجانب الأصلي انتقل عندنا إلى `SdlGameEngine`.
2. **`FrontCopy` و`Copy_To_Front`**: نسخة كاملة من الإطار عند كل عرض. أزلناها بوعي؛
   `GetFrontBufferData` يقرأ المخزن الخلفي، وهو ما يوفّر نسخة إطار كاملة على الهاتف.
3. **`Set_Renderer_Name`** مقابل `Backend_Name()`/`Backend_Details()`: الاسم عندنا يُشتق من الجهاز
   نفسه لا يُكتب.
4. **خطّاف مورد واحد** مقابل سجل مستمعين: باك-إند GLES هو المستهلك الثاني، فخطّاف واحد لا يكفي.
5. **`Build_Constants(vertex, pixel, staticLights)`** مقابل `buildVertex`/`buildPixel` + `Constants_Serial`.

---

## 3. الملفان الموجودان عند v5.1.0 فقط: نقل، لا نقص

| الملف عنده | السطور | أين هو عندنا |
|---|---:|---|
| `SdlHazardCloudSharedShader.h` | 8 | `Libraries/Include/Platform/HazardCloudSharedShader.h` (9 سطور) |
| `SdlHazardCloudSharedShader.cpp` | 264 | `GameEngineDevice/Source/W3DDevice/GameClient/HazardCloudSharedShader.cpp` |

السبب أن نسختنا تُشترك بين **باك-إندين**: `DX11HazardCloud.cpp` و`SdlHazardCloudShared.cpp` كلاهما
يضمّ نفس الرأس. عند v5.1.0 النص محبوس داخل `PosixDevice`، أي لا يصلح لباك-إند DX11. الملفان ليسا
مفقودين؛ مكانهما أفضل.

---

## 4. ما أُصلح في هذا الفرع

### 4.1 صيغة مرفق العمق كانت تُختار قبل أن تُسأل السواقة

`Sdl_Select_Depth_Format` كانت تفضّل D24 ثم D32، وتُسأل عن sampler نسخة العمق (`R32F` + `SAMPLER`) قبل
أن تُعرف إجابة السياسة. جهاز Mali ترفض سياسته sampler العمق (`ANDROID_GPU_SCENE_DEPTH`)، فكان الاختيار
يُفضّل مرفقًا أوسع من أجل sampler لا يُربط أبدًا، ويُدفع ثمنه في كل بكسل.

```c
// SdlGpuDepthFormat.h
inline SdlGpuDepthFormat Sdl_Select_Depth_Format(SupportsFormat supports, bool scene_depth_wanted = true)
{
        const bool scene_depth = scene_depth_wanted
                && supports(SDL_GPU_TEXTUREFORMAT_R32_FLOAT, …COLOR_TARGET | …SAMPLER);
```

```c
// SdlGpuFrame.cpp — الإجابة قبل الاختيار
const bool sceneDepthWanted =
        !frame->Android_Workaround_In_Force(Android_Gpu_Override_Name(ANDROID_GPU_SCENE_DEPTH));
const SdlGpuDepthFormat depth = Sdl_Select_Depth_Format(…, sceneDepthWanted);
frame->DepthSampleable = depth.Sampleable && sceneDepthWanted;
```

الدليل: `sdl_gpu_depth_format_selfcheck` صار يغطي **32 تركيبة قدرات × وضعين**، ويؤكد أن المرفوض لا
يُسأل عنه sampler إطلاقًا، وأن جهازًا لا يعرض إلا مرفقات قابلة للـsampling لا يبقى له مرفق. بقلب الشرط
في الرأس (تجاهل الإجابة) يفشل الاختبار بـ**78** فشلًا، فالسلوك مثبَّت.

### 4.2 ذاكرة البرامج المؤقتة على القرص (من r17)

هذا هو المكوّن الوحيد من طبقة r17 الأصلية الذي لم يكن عندنا. الأرقام قبل النقل، في الملفات التي تخصّه:

| الملف | عنده فقط | عندنا فقط (قبل النقل) |
|---|---:|---:|
| `sdl3shadercompile.cpp` | 189 سطرًا | 0 |
| `SdlProgramCache.cpp` | 126 | 1 |
| `SdlPipelineCache.cpp` | 123 | 0 |
| `SdlResourceMirror.cpp` | 138 | 5 |
| `SdlGpuFrameBatch.cpp` | 51 | 7 |

المنقول هو الأول، لأنه يغطي **كل** برنامج: `SDL3_Compile_HLSL_To_SPIRV` تُرجع SPIR-V من ملف إن وُجد
بدل أن تُشغّل glslang. التصميم كما في r17، مع ثلاثة تشديدات:

1. المفتاح هو **نص المصدر نفسه**، فيُقارن حرفيًا عند القراءة؛ تغيّر المولِّد = miss، لا برنامج آخر.
2. الملف يحمل **مجموعًا تحققيًا** و**سحر SPIR-V** (`0x07230203`)؛ ملف مقطوع أو تالف أو متصادم = miss.
3. الكتابة إلى اسم `mkstemp` ثم `rename`، فلا يكتب عمليتان ملفًا واحدًا بينهما.
4. بلا `ZH_SHADER_CACHE_DIR` كل شيء لا يفعل شيئًا — سلوك سطح المكتب قبل هذا التغيير بالضبط.

`Tests/test_sdl3_shader_cache.cpp` يشغّل الكود الحقيقي (الرأس `sdl3shadercompile.h`) بلا جهاز ولا
مُترجم: دورة كاملة، وبايت مقلوب، وملف مقطوع، وحمولة بلا سحر، ومصدر لا يطابق ملفه، وملف غائب — كلها miss
وتترك المخزن فارغًا. بحذف فحص المجموع التحقّقي يفشل الاختبار بفشلين.

الرابط في التطبيق: `NativeActivity.applyNativeStorageEnvironment()` يضبط `ZH_SHADER_CACHE_DIR` إلى
`shader-cache` تحت تخزين التطبيق (`GameBootstrap.shaderCachePath`)، ومجلد لا يمكن إنشاؤه يكلّف ترجمة فقط.

### 4.3 تسخين الـpipelines قبل أول إطار (آخر ما كان ينقص من r17)

ذاكرة البرامج (4.2) تُزيل ترجمة HLSL، لكن السواقة ما زالت تُترجم **كل pipeline** أول مرة يُرسم بها،
وذلك داخل إطار: هو التقطيع الذي يشعر به اللاعب عند أول ظهور لِوحدة أو تأثير. r17 يسجّل الـpipelines
التي بُنيت ويبنيها في التشغيل التالي قبل أول رسم. نُقل، **بمفتاح مختلف**، لأن وصفنا للـpipeline ليس ما
يُكتب على القراءة:

| | r17 | عندنا |
|---|---|---|
| مفتاح الـpipeline | وصف الـpipeline | `SdlPipelineKey` نفسه، ومؤشّرا الـshader مصفَّران |
| البرنامج | ملف لكل مفتاح برنامج | `prog-v1-<v|p>-<hash>.bin`: SPIR-V + جدول الفتحات، يُقرأ بلا glslang |
| الملف | سجلّات ملحقة في نهاية ملف واحد | `pipelines-v1.bin` يُكتب كاملًا ثم `rename` |
| التسخين المتكرّر | يبدأ من أول الملف كل مرة | المسخَّن يذهب إلى آخر الملف، فجهاز يتوقّف عند ميزانيته **يتقدّم** في التشغيل التالي |
| الحدّ | 256 pipeline / 1000 ms | 256 / 1500 ms، و`ZH_PIPELINE_WARMUP=0` يوقف التسخين كله |

المسار كاملًا: `SdlProgramCache::Make` يكتب ملف البرنامج عند كل ترجمة ناجحة ←
`SdlPipelineCache::Pipeline` يسجّل المفتاح ومفتاحَي برنامجيه عند كل بناء ← عند تدمير الجهاز يكتب
`Save_Cache` الملف مدموجًا بما كان فيه (فتشغيل لم يعرض تظليلًا لا يمحو ما تعلّمه تشغيل سابق) ← التشغيل
التالي: `PosixDevice9::BeginScene` ينادي `Warm_From_Cache` مرة واحدة، فيُعاد بناء البرامج من SPIR-V
ثم تُبنى الـpipelines قبل أول رسم.

**حدود الأمان:** الملف يحمل سحرًا ونسخة وحجم المفتاح ومجموعًا تحقّقيًا، فملف بناء آخر أو ملف مقطوع =
miss لا pipeline خاطئ. كل قراءة محدودة الحجم (8 MiB للملف، 1 MiB للبرنامج)، وكل كتابة عبر `mkstemp`
ثم `rename`. وكل سجلّ يُتحقّق منه عند الاستخدام: مفتاح برنامج لا يوجد له ملف يُعدّ غير قابل للحلّ
ويُتخطّى، لا يُبنى بـshader فارغ.

**الإثبات في السجلّ** — سطران لكل تشغيل، وهذا ما يُقرأ بـ`adb logcat`:

```
PosixDevice9: shader cache: /data/user/0/…/files/shader-cache; 42 pipelines warmed, 87 programs rebuilt from disk
PosixDevice9: shader cache: 3 programs compiled this launch (glslang 61.4 ms), 87 rebuilt from disk, 0 refusals; 96 pipeline records kept, 42 warmed
SdlPipelineCache: warm-up: 42 of 96 pipelines built in 118.0 ms (54 programs not resolvable, 0 refused)
SdlPipelineCache: 96 pipeline records written to …/shader-cache/pipelines-v1.bin (18744 bytes), 54 kept from earlier launches
```

التشغيل الأول يقول `warm-up: nothing to read at … yet` ثم يكتب الملف؛ والثاني يقول عدد ما بناه وزمَنه.
`0 pipelines warmed` مع `N programs not resolvable` يعني أن ملفات البرامج لا تُكتب (مجلد غير قابل
للكتابة)، و`off, ZH_SHADER_CACHE_DIR is not set` يعني أن الرابط في التطبيق لم يضبط المجلد.

`Tests/test_sdl_pipeline_cache_file.cpp` (`sdl_pipeline_cache_file_selfcheck`) يغطّي الصيغة بلا جهاز:
دورة كاملة للبرنامج وللـpipeline، ومفتاح آخر في ملف برنامج = miss، وبايت مقلوب/ملف مقطوع/سحر SPIR-V
خاطئ/طول مستحيل = miss، والدمج يحفظ ما لم يُبنَ هذه المرة، والدوران يُثبت أن الميزانية لا تُجمّد التقدّم.
بحذف المجموع التحقّقي يفشل بثلاثة إخفاقات، فالفحص مثبَّت لا زينة.

### 4.4 ما أُصلح بعد النقل: سجلّ مفتاحه كان يحمل المؤشّرات

السجلّ الذي يكتبه الإطلاق كان يُحفظ بمفتاحه كما هو في الذاكرة، وفيه مؤشّرا الـshader. والمؤشّر يتغيّر في
كل إطلاق، فالسجلّ القادم من الملف (وفيه صفر) لا يساوي سجلّ الإطلاق الجديد أبدًا: الدمج كان يُبقي الاثنين،
فيصير في الملف نسخة من كل pipeline في كل إطلاق، والتسخين يصرف ميزانيته على النسخ. الإصلاح:
`Sdl_Pipeline_Blob_Recorded` في `SdlPipelineCacheFile.h` هو الطريق الوحيد لبناء السجلّ، ويُصفّر المؤشّرين
(`Sdl_Pipeline_Blob_Normalise`)، ويستعمله `SdlPipelineCache::Pipeline()` والكتابة والقراءة معًا.

`TestARecordIsKeyedWithoutItsShaders` يقيس الحالتين: السجلّ المُطبّع يُعرَف فيصير سجلًا واحدًا بعد الدمج،
والسجلّ الذي يحتفظ بمؤشّريه يبقى نسختين (ضبط سلبي). بحذف التطبيع من `Sdl_Pipeline_Blob_Recorded` يفشل
الفحص بإخفاقين — مقيسًا، لا مفترضًا.

كذلك في هذه الجملة: `memset` على بنية البحث في `SdlProgramCache::Engine_Pixel_Program` صار عبر
`(void *)` مع `static_assert(std::is_trivially_copyable<…>)` (كان `-Wclass-memaccess`)، ومعاملات الدمج في
`SdlPipelineCache.cpp` صار كل طرف فيها مصبوبًا إلى نوعه (`-Wextra`)، ورؤوس الترخيص في الملفات الستة
الجديدة أُعيدت إلى بايتات `PORT_C`/`PORT_HASH` التي يطلبها `Tools/license-headers.py --check`
(الأداة كانت تضيف كتلة ثانية فوق كتلة بصيغة تختلف بمسافة بدل جدولة).

---

## 5. ما زال ناقصًا من r17، ولا يُنقل بلا جهاز

هذه مكوّنات قائمة عنده، ولم تُنقل لأنها إمّا تحتاج قياسًا على Mali أو تعتمد على بعضها:

| المكوّن | عنده | الحالة عندنا | ما يحتاجه قبل النقل |
|---|---:|---|---|
| `SdlPipelineCache::Warm_From_Cache` | 123 سطرًا | **نُقل** (4.3) | — |
| `SdlProgramCache` مفتاحي (ملف لكل مفتاح برنامج) | 126 | **نُقل** (4.3) | — |
| `SdlResourceMirror` الموسّع | 138 | 5 | يخصّ تعليق السطح عند الخروج من التطبيق؛ يحتاج جهازًا لإثباته |
| `SdlGpuFrameBatch` (‎`DONT_CARE` للعمق في آخر كاتب) | 51 | `STORE` دائمًا | قياس عرض النطاق على Mali |

الترتيب: ذاكرة المصدر (تمّت) ← تسخين الـpipelines (تمّ) ← `DONT_CARE` (يحتاج جهازًا لأنه قد يغيّر ما
يقرأه تمرير لاحق).

---

## 6. ما لم يُثبَت هنا

- **لا جهاز ولا حزمة Android SDK/NDK/Gradle في هذه البيئة**، فبناء APK لم يحدث. إثبات أن الترجمة لم تعد
  تحدث على الهاتف يحتاج تشغيلين على جهاز: الأول يكتب ملفات في `shader-cache`، والثاني يبدأ أسرع،
  و`adb logcat` يُظهر `NATIVE_ENV: ZH_SHADER_CACHE_DIR=…`.
- التحليل النحوي لكل ملف عُدِّل جرى بـtree-sitter: صفر أخطاء جديدة مقابل `HEAD`.
- اختبارات host التي شُغّلت: `sdl3_shader_cache_selfcheck`، `sdl_pipeline_cache_file_selfcheck` (جديد)،
  `sdl_gpu_depth_format_selfcheck` (موسّع)، `run_android_gpu_policy_test.sh` (27 فحصًا).
- أن الـpipelines تُبنى فعلًا **قبل** أول رسم لا يُثبته host: يحتاج جهازًا. السطر الذي يثبته هو
  `PosixDevice9: shader cache: … N pipelines warmed` في التشغيل الثاني.
