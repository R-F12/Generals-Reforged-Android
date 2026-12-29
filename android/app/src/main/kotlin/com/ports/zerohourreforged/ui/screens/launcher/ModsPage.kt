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

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.components.InformationRow
import com.ports.zerohourreforged.ui.components.SecondaryActionButton
import com.ports.zerohourreforged.ui.components.SectionContainer
import com.ports.zerohourreforged.ui.components.StatusCard
import com.ports.zerohourreforged.ui.components.StatusTone
import com.ports.zerohourreforged.ui.theme.spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Mods page: the folders under USER_DATA_STORAGE/Mods, each with its cover, its switch and its
 * place in the order.
 *
 * <p>The page is the whole of the mod feature's face.  It says where a mod goes, shows what is
 * there, and lets the player turn one on and move it up or down; the switch and the order are what
 * the next start becomes ({@code -mod} per enabled folder, lowest priority first).  The top of the
 * list wins where two mods ship the same file, which is why the order is drawn rather than sorted.
 *
 * <p>Two facts the page states instead of leaving the player to discover them: the mods are read
 * from their own folder and never copied into the game's, and the online service stays off while
 * any mod is on.  The second is a rule of the build, not a preference - the launcher refuses an
 * online start and the engine drops the online switches of a modded run - so the page says so before
 * the player goes looking for the server list.
 *
 * @param state the scan and the player's choices, read by the host.
 * @param onToggle one mod's switch was flipped: its folder name, and the new value.
 * @param onMove one mod was asked to move: its folder name, and -1 for up or +1 for down.
 * @param onRefresh the folder should be read again.
 */
