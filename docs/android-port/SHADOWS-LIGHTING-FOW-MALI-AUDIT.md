# تدقيق وإصلاح: الظلال، الإضاءة، ضباب الحرب، إضاءة التضاريس، ومدى الظل — على مساري Vulkan و GLES

- **التاريخ:** 2027-01-01
- **المستودع:** `redaf12-Decode/Generals-Reforged-Android`
- **النطاق:** `W3DVolumetricShadow`, `W3DProjectedShadow`, `HeightMap`, `SdlGpuFrame` (Vulkan/SDL_GPU),
  `PosixDevice9`, `gles_backend`, `W3DShaderManager` (Shroud)
- **الحالة:** أُصلحت ثلاثة عيوب مؤكَّدة، وأُضيفت سياسة سائق واحدة تمنع ثلاثة أعطال في سائق Mali،
  وأُضيف اختبار مضيف يراقبها. **لم يُشغَّل شيء على جهاز** — لا يوجد Android SDK/NDK في هذه البيئة.

> المعرّفات البرمجية بالإنجليزية كما هي في الكود، والشرح بالعربية. `path:line` تعني الملف والسطر في
> هذا المستودع.

---

## 0. الخلاصة التنفيذية

ثلاثة أشياء مختلفة كانت تُخلط في تقرير واحد عن «الظلال سوداء والإضاءة مقلوبة»:

1. **عطل سائق لا عطل كود.** سائق Mali يُعطِّل طابور الرسوم (`GROUP_ERROR_FATAL` / `DATA_INVALID_FAULT`،
   وميض الشاشة، وتوقّف 10–22 ms) عند **أخذ عيّنة من هدف عمق**، وعند **تصفية خطية على صورة عائمة 32 بت**.
   وهذا الطابور نفسه يخدم إطارًا كاملًا، فما يظهر «ظلًّا أسود» أو «تضاريس سوداء» هو في الحقيقة إطار
   سقط. الإصلاح ليس في الظل: الإصلاح أن لا يُطلب من السائق ما يُعطِّله.
2. **خطأ عدّ حقيقي في إضاءة التضاريس.** شريحة إعادة الإضاءة الموزّعة كانت تمرّر نهاية الصفوف إلى
   `updateBlock` وهي **حصرية**، فبقي الصف الأخير من كل شريحة على إضاءته القديمة: شريط أفقي بعرض صف
   يهبط مع الخريطة كلما تغيّرت الإضاءة.
3. **مساران بقدرات مختلفة، لا مسار واحد معطوب.** Vulkan/SDL_GPU يرسم خريطة ظل الشمس وإضاءة لكل بكسل
   وAO ورغوة ماء وجزيئات ناعمة؛ GLES لا يرسم شيئًا منها لأنه لا يملك لقطة عمق مشهد أصلًا. لذلك أي
   «اختلاف بين المسارين» في هذه المجالات ليس عيبًا يُصلح، بل فرق قدرة يجب أن يُوثَّق وأن يُحترم.

---

## 1. المنهج والقيود

- **لا جهاز، لا NDK، لا Gradle.** كل استنتاج عن السلوك على الهاتف مبني على قراءة الكود وثوابت
  المُنشئ (`spirv`/`glsl`)، وكل تحقق آلي تم على المضيف.
- **ما جرى تشغيله فعلًا:**
  - `Tests/run_android_gpu_policy_test.sh` (جديد): 27 فحصًا على سياسة السائق + حرّاس مصدر على مواقع
    الاستدعاء.
  - `Tests/run_gles_fow_test.sh`: 6 فحوصات + حرّاس مصدر لضباب الحرب — تمر كما هي.
  - تحليل نحوي كامل (tree-sitter-cpp) لكل ملف مُعدَّل: نفس أخطاء نسخة `HEAD` بالضبط ولا خطأ جديد
    (ماكروات `JNIEXPORT` ومصفوفات EA التي لا يفهمها المحلّل، وليست عيوبًا في الكود).
- **ما لا يمكن إثباته هنا:** أن العطل اختفى على Mali. الإثبات الوحيد المقبول هو سجل الجهاز نفسه
  (البند 8).

---

## 2. قدرات المسارين — الأساس الذي يُقاس عليه كل ما بعده

