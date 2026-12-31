/*
 * ModsSection for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */

package com.ports.zerohourreforged.ui.screens.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.components.SecondaryActionButton
import com.ports.zerohourreforged.ui.components.SectionContainer
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * One mod the launcher found, as the Home page draws it.
 *
 * <p>[name] is the entry's own folder or archive name and the key its place is stored under;
 * [title] is what the player reads - the mod's own {@code mod.json} name and version when it has
 * one; [enginePath] is what the game is told, and is drawn under the title so a player can match a
 * row to a folder in a file manager; [order] is its place in the load stack, 1 first, or 0 when the
 * next start does not load it.
 */
internal data class LauncherMod(
    val name: String,
    val title: String,
    val enginePath: String,
    val enabled: Boolean,
    val order: Int = 0,
)

/**
 * The Home page's mod list: every folder and {@code .big} archive in the user-data folder, the
 * ticked ones first and in the order they load, each with the switch that loads it at the next start
 * and the arrows that move it in the stack.
 *
 * <p>It sits under the launch switches because it is one: a ticked mod becomes {@code -mod <path>} on
 * the command line, and the engine reads it while it parses that line, so the choice applies to the
 * next start and not to a game already running.  The order is the merge order rather than a display
 * order - the engine loads each mod over the ones before it, so where two mods ship the same file the
 * one lower in the list is the one the player sees - and that is what the numbers and the arrows are
 * for.  The folder is named on the page: a player copies a mod there with the file manager the phone
 * came with, and the path is the only way to say where "there" is.  Refresh re-reads the folder, for a
 * mod copied in while the launcher was in front.
 *
 * @param mods the mods in the folder: the ticked ones in load order, then the rest by title.
 * @param folderPath the folder the mods are read from, or null when shared storage is unavailable.
 * @param onModChange a mod's switch was flipped; the host stores it for the next launch.
 * @param onModMove a mod's arrow was tapped: -1 towards the base game, +1 towards the top of the stack.
 * @param onModsClear every tick was taken off in one tap.
 * @param onRefresh re-reads the folder.
 * @param onImportArchive opens the system file picker for a `.zip` or a `.big`; the host copies what
 *   the player picks into the folder above, under its own name.
 * @param onImportFolder opens the folder browser for a mod that is a folder tree.
 * @param note what the last import answered, or null when it has nothing to say.
 * @param busy true while an import runs, which disables every button on the card.
 */
@Composable
internal fun ModsSection(
    mods: List<LauncherMod>,
    folderPath: String?,
    onModChange: (String, Boolean) -> Unit,
    onModMove: (String, Int) -> Unit = { _, _ -> },
    onModsClear: () -> Unit = {},
    onRefresh: () -> Unit,
    onImportArchive: () -> Unit = {},
    onImportFolder: () -> Unit = {},
    note: String? = null,
    busy: Boolean = false,
) {
    val ticked = mods.count { it.enabled }
    SectionContainer(title = stringResource(R.string.home_mods_title)) {
        Text(
            text = stringResource(R.string.home_mods_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (folderPath != null) {
            Text(
                text = stringResource(R.string.home_mods_folder, folderPath),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The order rule and the online rule in one line: both are about the command line the list
        // builds, and a player reading the list is the player who needs them.
        Text(
            text = stringResource(R.string.home_mods_order_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (mods.isEmpty()) {
            Text(
                text = stringResource(R.string.home_mods_empty),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        for (mod in mods) {
            ModRow(
                mod = mod,
                last = ticked,
                enabled = !busy,
                onCheckedChange = { onModChange(mod.name, it) },
                onMove = { delta -> onModMove(mod.name, delta) },
            )
        }
        // One tap for "back to the stock game", which is what a player wants before a start that
        // must match someone else's files exactly.
        if (ticked > 0) {
            SecondaryActionButton(
                text = stringResource(R.string.home_mods_clear),
                onClick = onModsClear,
                modifier = Modifier.padding(top = MaterialTheme.spacing.small),
                enabled = !busy,
            )
        }
        // Copying a mod in is what the list is for, so the two ways to do it sit above the refresh:
        // a zip or a .big from anywhere the phone can read, and a folder tree that is already
        // unpacked. Both land in the folder named above, under the name the import gave them.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MaterialTheme.spacing.small),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            SecondaryActionButton(
                text = stringResource(R.string.mods_import_zip),
                onClick = onImportArchive,
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
            SecondaryActionButton(
                text = stringResource(R.string.mods_import_folder),
                onClick = onImportFolder,
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
        }
        SecondaryActionButton(
            text = stringResource(R.string.home_mods_refresh),
            onClick = onRefresh,
            modifier = Modifier.padding(top = MaterialTheme.spacing.small),
            enabled = !busy,
        )
        if (note != null) {
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MaterialTheme.spacing.small),
            )
        }
    }
}

/**
 * One mod: the whole row toggles it, so the tap target is the row rather than the box.
 *
 * <p>The engine path is drawn under the title because two mods can share a title - the same mod
 * installed twice at different versions - and the path is what tells them apart.  A ticked mod also
 * carries its place in the stack and the two arrows that move it: the arrow towards the base game is
 * dead on the first row and the other on the last, so the ends of the stack say so by themselves.
 */
@Composable
private fun ModRow(
    mod: LauncherMod,
    last: Int,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = mod.enabled,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = MaterialTheme.spacing.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = mod.enabled, onCheckedChange = null, enabled = enabled)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = mod.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = mod.enginePath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (mod.enabled) {
            Text(
                text = "#" + mod.order,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            MoveButton(
                up = true,
                enabled = enabled && mod.order > 1,
                onClick = { onMove(-1) },
            )
            MoveButton(
                up = false,
                enabled = enabled && mod.order < last,
                onClick = { onMove(1) },
            )
        }
    }
}

/** One arrow of a row: up is one place towards the base game, down is one towards the top. */
@Composable
private fun MoveButton(up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            imageVector = if (up) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = stringResource(
                if (up) R.string.home_mods_move_up else R.string.home_mods_move_down,
            ),
        )
    }
}
