import java.security.KeyStore
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * The lightweight test build.
 *
 * <p>`ANDROID_TEST_BUILD=true` builds the launcher alone: the game's native libraries and the game
 * assets are left out of the APK, and `BuildConfig.TEST_BUILD` tells the launcher to say so instead
 * of handing a start to a game process that has no engine.  Nothing else changes, and every build
 * that does not set the variable - the release build, Android Studio, the full pipeline - produces
 * exactly the APK it produced before.
 */
val testBuild = (System.getenv("ANDROID_TEST_BUILD") ?: "false").toBoolean()

/**
 * An environment value safe to embed in a generated `BuildConfig` string literal.
 *
 * <p>Quotes and backslashes would end or escape the literal and break the generated Java, and a
 * newline would split it, so they are dropped rather than escaped: every value this reads is a URL
 * or a page address, and none of them legitimately contains one.
 */
fun envValue(name: String): String =
    (System.getenv(name) ?: "").replace("\\", "").replace("\"", "").filter { it.code >= 0x20 }

/**
 * The release signing key, when the build was given one.
 *
 * <p>Four environment values name it: the keystore file, its store password, the key's alias and
 * that key's password.  All four set means the release variant is signed with that key - the CI
 * release path, or a distributor's own build.  Any of them missing leaves the release variant on the
 * checked-in debug key, which is what keeps a plain `assembleRelease` on a developer machine working
 * and needs no secret anywhere.  The debug variant is always signed with the debug key and never
 * reads these values.
 *
 * <p>`ZH_REQUIRE_RELEASE_SIGNING=true` turns a missing or partial set into a configuration failure
 * instead of a silently debug-signed package: the release path sets it, so a repository whose
 * secrets are absent fails here with a sentence rather than publishing an APK nobody can install
 * over the last release.
 */
val releaseSigningValues: List<Pair<String, String?>> = listOf(
    "ZH_RELEASE_STORE_FILE" to System.getenv("ZH_RELEASE_STORE_FILE"),
    "ZH_RELEASE_STORE_PASSWORD" to System.getenv("ZH_RELEASE_STORE_PASSWORD"),
    "ZH_RELEASE_KEY_ALIAS" to System.getenv("ZH_RELEASE_KEY_ALIAS"),
    "ZH_RELEASE_KEY_PASSWORD" to System.getenv("ZH_RELEASE_KEY_PASSWORD")
)
val releaseSigningConfigured = releaseSigningValues.all { !it.second.isNullOrBlank() }
val requireReleaseSigning = (System.getenv("ZH_REQUIRE_RELEASE_SIGNING") ?: "false").toBoolean()

if (requireReleaseSigning && !releaseSigningConfigured) {
    val missing = releaseSigningValues.filter { it.second.isNullOrBlank() }.joinToString(", ") { it.first }
    throw GradleException(
        "ZH_REQUIRE_RELEASE_SIGNING=true but the release signing key is incomplete: missing ${missing}. " +
            "The release path signs with the key held in the repository secrets; it never falls back " +
            "to the debug key."
    )
}

/**
 * The SHA-256 of a keystore's certificate, in the spelling `BuildIntegrity` compares against.
 *
 * <p>This is the value the launcher checks at run time against the signers the platform reports for
 * the installed package. It is read from the keystore the variant is signed with, so the check
 * cannot drift from the key: a build signed with a different key carries that key's digest and is
 * refused by every other build's check. Only the digest is written into the APK, never the key.
 */
fun signerDigest(store: File, storePassword: String, alias: String): String {
    if (!store.isFile) {
        throw GradleException("The signing keystore is missing: ${store.absolutePath}")
    }
    val keyStore = KeyStore.getInstance(store, storePassword.toCharArray())
    val certificate = keyStore.getCertificate(alias)
        ?: throw GradleException("The keystore ${store.name} holds no key called $alias")
    val hash = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
    return hash.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}

