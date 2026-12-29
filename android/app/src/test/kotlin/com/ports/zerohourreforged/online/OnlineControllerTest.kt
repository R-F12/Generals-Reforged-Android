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

import com.ports.zerohourreforged.NativeApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * The Online page's behaviour, driven end to end without a screen.
 *
 * <p>The transport and the pinger are stubs - the socket is not what is under test here,
 * [OnlineApiTest] covers the reading - but everything above them is the real code: the real store,
 * the real parsing, the real controller.  The scope, the dispatcher and the clock are injected so a
 * refresh runs to completion inside the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NativeApplication::class)
class OnlineControllerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val transport = StubTransport()
    private val pinger = StubPinger()
    private var now = FIXED_NOW
    private lateinit var store: OnlineServerStore
    private lateinit var controller: OnlineController

    private fun start() {
        start(OnlineSignInStore.of(null))
    }

    private fun start(signIn: OnlineSignInStore) {
        val context = RuntimeEnvironment.getApplication()
        store = OnlineServerStore(context)
        controller = OnlineController(
            context = context,
            store = store,
            api = OnlineApi(transport, BASE),
            pinger = pinger,
            signIn = signIn,
            clock = { now },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    @Test
    fun aRefreshReadsTheListAndMeasuresEveryServerOnIt() {
        start()
        transport.reply(TWO_SERVERS)
        pinger.reply("eu1.zerohour.gg", 38)
        pinger.reply("us1.zerohour.gg", 142)

        controller.refresh()

        val state = controller.state.value
        assertFalse(state.refreshing)
        assertNull(state.problem)
        assertTrue(state.read)
        assertEquals(listOf("eu1", "us1"), state.servers.map { it.name })
        assertEquals(listOf(38, 142), state.servers.map { it.pingMillis })
        // Nobody has chosen yet: the fastest usable one is offered.
        assertEquals("eu1", state.chosenName)
        assertEquals(9, state.servers.first().players)
        assertEquals(2, state.servers.first().games)
    }

    @Test
    fun aListPastSixteenServersIsMeasuredOnlyAsFarAsTheSixteenth() {
        start()
        val rows = (1..20).joinToString(",") { i ->
            """{"name":"s$i","host":"s$i.zerohour.gg","port":8095,"online":true}"""
        }
        transport.reply("[$rows]")
        for (i in 1..20)
            pinger.reply("s$i.zerohour.gg", 50)

        controller.refresh()

        val state = controller.state.value
        // The reference's cap (`Servers.MAX_PINGED`): a list past it is the site gone wrong rather
        // than a fleet, so the rows beyond it keep "no answer" and are never offered.
        assertEquals(16, pinger.asked.size)
        assertEquals((17..20).map { "s$it" }, state.servers.drop(16).map { it.name })
        assertEquals(listOf(-1, -1, -1, -1), state.servers.drop(16).map { it.pingMillis })
        assertEquals("s1", state.chosenName)
    }

    @Test
    fun aServerTheSiteCallsDownIsNotShown() {
        start()
        transport.reply(
            """[{"name":"down","host":"down.zerohour.gg","port":8095,"online":false},
                {"name":"up","host":"up.zerohour.gg","port":8095,"online":true}]""".trimIndent(),
        )
        pinger.reply("up.zerohour.gg", 60)

        controller.refresh()

        val state = controller.state.value
        // The site's online flag is its rule for a port: a row it calls down is not a server a
        // client may offer, so it is dropped whole rather than shown greyed out.
        assertEquals(listOf("up"), state.servers.map { it.name })
        assertEquals("up", state.chosenName)
        assertEquals(listOf("up.zerohour.gg"), pinger.asked)
    }

    @Test
    fun aServerInMaintenanceIsShownButNeverMeasuredOrChosen() {
        start()
        transport.reply(
            """[{"name":"work","host":"work.zerohour.gg","port":8095,"online":true,"maintenance":true},
                {"name":"up","host":"up.zerohour.gg","port":8095,"online":true}]""".trimIndent(),
        )
        pinger.reply("up.zerohour.gg", 60)

        controller.refresh()

        val state = controller.state.value
        // Maintenance is still online, so its row is read and shown; it is simply not accepting
        // players, which makes it neither measurable nor pickable.
        assertEquals(listOf("work", "up"), state.servers.map { it.name })
        assertEquals(-1, state.servers.first().pingMillis)
        assertTrue(state.servers.first().maintenance)
        assertEquals("up", state.chosenName)
        assertEquals(listOf("up.zerohour.gg"), pinger.asked)
    }

    @Test
    fun theServerThePlayerUsedLastIsChosenOverAFasterOne() {
        start()
        store.rememberServer("us1")
        transport.reply(TWO_SERVERS)
        pinger.reply("eu1.zerohour.gg", 20)
        pinger.reply("us1.zerohour.gg", 200)

        controller.refresh()

        assertEquals("us1", controller.state.value.chosenName)
        assertEquals("us1", controller.state.value.chosen?.name)
    }

    @Test
    fun choosingAServerRemembersItForTheNextVisit() {
        start()
        transport.reply(TWO_SERVERS)
        pinger.reply("eu1.zerohour.gg", 20)
        pinger.reply("us1.zerohour.gg", 200)
        controller.refresh()

        controller.choose(controller.state.value.servers.last())

        assertEquals("us1", controller.state.value.chosenName)
        assertEquals("us1", store.lastServer())
    }

    @Test
    fun aSiteThatDoesNotAnswerIsReportedAsUnreachable() {
        start()
        transport.fail()

        controller.refresh()

        val state = controller.state.value
        assertEquals(OnlineFailure.UNREACHABLE, state.problem?.kind)
        assertTrue(state.servers.isEmpty())
        assertNull(state.chosenName)
        assertFalse(state.read)
    }

    @Test
    fun aStatusThatIsNotSuccessIsReportedWithTheStatus() {
        start()
        transport.reply("maintenance", status = 503)

        controller.refresh()

        assertEquals(OnlineFailure.HTTP_STATUS, controller.state.value.problem?.kind)
        assertEquals("HTTP 503", controller.state.value.problem?.detail)
    }

    @Test
    fun anAnswerThatIsNotAListIsUnreadableRatherThanUnreachable() {
        start()
        transport.reply("<html>blocked</html>")

        controller.refresh()

        assertEquals(OnlineFailure.BAD_RESPONSE, controller.state.value.problem?.kind)
    }

    @Test
    fun anEmptyListIsSaidSoRatherThanShownAsAnEmptyPage() {
        start()
        transport.reply("[]")

        controller.refresh()

        assertEquals(OnlineFailure.NO_SERVERS, controller.state.value.problem?.kind)
        assertTrue(controller.state.value.servers.isEmpty())
        assertTrue("the list was read, it was just empty", controller.state.value.read)
    }

    @Test
    fun thePageReadsTheListOnceAndKeepsItWhileThePlayerIsAway() {
        start()
        transport.reply(TWO_SERVERS)
        pinger.reply("eu1.zerohour.gg", 20)
        pinger.reply("us1.zerohour.gg", 40)

        controller.start()
        controller.start()

        // One read for the two starts: the list is the controller's, not the composition's.
        assertEquals(1, transport.seen.size)
    }

    @Test
    fun aVisitAMinuteLaterReadsTheListAgain() {
        start()
        transport.reply(TWO_SERVERS)
        pinger.reply("eu1.zerohour.gg", 20)
        pinger.reply("us1.zerohour.gg", 40)
        controller.start()
        assertEquals(1, transport.seen.size)

        // Servers come and go: a list this old may point at a port that has closed.
        now += 61_000L
        controller.start()

        assertEquals(2, transport.seen.size)
    }

    @Test
    fun aSessionSignedInEarlierIsReadWhenThePageIsOpened() {
        val userData = folder.newFolder("user-data")
        writeToken(userData, "player@example.com")
        start(OnlineSignInStore.of(userData))
        transport.reply(TWO_SERVERS)
        pinger.reply("eu1.zerohour.gg", 38)

        controller.start()

        assertEquals("player@example.com", controller.state.value.signedInAs)
    }

    @Test
    fun aSessionSignedInWhileTheGameRanIsReadOnTheWayBack() {
        val userData = folder.newFolder("user-data")
        start(OnlineSignInStore.of(userData))
        transport.reply(TWO_SERVERS)
        controller.start()
        assertNull(controller.state.value.signedInAs)

        // The player signed in inside the game, which wrote the token: the launcher resumes on its
        // return to the foreground, and that is a refresh.
        writeToken(userData, "player@example.com")
        controller.refresh()

        assertEquals("player@example.com", controller.state.value.signedInAs)
    }

    @Test
    fun anInstallationWithNoSessionSaysSo() {
        start(OnlineSignInStore.of(null))
        transport.reply(TWO_SERVERS)

        controller.start()

        assertNull(controller.state.value.signedInAs)
    }

    @Test
    fun theAccountTheGameSignedInWithIsReadWithItsCard() {
        val userData = folder.newFolder("user-data")
        writeToken(userData, "player@example.com")
        writeStatus(userData, "state = signedin\nnick = Raptor\nrating = 1387\nwins = 74\nlosses = 54\n")
        start(OnlineSignInStore.of(userData))
        transport.reply(TWO_SERVERS)
        pinger.reply("eu1.zerohour.gg", 38)

        controller.start()

        val profile = controller.state.value.profile
        assertEquals(OnlineSignInState.SIGNED_IN, profile?.state)
        assertEquals("Raptor", profile?.nick)
        assertEquals(1387, profile?.rating)
        assertEquals("player@example.com", controller.state.value.signedInAs)
    }

    @Test
    fun aSignInThatFailedInsideTheGameIsReadOnTheWayBack() {
        val userData = folder.newFolder("user-data")
        start(OnlineSignInStore.of(userData))
        transport.reply(TWO_SERVERS)
        controller.start()
        assertNull(controller.state.value.profile)

        // The game's own login screen refused the account; the launcher says so rather than
        // promising a lobby the player never reached.
        writeStatus(userData, "state = failed\ncode = badpassword\n")
        controller.refresh()

        assertEquals(OnlineSignInState.FAILED, controller.state.value.profile?.state)
        assertEquals("badpassword", controller.state.value.profile?.code)
    }

    @Test
    fun aSignedOutPhoneShowsNoAccount() {
        val userData = folder.newFolder("user-data")
        writeStatus(userData, "state = signedout\n")
        start(OnlineSignInStore.of(userData))
        transport.reply(TWO_SERVERS)

        controller.start()

        assertEquals(OnlineSignInState.SIGNED_OUT, controller.state.value.profile?.state)
        assertNull(controller.state.value.profile?.nick)
        assertNull(controller.state.value.signedInAs)
    }

    @Test
    fun signingOutForgetsTheSavedSessionAndTheAccount() {
        val userData = folder.newFolder("user-data")
        writeToken(userData, "player@example.com")
        writeLogin(userData, "lastEmail = player@example.com\nlastName = Raptor\nuseProfiles = yes\n")
        writeStatus(userData, "state = signedin\nnick = Raptor\nrating = 1387\n")
        start(OnlineSignInStore.of(userData))
        transport.reply(TWO_SERVERS)
        controller.start()
        assertEquals("player@example.com", controller.state.value.signedInAs)

        controller.signOut()

        val state = controller.state.value
        assertNull(state.signedInAs)
        assertNull(state.account)
        // The page re-reads the files, which now say signed out instead of naming a player who
        // ended the session.
        assertEquals(OnlineSignInState.SIGNED_OUT, state.profile?.state)
        assertFalse(state.signOutFailed)
        assertFalse(state.canSignOut)
        assertFalse(tokenFile(userData).readText().contains("player@example.com"))
        assertFalse(loginFile(userData).readText().contains("lastEmail = player@example.com"))
        assertTrue(statusFile(userData).readText().contains("state = signedout\n"))
    }

    @Test
    fun aSignOutWithoutStorageSaysItFailed() {
        start(OnlineSignInStore.of(null))
        transport.reply(TWO_SERVERS)

        controller.start()
        controller.signOut()

        assertTrue(controller.state.value.signOutFailed)
        assertFalse(controller.state.value.signingOut)
    }

    private fun tokenFile(userData: File): File =
        File(File(userData, OnlineSignInStore.TOKEN_DIRECTORY), OnlineSignInStore.TOKEN_FILE)

    private fun loginFile(userData: File): File = File(userData, OnlineSignInStore.LOGIN_FILE)

    private fun statusFile(userData: File): File =
        File(File(userData, OnlineSignInStore.TOKEN_DIRECTORY), OnlineSignInStore.STATUS_FILE)

    private fun writeLogin(userData: File, text: String) {
        loginFile(userData).writeText(text)
    }

    private fun writeStatus(userData: File, text: String) {
        val file = statusFile(userData)
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun writeToken(userData: File, login: String) {
        val file = tokenFile(userData)
        file.parentFile?.mkdirs()
        file.writeText("$login = 0123456789abcdef\n")
    }

    private class StubTransport : HttpTransport {
        private var answer: HttpResponse? = null
        private var broken = false
        val seen = ArrayList<String>()

        fun reply(body: String, status: Int = 200) {
            answer = HttpResponse(status, body)
        }

        fun fail() {
            broken = true
        }

        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            seen.add(url)
            if (broken) throw IOException("no route to host")
            return answer ?: throw IOException("no answer configured")
        }

        override fun post(url: String, body: String, headers: Map<String, String>): HttpResponse =
            get(url, headers)
    }

    private class StubPinger : ServerPinger {
        private val answers = HashMap<String, Int>()
        val asked = ArrayList<String>()

        fun reply(host: String, millis: Int) {
            answers[host] = millis
        }

        override suspend fun ping(host: String, port: Int): Int {
            asked.add(host)
            return answers[host] ?: -1
        }
    }

    private companion object {
        const val BASE = "https://zerohour.gg/api/online/servers"
        const val FIXED_NOW = 1_700_000_000_000L
        const val TWO_SERVERS =
            """[{"name":"eu1","region":"eu","host":"eu1.zerohour.gg","port":8095,
                "players":9,"games":2,"queue":0,"online":true,"maintenance":false},
                {"name":"us1","region":"us","host":"us1.zerohour.gg","port":8095,
                "players":4,"games":1,"queue":0,"online":true,"maintenance":false}]"""
    }
}