| القدرة | Vulkan / SDL_GPU | GLES (مكتبة `gles_backend`) | من يقرّر |
|---|---|---|---|
| خريطة ظل الشمس (عمق D32_FLOAT) | نعم | **لا** | `SdlGpuFrame::Sun_Shadow_Target` غير موجودة في GLES |
| إضاءة لكل بكسل على التضاريس | نعم (`setSunPerPixel`) | **لا** | `PosixPerPixelLightingAvailable()` |
| لقطة عمق المشهد (AO، غلاف جوي، رغوة، جزيئات ناعمة) | نعم | **لا** | `SdlGpuFrame::Supports_Scene_Depth()` |
| ظل ستنسل EA + بقع إسقاط | نعم | نعم | `W3DVolumetricShadow::renderStencilShadows` |
| ضباب الحرب (Shroud) | نعم | نعم | `W3DShaderManager` + `Renderer_Shroud_Depth_For` |
| إضاءة رأسية ثابتة الوظائف | نعم (`ffvertex`) | نعم (`Gles_Fixed_Function_Vertex_GLSL`) | مولّدان منفصلان لنفس الوصف |

النتيجة: **GLES ليس «Vulkan ناقصًا»؛ هو مسار مختلف بقدرات أقل، وكل ما في الجدول من صفوف «لا» مطلوب
أن يُسقَط بسلوك EA الأصلي لا أن يُقلَّد.** أي محاولة «إصلاح» ظل الشمس على GLES بلا خريطة عمق تعني
بناء خريطة عمق من الصفر — مشروع آخر، لا إصلاح.

---

## 3. الظلال

### 3.1 هدف عمق الشمس يُقرأ مرة أخرى — وهذا ما يُعطِّل سائق Mali

`SdlGpuFrame::Sun_Shadow_Target` (`SdlGpuFrameSunShadow.cpp:14`) ينشئ
`SDL_GPU_TEXTUREFORMAT_D32_FLOAT` بالاستخدام `DEPTH_STENCIL_TARGET | SAMPLER`: أي **هدف عمق يُقرأ
لاحقًا كصورة**. على Adreno وPowerVR هذا مسموح ومُسرَّع. على Mali CSF (‏Mali-G52/G57/G68/G78، وأجهزة
`2412DPC0AG` في تقاريرنا المرجعية) هو المسار الذي يُسقِط الطابور: وميض، سواد في التضاريس، ثم توقّف.

**الإصلاح:** `Sun_Shadow_Target` ترفض الإنشاء متى كانت سياسة السائق تقول إن العيب قائم
(`AndroidGpuPolicy.h`). الرفض ليس تعطيلًا للظل: كل مستهلك في الشجرة يعود إلى ظل EA الأصلي —
الستنسل والبقع — وهو ما يرسمه Windows حتى اليوم.

```cpp
// SdlGpuFrameSunShadow.cpp
if (Android_Workaround_In_Force(Android_Gpu_Override_Name(ANDROID_GPU_SUN_SHADOW_DEPTH))) {
        error = "a Mali driver faults on the sampled sun depth target";
        return false;
}
```

### 3.2 قراءة العمق (تشخيص) كانت تُصفّي عمقًا غير قابل للتصفية

`SdlGpuFrame::Read_Depth` (`SdlGpuFrameSunShadow.cpp:56`) يمرّر عمقًا إلى ممر يحوّله إلى R32 — أي
**يأخذ عيّنة من العمق**. على جهاز لا يدعم `DepthSampleable` كان هذا يُنشئ ممرًا لا يمكن أن يعمل.
صار يرفض مبكرًا، وكذلك `Create_Scene_Depth_Pipeline`.

### 3.3 مدى الظل (‏«مدي ازالة الفوج»)

خريطة ظل الشمس ليست مربوطة بالكاميرا ولا بمسافة: `wholeMapSunBox`
(`W3DVolumetricShadow.cpp:141`) يأخذ امتداد التضاريس **المرسوم** كاملًا (بما فيه حلقة الحدود)، ويضيف
`SHADOW_MAP_WHOLE_MAP_HEADROOM` (600) و`SHADOW_MAP_WHOLE_MAP_DEPTH_MARGIN` (200)، ويقرّب نصف العرض إلى
مضاعفات `SHADOW_MAP_HALF_WIDTH_STEP` (64). لذلك:

- **لا مسافة تلاشٍ للظل**، ولا «ظل يختفي عند حد معيّن» — الظل يغطي ما يُرسم من أرض.
- ما يحدّ الجودة هو **كثافة التكسيل**: `SHADOW_MAP_TEXELS = 2048` على صندوق يبلغ نصف عرضه 900 حتى
  3264 وحدة، أي 0.44–1.6 وحدة/تكسيل. الرفع إلى `SHADOW_MAP_WHOLE_MAP_TEXELS = 8192` للخريطة كاملة
  مخصّص للحالة الأخرى.