/** The version code the workflow passed in, or 1 for a build that was not given one. */
val buildVersionCode = (System.getenv("ZH_VERSION_CODE") ?: "1").toInt()

/** The commit this APK was built from; "unknown" says the build was not told, and says so in the APK. */
val buildCommit = System.getenv("ZH_SOURCE_COMMIT") ?: "unknown"

/** The certificate the debug variant is signed with: the keystore checked in beside this file. */
val debugSignerDigest = signerDigest(file("debug.keystore"), "android", "androiddebugkey")

/**
 * The certificate the release variant is signed with, or the debug key when no release key was
 * given - which is exactly what `buildTypes.release` falls back to, so the check and the signing
 * always name the same key.
 */
val releaseSignerDigest = if (releaseSigningConfigured) {
    signerDigest(
        file(System.getenv("ZH_RELEASE_STORE_FILE")!!),
        System.getenv("ZH_RELEASE_STORE_PASSWORD")!!,
        System.getenv("ZH_RELEASE_KEY_ALIAS")!!
    )
} else {
    debugSignerDigest
}

/**
 * Further certificates that may sign this APK: a store that re-signs a release (Play App Signing,
 * F-Droid, a distributor's own key) adds theirs here, separated by `;`.
 *
 * <p>Without this, such a re-signed build would be refused by its own integrity check, because the
 * certificate on the installed package is not the one the build was given. The official releases of
 * this repository are signed with the key above and need nothing here.
 */
val extraSignerDigests: List<String> = (System.getenv("ZH_EXTRA_SIGNERS") ?: "")
    .split(';', ',')
    .map { it.trim().lowercase() }
    .filter { it.isNotEmpty() }

/** `BuildConfig.EXPECTED_SIGNERS` for a variant: its own key first, then any configured extras. */
fun expectedSigners(digest: String): String = (listOf(digest) + extraSignerDigests).joinToString(";")

