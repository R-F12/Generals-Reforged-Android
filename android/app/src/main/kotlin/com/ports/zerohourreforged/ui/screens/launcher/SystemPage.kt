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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.components.HelpTopic
import com.ports.zerohourreforged.ui.components.SecondaryActionButton
import com.ports.zerohourreforged.ui.components.SectionContainer
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * The launcher's System page: what this device can do and how the renderers behave on it.
 *
 * <p>Its own destination rather than a section of Help. The compatibility screen is not help text -
 * it runs real checks against the device and answers whether this phone can run the game - and
 * keeping it under Help made it read as documentation instead of a diagnostic. Help keeps what a
 * player reads (how to choose the folder, where the logs are); this page holds what a player opens
 * when they need to know what the device can do.
 *
 * <p>Two sections, in the order a failure is investigated: first what the game needs from the
 * device, then whether each renderer in this APK can actually draw a frame on it. The tests came
 * here from the Graphics page: a test starts the engine in its own process and presents one frame,
 * which answers a question about the device rather than setting anything the game draws with - and
 * on the Graphics page it read as one more preference under the render size.
 *
 * <p>The button opens the existing [com.ports.zerohourreforged.CompatibilityActivity] through the
 * Activity's [onShowRequirements] callback, so the compatibility checks themselves are unchanged:
 * this page moves the entry point, not the implementation.
 *
 * @param onShowRequirements opens the compatibility screen.
 * @param backends the renderers this APK contains, each of which has its own test.
 * @param results each backend's stored test report, keyed by backend.
 * @param testing the backend whose test is running, or null.
 * @param onTestGraphics called with the backend whose test button was pressed.
 */
@Composable
internal fun ColumnScope.SystemPage(
    onShowRequirements: () -> Unit,
    backends: List<String>,
    results: Map<String, String>,
    testing: String?,
    onTestGraphics: (String) -> Unit,
) {
    SectionContainer(
        title = stringResource(R.string.compat_title),
        help = HelpTopic(
            title = R.string.help_requirements_title,
            body = R.string.help_requirements_body,
        ),
    ) {
        // The paragraph and the action are one subject, but a button directly under a paragraph
        // reads as part of it; the extra gap separates the explanation from the control.
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium)) {
            Text(
                text = stringResource(R.string.system_requirements_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SecondaryActionButton(
                text = stringResource(R.string.system_requirements_action),
                onClick = onShowRequirements,
            )
        }
    }

    SectionContainer(title = stringResource(R.string.graphics_tests_title)) {
        GraphicsTestsSection(
            backends = backends,
            results = results,
            testing = testing,
            onTest = onTestGraphics,
        )
    }
}
