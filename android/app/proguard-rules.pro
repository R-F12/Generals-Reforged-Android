# R8 rules for the release build (android/app/build.gradle.kts, buildTypes.release).
#
# Every rule below names one class or one member whose name is resolved as a string at run time,
# and says who resolves it.  Nothing here keeps the launcher as a whole: com.ports.zerohourreforged
# and the Compose/androidx code are renamed, shrunk and optimised like any other code, and only the
# names in this file survive.  A rule that keeps a whole package is a rule that tells a reader where
# to start; there is one, and it is the stock SDL glue, for the reason given in group 3.
#
# The release mapping (app/build/outputs/mapping/release/mapping.txt) is what turns a renamed stack
# trace back into these names; the workflow archives it with the build, never in the repository.

# ---------------------------------------------------------------------------------------------
# 1. The JNI contract with libgenerals.so and libgpuinfo.so
#
# JNI resolves a native method by building its symbol name from the class and method names
# (Java_com_ports_zerohourreforged_GeneralsSdlActivity_nativeSurfaceGoing), and the engine finds
# the Java methods it calls through GetMethodID with a name string.  Both sides are strings, so
# neither side follows a rename: these names are the interface, not an implementation detail.
# ---------------------------------------------------------------------------------------------

# The JNI entry points the engine exports for this class:
#   GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render/SdlGpuFrame.cpp
#   (Java_com_ports_zerohourreforged_GeneralsSdlActivity_nativeSurfaceGoing / _nativeSurfaceBack)
# and the methods AndroidMain.cpp looks up on the running activity instance
#   (GetMethodID: getAppStoragePath, getUserDataPath, getLaunchElapsedNanos, reportRunStage,
#   reportStartupFailure - Main/AndroidMain.cpp androidSetupJni()).
# The class name is kept because the JNI symbol contains it; the methods because the lookups are
# by name.  Everything else in the class is renamed as usual.
-keep class com.ports.zerohourreforged.GeneralsSdlActivity {
    <init>();
    native <methods>;
    java.lang.String getAppStoragePath();
    java.lang.String getUserDataPath();
    long getLaunchElapsedNanos();
    void reportRunStage(java.lang.String, java.lang.String);
    void reportStartupFailure(java.lang.String);
}

# The game's Activity: the manifest component (process ":game"), the activity the engine's
# setMatchKeepAlive() call resolves on (SdlGameEngine.cpp, GetMethodID "setMatchKeepAlive"),
# and the overrides of reportRunStage/reportStartupFailure that those lookups must find.
# Its name is also what `adb shell am start -n com.ports.zerohourreforged/.NativeActivity` names,
# which is how the headless harness starts the engine.
-keep class com.ports.zerohourreforged.NativeActivity {
    <init>();
    void setMatchKeepAlive(boolean);
    void reportRunStage(java.lang.String, java.lang.String);
    void reportStartupFailure(java.lang.String);
}

# libgpuinfo.so exports Java_com_ports_zerohourreforged_NativeVulkanProbe_nativeEnumerate
# (android/app/src/main/cpp/gpu_info_jni.c); the class name is inside the symbol.
-keep class com.ports.zerohourreforged.NativeVulkanProbe {
    native <methods>;
}

# The general form of the two rules above: any class that declares a native method keeps its name
# and its native method names, because the VM, not the code, resolves them.  This covers SDL's own
# native declarations (org.libsdl.app.SDLActivity, SDLControllerManager) without naming them.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# ---------------------------------------------------------------------------------------------
# 2. Components named by the manifest
#
# aapt2 and the package manager resolve these by the string in AndroidManifest.xml.  AGP already
# generates a keep rule for each manifest component, so this block repeats that contract in the
# file a person reads; it keeps the name and the constructor, and nothing else, so the component's
# own methods are still renamed and its unused code is still removed.
# ---------------------------------------------------------------------------------------------
-keep class com.ports.zerohourreforged.NativeApplication { <init>(); }
-keep class com.ports.zerohourreforged.SetupActivity { <init>(); }
-keep class com.ports.zerohourreforged.OnlineSignInActivity { <init>(); }
-keep class com.ports.zerohourreforged.GameFolderPickerActivity { <init>(); }
-keep class com.ports.zerohourreforged.CompatibilityActivity { <init>(); }
-keep class com.ports.zerohourreforged.LogViewerActivity { <init>(); }
-keep class com.ports.zerohourreforged.TouchControlsActivity { <init>(); }
-keep class com.ports.zerohourreforged.GraphicsProbeActivity { <init>(); }
-keep class com.ports.zerohourreforged.MatchKeepAliveService { <init>(); }

# ---------------------------------------------------------------------------------------------
# 3. The SDL3 Android glue (org.libsdl.app)
#
# This is stock SDL3 code, not this project's: SDL's own C side looks the classes and methods up by
# name (FindClass("org/libsdl/app/SDLActivity") and GetStaticMethodID/GetMethodID on methods such
# as getContext, and RegisterNatives for the native* / onNative* set), and the set is defined by
# the SDL version the build links rather than by anything in this repository.  Renaming a method
# SDL looks up breaks the game at start-up with UnsatisfiedLinkError or NoSuchMethodError, and
# there is no way to check the whole set from here.  Keeping the package whole costs a few
# thousand lines of public upstream code in the DEX and protects nothing that is secret: the
# launcher's own code, which is what this configuration protects, is not in this package.
-keep class org.libsdl.app.** { *; }

# SDL.loadLibrary() tries ReLinker first and falls back to System.loadLibrary() when the class is
# absent, which is this app's case: the dependency is not declared, so the lookup fails and the
# fallback runs.  The warning would otherwise be a build error for a class that is deliberately
# not there.
-dontwarn com.getkeepsafe.relinker.**

# ---------------------------------------------------------------------------------------------
# 4. What is deliberately NOT here
#
# - No -assumenosideeffects on android.util.Log: the launcher's log is a feature (LogViewer, the
#   logs ZIP a player sends), so stripping the calls would remove the diagnostics that make a
#   release report useful.
# - No -repackageclasses / -flattenpackagehierarchy: both flatten the package structure, which is
#   the remaining hint an obfuscated DEX gives about how the launcher is organised.  They are the
#   next step if the package names in the DEX turn out to matter; they are left out because they
#   cannot be exercised in the environment this configuration was written in, and a broken
#   reflection path in a release is worse than a readable package name.
# - No -renamesourcefileattribute: keeping the file names in stack traces keeps the logs the
#   support path relies on readable without a mapping lookup.  Add it (and archive the mapping,
#   which is already done) if source file names in crash reports are judged a leak.
# - No blanket -keep class com.ports.zerohourreforged.** { *; }: the JNI contract above is the
#   complete list of names the native side and the manifest resolve.
