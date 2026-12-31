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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.ports.zerohourreforged.FrameRateLimits
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.theme.spacing
import kotlin.math.roundToInt

/**
 * The picture cap: the fastest the game may draw, on one bar.
 *
 * <p>The engine paces every pass of both renderers against `FrameRateLimit`, and `Options.ini` stores
 * the level rather than the rate, so the bar moves along [FrameRateLimits]' own positions - 144, 120,
 * 90, 60 then 30 - and writes the level it lands on. The list is the engine's phone box
 * (`ThePhoneFrameRateLimitEntries`), so nothing here can ask for a rate the game would clamp away.
 *
 * <p>It is one bar and not five boxes because the choice is one number on a scale: a phone that holds
 * 90 comfortably is asked for 120 by a list, and a bar answers "how much" rather than "which one".
 * The rate it stands at is written beside it, because a position on a bar does not name a number.
 *
 * <p>The value is not held here: [level] is what the engine's file says, so reopening the page shows
 * the saved cap, and [onLevelChange] is the only way it changes.
 *
 * @param level the stored `FrameRateLimit` level, one of [FrameRateLimits]' own.
 * @param onLevelChange called with the newly chosen level; the host writes it.
 */
@Composable
internal fun FrameRateSection(
    level: Int,
    onLevelChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entry = FrameRateLimits.entryOf(level)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Text(
            text = stringResource(R.string.graphics_frame_rate_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.graphics_frame_rate_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.graphics_frame_rate_value, FrameRateLimits.rateAt(entry)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = entry.toFloat(),
            onValueChange = { onLevelChange(FrameRateLimits.levelAt(it.roundToInt())) },
            valueRange = 0f..(FrameRateLimits.entries() - 1).toFloat(),
            // Material counts the stops between the two ends, the ladder counts its positions.
            steps = FrameRateLimits.entries() - 2,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.graphics_frame_rate_fastest),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.graphics_frame_rate_slowest),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
    }
}