android {
    namespace = "com.ports.zerohourreforged"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ports.zerohourreforged"
        // Android 10.  The engine and the launcher run on it unchanged: the renderers ask for
        // Vulkan 1.0 / GLES 3.1, no NDK call here is newer than API 29, and the launcher's own
        // paths that differ below API 30 (system bars, storage grant, dynamic colour) already carry
        // their version branch.  compileSdk and targetSdk stay 34: they say what the app is built
        // and tested against, not what it runs on.  AndroidRequirements.MIN_SDK_INT must say the
        // same number.
        minSdk = 29
        targetSdk = 34
        // Tools/android-packages.sh validates the values and passes them in; a plain `gradlew
        // assembleRelease` (Android Studio, a local build) gets the same defaults the workflow uses.
        versionCode = buildVersionCode
        versionName = System.getenv("ZH_VERSION_NAME") ?: "1.0"

        // The commit this APK was built from. NativeApplication logs it as its first line, so an
        // installed APK identifies itself instead of being trusted to be the newest artifact; the
        // workflow passes the commit in, and an unset value says so rather than guessing.
        val sourceCommit = buildCommit
        buildConfigField("String", "SOURCE_COMMIT", "\"${sourceCommit}\"")
        // The renderer this APK's native library was built with.  A GLES-only APK has no Vulkan
        // device in libgenerals.so, so the launcher must not offer one as the default.
        val rendererBackend = (System.getenv("ZH_RENDERER_BACKEND") ?: "VULKAN").lowercase()
        buildConfigField("String", "DEFAULT_GRAPHICS_BACKEND",
            "\"${if (rendererBackend == "gles") "gles" else "vulkan"}\"")
        // The renderers this APK contains.  A unified build names both ("vulkan,gles") and packs one
        // isolated engine library per renderer; a single-renderer build names only its own, which is
        // what every existing APK is.  The first entry is the default until the player chooses.
        val graphicsBackends = (System.getenv("ZH_GRAPHICS_BACKENDS") ?: rendererBackend)
            .split(',')
            .map { it.trim().lowercase() }
            .filter { it == "vulkan" || it == "gles" }
            .distinct()
            .ifEmpty { listOf(if (rendererBackend == "gles") "gles" else "vulkan") }
        buildConfigField("String", "GRAPHICS_BACKENDS",
            "\"${graphicsBackends.joinToString(",")}\"")
        // True only in the lightweight test build.  SetupActivity and NativeActivity read it to
        // explain that the engine is not in this APK instead of starting it.
        buildConfigField("boolean", "TEST_BUILD", testBuild.toString())
        // A distributor's own lobby service, baked in at build time.  Unset is the normal case: the
        // launcher then uses the service the reference client uses (OnlineService), so neither a
        // build nor a player has to name an address.  ZH_ONLINE_LOGIN is the page a player signs in
        // on.  Both are the names the engine's online client already reads from its environment.
        buildConfigField("String", "ONLINE_API", "\"${envValue("ZH_ONLINE_API")}\"")
        buildConfigField("String", "ONLINE_LOGIN", "\"${envValue("ZH_ONLINE_LOGIN")}\"")
        // Where the update check reads the published release file.  Unset is the normal case: the
        // launcher then reads the releases repository it is published from (UpdateSource.DEFAULT_URL),
        // so neither a build nor a player has to name an address.  A distributor points this at their
        // own file with ZH_UPDATE_URL instead of changing the code.
        buildConfigField("String", "UPDATE_JSON_URL", "\"${envValue("ZH_UPDATE_URL")}\"")
        // Where the game-file list is read from.  Unset is the normal case: the launcher then uses the
        // list the APK carries beside its own overlay (assets/overlay-manifest.txt), whose bytes come
        // out of the APK, so repairing an installation needs no network.  A distributor who publishes
        // the files points this at their own list with ZH_GAME_FILES_URL (https only).
        buildConfigField("String", "GAME_FILES_URL", "\"${envValue("ZH_GAME_FILES_URL")}\"")

        ndk {
            abiFilters.add("arm64-v8a")
        }
    }

    sourceSets {
        getByName("main") {
            // The game's Java lives in src/main/java/com/ports/zerohourreforged and SDL3's glue in
            // src/main/java/org/libsdl/app - one Java root, so there is no second source directory to
            // keep in step - and the launcher's Compose code in src/main/kotlin.  Both are compiled
            // together, so the Java Activities can host the Compose tree and the Kotlin screens can
            // read the Java storage classes.  Tools/android-packages.sh refreshes only the SDL glue
            // from the vendored SDL3 source; everything else here is checked in.
            java.srcDirs("src/main/java")
            kotlin.srcDirs("src/main/kotlin")
            if (testBuild) {
                // No game assets: android-packages.sh stages the Assets/ overlay and the .big
                // payload into src/main/assets, and a test APK must not carry either even on a
                // machine that has already staged them.  Only the test build loses them.
                assets.setSrcDirs(emptyList<String>())
                // The test APK carries exactly one native library: the Vulkan GPU probe,
                // libgpuinfo.so, compiled by android-test-build.yml into src/main/jniLibsTest.
                // Pointing jniLibs at that dedicated root keeps a staged full build's
                // src/main/jniLibs (libgenerals.so and friends) out of the test APK, so the
                // engine still cannot be packaged by accident.
                jniLibs.setSrcDirs(listOf("src/main/jniLibsTest"))
            }
        }
        getByName("test") {
            kotlin.srcDirs("src/test/kotlin")
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // Created only when a key was given, so its presence is itself the answer to "was this build
        // asked to sign with anything but the debug key?".
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(System.getenv("ZH_RELEASE_STORE_FILE")!!)
                storePassword = System.getenv("ZH_RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("ZH_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("ZH_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8: shrinking, obfuscation and optimisation, release only.  The rules that keep the
            // names the native side and the manifest resolve as strings are in proguard-rules.pro,
            // one class or member at a time.  The debug variant below stays unminified and
            // debuggable, so a stack trace from a development build names its own code.
            //
            // proguard-android-optimize.txt is AGP's own rule set with the optimiser left on;
            // without it R8 still shrinks and renames but runs none of its optimisations.
            isMinifyEnabled = true
            // Resource shrinking follows the references R8 keeps, so it can only remove a resource
            // nothing reachable refers to.  Assets are not touched by it, which is why the game's
            // data is unaffected.
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // A release-signed package when the build holds a key (see releaseSigningValues above),
            // the checked-in debug key otherwise.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // What AppIntegrity compares at run time: the certificate this variant is signed with,
            // the version code the workflow gave, and the commit it came from. A repackaged APK is
            // signed with another key, so it carries another digest and is refused; editing the
            // manifest's version code no longer matches BUILD_NUMBER, so that is refused too.
            buildConfigField("String", "EXPECTED_SIGNERS", "\"${expectedSigners(releaseSignerDigest)}\"")
            buildConfigField("int", "BUILD_NUMBER", buildVersionCode.toString())
            buildConfigField("String", "BUILD_STAMP",
                "\"$buildCommit:${releaseSignerDigest}\"")
        }
        debug {
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
            // A development build is signed with the checked-in debug key and never with a release
            // key: `adb install -r` over a release-signed APK must stay refused rather than quietly
            // replace the player's installation with a build that cannot update it later.
            signingConfig = signingConfigs.getByName("debug")
            // The debug variant's own expected signer, so a debug build does not accept a
            // release-signed copy of itself and vice versa.
            buildConfigField("String", "EXPECTED_SIGNERS", "\"${expectedSigners(debugSignerDigest)}\"")
            buildConfigField("int", "BUILD_NUMBER", buildVersionCode.toString())
            buildConfigField("String", "BUILD_STAMP", "\"$buildCommit:${debugSignerDigest}\"")
        }
    }

    buildFeatures {
        // Turns on the Compose compiler for this module.  The compiler itself comes from the
        // org.jetbrains.kotlin.plugin.compose plugin, not from a dependency.
        compose = true
        // BuildConfig.SOURCE_COMMIT: the commit the APK was built from.
        buildConfig = true
    }

    testOptions {
        // Robolectric launches the real Activities against the packaged manifest and resources, so
        // the launcher's startup path is executed in CI instead of only compiled.
        unitTests.isIncludeAndroidResources = true
        // The plain JUnit tests (no Robolectric) also exercise file logic that logs through
        // android.util.Log; without this the stub throws "Method w in android.util.Log not mocked".
        unitTests.isReturnDefaultValues = true
    }

    // Both halves are compiled for JDK 17; the Kotlin plugin fails the build when the Java target
    // disagrees, so they are set together.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            // Keep the manifest's extractNativeLibs=false: the libraries are mapped straight out of
            // the APK, which is what lets SDLActivity find libgenerals.so in nativeLibraryDir.
            useLegacyPackaging = false
            // The test build's jniLibs root is src/main/jniLibsTest (see the main source set
            // above), and it holds only libgpuinfo.so.  Everything else stays out by construction,
            // so a staged full build cannot leak libgenerals.so into the test APK.
            //
            // libandroidx.graphics.path.so from androidx.graphics:graphics-path stays in the APK.
            // It is the native half of Compose's PathIterator backport, which Compose uses below
            // API 34 - so on the API 29 floor a Path.iterator() needs it and fails with
            // UnsatisfiedLinkError without it.  It was excluded while minSdk was 34, where it was
            // unreachable; the APK validator already allows it as an optional library and still
            // requires it to be AArch64.
        }
    }
}

