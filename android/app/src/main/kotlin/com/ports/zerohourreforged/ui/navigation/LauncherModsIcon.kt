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

package com.ports.zerohourreforged.ui.navigation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The Mods destination's icon: three stacked plates, the way a mod sits over the game.
 *
 * <p>Material's `icons-core` set has no puzzle piece and no stack, and `icons-extended` would add a
 * whole generated library for one glyph, so it is drawn here on the same 24-unit grid the core icons
 * use.  A stroked drawing rather than a filled one: three filled plates at 24 units read as a blob,
 * while the outlines read as layers at the bar's 21dp.  The bar tints the whole vector, so the colour
 * is a placeholder.
 */
internal val LauncherModsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "LauncherMods",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round,
        ) {
            // The top plate, the one the player turns on.
            moveTo(12f, 3f)
            lineTo(20f, 7f)
            lineTo(12f, 11f)
            lineTo(4f, 7f)
            close()
            // The two plates it sits over.
            moveTo(4f, 12f)
            lineTo(12f, 16f)
            lineTo(20f, 12f)
            moveTo(4f, 16.5f)
            lineTo(12f, 20.5f)
            lineTo(20f, 16.5f)
        }
    }.build()
}
