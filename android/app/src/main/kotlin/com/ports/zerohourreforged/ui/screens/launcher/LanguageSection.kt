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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.ports.zerohourreforged.AppLanguage
import com.ports.zerohourreforged.GameLanguage
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * The label of every language {@link GameLanguage} names, in its order: the resource sets spell each
 * name in the language the launcher is drawing itself in.  A language added to the engine without a
 * label here fails `Tools/verify-android-resources.py`, which reads both lists.
 */
private val LANGUAGE_LABELS = intArrayOf(
    R.string.language_english,
    R.string.language_turkish,
    R.string.language_german,
    R.string.language_ukrainian,
    R.string.language_russian,
    R.string.language_french,
    R.string.language_arabic,
    R.string.language_persian,
)

/**
 * The language: follow the device, or one of the eight the game itself has.
 *
 * <p>This is one choice for both screens.  The launcher has a translated resource set for every one
 * of the eight, so picking a language here changes the launcher and the menus the launcher leads
 * into together: the game reads the same value as its {@code TextLanguage} and as {@code -language}.
 * Every name in the list is a translated word - Deutsch reads "Englisch", Türkçe reads "Almanca" and
 * "Arapça" - so a player finds their own language written in the one they are reading;
 * {@link GameLanguage#LABELS} only stands in for a name this build has no label resource for.
 *
 * <p>A radio list rather than a segmented control: the labels are longer than the English ones, and
 * a list wraps without clipping at large font scales.  The whole row is the touch target and the
 * selected language is announced as a radio button, so the choice is usable with a screen reader and
 * with the system's RTL layout.
 */
@Composable
internal fun LanguageSection(
    current: String,
    onLanguageChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val labels = ArrayList<String>(GameLanguage.count())
    for (index in 0 until GameLanguage.count()) {
        if (index < LANGUAGE_LABELS.size) {
            labels.add(stringResource(LANGUAGE_LABELS[index]))
        } else {
            labels.add(GameLanguage.labelOf(index))
        }
    }
    val systemLabel = stringResource(R.string.language_system)
    val options = ArrayList<Pair<String, String>>(GameLanguage.count() + 1)
    options.add(AppLanguage.SYSTEM to systemLabel)
    for (index in 0 until GameLanguage.count()) {
        options.add(GameLanguage.nameOf(index) to labels[index])
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.tight),
    ) {
        options.forEach { (value, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MaterialTheme.spacing.touchTarget)
                    .selectable(
                        selected = current == value,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onLanguageChange(value) },
                    ),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = current == value, enabled = enabled, onClick = null)
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
