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

import com.ports.zerohourreforged.ModsCatalog

/**
 * Everything the Mods page draws, as plain values.
 *
 * <p>Like [LauncherUiState], the screen only draws this: the host scans the folder, keeps the
 * player's switches and order, and hands the answer over.  Nothing here reads storage, so a page
 * cannot disagree with what the engine will actually be started with.
 *
 * <p>The list is in the player's order, the entry at the top first - the one that wins where two
 * mods ship the same file.
 */
internal data class ModsUiState(
    /** The folder the mods are read from, for the page to name; "" when the phone has none. */
    val root: String = "",
    /** Every mod in the folder, in the player's order. */
    val items: List<Item> = emptyList(),
) {

    /** One mod folder, as the page draws it. */
    internal data class Item(
        /** The folder's own name, which is how the switch and the order are remembered. */
        val folder: String,
        val name: String,
        val version: String,
        val author: String,
        val description: String,
        /** The cover picture's path, or null when the folder has none. */
        val picturePath: String?,
        /** How many .big archives it holds, and how many other files. */
        val archives: Int,
        val files: Int,
        /** Whether the engine would find anything to mount. */
        val ready: Boolean,
        val enabled: Boolean,
    )

    /** How many mods are on. */
    val enabledCount: Int get() = items.count { it.enabled }

    /** Whether any mod is on, which is what keeps the online service off for the next start. */
    val anyEnabled: Boolean get() = items.any { it.enabled }

    companion object {
        /** The page's state from the catalogue's own list. */
        fun of(root: String, mods: List<ModsCatalog.Mod>): ModsUiState = ModsUiState(
            root = root,
            items = mods.map { mod ->
                Item(
                    folder = mod.folder,
                    name = mod.name,
                    version = mod.version,
                    author = mod.author,
                    description = mod.description,
                    picturePath = mod.picture?.absolutePath,
                    archives = mod.archives,
                    files = mod.files,
                    ready = mod.ready(),
                    enabled = mod.enabled,
                )
            },
        )
    }
}