@Composable
internal fun ColumnScope.ModsPage(
    state: ModsUiState,
    onToggle: (String, Boolean) -> Unit,
    onMove: (String, Int) -> Unit,
    onRefresh: () -> Unit,
) {
    SectionContainer(title = stringResource(R.string.mods_title)) {
        ModsSummary(state = state)
        Text(
            text = stringResource(R.string.mods_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val folder = if (state.root.isEmpty()) {
            stringResource(R.string.mods_folder_unknown)
        } else {
            state.root
        }
        InformationRow(
            label = stringResource(R.string.mods_folder_label),
            value = folder,
            stacked = true,
        )
        SecondaryActionButton(
            text = stringResource(R.string.mods_refresh),
            onClick = onRefresh,
        )
    }

    if (state.anyEnabled) {
        StatusCard(
            tone = StatusTone.WARNING,
            title = stringResource(R.string.mods_online_off_title),
            detail = stringResource(R.string.mods_online_off_detail),
        )
    }

    if (state.items.isEmpty()) {
        SectionContainer(title = stringResource(R.string.mods_empty_title)) {
            Text(
                text = stringResource(R.string.mods_empty_detail, state.root),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    SectionContainer(title = stringResource(R.string.mods_list_title)) {
        state.items.forEachIndexed { index, item ->
            ModCard(
                item = item,
                position = index,
                last = index == state.items.lastIndex,
                onToggle = { enabled -> onToggle(item.folder, enabled) },
                onMove = { delta -> onMove(item.folder, delta) },
            )
        }
    }
}

/**
 * The count, on the one plate of colour the page leads with.
 *
 * <p>A gradient plate rather than a line of text, so the page opens on something that reads as the
 * application's own design rather than a settings form; the words stay a palette role's own
 * on-container colour, which is what keeps the contrast the rest of the launcher has.
 */
@Composable
private fun ModsSummary(state: ModsUiState) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(
                Brush.linearGradient(
                    listOf(
                        colors.primaryContainer,
                        colors.secondaryContainer.copy(alpha = SUMMARY_SECOND_STOP),
                    ),
                ),
            )
            .padding(
                horizontal = MaterialTheme.spacing.large,
                vertical = MaterialTheme.spacing.medium,
            ),
    ) {
        Column {
            Text(
                text = stringResource(R.string.mods_summary, state.items.size, state.enabledCount),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onPrimaryContainer,
            )
            Text(
                text = stringResource(R.string.mods_summary_detail),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onPrimaryContainer.copy(alpha = SUMMARY_DETAIL_ALPHA),
            )
        }
    }
}

/**
 * One mod: its cover, its name, what the engine would mount, its switch and its two moves.
 *
 * <p>The cover is a 16:9 plate, which is what makes a folder full of archives look like a shelf of
 * mods; a mod without a picture gets the same plate in the brand's gradient, so the row keeps its
 * height and the list keeps its rhythm.  The switch is
 * the row's own toggle - the whole row is not, because the row also carries two move buttons - and
 * the moves are disabled at the ends of the list rather than hidden, so the list never re-flows
 * under a finger.
 */
@Composable
private fun ModCard(
    item: ModsUiState.Item,
    position: Int,
    last: Boolean,
    onToggle: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (item.enabled) {
            colors.surfaceContainerHigh
        } else {
            colors.surfaceContainer
        },
    ) {
        Column {
            ModCover(item = item)
            Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val byline = modByline(item)
                        if (byline.isNotEmpty()) {
                            Text(
                                text = byline,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val switchLabel = stringResource(R.string.mods_enable)
                    Switch(
                        checked = item.enabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.semantics { contentDescription = switchLabel },
                    )
                }
                if (item.description.isNotEmpty()) {
                    Text(
                        text = item.description,
                        modifier = Modifier.padding(top = MaterialTheme.spacing.small),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = DESCRIPTION_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = if (item.ready) {
                        stringResource(R.string.mods_ready, item.archives, item.files)
                    } else {
                        stringResource(R.string.mods_not_ready)
                    },
                    modifier = Modifier.padding(top = MaterialTheme.spacing.small),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (item.ready) colors.onSurfaceVariant else colors.error,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val up = stringResource(R.string.mods_move_up)
                    IconButton(
                        onClick = { onMove(-1) },
                        enabled = position > 0,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowUp,
                            contentDescription = up,
                        )
                    }
                    val down = stringResource(R.string.mods_move_down)
                    IconButton(
                        onClick = { onMove(1) },
                        enabled = !last,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = down,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The mod's picture under a soft gradient, or the brand's gradient alone.
 *
 * <p>The bitmap is decoded off the main thread and only once per picture: a mod's cover is a file
 * the player copied in, and a shelf of them must not stall the first frame of the page.  A picture
 * that cannot be decoded is the same as none, which is why the placeholder is the fallback rather
 * than an error.
 */
@Composable
private fun ModCover(item: ModsUiState.Item) {
    val colors = MaterialTheme.colorScheme
    val fallback = Brush.linearGradient(listOf(colors.primary, colors.tertiaryContainer))
    val picture by produceState<ImageBitmap?>(initialValue = null, item.picturePath) {
        value = item.picturePath?.let { path ->
            withContext(Dispatchers.IO) { decodeCover(path) }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(COVER_ASPECT)
            .background(fallback),
    ) {
        val bitmap = picture
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        // A soft foot on the plate, so the art meets the card's own tone instead of a hard edge -
        // and no text over the picture: the name is the row's, drawn on the card's surface where
        // the palette's contrast rules hold whatever the photograph is.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colors.scrim.copy(alpha = SCRIM_TOP),
                            colors.scrim.copy(alpha = SCRIM_BOTTOM),
                        ),
                    ),
                ),
        )
    }
}

/** "<version> by <author>", or whichever of the two the manifest gave, or "". */
@Composable
private fun modByline(item: ModsUiState.Item): String = when {
    item.version.isEmpty() && item.author.isEmpty() -> ""
    item.author.isEmpty() -> item.version
    item.version.isEmpty() -> stringResource(R.string.mods_by_author, item.author)
    else -> stringResource(R.string.mods_by_author_version, item.author, item.version)
}

/**
 * A cover decoded to at most [COVER_MAX_PX] on its shorter side.
 *
 * <p>Sub-sampled while decoding rather than scaled afterwards: a player's cover can be any size,
 * and the row is a few hundred pixels wide.  Every failure - a file that is not an image, one that
 * was deleted between the scan and the decode - is "no picture", never a crash on a page.
 */
private fun decodeCover(path: String): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= COVER_MAX_PX
            && bounds.outHeight / (sample * 2) >= COVER_MAX_PX
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(path, options)?.asImageBitmap()
    } catch (error: Throwable) {
        null
    }
}

/** The cover plate's shape: wide, as the reference launcher's mod pictures are. */
private const val COVER_ASPECT = 16f / 9f

/** The shorter side a cover is decoded to; the row is narrower than this on every phone. */
private const val COVER_MAX_PX = 512

/** How much of the cover the scrim hides at its top and its bottom. */
private const val SCRIM_TOP = 0f
private const val SCRIM_BOTTOM = 0.35f

/** How much of the gradient's second colour the summary plate reaches. */
private const val SUMMARY_SECOND_STOP = 0.85f

/** The summary's second line, quieter than the count above it but still the palette's own text. */
private const val SUMMARY_DETAIL_ALPHA = 0.78f

/** A description longer than this is cut with an ellipsis rather than pushing the list down. */
private const val DESCRIPTION_LINES = 3
