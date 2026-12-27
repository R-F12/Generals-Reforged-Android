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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ports.zerohourreforged.GraphicsQuality
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * The game's own detail preset: Low, Medium, High or Ultra.
 *
 * <p>A dropdown for the same reason the render size and the screen fit are ones - one field names
 * the current choice in a line - and the entries come from [GraphicsQuality], which is the table
 * the engine's {@code StaticGameLOD} line is written from.  The rows under it in the Details section
 * are what each preset means; picking a preset here is the engine's own "detail level" box, and the
 * game's options page shows the same level and can change it back.
 *
 * <p>Custom is not offered, because it is not a choice: it is what the picture becomes once a row in
 * the Details section differs from the preset's own.  It is still what the field shows in that case,
 * so a player who has moved a row sees why the level no longer names a preset.
 *
 * @param choice the stored preset and rows, as `Options.ini` records them.
 * @param onPresetChange called with the newly chosen preset; the host writes it and its rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QualitySection(
    choice: GraphicsQuality.Choice,
    onPresetChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = GraphicsQuality.normalise(choice.preset)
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
                qualityOptions().forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(option.labelRes),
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

/** One entry of the dropdown: the value that is stored and the label that is drawn. */
internal data class QualityOption(
    val key: String,
    @StringRes val labelRes: Int,
)

/**
 * Every preset the dropdown offers, fastest first.  Plain Kotlin so the host tests can assert the
 * list the screen builds without composing it.
 */
internal fun qualityOptions(): List<QualityOption> = listOf(
    QualityOption(GraphicsQuality.LOW, R.string.graphics_quality_low),
    QualityOption(GraphicsQuality.MEDIUM, R.string.graphics_quality_medium),
    QualityOption(GraphicsQuality.HIGH, R.string.graphics_quality_high),
    QualityOption(GraphicsQuality.ULTRA, R.string.graphics_quality_ultra),
)

/** The label of the stored preset; Custom for a picture no preset names. */
@StringRes
internal fun qualityLabel(preset: String): Int =
    qualityOptions()
        .firstOrNull { it.key == GraphicsQuality.normalise(preset) }
        ?.labelRes
        ?: R.string.graphics_quality_custom
