# Code protection and anti-reverse-engineering

What the release build hides, what it does not, and how both are checked.  Written after the
change in this branch (`security/r8-proguard-native-hardening`); every number below was measured
from bytes this branch produces, and the commands that produced them are in
[Reproducing the measurements](#reproducing-the-measurements).

The goal is cost, not prevention: reading this launcher is harder and slower than it was, and it
is still possible.  Section [What is still readable](#what-is-still-readable) says exactly what.

## 1. The state before this change

| Area | Before | Consequence |
| --- | --- | --- |
| R8 | `isMinifyEnabled = false`, `isShrinkResources = false` | Every class, method and field name of the launcher shipped as written.  A `jadx` dump read like the source tree: `SetupActivity`, `OnlineController`, `AppStorage`, `GameFolderValidator`, the OAuth request builders, the update client. |
| Keep rules | No `proguard-rules.pro` existed | Nothing to review, because nothing was minified. |
| Native export surface | `-fvisibility=hidden` and `-Wl,--exclude-libs,ALL` in Release, `-Wl,--strip-all` at link | Most C++ symbols were already hidden and `.symtab` was already gone from the packaged library.  Nothing *declared* which symbols may be exported, and nothing checked: a dependency built without hidden visibility, or one symbol marked `visibility("default")`, would have appeared in `.dynsym` unnoticed. |
| `libgpuinfo.so` | Built without `-fvisibility` or a version script; all helpers are `static` | Only its JNI entry point was exported, by accident of the code rather than by rule. |
| RELRO | NDK default (partial RELRO, lazy binding) | A rewritten GOT entry was a viable call primitive for a memory-corruption bug. |
| Verification | None | No step looked at the shipped APK and asked what it gives away. |
| Mapping / symbols | Nothing archived | With minification off there was no mapping; the native library shipped stripped, so no symbols existed anywhere. |

## 2. What changed

| File | Change |
| --- | --- |
| `android/app/build.gradle.kts` | Release: `isMinifyEnabled = true`, `isShrinkResources = true`, `proguard-android-optimize.txt` + `proguard-rules.pro`.  Debug untouched (`isMinifyEnabled = false`). |
| `android/gradle.properties` | `android.enableR8.fullMode=true`, stated rather than assumed. |
| `android/app/proguard-rules.pro` | New.  Every rule names one class or member and the code that resolves it by name.  No package-wide keep. |
| `GeneralsMD/Code/Tools/android-jni-exports.map` | New.  Linker version script: `Java_*`, `JNI_OnLoad`, `JNI_OnUnload`, `SDL_main` are the only exports. |
| `GeneralsMD/Code/CMakeLists.txt` | Applies the version script to `generals` (cache variable `ZH_ANDROID_EXPORT_MAP`, empty disables it) with `--undefined-version` (the map names `JNI_OnLoad`/`JNI_OnUnload` whether or not a given link has them, and lld rejects undefined names) and adds `-z relro -z now`. |
| `GeneralsMD/Code/Tools/android-packages.sh` | Builds `libgpuinfo.so` with the same script and hardening; refuses a staged library that still carries `.symtab` or `.debug_*`; after signing, runs the protection verifier on the APK and copies the mapping beside it. |
| `GeneralsMD/Code/Tools/verify-android-libs.sh` | Fails if any library exports a C++ symbol, or a symbol outside the map; requires the fork's JNI surface hook only of the Vulkan engine (a GLES engine has none by design); reports RELRO/BIND_NOW/stack-guard/fortify/build-id per library. |
| `GeneralsMD/Code/Tools/verify-android-protection.py` | New.  Reads the APK's own DEX and ELF: mapping vs. DEX agreement, renamed-vs-kept classes, kept JNI member names, stripped sections, export surface. |
| `.github/workflows/build-android.yml` | Uploads `artifacts/protection/` (mapping, configuration, seeds, usage, report) as a run artifact, 90 days. |

Nothing in the engine, the renderer, the assets, the manifest's behaviour, `minSdk`/`targetSdk`, the
ABI filter or the signing configuration changed.

## 3. The keep rules, and why each one exists

Full text and reasoning: `android/app/proguard-rules.pro`.  Summary:

| Rule | Protects | Who resolves the name |
| --- | --- | --- |
| `GeneralsSdlActivity`: class name, `<init>`, `native <methods>`, `getAppStoragePath`, `getUserDataPath`, `getLaunchElapsedNanos`, `reportRunStage`, `reportStartupFailure` | JNI | `Java_com_ports_zerohourreforged_GeneralsSdlActivity_*` in `SdlGpuFrame.cpp`; `GetMethodID` in `Main/AndroidMain.cpp` |
| `NativeActivity`: class name, `setMatchKeepAlive`, the two `report*` overrides | JNI + manifest | `GetMethodID("setMatchKeepAlive")` in `SdlGameEngine.cpp`; manifest `:game` component; `am start -n .../.NativeActivity` for the harness |
| `NativeVulkanProbe`: class name, `native <methods>` | JNI | `Java_com_ports_zerohourreforged_NativeVulkanProbe_nativeEnumerate` in `gpu_info_jni.c` |
| `-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }` | JNI, generally | the VM builds the symbol from the declared names |
| The twelve manifest components (one line each, `<init>` only) | Components | `AndroidManifest.xml` |
| `-keep class org.libsdl.app.** { *; }` | SDL3 glue | SDL's C side: `FindClass("org/libsdl/app/SDLActivity")`, `GetMethodID`/`GetStaticMethodID` on methods such as `getContext`, `RegisterNatives` for the `native*`/`onNative*` set |
| `-dontwarn com.getkeepsafe.relinker.**` | build | `SDL.loadLibrary()` tries ReLinker, falls back to `System.loadLibrary()`; the dependency is deliberately absent |

What is deliberately absent: no blanket keep, no `-assumenosideeffects` on `android.util.Log`
(the log is a feature), no `-repackageclasses`, no `-renamesourcefileattribute` (keeps release stack
traces readable in the logs a player sends).  The last two are the cheapest next step if the
package structure or source file names are judged worth hiding.

`org.libsdl.app.**` is kept whole and that is the one broad rule.  It is stock upstream code, it
protects no project secret, and its internal name set is defined by the SDL version the build links
rather than by anything in this repository.

## 4. What is actually obfuscated

Measured by running R8 8.5.35 (the version AGP 8.5.0 resolves) over the launcher's Java half -
143 class files, including every class named above - with `proguard-common.txt` +
`proguard-optimizations.txt` from the AGP jar and this repository's `proguard-rules.pro`:

```
classes_total: 87          (com.ports.zerohourreforged.*)
classes_renamed: 75        (86.2%)
kept:            12        (the JNI/manifest names in section 3)
```

Two of the twelve kept classes - `CompatibilityActivity` and `LogViewerActivity` - are represented
here by minimal stand-ins, because the real ones need the Compose compiler, which this environment
does not have; the harness keeps their names for the same reason the manifest does.  The packaged
APK check in CI runs on the real classes.

Examples from the mapping (`mapping.txt`):

```
com.ports.zerohourreforged.AppStorage           -> com.ports.zerohourreforged.a
com.ports.zerohourreforged.AudioFocusController -> com.ports.zerohourreforged.c
com.ports.zerohourreforged.GameRunJournal       -> com.ports.zerohourreforged.q
com.ports.zerohourreforged.NativeActivity       -> com.ports.zerohourreforged.NativeActivity   (kept)
```

Members are renamed too: `GeneralsSdlActivity.callNativeSurfaceGoing()` became `b()`, fields became
`a`, `b`, `c`.  What survives inside those renamed classes: string constants (see section 6), and
the method names listed in section 3.

The DEX carries the proof: no renamed class's descriptor appears anywhere in it, and every kept
descriptor does.  `verify-android-protection.py` re-checks this on the real APK at package time, so
a future keep rule that quietly keeps the whole launcher fails the build instead of shipping.

Kotlin and Compose code is not in the local measurement (the Compose compiler and its artifacts are
not in this environment) but is subject to the same rules; the packaged-APK check in CI covers it.

## 5. Native ELF

`android-jni-exports.map` is applied to `libgenerals.so` (CMake) and to `libgpuinfo.so`
(`android-packages.sh`).  Measured with a stand-in library and the host linker, because the NDK is
not available here:

| Build | Exported symbols |
| --- | --- |
| Without the map | `Java_..._nativeSurfaceGoing`, `SDL_main`, `_ZN2zh6helperEi`, `_ZNK2zh6Engine5frameEv`, ... |
| With the map | `Java_..._nativeSurfaceGoing`, `SDL_main` |

The same was confirmed through CMake rather than a hand-written link line: configuring and building
a target with the exact `target_link_options` this branch adds produces the two-symbol surface, and
touching the map relinks the library (`LINK_DEPENDS`), so an edit cannot be silently ignored.

On the real engine the visible effect is smaller than the table suggests, because Release already
builds with `-fvisibility=hidden`, `-Wl,--exclude-libs,ALL` and `-Wl,--strip-all`: most of those
symbols were already local.  What the map adds is the guarantee - the export surface is now a file
that can be read and diffed, and `verify-android-libs.sh` fails the package if anything outside it
appears, whatever the flags do next year.

Also added: `-Wl,-z,relro -Wl,-z,now` (full RELRO, all PLT entries bound at load) on both
libraries, and `-fvisibility=hidden` on the GPU probe.

Debug symbols: the build tree keeps them (a 322 MB `libgenerals.so` with debug info becomes 40 MB
without), the staged copies are stripped, and `android-packages.sh` now *asserts* that no staged
library carries `.symtab` or `.debug_*` instead of trusting the strip command.  The unstripped
library remains a workflow artifact for crash analysis.

## 6. Advanced techniques evaluated

### String protection

Not adopted.  The launcher's sensitive strings are not secrets in the cryptographic sense - API
endpoints, client ids, log formats - and an encrypted string table needs its key in the same APK,
so it raises the cost of a first pass rather than the cost of a determined one.  The performance
question is real: a decompression or XOR per string on the Compose start-up path, in a game that
already has a long init.  What this branch does instead: R8 removes the strings nothing references
and renames the identifiers around the rest.

### Control-flow obfuscation

Not adopted.  The stable option is commercial (section 10); the free options are compiler forks
(section "LLVM obfuscation") or an R8 plugin, neither of which can be exercised in this environment.
Shipping an unexercised control-flow transform into a game engine that must not change behaviour is
the wrong trade.

### Runtime integrity and tamper detection

Designed, not implemented.  The reasoning, in order of importance:

1. Every check that can terminate the game can also terminate it on a legitimate device.  This
   project supports Android 10+ on unknown hardware; a false positive is a broken release.
2. The useful place to make an integrity decision is the server, not the client.  A client-side
   check is a branch an attacker removes; a server-side one costs them an account.
3. `api.generals.online` is not ours to change, and its in-game contract is not public, so a
   "verify this build" call has nowhere to go today.

If it is added later, the shape that fits this codebase: a `BuildIntegrity` class that compares the
APK's signing certificate digest (via `PackageManager.getPackageInfo(..., GET_SIGNING_CERTIFICATES)`)
and the packaged `libgenerals.so` SHA-256 (already computed and recorded in
`assets/renderer-identity.txt`) against values compiled in at build time, then *reports* - log line,
`reportRunStage`, a field in the session request - and never blocks.  Signature checking is the
cheap half and is reliable: a re-signed APK cannot update over the real one and cannot join a
session that pins the certificate.  Library-hash checking is only meaningful against a re-packaged
APK; it says nothing about a hooked process.

Root/emulator detection: deliberately not used to block anything.  The emulator check that exists
(`CompatibilityActivity`) is advisory.

### Play Integrity

Evaluated, not adopted.  It is the right mechanism for "is this install genuine" *if* the app ships
through Google Play, because the verdict is signed by Google and checked on a server.  This project
distributes an APK outside Play as well, so it cannot be a condition for playing: the offline game
must start with no Play services, no network and no attestation.  If it is adopted, the verdict
belongs in the online session request only, and its absence must mean "unknown", not "denied".

### LLVM / OLLVM

Evaluated, not adopted.  The forks that are widely used (obfuscator-llvm, Hikari, Obfuscator-LLVM
ports) lag the upstream LLVM the NDK ships; the NDK's clang is a patched LLVM, so a fork means
either building a custom toolchain per NDK release or accepting an older compiler for the whole
engine.  Both are a maintenance tax on every NDK bump, and the failure modes (miscompiled
floating-point, broken exception unwinding, ABI surprises) land in a renderer that must not change
behaviour.  If it is ever tried, it belongs behind an opt-in CMake option, on a branch, with the
full GLES/Vulkan suites and an AArch64 device run before it is allowed near a release.

### DexGuard

See section 10.

## 7. JNI

The names the native side resolves are now part of the keep rules, and the packaged APK is checked
for them:

- `Java_com_ports_zerohourreforged_GeneralsSdlActivity_nativeSurfaceGoing` / `_nativeSurfaceBack`
  - exported by `libgenerals.so` (checked in the ELF) and declared with those names in the DEX
  (checked in the class).
- `Java_com_ports_zerohourreforged_NativeVulkanProbe_nativeEnumerate` - same, `libgpuinfo.so`.
- `SDL_main` - still exported; `SDLActivity` `dlsym()`s it to start the game.
- `getAppStoragePath`, `getUserDataPath`, `getLaunchElapsedNanos`, `reportRunStage`,
  `reportStartupFailure` on `GeneralsSdlActivity`, and `setMatchKeepAlive` on `NativeActivity` -
  present with unchanged names in the DEX method table, which is what `GetMethodID` searches.

What was *not* done here: run the game.  This environment has no Android SDK, NDK, device or
emulator, so "JNI works" is established by (a) the symbol/name contract above, checked against the
shipped bytes, and (b) the fact that none of these names changed.  The device checklist below is
the part that still has to run on hardware.

## 8. Size and performance

| Measurement | Before | After | Where |
| --- | --- | --- | --- |
| DEX, launcher Java half | 389,300 bytes (D8 only) | 207,920 bytes (R8, -46.6%) | measured here |
| Classes in the mapping | 87 | 87 (75 renamed, 12 kept) | measured here |
| `libgenerals.so` `.dynsym` names | all default-visible C++ symbols of the engine and its static dependencies | `Java_*`, `SDL_main` | measured on a stand-in; the real library already hid most of them |
| APK size | - | - | not measurable here (no NDK); expected: a few hundred KB smaller from DEX shrinking and resource shrinking, plus a few KB from `.dynsym`/`.dynstr` |
| Start-up time, memory | - | - | not measurable here; expected: no measurable change.  R8 optimises the same code, `-z now` moves relocation earlier by a few milliseconds in a start-up that already takes seconds |

Two honest notes.  First, resource shrinking (`isShrinkResources`) removes resources that no kept
code references; it does not touch `assets/`, which is where the game's data lives, and the
packaging step already fails if a game file goes missing.  Second, `-z now` is the only change here
with a plausible (tiny) runtime cost, and it buys a GOT that cannot be rewritten.

## 9. What is still readable

- **String constants.** Endpoints, client ids, log messages, INI keys, asset names.  `strings` on
  the DEX still shows them; R8 renames identifiers, not literals.
- **The package structure.** `com.ports.zerohourreforged.*` classes are renamed but stay in their
  package, so the shape of the launcher (online, update, ui, graphics) is still visible.
- **Native code.** Stripped, with a two-symbol export surface - but the machine code is there, and
  a disassembler reads it.  Hiding names raises the cost of orientation, not of analysis.
- **Game data.** Maps, INI, audio and textures are unchanged and extractable, by design: they are
  the game, and the memory cost of decrypting them at load is not worth a few hours of an
  attacker's time.
- **The class that the engine calls into.** `GeneralsSdlActivity` and `NativeActivity` are visible
  by necessity; their *methods* other than the JNI surface are renamed.
- **Behaviour.** Anyone who runs the app can observe it.  Nothing here is a secret in that sense.

## 10. Commercial options worth evaluating later

**DexGuard (Guardsquare)** is the only mature product in this space and it covers what this branch
does not: string encryption with per-build keys, control-flow obfuscation, asset encryption with a
custom class loader, RASP (debugger/hook/root detection), and certificate pinning helpers.  What it
costs: a per-year licence per developer, a Gradle plugin that must track AGP (a mismatch breaks the
build, not just the protection), a build that is slower and harder to debug, and a support
relationship.  Integration would be small - it replaces `proguardFiles` and adds its own
configuration - but it is a paid dependency, so it is a decision, not a change.  A trial build is
the right first step: obfuscate this APK with DexGuard, run the JNI contract checks in
`verify-android-protection.py` against the result, and confirm the game starts on a device before
considering a licence.  Do not adopt it without that run: string encryption and RASP are exactly the
features most likely to break a native-heavy app.

**Play Integrity** (free) is the other candidate, and only for online play; see section 6.

## 11. What CI enforces now

Per packaging run, on the APK that is about to be archived:

1. `verify-android-libs.sh` on the staged `jniLibs` - architecture, undefined symbols, `DT_NEEDED`,
   no C++ exports, nothing outside the map, hardening report.
2. `android-packages.sh` - no `.symtab`/`.debug_*` in any staged library.
3. After signing: `verify-android-protection.py` - mapping agrees with the DEX (75+ classes renamed,
   the ten kept names intact, the JNI members present), libraries stripped and limited to the JNI
   surface.
4. The mapping, `configuration.txt`, `seeds.txt`, `usage.txt` and the JSON report are uploaded as a
   run artifact (90 days), never committed and never inside the APK.

For a debug build, step 3 runs in the opposite direction: the original names must still be there, so
a development build stays readable.

## 12. Device checklist (still to run on hardware)

Install the release APK over the previous release (same key), then:

1. Cold start into `SetupActivity`; navigate every screen; the launcher's own log has no
   `NoSuchMethodError` / `UnsatisfiedLinkError`.
2. Start a match (the engine loads `libgenerals.so`, `SDL_main` runs), play, return to the menu.
3. Rotate, background/foreground, take a call - `nativeSurfaceGoing`/`nativeSurfaceBack`.
4. Save settings, kill, restart, confirm they persisted (`OptionsIni`, `AppStorage`).
5. Online sign-in round trip (the browser returns to `OnlineSignInActivity`).
6. Touch controls, toolbox overlay, hotkey overlay (`ToolboxOverlayView`, `HotkeyOverlayView`).
7. Android 10 device: same list.
8. `adb logcat -s GeneralsAndroid` - the stage lines must look like the debug build's.

If any of these fails, the first thing to check is `mapping.txt` for the class in the stack trace,
and the second is `android-jni-exports.map` for a symbol the native side resolves by name.

## Reproducing the measurements

Without the Android SDK, with a plain JDK, the R8 jar from Google's Maven and `android.jar` from the
platform package:

```bash
# 1. compile the launcher's Java half (three Compose-host activities need the Kotlin half; the
#    rest compiles against android.jar and the androidx jars the app declares)
javac -source 17 -target 17 -cp android.jar:libs/* -d classes @sources.txt

# 2. run R8 with the repository's real rules
java -cp r8.jar com.android.tools.r8.R8 --release --min-api 29 \
  --output r8out --lib android.jar --lib libs/* \
  --pg-conf proguard-common.txt --pg-conf proguard-optimizations.txt \
  --pg-conf android/app/proguard-rules.pro classes.jar

# 3. check the result the way CI does
GeneralsMD/Code/Tools/verify-android-protection.py \
  --apk fake.apk --mapping r8out/mapping.txt
```

`proguard-common.txt` and `proguard-optimizations.txt` are inside the AGP jar
(`com/android/build/gradle/`), which is what `getDefaultProguardFile("proguard-android-optimize.txt")`
resolves to for AGP 8.5.0.  For the native side, a `cmake` project that mirrors the Android block of
`GeneralsMD/Code/CMakeLists.txt` and links any two files is enough to see the export surface before
and after `-DZH_ANDROID_EXPORT_MAP=`.
