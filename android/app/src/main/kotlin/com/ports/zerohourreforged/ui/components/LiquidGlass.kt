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

package com.ports.zerohourreforged.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * The numbers every sheet of glass in the launcher is drawn from.
 *
 * <p>One recipe, three uses: a section card, a primary action and a secondary action differ in
 * elevation and in how much of the accent they wash into the pane, not in how the glass itself is
 * made. The fill runs from [GLASS_FILL_TOP_DARK] at the top edge down to [GLASS_FILL_BOTTOM_DARK] in
 * the dark scheme, and from [GLASS_FILL_TOP_LIGHT] to [GLASS_FILL_BOTTOM_LIGHT] in the light one:
 * high transparency on purpose, because the footage behind the launcher is what the finish is for,
 * and the rim and the specular band are what give the pane its edge rather than the fill.
 *
 * <p>The transparency is bounded by contrast, not by taste. `WcagContrastTest` composes a label
 * against the glass over the washed frame - the brightest frame in the dark scheme, the darkest in
 * the light one - and the thinnest stop still clears 4.5:1 for every text role the pane draws: at
 * the bottom edge, 9.9:1 for `onSurface` and 5.8:1 for `error` in the dark scheme, 11.5:1 and 5.2:1
 * in the light one.
 */
internal const val GLASS_FILL_TOP_DARK = 0.30f

/** The fill at the bottom edge in the dark scheme: the thin end of the same pane. */
internal const val GLASS_FILL_BOTTOM_DARK = 0.10f

/** The fill at the top edge in the light scheme. */
internal const val GLASS_FILL_TOP_LIGHT = 0.42f

/** The fill at the bottom edge in the light scheme. */
internal const val GLASS_FILL_BOTTOM_LIGHT = 0.16f

/**
 * The top rim: white in the dark scheme, where the light falls on the pane from above, and the
 * outline colour in the light one, where a white hairline on a near-white pane would draw nothing.
 */
internal const val GLASS_RIM_TOP_DARK = 0.42f
internal const val GLASS_RIM_TOP_LIGHT = 0.60f

/** The bottom rim, in the accent: the lit edge that tells glass from a flat fill. */
internal const val GLASS_RIM_BOTTOM = 0.42f

/** The specular band across the pane: white in the dark scheme, the outline colour in the light. */
internal const val GLASS_SHEEN_TOP = 0.16f
internal const val GLASS_SHEEN_BOTTOM = 0.05f

/** The shadow under a pane, coloured with the accent so the glass sits in its own light. */
internal const val GLASS_GLOW_DARK = 0.34f
internal const val GLASS_GLOW_LIGHT = 0.22f

/** How far a pane stands off the ground, and the two action heights above it. */
private val GLASS_ELEVATION = 8.dp
private val GLASS_PRIMARY_ELEVATION = 12.dp
private val GLASS_SECONDARY_ELEVATION = 6.dp

/** How much of the accent a primary action washes into its glass, and a secondary's quieter share. */
private const val GLASS_PRIMARY_WASH = 0.18f
private const val GLASS_SECONDARY_WASH = 0.08f

/** One sheet of glass, resolved for the scheme on screen. */
private class GlassColors(
    val fillTop: Color,
    val fillBottom: Color,
    val rimTop: Color,
    val rimBottom: Color,
    val sheenTop: Color,
    val sheenBottom: Color,
    val glow: Color,
)

@Composable
private fun glassColors(accent: Color = MaterialTheme.colorScheme.primary): GlassColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    return GlassColors(
        fillTop = scheme.surface.copy(
            alpha = if (dark) GLASS_FILL_TOP_DARK else GLASS_FILL_TOP_LIGHT,
        ),
        fillBottom = scheme.surface.copy(
            alpha = if (dark) GLASS_FILL_BOTTOM_DARK else GLASS_FILL_BOTTOM_LIGHT,
        ),
        rimTop = if (dark) {
            Color.White.copy(alpha = GLASS_RIM_TOP_DARK)
        } else {
            scheme.outlineVariant.copy(alpha = GLASS_RIM_TOP_LIGHT)
        },
        rimBottom = accent.copy(alpha = GLASS_RIM_BOTTOM),
        sheenTop = (if (dark) Color.White else scheme.outlineVariant)
            .copy(alpha = GLASS_SHEEN_TOP),
        sheenBottom = (if (dark) Color.White else scheme.outlineVariant)
            .copy(alpha = GLASS_SHEEN_BOTTOM),
        glow = accent.copy(alpha = if (dark) GLASS_GLOW_DARK else GLASS_GLOW_LIGHT),
    )
}

