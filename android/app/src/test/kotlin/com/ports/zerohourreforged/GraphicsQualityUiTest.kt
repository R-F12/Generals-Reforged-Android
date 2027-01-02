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

import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.ports.zerohourreforged.ui.screens.launcher.qualityLabel
import com.ports.zerohourreforged.ui.screens.launcher.qualityOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The Graphics page's level box as the screen draws it: the levels the dropdown offers and the
 * labels they wear.
 *
 * <p>These are the plain lists the composable builds, so the assertions are about the shape of the
 * page rather than its pixels: a level the screen offers without a label, a level of
 * [GraphicsQuality] the page forgets, or an untranslated string all fail here instead of showing as
 * an empty line on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NativeApplication::class)
class GraphicsQualityUiTest {

    private val context = ApplicationProvider.getApplicationContext<NativeApplication>()

    private val arabic = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply {
            setLocale(Locale("ar"))
        },
    )

    @Test
    fun theDropdownOffersTheFiveLevelsFastestFirst() {
        assertEquals(
            listOf(
                GraphicsQuality.VERY_LOW,
                GraphicsQuality.LOW,
                GraphicsQuality.MEDIUM,
                GraphicsQuality.HIGH,
                GraphicsQuality.ULTRA,
            ),
            qualityOptions().map { it.key },
        )
        assertEquals(
            "every entry names its own label",
            qualityOptions().size,
            qualityOptions().map { it.labelRes }.toSet().size,
        )
    }

    @Test
    fun theRecommendedLevelIsTheOnlyOneMarked() {
        for (preset in listOf(GraphicsQuality.LOW, GraphicsQuality.MEDIUM, GraphicsQuality.HIGH)) {
            val marked = qualityOptions(preset).filter { it.recommended }.map { it.key }
            assertEquals("exactly ${preset} is recommended", listOf(preset), marked)
        }
        assertTrue("an unmarked list marks nothing", qualityOptions().none { it.recommended })
    }

    @Test
    fun theFieldNamesTheStoredPresetAndCallsAnythingElseCustom() {
        assertEquals(R.string.graphics_quality_very_low, qualityLabel(GraphicsQuality.VERY_LOW))
        assertEquals(R.string.graphics_quality_low, qualityLabel(GraphicsQuality.LOW))
        assertEquals(R.string.graphics_quality_high, qualityLabel("high"))
        assertEquals(R.string.graphics_quality_ultra, qualityLabel("  ULTRA  "))
        assertEquals(
            "a picture no preset names reads as Custom",
            R.string.graphics_quality_custom,
            qualityLabel(GraphicsQuality.CUSTOM),
        )
    }

    @Test
    fun everyPresetIsTranslated() {
        for (option in qualityOptions()) {
            val englishText = context.getString(option.labelRes)
            val arabicText = arabic.getString(option.labelRes)
            assertTrue("the English label for ${option.key} is empty", englishText.isNotBlank())
            assertTrue("the Arabic label for ${option.key} is empty", arabicText.isNotBlank())
            assertNotEquals("${option.key} is not translated", englishText, arabicText)
        }
        assertTrue(context.getString(R.string.graphics_quality_custom).isNotBlank())
        assertTrue(arabic.getString(R.string.graphics_quality_custom).isNotBlank())
    }

    @Test
    fun everyLevelButUltraIsTheClassicPictureAndUltraIsTheReforgedOne() {
        for (level in listOf(GraphicsQuality.VERY_LOW, GraphicsQuality.LOW,
                GraphicsQuality.MEDIUM, GraphicsQuality.HIGH)) {
            val keys = GraphicsQuality.levelKeys(level)
            assertEquals("yes", keys[GraphicsQuality.CLASSIC_ART_KEY])
            assertEquals("0", keys[GraphicsQuality.WATER_STYLE_KEY])
            assertEquals("no", keys[GraphicsQuality.WATER_SPLASHES_KEY])
        }
        val ultra = GraphicsQuality.levelKeys(GraphicsQuality.ULTRA)
        assertEquals("no", ultra[GraphicsQuality.CLASSIC_ART_KEY])
        assertEquals("1", ultra[GraphicsQuality.WATER_STYLE_KEY])
        assertEquals("yes", ultra[GraphicsQuality.WATER_SPLASHES_KEY])
        assertTrue(
            "a picture the game's own page made owns no key of its own",
            GraphicsQuality.levelKeys(GraphicsQuality.CUSTOM).isEmpty(),
        )
    }
}
