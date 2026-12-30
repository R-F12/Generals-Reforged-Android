// Copyright 2026 İlyas Akın
// GPL-3.0-or-later
package com.ports.zerohourreforged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The install floor is one number written in four places - Gradle's `minSdk`, the manifest, [AndroidRequirements]
 * and the build pipeline that points the NDK at it - and a mismatch is a build that installs where the
 * native code was never compiled for. It is also the floor of the storage grant: below Android 11 the engine's
 * real-path reads are licensed by `WRITE_EXTERNAL_STORAGE` plus `requestLegacyExternalStorage`, and both
 * legacy permissions must stop at API 29 or a modern system sees them next to All files access.
 *
 * <p>Reads the checked-in files rather than a copy of them, for the same reason `ThemeContractTest` does.
 */
class AndroidFloorContractTest {

    private val module: File = File(System.getProperty("zerohour.module.dir") ?: ".")

    /** The repository root; the module is android/app. */
    private val root: File = module.absoluteFile.parentFile.parentFile

    private fun read(file: File): String {
        assertTrue("no ${file.absolutePath}", file.isFile)
        return file.readText()
    }

    private fun firstInt(text: String, pattern: String): Int {
        val value = Regex(pattern).find(text)?.groupValues?.get(1)
        assertTrue("$pattern not found", value != null)
        return value!!.toInt()
    }

    @Test
    fun gradleTheManifestAndTheRequirementsNameTheSameFloor() {
        val gradle = firstInt(read(module.resolve("build.gradle.kts")), """minSdk\s*=\s*(\d+)""")
        val manifest = firstInt(
            read(module.resolve("src/main/AndroidManifest.xml")),
            """android:minSdkVersion="(\d+)""""
        )

        assertEquals("Gradle's minSdk and the manifest disagree", gradle, manifest)
        assertEquals("AndroidRequirements.MIN_SDK_INT is not the built floor",
            gradle, AndroidRequirements.MIN_SDK_INT)
    }

    @Test
    fun theBuildPipelineCompilesTheNativeCodeAtTheFloor() {
        val workflow = read(root.resolve(".github/workflows/build-android.yml"))
        val declared = firstInt(workflow, """ANDROID_MIN_API:\s*"(\d+)"""")

        assertEquals("the NDK platform is not the install floor", AndroidRequirements.MIN_SDK_INT, declared)
        val platformLines = workflow.lines().filter { it.contains("DANDROID_PLATFORM=") }
        assertTrue("no ANDROID_PLATFORM is passed to CMake", platformLines.isNotEmpty())
        assertTrue("CMake is configured for the target API, not the floor: $platformLines",
            platformLines.all { it.contains("ANDROID_MIN_API") })

        val validator = read(root.resolve("GeneralsMD/Code/Tools/validate-android-apk.sh"))
        assertEquals("the APK validator checks another minSdk",
            AndroidRequirements.MIN_SDK_INT, firstInt(validator, """MIN_SDK="(\d+)""""))
    }

    @Test
    fun theAndroidTenStorageGrantIsDeclaredAndCapped() {
        val manifest = read(module.resolve("src/main/AndroidManifest.xml"))

        assertTrue("Android 10 has no All files access without requestLegacyExternalStorage",
            manifest.contains("""android:requestLegacyExternalStorage="true""""))
        for (permission in listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE")) {
            val declaration = Regex(
                "<uses-permission\\s+android:name=\"android\\.permission\\.$permission\"" +
                    "[\\s\\S]*?maxSdkVersion=\"(\\d+)\""
            ).find(manifest)?.groupValues?.get(1)
            assertEquals("$permission must be declared and stop at the API-29 storage model",
                AndroidRequirements.MIN_SDK_INT.toString(), declaration)
        }
    }
}