- نصف القطر شبه الظل `SHADOW_MAP_PENUMBRA_PER_UNIT = 0.01` (بالوحدات)، وقوة الظل 0.45 أو 0.52 في
  «Reforged»، وملء السماء `SHADOW_MAP_SKY_FILL = 0.12`، وإزاحة العمق `SHADOW_MAP_DEPTH_BIAS = 0.0015`.

**لا تغيير هنا.** الأرقام متسقة، والظل «القصير المدى» على الهاتف سببه في الغالب رفض خريطة الظل
(البند 3.1) لا مسافة قصيرة.

---

## 4. الإضاءة

### 4.1 شريحة إعادة الإضاءة الموزّعة — خطأ صف واحد (مُصلَح)

`HeightMap.cpp`، داخل `staticLightingChanged` الموزّع:

```cpp
const Int y1 = min(y0 + rows - 1, m_y - 1);        // آخر صف تُحصيه الشريحة (شامل)
updateBlock(0, y0, m_x-1, y1, m_map, pLightsIterator);
```

`updateBlock(x0, y0, x1, y1, …)` يتعامل مع `x1`/`y1` كـ **حدّ أعلى حصري** (حلقتاه `for (y = y0; y < y1; …)`)،
بينما `y1` هنا محسوب كـ **آخر صف شامل**. فالصف `y1` لم يكن يُعاد بناؤه أبدًا في الشريحة، ثم يُحسب
«تم» في `m_spreadRowsLeft -= y1 - y0 + 1`. النتيجة المرئية: شريط أفقي بارتفاع صف واحد يحتفظ بالإضاءة
القديمة، ويهبط مع الخريطة شريحة بعد شريحة كلما تغيّرت الإضاءة (وقت النهار، ضوء متحرك، بناء أُضيف).

الإصلاح يمرّر الحدّ الحصري كما يتوقّعه `updateBlock`، بنفس صيغة المنبع:

```cpp
updateBlock(0, y0, m_x-1, min(y1 + 1, m_y - 1), m_map, pLightsIterator);
```

`min(…, m_y - 1)` تُبقي سلوك الصف الأخير مطابقًا لإعادة البناء الكاملة
(`updateBlock(0, 0, m_x-1, m_y-1, …)`)، أي أن صف الحدود الأخير لا يُرسم أصلًا.

### 4.2 إضاءة التضاريس لكل بكسل — أين تُقرأ وأين تُسقَط

- `HeightMap::setSunPerPixel(sunPerPixelWanted())` تُنادى في **إعادة البناء الكاملة فقط**
  (`HeightMap.cpp:2157`). هذا صحيح: تغيير أسلوب الإضاءة يحتاج بناء المخازن من جديد، وليس شريحة.
- `sunPerPixelWanted()` يعتمد على `PosixPerPixelLightingAvailable()`، وهي `false` على GLES لأن
  `Get_Gpu()` معدوم هناك. فإضاءة التضاريس على GLES رأسية بالكامل، وهذا سلوك EA الأصلي لا نقص.

### 4.3 الإضاءة الرأسية: مولّدان لنفس الوصف

`ffvertex.cpp` (Vulkan) و`GlesProgramText.cpp` (GLES) يبنيان برنامجًا من نفس
`VertexPipelineDescription`. الفروق المقصودة والموثّقة:

| الحالة | `ffvertex` (Vulkan) | GLES | ملاحظة |
|---|---|---|---|
| تلاشي المصدر النقطي عند 0 | `1/max(d, 1e-4)` | `1/max(d, 1e-6)` | فرق 100× في حالة حدّية لا تنتجها اللعبة |
| مدى الضوء صفر | `step(distance, range)` = لا ضوء | `range > 0 && …` = ضوء كامل | لا تُنشئ اللعبة ضوءًا بمدى صفر |

لا تغيير: أي تغيير هنا يغيّر شكل الإضاءة على كل جهاز، والفروق لا تظهر في مخرجات المحرك.

---

## 5. ضباب الحرب (FOW)

- قاعدة العمق تُختار من **هوية الباك-إند** لا من اسم الواجهة: `Renderer_Shroud_Depth_For()` في
  `RendererBackend.h` تعيد `RENDERER_SHROUD_DEPTH_EQUAL` أو `…_LESSEQUAL`، و`shroudDepthCompare()`
  في `W3DShaderManager.cpp` تطبّقها عند الرسم.
