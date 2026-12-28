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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.ui.theme.spacing

/**
 * The two profiles the footer links to.
 *
 * <p>The handles the footer prints are what the link addresses, so an address never reaches the
 * screen: a phone reads "Reda Fayez : RedaF12" and taps it, rather than reading a URL that wraps
 * over two lines at a large font scale.
 *
 * <p>`verify-android-resources.py` fails when either address is missing or is not the profile it
 * names, because a credits link is exactly the kind of constant that is edited once and never
 * tapped again.
 */
internal object Credits {
    const val DEVELOPER_PROFILE = "https://github.com/RedaF12"
    const val ENGINE_PROFILE = "https://github.com/olcayseygan"
}

/**
 * Who wrote the application and whose engine it runs on, at the bottom of the Home page.
 *
 * <p>Two credit lines, each a quiet caption over a link: the caption is a word a language changes
 * and comes from the resources, while the name and its handle are the same in every language. The
 * whole block is the tap target rather than the last few characters of a line, so a thumb reaches it
 * at any font scale, and the link is drawn in the primary colour with an underline - the two cues a
 * phone user reads as "this opens something", neither of which needs a separate button.
 *
 * <p>It is deliberately not a section: a section is a card of controls, and a footer that looked
 * like one would read as another thing to configure.
 *
 * @param onOpenProfile opens one of [Credits]' addresses in the platform browser.
 */
@Composable
internal fun CreditsFooter(
    onOpenProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.tight),
    ) {
        CreditLine(
            caption = stringResource(R.string.credits_developed_by),
            credit = stringResource(R.string.credits_developer_name),
            url = Credits.DEVELOPER_PROFILE,
            onOpenProfile = onOpenProfile,
        )
        CreditLine(
            caption = stringResource(R.string.credits_engine_by),
            credit = stringResource(R.string.credits_engine_name),
            url = Credits.ENGINE_PROFILE,
            onOpenProfile = onOpenProfile,
        )
    }
}

/**
 * One credit: what the person did, then their name and handle as the link.
 *
 * <p>Centred, so the footer sits the same way in a left-to-right and a right-to-left locale instead
 * of hanging off one edge.
 */
@Composable
private fun CreditLine(
    caption: String,
    credit: String,
    url: String,
    onOpenProfile: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MaterialTheme.spacing.touchTarget)
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button) { onOpenProfile(url) }
            .padding(vertical = MaterialTheme.spacing.tight),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = caption,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            text = credit,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            textDecoration = TextDecoration.Underline,
            textAlign = TextAlign.Center,
        )
    }
}
