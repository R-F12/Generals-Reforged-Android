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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.ports.zerohourreforged.GraphicsQuality
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * Each setting of the preset, on its own: the shadows, the ground's light, the water's edge and the
 * animations.
 *
 * <p>These are the rows the engine applies under its {@code Custom} preset, and only there - a named
 * preset's columns are applied over whatever the file holds.  So a change here is written as the
 * Custom preset, exactly as the game's own detail box does when one of its check boxes is clicked,
 * and the level above shows Custom from then on.
 *
 * <p>Every row is one the phone honours.  The settings a phone clamps to its own ceiling - the
 * particle cap, anisotropic filtering, the shadow map's resolution, multisampling, bloom and the
 * modern water - are not offered here: a level nothing applies is worse than no level at all.  The
 * game's own options page holds them, where the clamp is visible.
 *
 * <p>A check box is a [Switch] on a toggleable row, because it is one on/off setting.  The texture
 * detail is a dropdown, because it has three levels and the engine counts mip levels removed rather
 * than sharpness.
 *
 * @param choice the stored preset and its rows, as `Options.ini` records them.
 * @param onDetailChange called with the row's [GraphicsQuality.Detail.name] and its new value; the
 *   host writes the rows and the Custom preset with them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailsSection(
    choice: GraphicsQuality.Choice,
    onDetailChange: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
    ) {
        Text(
            text = stringResource(R.string.graphics_details_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        detailRows().forEach { row ->
            val detail = GraphicsQuality.detail(row.name) ?: return@forEach
            if (detail.entries() == 2) {
                DetailSwitchRow(
                    label = stringResource(row.labelRes),
                    description = stringResource(row.descriptionRes),
                    on = choice.value(row.name) != 0,
                    onChange = { onDetailChange(row.name, if (it) 1 else 0) },
                )
            } else {
                TextureRow(
                    label = stringResource(row.labelRes),
                    description = stringResource(row.descriptionRes),
                    value = choice.value(row.name),
                    onChange = { onDetailChange(row.name, it) },
                )
            }
        }
    }
}

/** One on/off row: its name, what it changes, and the switch the player flips. */
@Composable
private fun DetailSwitchRow(
    label: String,
    description: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MaterialTheme.spacing.touchTarget)
            .toggleable(
                value = on,
                role = Role.Switch,
                onValueChange = onChange,
            ),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** The texture row: three levels, sharpest first, in the engine's own numbers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextureRow(
    label: String,
    description: String,
    value: Int,
    onChange: (Int) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selected = GraphicsQuality.detail(TEXTURE_ROW)?.normalise(value) ?: value

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.tight),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = stringResource(textureLabel(selected)),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MaterialTheme.spacing.touchTarget)
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.exposedDropdownSize(),
            ) {
                textureOptions().forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(option.labelRes),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        onClick = {
                            expanded = false
                            if (option.value != selected) {
                                onChange(option.value)
                            }
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
    }
}

/** One row of the section: the model's name, its label and what it changes. */
internal data class DetailRow(
    val name: String,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int,
)

/** The texture row's name, whose three levels need the dropdown rather than a switch. */
internal const val TEXTURE_ROW = "textures"

/**
 * Every row of the section, in draw order.  Plain Kotlin so the host tests can assert the list the
 * screen builds without composing it, and so a row added to [GraphicsQuality] without a label here
 * is caught rather than silently dropped from the screen.
 */
internal fun detailRows(): List<DetailRow> = listOf(
    DetailRow(
        "shadows3d",
        R.string.graphics_details_shadows_3d,
        R.string.graphics_details_shadows_3d_description,
    ),
    DetailRow(
        "shadows2d",
        R.string.graphics_details_shadows_2d,
        R.string.graphics_details_shadows_2d_description,
    ),
    DetailRow(
        TEXTURE_ROW,
        R.string.graphics_details_textures,
        R.string.graphics_details_textures_description,
    ),
    DetailRow(
        "groundLighting",
        R.string.graphics_details_ground_lighting,
        R.string.graphics_details_ground_lighting_description,
    ),
    DetailRow(
        "waterEdge",
        R.string.graphics_details_water_edge,
        R.string.graphics_details_water_edge_description,
    ),
    DetailRow(
        "infantryShadows",
        R.string.graphics_details_infantry_shadows,
        R.string.graphics_details_infantry_shadows_description,
    ),
    DetailRow(
        "extraAnimations",
        R.string.graphics_details_extra_animations,
        R.string.graphics_details_extra_animations_description,
    ),
)

/** One entry of the texture dropdown: the engine's value and the label that is drawn. */
internal data class TextureOption(
    val value: Int,
    @StringRes val labelRes: Int,
)

/**
 * The texture levels, sharpest first.  {@code TextureReduction} counts the mip levels the game
 * throws away, so 0 is the full texture and 2 the smallest one the slider has.
 */
internal fun textureOptions(): List<TextureOption> = listOf(
    TextureOption(0, R.string.graphics_details_textures_high),
    TextureOption(1, R.string.graphics_details_textures_medium),
    TextureOption(2, R.string.graphics_details_textures_low),
)

/** The label of a stored texture level; the sharpest for a value no level has. */
@StringRes
internal fun textureLabel(value: Int): Int =
    textureOptions()
        .firstOrNull { it.value == value }
        ?.labelRes
        ?: R.string.graphics_details_textures_high