kotlin {
    compilerOptions {
        // jvmTarget is a Property<JvmTarget>, so it is set through the setter rather than assigned a
        // string.
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Robolectric downloads its Android SDK jars on the test JVM's first use.  That download is outside
// Gradle's dependency cache, so a fresh CI job can fail with a MavenArtifactFetcher IOException
// before a single test runs.  Resolve the exact jars Gradle does cache, stage them under the build
// directory, and point Robolectric at them in offline mode.  Tests run on API 34 (@Config), and
// Robolectric always also loads its newest supported SDK as the compile SDK, which is API 35.
// Separate configurations are needed because both artifacts share a group and artifact id, and one
// configuration would resolve the two versions to the single newest jar.
val robolectricRuntimeSdk by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}
val robolectricCompileSdk by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val stageRobolectricSdk by tasks.registering(Copy::class) {
    from(robolectricRuntimeSdk)
    from(robolectricCompileSdk)
    into(layout.buildDirectory.dir("robolectric-sdk"))
    doLast {
        val dir = layout.buildDirectory.dir("robolectric-sdk").get().asFile
        logger.lifecycle("Robolectric SDK directory: ${dir.absolutePath}")
        dir.listFiles()?.forEach { logger.lifecycle("  ${it.name} (${it.length()} bytes)") }
    }
}

// The theme-contract and Compose-dependency tests read the staged manifest, resources and build file
// rather than a copy of them, so the module directory is handed over explicitly instead of being
// inferred from the JVM's working directory.
tasks.withType<Test>().configureEach {
    dependsOn(stageRobolectricSdk)
    systemProperty("zerohour.module.dir", projectDir.absolutePath)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir",
        layout.buildDirectory.dir("robolectric-sdk").get().asFile.absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    // One JVM per test class.  Robolectric isolates each class in its own sandbox but keeps them in
    // one process, and a Compose test that ends while a frame is still being awaited leaves the
    // shared frame clock non-idle: the Compose classes that run last in a full run then time out
    // ("Compose did not get idle after N attempts in 60 SECONDS") on a run that is otherwise green.
    // It reproduces roughly once in four full runs and never when those classes run alone, which is
    // what points at shared process state rather than at those classes.  A fork per class costs a
    // few seconds each and removes the state they share.
    forkEvery = 1
}

dependencies {
    // SDLActivity needs androidx.core for ContextCompat; the Compose hosts need ComponentActivity.
    implementation("androidx.core:core:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    // LocalLifecycleOwner, so the battle footage pauses with the Activity instead of decoding in
    // the background. Compose 1.7 moved it out of compose-ui into this artifact.
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")

    // Jetpack Compose, pinned by the BOM so every Compose artifact resolves to one tested set
    // (material3 1.3.0, ui/foundation/runtime 1.7.3 - the newest set that builds against
    // compileSdk 34).
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Icons.Filled.CheckCircle/Warning/Info/Close and the auto-mirrored back arrow.
    implementation("androidx.compose.material:material-icons-core")

    // Compose's own tooling (the @Preview annotation and the layout inspector) is debug-only: it is
    // not part of the shipped app.
    debugImplementation("androidx.compose.ui:ui-tooling")

    // The launcher's host-JVM tests (appearance, status tones, byte formatting, palette contrast,
    // layout breakpoints, compatibility presentation). Pure Kotlin, no Android types, so they run on
    // the build host.
    testImplementation("junit:junit:4.13.2")
    // LauncherStartupTest builds the real SetupActivity/CompatibilityActivity and composes the real
    // screens.  That is the only check that would have caught the launcher dying on its first frame
    // because Compose cannot decode an adaptive-icon XML, which no compile-time or resource check
    // sees.
    testImplementation("org.robolectric:robolectric:4.14.1")
    // The SDK jars Robolectric 4.14.1 maps to API 34 (test runtime) and API 35 (its newest
    // supported SDK, which it always also loads as the compile SDK).  They are staged by
    // stageRobolectricSdk instead of being fetched by the test JVM at runtime; see the
    // configuration above.
    add("robolectricRuntimeSdk", "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    add("robolectricCompileSdk", "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
    // The Compose test rule: Robolectric runs the launcher's real composition on the host, so the
    // bottom bar, the help dialogs and the page switch can be driven by their semantics (found by
    // label, not by pixel) instead of only compiled. Test-only: nothing here reaches the APK.
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