- إحداثيات Shroud تُولَّد في **فضاء الكاميرا** مع `w = 1` (`GlesTexCoord.h`)، وهو الشرط الوحيد الذي
  يجعل مصفوفة Shroud تنقل الإزاحة إلى أخذ العيّنة.
- `Tests/run_gles_fow_test.sh` يثبّت الثلاثة (الهوية، القاعدة، `w = 1`) — ويُشغَّل هنا ويمر.

**لا عيب في هذا المسار.** لا تغيير.

---

## 6. لقطة عمق المشهد: ما يسقط معها على Mali، وكيف

`SdlGpuFrame::Create` يقرأ اسم الجهاز من `SDL_GetGPUDeviceProperties` ويسأل السياسة. متى كانت
السياسة تقول إن العيب قائم، تُطفأ `DepthSampleable` — وهي بوابة واحدة يقرأها كل مستهلك:

| المستهلك | الأثر | الملف |
|---|---|---|
| AO | يُلغى | لا لقطة عمق (`SdlSceneCapture.cpp:35`)، فيفشل شرط `inputs.SampledDepth` (`SdlPostOcclusion.cpp:94`) |
| الغلاف الجوي | يُلغى | `PosixDevice9Post.cpp:674` |
| رغوة الماء | تُلغى | `PosixDevice9Post.cpp:668` |
| الجزيئات الناعمة (hazard cloud) | تُلغى | `SdlHazardCloud.cpp:720` |
| لقطة المشهد نفسها | لا تُؤخذ | `SdlSceneCapture.cpp:35` |
| تراكب المدى | يُلغى | `SdlReachOverlayAdapter.cpp:17` |

هذا هو التصرّف الصحيح: **ميزة أقل، لا طابور مُعطَّل.**

---

## 7. تصفية الصور العائمة 32 بت

ثلاث صور عائمة تُصفّى خطيًّا فتُعطِّل سائق Mali: خرائط FFT للماء (RGBA32F)، خريطة دخان الشمس
(RGBA32F)، وأرض الجزيئات (R32_FLOAT). السياسة تجعل المصفّي `NEAREST` على الجهاز المعطوب فقط:

- `SdlGpuFrame.cpp` — `Ocean->Linear` ومصفّي الماء النظيف.
- `SdlGpuFrameSmoke.cpp` — دخان الشمس.
- `SdlGpuParticles.cpp` — الجزيئات (المصفّي واحد للصورتين، فيتبع السياسة).

المقابل مرئي: ماء أقل نعومة على Mali، ولا شيء على Adreno/PowerVR/سطح المكتب.

المرجع يحلّ المسألة نفسها بقسوة أكبر: عطّل مسار FFT للماء كاملًا (ستّ مراحل `RGBA32F` MRT) وعطّل
مسار الجزيئات الحاسوبي (`SdlGpuParticles` native compute) على أندرويد كله. نحن نُبقي الميزتين ونُبدّل
المصفّي فقط، لأن العيب في التصفية لا في الصورة.

### 7.1 ما يبقى خارج البوابة

فُحص كل `SDL_GPU_FILTER_LINEAR` في `PosixDevice/Render/`: الباقي يأخذ عيّنة من أهداف لون 8 بت
(`SdlPostProcess.cpp:103`، `SdlPostDistortion.cpp:130`، ونسخ `SDL_BlitGPUTexture`)، أو يخصّ صورًا
مشهدية محكومة بـ`Supports_Scene_Depth()` أصلًا (`SdlPostOcclusion.cpp:120`،
`SdlPostAtmosphere.cpp:88`، `SdlHazardCloud.cpp:226`). لا مسار عائم غير مُغطّى.

### 7.2 أثر جانبي يجب أن يُعرف

`W3DSnow.cpp:226` يجعل الطقس (`m_weatherOn`) مشروطًا بـ`EnvironmentAvailable()`، وهو
`Supports_Scene_Depth()` نفسه. أي أن **الثلج والضباب الجوي يسقطان على Mali** مع بقية ما يعتمد على
لقطة العمق. هذا هو سلوك المرجع أيضًا (r5)، وليس عيبًا جديدًا.

---

## 8. المفاتيح وسجلّ التحقق

| المتغيّر | الأثر |
|---|---|
| `ZH_SUN_SHADOW_DEPTH=1` | يعيد خريطة ظل الشمس على Mali (لاختبار العطل أو لجهاز لا يتأثر) |
| `ZH_SCENE_DEPTH=1` | يعيد لقطة عمق المشهد (AO، غلاف جوي، رغوة، جزيئات ناعمة) |
| `ZH_FLOAT_FILTER=1` | يعيد التصفية الخطية على الصور العائمة |

