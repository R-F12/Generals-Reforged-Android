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

package com.ports.zerohourreforged.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * How long this phone takes to reach a game server, measured rather than guessed.
 *
 * <p>A TCP connect to the server's own port, as the reference does (`Servers.pingOne`): the game
 * speaks its own protocol on that port, so a completed handshake is the honest answer to "can this
 * phone play here", and the time it took is the ping the reference shows.  Nothing is sent on the
 * connection and it is closed at once.
 */
internal interface ServerPinger {
    /** Milliseconds to [host]:[port], or -1 when it did not answer inside the timeout. */
    suspend fun ping(host: String, port: Int): Int
}

/**
 * [ServerPinger] over a plain socket.
 *
 * <p>The timeout is the reference's three seconds: a server that has not answered by then is one a
 * player would be waiting on, and the page has others to offer.
 */
internal class TcpServerPinger(
    private val timeoutMillis: Int = 3_000,
    private val nanoTime: () -> Long = System::nanoTime,
) : ServerPinger {

    override suspend fun ping(host: String, port: Int): Int = withContext(Dispatchers.IO) {
        // The game speaks IPv4 only, so the reference resolves the name to an IPv4 address before
        // it measures (`Servers.pingOne`), and the lookup is not part of the number.
        val address = try {
            InetAddress.getAllByName(host).firstOrNull { it is Inet4Address }
        } catch (e: IOException) {
            null
        } ?: return@withContext -1
        val started = nanoTime()
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(address, port), timeoutMillis)
            }
            ((nanoTime() - started) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (e: IOException) {
            // Not answering is an answer: -1 is what the page shows as "no answer".
            -1
        } catch (e: IllegalArgumentException) {
            // A port the socket refuses to carry is the same case.
            -1
        }
    }
}
