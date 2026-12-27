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
import com.ports.zerohourreforged.ui.screens.launcher.detailRows
import com.ports.zerohourreforged.ui.screens.launcher.qualityLabel
import com.ports.zerohourreforged.ui.screens.launcher.qualityOptions
import com.ports.zerohourreforged.ui.screens.launcher.textureLabel
import com.ports.zerohourreforged.ui.screens.launcher.textureOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The Graphics page's two level sections as the screen draws them: the presets the dropdown offers,
 * the rows the Details section lists, and the labels both wear.
 *
 * <p>These are the plain lists the composables build, so the assertions are about the shape of the
 * page rather than its pixels: a preset the screen offers without a label, a row of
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
    fun theDropdownOffersTheFourPresetsFastestFirst() {
        assertEquals(
            listOf(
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
    fun everyDetailRowTheModelWritesIsOnThePage() {
        assertEquals(
            "a row the model writes without a label would silently disappear",
            GraphicsQuality.details().map { it.name },
            detailRows().map { it.name },
        )
    }

    @Test
    fun everyDetailRowIsTranslated() {
        for (row in detailRows()) {
            val englishLabel = context.getString(row.labelRes)
            val arabicLabel = arabic.getString(row.labelRes)
            assertTrue("the English label for ${row.name} is empty", englishLabel.isNotBlank())
            assertTrue("the Arabic label for ${row.name} is empty", arabicLabel.isNotBlank())
            assertNotEquals("${row.name} is not translated", englishLabel, arabicLabel)

            val englishBody = context.getString(row.descriptionRes)
            val arabicBody = arabic.getString(row.descriptionRes)
            assertTrue("the English description for ${row.name} is empty", englishBody.isNotBlank())
            assertTrue("the Arabic description for ${row.name} is empty", arabicBody.isNotBlank())
            assertNotEquals(
                "the description of ${row.name} is not translated",
                englishBody,
                arabicBody,
            )
        }
    }

    @Test
    fun theTextureLevelsAreTheEnginesOwnNumbers() {
        // TextureReduction counts the mip levels dropped, so the sharpest level is 0.
        assertEquals(listOf(0, 1, 2), textureOptions().map { it.value })
        assertEquals(R.string.graphics_details_textures_high, textureLabel(0))
        assertEquals(R.string.graphics_details_textures_medium, textureLabel(1))
        assertEquals(R.string.graphics_details_textures_low, textureLabel(2))
        assertEquals(
            "a value no level has reads as the sharpest one",
            R.string.graphics_details_textures_high,
            textureLabel(9),
        )
    }

    @Test
    fun movingARowNamesThePictureCustomAndMovingItBackRestoresThePreset() {
        val ultra = GraphicsQuality.presetChoice(GraphicsQuality.ULTRA)
        val changed = GraphicsQuality.withDetail(ultra, "shadows3d", 0)
        assertEquals(GraphicsQuality.CUSTOM, changed.preset)
        assertEquals(0, changed.value("shadows3d"))

        val restored = GraphicsQuality.withDetail(changed, "shadows3d", 1)
        // High and Ultra carry the same columns in this table, so a picture that matches both is
        // named the lower, default preset (High) rather than the Ultra the player started from.
        assertEquals(GraphicsQuality.HIGH, restored.preset)
        assertEquals(GraphicsQuality.presetChoice(GraphicsQuality.HIGH), restored)
    }
}
