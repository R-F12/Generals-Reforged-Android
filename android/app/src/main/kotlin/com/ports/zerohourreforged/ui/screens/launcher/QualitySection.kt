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

package com.ports.zerohourreforged.ui.screens.launcher

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ports.zerohourreforged.DeviceHardware
import com.ports.zerohourreforged.GraphicsQuality
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * The game's graphics level: Very low, Low, Medium, High or Ultra.
 *
 * <p>A dropdown for the same reason the render size and the screen fit are ones - one field names
 * the current choice in a line - and the entries come from [GraphicsQuality], which is the table the
 * engine's {@code StaticGameLOD} line is written from.  Picking a level here is the engine's own
 * "detail level" box, and the game's options page shows the same level and can change it back.
 *
 * <p>The level is the whole picture, so there is nothing under it to tune: Very low to High are the
 * Classic look, EA's art and water, and Ultra is the Reforged one - the upscaled art, the Reforged
 * light and the modern water - which is the one step the quality table gives them to.  The launcher
 * writes that with the level, so moving down from Ultra brings the Classic picture back.
 *
 * <p>Custom is not offered, because it is not a choice: it is what the picture becomes once the
 * game's own page changes a setting the level is made of.  It is still what the field shows in that
 * case, so a player who has tuned the game there sees why the level no longer names one.
 *
 * @param choice the stored level and rows, as `Options.ini` records them.
 * @param onPresetChange called with the newly chosen level; the host writes it and its rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QualitySection(
    choice: GraphicsQuality.Choice,
    onPresetChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = GraphicsQuality.normalise(choice.preset)
    val context = LocalContext.current
    val recommendedPreset = remember(context) { DeviceHardware.recommendedPreset(context) }
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Text(
            text = stringResource(R.string.graphics_quality_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = stringResource(qualityLabel(selected)),
                onValueChange = {},
                readOnly = true,
                singleLine = false,
                label = { Text(stringResource(R.string.graphics_quality_field)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MaterialTheme.spacing.touchTarget)
                    // The whole field opens the menu, not only the trailing arrow.
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.exposedDropdownSize(),
            ) {
                qualityOptions(recommendedPreset).forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = optionLabel(option),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        onClick = {
                            expanded = false
                            if (option.key != selected) {
                                onPresetChange(option.key)
                            }
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
    }
}

/** One entry of the dropdown: the value that is stored, the label that is drawn, and whether it is
 *  the level this device is recommended. */
internal data class QualityOption(
    val key: String,
    @StringRes val labelRes: Int,
    val recommended: Boolean = false,
)

/**
 * Every level the dropdown offers, fastest first.  [recommended] names the level this device should
 * run - it comes from [DeviceHardware] - and marks exactly that entry; null marks none.  Plain Kotlin
 * so the host tests can assert the list the screen builds without composing it.
 */
internal fun qualityOptions(recommended: String? = null): List<QualityOption> {
    val recommendedKey = recommended?.let { GraphicsQuality.normalise(it) }
    return listOf(
        QualityOption(
            GraphicsQuality.VERY_LOW,
            R.string.graphics_quality_very_low,
            GraphicsQuality.VERY_LOW == recommendedKey,
        ),
        QualityOption(GraphicsQuality.LOW, R.string.graphics_quality_low, GraphicsQuality.LOW == recommendedKey),
        QualityOption(GraphicsQuality.MEDIUM, R.string.graphics_quality_medium, GraphicsQuality.MEDIUM == recommendedKey),
        QualityOption(GraphicsQuality.HIGH, R.string.graphics_quality_high, GraphicsQuality.HIGH == recommendedKey),
        QualityOption(GraphicsQuality.ULTRA, R.string.graphics_quality_ultra, GraphicsQuality.ULTRA == recommendedKey),
    )
}

/** The entry's label, with the recommendation marker on the level this device is recommended. */
@Composable
private fun optionLabel(option: QualityOption): String {
    val label = stringResource(option.labelRes)
    return if (option.recommended) {
        label + " " + stringResource(R.string.graphics_quality_recommended)
    } else {
        label
    }
}

/** The label of the stored preset; Custom for a picture no preset names. */
@StringRes
internal fun qualityLabel(preset: String): Int =
    qualityOptions()
        .firstOrNull { it.key == GraphicsQuality.normalise(preset) }
        ?.labelRes
        ?: R.string.graphics_quality_custom
