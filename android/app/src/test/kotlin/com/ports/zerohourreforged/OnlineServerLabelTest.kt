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

package com.ports.zerohourreforged

import com.ports.zerohourreforged.online.GameServer
import com.ports.zerohourreforged.ui.screens.launcher.serverLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * How the Online page names a server: the site's name and region, and nothing else.
 *
 * <p>The list and the Play section both name a server through [serverLabel], so these two rules hold
 * on both: one server reads the same in both places, and the host and port it is launched with never
 * reach the screen.
 */
class OnlineServerLabelTest {

    private fun server(name: String, region: String = "") = GameServer(
        name = name,
        region = region,
        host = "eu.zerohour.gg",
        port = 1337,
        online = true,
        pingMillis = 42,
    )

    @Test
    fun aServerIsNamedByItsNameAndItsRegion() {
        assertEquals("EU Central · Europe", serverLabel(server("EU Central", "Europe")))
        assertEquals("EU Central", serverLabel(server("EU Central")))
    }

    @Test
    fun theAddressItLaunchesWithIsNeverPartOfTheName() {
        for (region in listOf("", "Europe")) {
            val label = serverLabel(server("EU Central", region))
            assertFalse("the label prints the host: $label", label.contains("eu.zerohour.gg"))
            assertFalse("the label prints the port: $label", label.contains("1337"))
        }
    }
}