ما يجب أن يظهر في سجل الجهاز (`adb logcat`، الوسم `ZHF`/`STARTUP`):

```
SdlGpuFrame: device "Mali-G68"; Mali workarounds on
SdlGpuFrame: depth/stencil format N (not sampleable)
```

والعكس على Adreno: `Mali workarounds off` ثم `sampleable`. إن ظهر `on` على جهاز غير Mali فالمفتاح
`ZH_…=1` يعيد الميزة فورًا — وهذا سبب وجوده.

---

## 9. الملفات المتغيرة

| الملف | التغيير |
|---|---|
| `Libraries/Include/Platform/AndroidGpuPolicy.h` | **جديد**: سياسة السائق (اسم، مفتاح، قرار) |
| `Render/SdlGpuFrame.cpp` | قراءة اسم الجهاز؛ بوابة `DepthSampleable`؛ حارس الممر؛ مصفّيان |
| `Render/SdlGpuFrame.h` | `MaliDriver` و`Android_Workaround_In_Force` |
| `Render/SdlGpuFrameSunShadow.cpp` | رفض هدف عمق الشمس؛ حارس `Read_Depth` |
| `Render/SdlGpuFrameSmoke.cpp` | مصفّي دخان الشمس |
| `Render/SdlGpuParticles.cpp` | مصفّي الجزيئات |
| `W3DDevice/GameClient/HeightMap.cpp` | حدّ الصف الحصري في إعادة الإضاءة الموزّعة |
| `Tests/test_android_gpu_policy.cpp` | **جديد**: 27 فحصًا |
| `Tests/run_android_gpu_policy_test.sh` | **جديد**: الاختبار + حرّاس المصدر |
| `CMakeLists.txt` | `android_gpu_policy_selfcheck` في ctest (ليس على Android) |
| `BuildFingerprint.manifest` | أُعيد توليده (5851 ملفًا) |

---

## 10. ما يقوله المرجع نفسه

المستودع المرجعي `shietgrupe-cpu13/CnCGeneralsZH-Reforged` مرّ بالعطل نفسه، وسجل إصداراته يسمّي
المواضع بالاسم. هذه اقتباسات من صفحات الإصدارات (بلا تعديل):

| الإصدار | الاقتباس | ما يقابله هنا |
|---|---|---|
| `r4` | «`SdlPostOcclusion.cpp`, `SdlPostAtmosphere.cpp`, `SdlPostDistortion.cpp` previously bound `SDL_GPU_FILTER_LINEAR` samplers to `R32_FLOAT` / `R32G32_FLOAT` depth and AO buffers, triggering hundreds of Mali `GROUP_ERROR_FATAL`» | البند 7 |
| `r5` | «Disabled combined depth-stencil sampling (`DepthSampleable = false`) on Android so Reforged Graphics passes no longer trip Mali CSF `DATA_INVALID_FAULT` errors or 20–40 ms queue stalls» | البند 6 |
| `r7` | «Disabled `SunShadow` `D32_FLOAT` sampling (eliminates 10–22 ms shadow stalls)» | البند 3.1 |
| `r7` | «Fixed horizontal straight-line seam bug in terrain spread update (off-by-one exclusive `y1` row)» | البند 4.1 |
| `r8` | «Disabled `SdlGpuParticles` native compute/storage path on Android» | البند 7 |
| `r17` | «Mali CSF faults: 0 → 0 (Clean)» | الهدف |

الفارق في المنهج: المرجع يقطع الميزة على **كل** أندرويد (وهذا سبب اختفاء ظل الشمس عنده على كل
الهواتف)، ونحن نقطعها على **سائق Mali وحده** ونترك Adreno وPowerVR كما هي، مع مفتاح يعيد الميزة.
وهذا الفارق مقصود: الظل الحقيقي على Adreno يعمل، وقطعه هناك خسارة بلا مقابل.

## 11. المراجع

- `shietgrupe-cpu13/CnCGeneralsZH-Reforged` — `v6.0.1-mobileclassic-r4/r5/r7/r8/r17` (سجل الأعطال
  والإصلاحات المرجعية، البند 10).
- `olcayseygan/CnCGeneralsZH-Reforged` — شجرة المنبع التي تفرّع منها هذا المستودع.
- `docs/android-port/MALI-PERFORMANCE-REFERENCE-REPORT.md` — قياسات Mali CSF المرجعية.
- `docs/android-port/GLES-RENDERING-AUDIT.md`، `docs/android-port/GLES-BLACK-BUILDING-DAMAGE-INVESTIGATION.md`.