/**
 * The pane's fill, top to bottom, with an optional accent wash pooled at its foot.
 *
 * <p>[Brush.verticalGradient] and not a linear gradient with hand-written endpoints: the brush is
 * sized to the bounds it draws into, which is the only way the falloff knows where the pane ends.
 */
private fun fillBrush(colors: GlassColors, wash: Color? = null): Brush =
    if (wash == null) {
        Brush.verticalGradient(listOf(colors.fillTop, colors.fillBottom))
    } else {
        Brush.verticalGradient(listOf(colors.fillTop, colors.fillBottom, wash))
    }

/** The rim, lit at the top and accent at the foot, across the whole pane. */
private fun rimBrush(colors: GlassColors): Brush = Brush.linearGradient(
    colors = listOf(colors.rimTop, colors.rimBottom),
    start = Offset.Zero,
    end = Offset.Infinite,
)

/** The specular band: one diagonal pass of light, from the top-left corner to the bottom-right. */
private fun sheenBrush(colors: GlassColors): Brush = Brush.linearGradient(
    colors = listOf(colors.sheenTop, Color.Transparent, colors.sheenBottom),
    start = Offset.Zero,
    end = Offset.Infinite,
)

/**
 * A translucent pane with a bright rim and a soft sheen: the liquid-glass replacement for a filled
 * surface.
 *
 * <p>Deliberately not a true backdrop blur. A real refraction needs the content behind the pane,
 * which on Android means a `RenderEffect` over a captured backdrop - API 31 and up, and a separate
 * capture per frame - so this draws the glass from the theme's own surface and background instead.
 * The result is the same read at arm's length: the pane is see-through enough to belong to the
 * background, the top rim catches the light, and the bottom edge picks up the accent.
 *
 * <p>The fill, the rim, the sheen and the glow are [GlassColors], shared with [GlassActionButton],
 * so a card and the buttons under it are the same sheet of glass at two heights. The sheen is drawn
 * under the content, so it never lightens a label.
 */
@Composable
internal fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    content: @Composable BoxScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val glass = glassColors()

    Box(
        modifier = modifier
            .shadow(
                elevation = GLASS_ELEVATION,
                shape = shape,
                clip = false,
                ambientColor = glass.glow,
                spotColor = glass.glow,
            )
            .clip(shape)
            .background(fillBrush(glass))
            .background(sheenBrush(glass))
            .border(width = 1.dp, brush = rimBrush(glass), shape = shape),
    ) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            content()
        }
    }
}

/**
 * The liquid-glass action button: a glass pane with the same geometry and semantics as
 * [PrimaryActionButton] and [SecondaryActionButton].
 *
 * <p>The glass is the same [GlassColors] a section card is drawn from; what a primary action adds is
 * height ([GLASS_PRIMARY_ELEVATION] against a secondary's [GLASS_SECONDARY_ELEVATION]) and a wash of
 * the brand accent pooled at the foot of the pane, so the button still reads as the one action the
 * page exists for without losing the transparency. The label is
 * [androidx.compose.material3.ColorScheme.onSurface] in both variants, because the pane is
 * translucent over the theme's own background and that pair is the one the palette guarantees; the
 * accent moves to the icon, the rim and the glow.
 *
 * <p>While [busy] the label is replaced by a spinner but kept in the semantics, exactly as the
 * Material button does, so a screen reader still names the action while it runs.
 */
@Composable
internal fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    icon: ImageVector? = null,
    primary: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val tint = if (primary) scheme.primary else scheme.secondary
    val glass = glassColors(tint)
    val wash = tint.copy(
        alpha = if (primary) GLASS_PRIMARY_WASH else GLASS_SECONDARY_WASH,
    )
    val active = enabled && !busy
    val progressDescription = stringResource(R.string.action_in_progress)

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && active) 0.975f else 1f,
        label = "glassButtonPress",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MaterialTheme.spacing.touchTarget)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (active) 1f else 0.45f
            }
            .shadow(
                elevation = if (primary) GLASS_PRIMARY_ELEVATION else GLASS_SECONDARY_ELEVATION,
                shape = shape,
                clip = false,
                ambientColor = glass.glow,
                spotColor = glass.glow,
            )
            .clip(shape)
            .background(fillBrush(glass, wash))
            .background(sheenBrush(glass))
            .border(width = 1.dp, brush = rimBrush(glass), shape = shape)
            .clickable(
                enabled = active,
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(
                horizontal = MaterialTheme.spacing.large,
                vertical = MaterialTheme.spacing.medium,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(18.dp)
                        .semantics { contentDescription = progressDescription },
                    strokeWidth = 2.dp,
                    color = scheme.onSurface,
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (primary) tint else scheme.onSurface,
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
            )
        }
    }
}
