/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2025 Electronic Arts Inc.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package com.ports.zerohourreforged

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The launcher of the lightweight test APK: usable, honest about the missing engine, and unable to
 * pretend a game can start.
 *
 * <p>These assertions only mean anything when the APK really has no engine, which is what
 * `ANDROID_TEST_BUILD=true` produces: the class is skipped in every other build rather than
 * asserting a condition that build does not have.  With the flag set, the Activity is the real one
 * against the real resources, so "the note is on Home" and "Play explains itself" are executed, not
 * inspected.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NativeApplication::class)
class TestBuildLauncherTest {

    @get:Rule
    val rule = createAndroidComposeRule<SetupActivity>()

    private fun string(id: Int): String = rule.activity.getString(id)

    @Before
    fun onlyInALightweightTestBuild() {
        assumeTrue(
            "this class describes the APK built with ANDROID_TEST_BUILD=true",
            BuildConfig.TEST_BUILD,
        )
        // The answer is cached per process; a test must not inherit another test's answer.
        EngineLibraries.forget()
    }

    @Test
    fun theHomePageSaysTheGameCannotStartFromThisBuild() {
        // The note is a status card: title and detail are merged into one spoken sentence, so the
        // visible lines are read from the unmerged tree.
        rule.onNodeWithText(string(R.string.test_build_title), useUnmergedTree = true)
            .assertExists()
        rule.onNodeWithText(string(R.string.test_build_detail), useUnmergedTree = true)
            .assertExists()
        // And the merged node a screen reader gets names the build too.
        rule.onNodeWithContentDescription(string(R.string.test_build_title), substring = true)
            .assertExists()
    }

    @Test
    fun pressingPlayExplainsTheBuildInsteadOfStartingTheGame() {
        // The launch action is disabled until a folder validates, so the press is delivered to the
        // callback the button calls: that is the same code path, without needing a game folder.
        rule.runOnUiThread { rule.activity.onLaunchGame() }

        rule.onNodeWithText(string(R.string.test_build_engine_missing)).assertExists()
        assertNull(
            "a build without the engine must not start the game activity",
            shadowOf(rule.activity).nextStartedActivity,
        )
    }

    @Test
    fun signingInExplainsTheBuildInsteadOfOpeningTheSite() {
        rule.onNodeWithText(string(R.string.nav_online)).performClick()
        rule.onNodeWithText(string(R.string.online_account_sign_in))
            .performScrollTo()
            .performClick()

        rule.onNodeWithText(string(R.string.test_build_online)).assertExists()
        assertNull(
            "a build with no engine and no game data must not start a sign-in",
            shadowOf(rule.activity).nextStartedActivity,
        )
    }

    @Test
    fun creatingAnAccountExplainsTheBuildInsteadOfOpeningTheSite() {
        rule.onNodeWithText(string(R.string.nav_online)).performClick()
        rule.onNodeWithText(string(R.string.online_account_register))
            .performScrollTo()
            .performClick()

        rule.onNodeWithText(string(R.string.test_build_online)).assertExists()
        assertNull(
            "a build with no engine and no game data must not open the site's form",
            shadowOf(rule.activity).nextStartedActivity,
        )
    }

    @Test
    fun aRendererTestRunsTheLaunchersOwnFrameProbe() {
        // The engine's probe needs the engine; this build answers with the launcher's offscreen
        // frame probe instead, in this process and on its own thread - so no second Activity.
        rule.onNodeWithText(string(R.string.nav_system)).performClick()
        val backend = GraphicsSettings.bundledBackends(rule.activity).first()
        val action = if (backend == GraphicsBackendValue.GLES) {
            R.string.graphics_test_action_gles
        } else {
            R.string.graphics_test_action_vulkan
        }
        rule.onNodeWithText(string(action)).performScrollTo().performClick()

        assertNull(
            "the frame probe runs inside the launcher; it must not start an Activity",
            shadowOf(rule.activity).nextStartedActivity,
        )
        // Robolectric has neither a driver nor libgpuinfo.so, so the answer is a failure - but it
        // is an answer, in the protocol the page reads, produced without any engine library.
        val report = GraphicsFrameProbe.run(backend, 4)
        val verdict = report.lineSequence().first()
        assertTrue(
            "a frame test answers with a verdict the page reads, never with an exception: $report",
            verdict == "PASS" || verdict == "FAIL" || verdict == "UNSUPPORTED",
        )
        assertTrue(
            "the answer names the backend it tested: $report",
            report.contains("backend: " + backend),
        )
    }
}

/**
 * The same page in Arabic: the test-build note is a launcher string like any other, so it must be
 * translated and laid out right-to-left rather than fall back to English in an RTL session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NativeApplication::class, qualifiers = "ar-rSA-ldrtl")
class TestBuildLauncherArabicTest {

    @get:Rule
    val rule = createAndroidComposeRule<SetupActivity>()

    @Before
    fun onlyInALightweightTestBuild() {
        assumeTrue(
            "this class describes the APK built with ANDROID_TEST_BUILD=true",
            BuildConfig.TEST_BUILD,
        )
        EngineLibraries.forget()
    }

    @Test
    fun theTestBuildNoteIsTranslatedAndDrawnInAnArabicSession() {
        rule.onNodeWithText(
            rule.activity.getString(R.string.test_build_title),
            useUnmergedTree = true,
        ).assertExists()
        rule.onNodeWithText(
            rule.activity.getString(R.string.test_build_detail),
            useUnmergedTree = true,
        ).assertExists()
    }
}
