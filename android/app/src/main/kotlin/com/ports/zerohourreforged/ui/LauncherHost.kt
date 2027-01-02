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

package com.ports.zerohourreforged.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ports.zerohourreforged.AppLanguage
import com.ports.zerohourreforged.AppStorage
import com.ports.zerohourreforged.BuildConfig
import com.ports.zerohourreforged.CameraLimits
import com.ports.zerohourreforged.DisplayScaling
import com.ports.zerohourreforged.DisplayResolution
import com.ports.zerohourreforged.FrameRateLimits
import com.ports.zerohourreforged.GameOptionsFile
import com.ports.zerohourreforged.GraphicsBackendValue
import com.ports.zerohourreforged.GraphicsQuality
import com.ports.zerohourreforged.GraphicsSettings
import com.ports.zerohourreforged.LaunchOptions
import com.ports.zerohourreforged.Mods
import com.ports.zerohourreforged.ModsStore
import com.ports.zerohourreforged.OnlineAccountFile
import com.ports.zerohourreforged.OnlineSignInActivity
import com.ports.zerohourreforged.R
import com.ports.zerohourreforged.online.GameServer
import com.ports.zerohourreforged.online.OnlineController
import com.ports.zerohourreforged.online.OnlineService
import com.ports.zerohourreforged.ui.screens.launcher.LauncherMod
import com.ports.zerohourreforged.ui.screens.launcher.LauncherScreen
import com.ports.zerohourreforged.ui.screens.launcher.LauncherStatus
import com.ports.zerohourreforged.ui.screens.launcher.LauncherUiState
import com.ports.zerohourreforged.ui.screens.splash.SplashIntro
import com.ports.zerohourreforged.ui.screens.splash.consumeBootIntro
import com.ports.zerohourreforged.ui.theme.AppearanceMode
import com.ports.zerohourreforged.ui.theme.AppearanceStore
import com.ports.zerohourreforged.ui.theme.ThemeStyle
import com.ports.zerohourreforged.ui.theme.ZeroHourTheme
import com.ports.zerohourreforged.ui.theme.enableEdgeToEdgeWindow
import com.ports.zerohourreforged.update.UpdateController

/**
 * The bridge between the Java [android.app.Activity] that owns the launcher's logic and the
 * Compose screen that draws it.
 *
 * <p>It exists because `setContent` takes a `@Composable` lambda, which Java cannot construct. The
 * Activity creates one host, calls [install] once in `onCreate`, then calls [render] whenever its
 * own state changes. The Activity keeps every decision; this class only forwards taps and holds
 * the values Compose observes.
 *
 * <p>Appearance is the one piece of state this class owns rather than the Activity. It is read from
 * [AppearanceStore] when the tree is installed and written back when the player changes it; both
 * values are observed, so a change repaints the whole tree without the Activity recreating itself.
 */
class LauncherHost(
    private val activity: ComponentActivity,
    private val callbacks: Callbacks,
) {

    private companion object {
        /** The same tag every startup stage logs under, so one `logcat -s` shows the whole path. */
        const val TAG = "GeneralsAndroid"
    }

    /** What a tap on the launcher means; implemented by the Activity. */
    interface Callbacks {
        fun onSelectFolder()

        /** The base game is installed somewhere else: pick that folder. */
        fun onSelectGeneralsFolder()

        fun onLaunchGame()
        fun onClearFolder()
        fun onShowRequirements()
        fun onShowLogs()

        /**
         * Starts the game online, with [switches] as its arguments (`-online host:port -onlinelogin`,
         * plus `-onlineuser <login>` when this phone remembers a session): the player is in the Online
         * page and the server they picked is the one to dial.
         */
        fun onLaunchGameOnline(switches: String)

        /** The shortcut-button switch was flipped; the Activity persists it and tells the game. */
        fun onTouchButtonsChange(enabled: Boolean)

        /** The floating-toolbox switch was flipped; the Activity persists it for the current game. */
        fun onToolboxChange(enabled: Boolean)

        /** The Menu layout row was flipped; the Activity persists it for the next launch. */
        fun onMenuLayoutChange(vertical: Boolean)

        /** Open the full-screen Touch Controls Editor. */
        fun onOpenTouchEditor()

        /** Throw the touch layout away and return to the default one. Already confirmed. */
        fun onResetTouchLayout()

        /** The diagnostic overlay's switch was flipped; the Activity creates or deletes its marker. */
        fun onTouchDebugChange(enabled: Boolean)

        /** A different graphics backend was chosen; the Activity persists it for the next launch. */
        fun onGraphicsBackendChange(backend: String)

        /** A graphics test was asked for; the Activity runs that backend's probe and returns. */
        fun onTestGraphics(backend: String)

        /** The player asked to import a mod archive; the Activity opens the file picker. */
        fun onImportModArchive()

        /** The player asked to import a mod folder; the Activity opens the folder browser. */
        fun onImportModFolder()
    }

    init {
        Log.i(TAG, "LauncherHost: created")
    }

    private var state by mutableStateOf(LauncherUiState())
    private var appearance by mutableStateOf(AppearanceStore.mode(activity))
    private var dynamicColor by mutableStateOf(AppearanceStore.dynamicColor(activity))
    private var themeStyle by mutableStateOf(AppearanceStore.themeStyle(activity))
    private var battleBackdrop by mutableStateOf(AppearanceStore.battleBackdrop(activity))
    private var language by mutableStateOf(AppLanguage.current(activity))

    /** The two touchscreen switches, read by the Activity from the same stores the game reads. */
    private var touchButtonsEnabled by mutableStateOf(false)
    private var toolboxEnabled by mutableStateOf(false)
    private var menuLayoutVertical by mutableStateOf(false)
    private var touchDebugEnabled by mutableStateOf(false)
    private var touchDebugAvailable by mutableStateOf(false)

    /** The renderers this APK contains, in the build's order; the first is the default. */
    private val graphicsBackends = GraphicsSettings.bundledBackends(activity)

    /** The backend the next launch uses (one of [graphicsBackends]) and its last test report. */
    private var graphicsBackend by mutableStateOf(GraphicsSettings.backend(activity))

    /** The saved render size: [DisplayResolution.AUTO] or a mode's key. */
    private var graphicsResolution by mutableStateOf(GraphicsSettings.resolution(activity))

    /** How the picture fills the screen: [DisplayScaling.BARS] or [DisplayScaling.STRETCH]. */
    private var graphicsScaling by mutableStateOf(GraphicsSettings.scaling(activity))

    /**
     * The game's detail preset and its settings.  The engine's own `Options.ini` is the record, not a
     * preference of ours: the in-game options page writes the same lines and a later start reads
     * them, so the launcher reads the file each time the page is shown rather than keeping a copy
     * that would drift from a choice made in the game.
     */
    private var graphicsQuality by mutableStateOf(GameOptionsFile.readGraphicsQuality(activity))

    /**
     * The picture cap, as the engine's `FrameRateLimit` level ([FrameRateLimits]).  The engine's file
     * is the record, as it is for the graphics level, so the launcher reads it rather than keeping a
     * copy that would drift from a cap set in the game's own options page.
     */
    private var graphicsFrameRate by mutableStateOf(GameOptionsFile.readFrameRate(activity))

    /** The camera's zoom caps, as percentages of the game's own range ([CameraLimits]). */
    private var graphicsCameraZoomOut by mutableStateOf(GraphicsSettings.cameraZoomOut(activity))
    private var graphicsCameraZoomIn by mutableStateOf(GraphicsSettings.cameraZoomIn(activity))
    private var graphicsResults by mutableStateOf(readGraphicsResults(activity))

    /** The Home page's launch switches, read from the store the game reads when it builds its argv. */
    private var quickStart by mutableStateOf(LaunchOptions.quickStart(activity))
    private var skipIntro by mutableStateOf(LaunchOptions.skipIntro(activity))

    /**
     * The mods the user-data folder holds, and the folder itself.
     *
     * <p>Read from disk rather than kept in a preference, because a player copies a mod in with a
     * file manager; only the ticks are stored, by {@link ModsStore}.  The folder is made on the first
     * read so the page has a path to name and the player has somewhere to put a mod.
     */
    private var mods by mutableStateOf(readMods())
    private var modsFolder by mutableStateOf(ModsStore.userDataRoot()?.let { Mods.folder(it)?.absolutePath })

    /** What the last mod import answered - one line under the list - and whether one is running. */
    private var modsNote by mutableStateOf<String?>(null)

    // Not `modsBusy`: the Activity calls the setter below by name, and a property of that name
    // would compile to the same JVM `setModsBusy(boolean)` and clash with it.
    private var modsImporting by mutableStateOf(false)

    /** The backend whose test is in flight, or null.  Set here so the row says "testing" at once. */
    private var graphicsTesting by mutableStateOf<String?>(null)

    /**
     * The Online page's controller: the site's servers and the phone's network.
     *
     * <p>Owned here rather than by the page, because the list outlives the page - a player reads it,
     * leaves for the Graphics tab and comes back to the same list and the same chosen server - and
     * because the chosen server belongs to the installation, not to one composition.  The page
     * starts and stops only the network reading, which is the one part that should not run behind
     * another screen.
     */
    private val online = OnlineController(activity.applicationContext)

    /**
     * The update check, owned here for the same reason as the Online controller: it outlives one
     * composition, and the release it finds is drawn by whichever page is on screen.  It reads the
     * published release file once per [UpdateController] start and keeps the answer, so the Home
     * page shows an update without waiting for a request.
     */
    private val updates = UpdateController(activity.applicationContext)

    /**
     * The server whose start waits for the in-app site sign-in.
     *
     * <p>Signed out, "Sign in and start" opens the site in [OnlineSignInActivity].  That activity
     * reads the account the site shows, writes it into the game's login file, and returns it here;
     * this is the server the game then starts on.  A cancelled sign-in clears it.
     */
    private var pendingOnlineStart: GameServer? = null

    /**
     * The account and password a sign-in kept for the next Play, without a server to start on.
     *
     * <p>The Account section's sign-in does not start a game.  Keeping them here - in memory only,
     * never on disk - lets the next Play hand them to the engine once, so that start saves the
     * engine's own token instead of asking for the password again.
     */
    private var pendingOnlineLogin: String? = null
    private var pendingOnlinePassword: String? = null

    /**
     * The site's sign-in, in the launcher's own WebView, so the account can reach the game.
     *
     * <p>A browser the launcher starts cannot be read; this one can, and it returns the email or
     * nick the player typed, the profile the site showed, and the password from the sign-in form.
     * The account and profile are written into `GameSpyLogin.ini` - the file the engine's login
     * screen reads - before the game starts.  The password is handed to the engine once as
     * `-onlinepass`, so it can sign in and save its own session token; the launcher never writes it
     * to disk.
     */
    private val signInLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        val login = data?.getStringExtra(OnlineSignInActivity.EXTRA_LOGIN)
        val password = data?.getStringExtra(OnlineSignInActivity.EXTRA_PASSWORD)
        val server = pendingOnlineStart
        pendingOnlineStart = null
        if (result.resultCode == Activity.RESULT_OK && data != null && !login.isNullOrBlank()) {
            val nick = data.getStringExtra(OnlineSignInActivity.EXTRA_NICK)
            val root = Environment.getExternalStorageDirectory()?.let { AppStorage.userDataRoot(it) }
            val written = OnlineAccountFile.writeAccount(OnlineAccountFile.of(root), login, nick)
            if (written) {
                online.refresh()
                if (server != null) {
                    launchOnline(server, login, password)
                } else {
                    pendingOnlineLogin = login
                    pendingOnlinePassword = password
                }
            } else {
                showError(activity.getString(R.string.online_sign_in_save_failed))
            }
        }
    }

    /**
     * The failure the player has to acknowledge, or null.
     *
     * <p>Held here rather than raised with the platform's `AlertDialog` so the error is drawn by the
     * same design system as the screen behind it, and so it cannot outlive the Activity: it is a
     * Compose state value, not a window the platform owns.
     */
    private var errorMessage by mutableStateOf<String?>(null)

    /**
     * The storage-authorization explanation, or null.  It is shown before the system's "All files
     * access" screen: the player is told why the game needs the folders before Android asks.
     */
    private var rationaleMessage by mutableStateOf<String?>(null)
    private var rationaleContinue by mutableStateOf<(() -> Unit)?>(null)

    fun install() {
        // Before setContent: this re-lays out the window, so doing it after the first frame would
        // make the drawn content jump by the height of the system bars. The game Activity never
        // calls this - SDL owns its surface geometry.
        Log.i(TAG, "LauncherHost.install: enabling edge-to-edge")
        activity.enableEdgeToEdgeWindow()
        // The account is created or signed in on the site, and the game writes what it remembers
        // while it runs, so every return to this app is the moment both are worth reading again: a
        // player who just signed in is a player about to play.
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    // A session can be signed in on this screen's own way in, or in the game; the
                    // answer is taken again every time the launcher comes back.
                    online.refresh()
                    // A mod is copied in with a file manager while the launcher is behind it, so the
                    // list is read again here rather than only when the page is built.
                    refreshMods()
                }
            },
        )
        // Nothing is drawn by this: the release it finds reaches the screen through [updates]' own
        // state, and a failure is silent.  Started before the first frame so the check and the
        // composition overlap.
        if (!BuildConfig.DEBUG) {
            // A debug APK is a build somebody is working on, not a release to install over it - and
            // it is what the launcher's UI tests run, where a dialog over the screen under test
            // would be an answer to a question nobody asked.
            updates.start()
        }
        Log.i(TAG, "LauncherHost.install: setContent")
        activity.setContent {
            val onlineState by online.state.collectAsState()
            val updateState by updates.state.collectAsState()
            ZeroHourTheme(
                appearance = appearance,
                dynamicColor = dynamicColor,
                themeStyle = themeStyle,
                battleBackdrop = battleBackdrop,
            ) {
                // The intro draws over a launcher that is already composed, so it costs no startup time.
                var showIntro by remember { mutableStateOf(consumeBootIntro()) }
                Box(Modifier.fillMaxSize()) {
                    LauncherScreen(
                        state = state,
                        onSelectFolder = callbacks::onSelectFolder,
                        onSelectGeneralsFolder = callbacks::onSelectGeneralsFolder,
                        onLaunchGame = callbacks::onLaunchGame,
                        onClearFolder = callbacks::onClearFolder,
                        onShowRequirements = callbacks::onShowRequirements,
                        onShowLogs = callbacks::onShowLogs,
                        appearance = appearance,
                        dynamicColor = dynamicColor,
                        themeStyle = themeStyle,
                        battleBackdrop = battleBackdrop,
                        onAppearanceChange = ::onAppearanceChange,
                        language = language,
                        onLanguageChange = ::onLanguageChange,
                        touchButtonsEnabled = touchButtonsEnabled,
                        toolboxEnabled = toolboxEnabled,
                        onTouchButtonsChange = callbacks::onTouchButtonsChange,
                        onToolboxChange = callbacks::onToolboxChange,
                        menuLayoutVertical = menuLayoutVertical,
                        onMenuLayoutChange = callbacks::onMenuLayoutChange,
                        onOpenTouchEditor = callbacks::onOpenTouchEditor,
                        onResetTouchLayout = callbacks::onResetTouchLayout,
                        touchDebugEnabled = touchDebugEnabled,
                        touchDebugAvailable = touchDebugAvailable,
                        onTouchDebugChange = callbacks::onTouchDebugChange,
                        graphicsBackends = graphicsBackends,
                        graphicsBackend = graphicsBackend,
                        graphicsResolution = graphicsResolution,
                        graphicsScaling = graphicsScaling,
                        graphicsQuality = graphicsQuality,
                        onGraphicsPresetChange = ::onGraphicsPresetChange,
                        graphicsCameraZoomOut = graphicsCameraZoomOut,
                        graphicsCameraZoomIn = graphicsCameraZoomIn,
                        graphicsFrameRate = graphicsFrameRate,
                        onGraphicsFrameRateChange = ::onGraphicsFrameRateChange,
                        graphicsResults = graphicsResults,
                        graphicsTesting = graphicsTesting,
                        online = onlineState,
                        onOnlineRefresh = online::refresh,
                        onOnlineChoose = online::choose,
                        onOnlineOpenSite = { url ->
                            if (!refusedByTestBuild(R.string.test_build_online)) {
                                openSitePage(url)
                            }
                        },
                        onOnlineSignIn = ::signInOnly,
                        onOnlineSignOut = ::signOutOnline,
                        onOnlineStart = ::launchOnline,
                        onOnlineSignInAndStart = ::signInAndStartOnline,
                        onOnlineShown = online::start,
                        onOnlineHidden = online::stop,
                        update = updateState,
                        onUpdateDownload = { url -> openSitePage(url) },
                        onUpdateDismiss = updates::dismiss,
                        onOpenProfile = { url -> openWebPage(url, R.string.credits_link_failed) },
                        onGraphicsBackendChange = ::onGraphicsBackendChange,
                        onGraphicsResolutionChange = ::onGraphicsResolutionChange,
                        onGraphicsScalingChange = ::onGraphicsScalingChange,
                        onCameraZoomOutChange = ::onCameraZoomOutChange,
                        onCameraZoomInChange = ::onCameraZoomInChange,
                        onTestGraphics = ::onTestGraphics,
                        quickStart = quickStart,
                        skipIntro = skipIntro,
                        onQuickStartChange = ::onQuickStartChange,
                        onSkipIntroChange = ::onSkipIntroChange,
                        mods = mods,
                        modsFolder = modsFolder,
                        onModChange = ::onModChange,
                        onModMove = ::onModMove,
                        onModsClear = ::onModsClear,
                        onModsRefresh = ::refreshMods,
                        onImportModArchive = callbacks::onImportModArchive,
                        onImportModFolder = callbacks::onImportModFolder,
                        modsNote = modsNote,
                        modsBusy = modsImporting,
                        error = errorMessage,
                        onDismissError = { errorMessage = null },
                        rationale = rationaleMessage,
                        onRationaleContinue = {
                            val next = rationaleContinue
                            rationaleMessage = null
                            rationaleContinue = null
                            next?.invoke()
                        },
                        onRationaleDismiss = {
                            rationaleMessage = null
                            rationaleContinue = null
                        },
                    )
                    if (showIntro) {
                        SplashIntro(onFinished = { showIntro = false })
                    }
                }
            }
        }
        Log.i(TAG, "LauncherHost.install: content set")
    }

    /**
     * Shows a failure to the player. Called from the Activity's UI-thread callbacks only, which is
     * where Compose state may be written.
     */
    fun showError(message: String) {
        errorMessage = message
    }

    /**
     * Refuses a step that needs the game itself in a build that has no engine.
     *
     * <p>A lightweight test APK is the launcher alone: the online flow ends in a game process, which
     * such a build cannot start.  Reporting here, at the page the player is standing on, is the same
     * contract Home's Play button keeps.  A renderer test is deliberately not refused - the Activity
     * answers it with the launcher's own offscreen frame probe, which needs no engine.  Returns true
     * when the step was refused.
     */
    private fun refusedByTestBuild(@StringRes message: Int): Boolean {
        if (!state.testBuild) {
            return false
        }
        Log.i(TAG, "test build without the engine: refusing a step that needs the game")
        showError(activity.getString(message))
        return true
    }

    /**
     * Shows the storage-authorization explanation.  [onContinue] runs when the player accepts it;
     * the Activity then opens the system's "All files access" screen.  Called on the UI thread only.
     */
    fun showPermissionExplanation(message: String, onContinue: Runnable) {
        rationaleMessage = message
        rationaleContinue = { onContinue.run() }
    }

    /**
     * Starts the game on [server], with the account the launcher or the game remembered.
     *
     * <p>`-onlineuser` names the account the engine's login screen selects.  When a token is saved
     * for it the screen presses Login by itself.  Otherwise [password] - or the one a sign-in kept
     * for this Play - is passed once as `-onlinepass`, so the engine signs in and saves its token;
     * after that the token is what every later start uses.
     */
    private fun launchOnline(server: GameServer, login: String? = null, password: String? = null) {
        val state = online.state.value
        val account = login ?: state.signedInAs ?: state.account?.login ?: pendingOnlineLogin
        val secret = password ?: pendingOnlinePassword
        pendingOnlineLogin = null
        pendingOnlinePassword = null
        callbacks.onLaunchGameOnline(OnlineService.switches(server, account, secret))
    }

    /**
     * The Play section's one button: a remembered account starts, a new one signs in first.
     *
     * <p>Only a saved session token starts the game without a form.  An account in the login file
     * without a token still needs the game's first sign-in, so the launcher opens the site's form
     * once to capture the password; a password kept by the Account section's sign-in is used
     * instead.  The activity returns the account, the host writes it, and the pending server starts.
     */
    private fun signInAndStartOnline(server: GameServer) {
        if (refusedByTestBuild(R.string.test_build_online)) {
            return
        }
        val state = online.state.value
        if (state.signedInAs != null) {
            launchOnline(server)
            return
        }
        // An account without a token still needs the game's first sign-in.  A password kept by the
        // Account section's sign-in supplies it; otherwise open the site's form to capture it.
        if (!pendingOnlinePassword.isNullOrEmpty()) {
            launchOnline(server, pendingOnlineLogin, pendingOnlinePassword)
            return
        }
        pendingOnlineStart = server
        pendingOnlineLogin = null
        pendingOnlinePassword = null
        Log.i(TAG, "site sign-in: " + OnlineService.SIGN_IN)
        signInLauncher.launch(
            Intent(activity, OnlineSignInActivity::class.java)
                .putExtra(OnlineSignInActivity.EXTRA_START_URL, OnlineService.SIGN_IN),
        )
    }

    /** The Account section's sign-in: read the account and keep it, without starting a game. */
    private fun signInOnly() {
        if (refusedByTestBuild(R.string.test_build_online)) {
            return
        }
        pendingOnlineStart = null
        pendingOnlineLogin = null
        pendingOnlinePassword = null
        signInLauncher.launch(
            Intent(activity, OnlineSignInActivity::class.java)
                .putExtra(OnlineSignInActivity.EXTRA_START_URL, OnlineService.SIGN_IN),
        )
    }

    /**
     * The Account section's Sign out: forget the session the game saved and the password this
     * launcher was holding for the next Play.  The password is only ever in memory, so clearing
     * these two fields is the whole of its part; the token and the account on disk are the
     * controller's to remove, and the page re-reads them when that write finishes.
     */
    private fun signOutOnline() {
        pendingOnlineStart = null
        pendingOnlineLogin = null
        pendingOnlinePassword = null
        Log.i(TAG, "online: signing out the remembered session")
        online.signOut()
    }

    /**
     * Opens an address in the platform browser, and reports the caller's message when no browser
     * takes it.
     *
     * <p>Returns whether a browser took the page. The failure wording belongs to the caller: a page
     * that did not open while the player was signing in and a credits link that did not open are
     * the same exception and not the same thing to read.
     */
    private fun openWebPage(url: String, @StringRes failureMessage: Int): Boolean {
        return try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            true
        } catch (e: Exception) {
            Log.w(TAG, "page not opened: " + url, e)
            showError(activity.getString(failureMessage))
            false
        }
    }

    /**
     * Opens one of the site's own pages in the platform browser: the register page, which needs no
     * account to read back.
     *
     * <p>The address comes from `OnlineService`, so the page cannot be anything but the site's.
     * Returns whether a browser took the page.
     */
    private fun openSitePage(url: String): Boolean = openWebPage(url, R.string.online_site_failed)

    /** The Activity is going away: stop the controllers' scopes and the network callback. */
    fun close() {
        online.close()
        updates.close()
    }

    private fun onGraphicsBackendChange(value: String) {
        val backend = GraphicsBackendValue.normalise(value)
        if (!GraphicsSettings.supportsBackend(backend)) {
            // The page only offers the renderers this build contains; reject anything else rather
            // than writing a preference with no library to start it.
            return
        }
        if (graphicsBackend == backend) {
            return
        }
        if (!GraphicsSettings.setBackend(activity, backend)) {
            return
        }
        graphicsBackend = backend
        callbacks.onGraphicsBackendChange(backend)
    }

    private fun onGraphicsResolutionChange(value: String) {
        val resolution = DisplayResolution.normalise(value)
        // The engine's own settings file is the record a later start reads.  Write it even when
        // the stored value is unchanged: an installation upgraded from a build that only kept the
        // preference still has Resolution = 800 600 in Options.ini.
        GraphicsSettings.setResolution(activity, resolution)
        GameOptionsFile.writeResolution(activity, resolution)
        if (graphicsResolution == resolution) {
            return
        }
        graphicsResolution = resolution
    }

    /**
     * The screen fit: stored, and written into the engine's {@code Options.ini} as
     * {@code FullscreenScaling}, which is where the renderer reads it - there is no flag for it.  The
     * value is written even when it is unchanged, so an installation whose file predates the setting
     * gains the line on the player's first visit, exactly as the render size does.
     */
    private fun onGraphicsScalingChange(value: String) {
        val scaling = DisplayScaling.normalise(value)
        GraphicsSettings.setScaling(activity, scaling)
        GameOptionsFile.writeScaling(activity, scaling)
        graphicsScaling = scaling
    }

    /**
     * The graphics level: written into the engine's `Options.ini` with the level's own settings and
     * the art, light and water path it stands for, so the file describes the picture that is drawn.
     * Keeping the stored value rather than re-reading the file keeps the field on the choice that was
     * just made even if a write raced a game start.
     */
    private fun onGraphicsPresetChange(value: String) {
        val choice = GraphicsQuality.presetChoice(value)
        if (choice == graphicsQuality) {
            return
        }
        if (!GameOptionsFile.writeGraphicsQuality(activity, choice)) {
            return
        }
        graphicsQuality = choice
    }

    /**
     * The camera rows: stored for the next start, like the render size, because the engine reads both
     * before it creates its view.  No Activity callback and no restart are needed for the same reason.
     */
    /**
     * The picture cap: written into `Options.ini` as the level the engine paces both renderers on,
     * so the game's own options page shows the same row and the next start reads it back.
     */
    private fun onGraphicsFrameRateChange(value: Int) {
        val level = FrameRateLimits.normalise(value)
        if (level == graphicsFrameRate) {
            return
        }
        if (!GameOptionsFile.writeFrameRate(activity, level)) {
            return
        }
        graphicsFrameRate = level
    }

    private fun onCameraZoomOutChange(value: Int) {
        val percent = CameraLimits.normaliseZoomOut(value)
        GraphicsSettings.setCameraZoomOut(activity, percent)
        graphicsCameraZoomOut = percent
    }

    private fun onCameraZoomInChange(value: Int) {
        val percent = CameraLimits.normaliseZoomIn(value)
        GraphicsSettings.setCameraZoomIn(activity, percent)
        graphicsCameraZoomIn = percent
    }

    /**
     * The Home page's switches: stored for the next start, like the camera rows, because the engine
     * reads both while it parses its command line. No Activity callback and no restart are needed.
     */
    private fun onQuickStartChange(value: Boolean) {
        LaunchOptions.setQuickStart(activity, value)
        quickStart = value
    }

    private fun onSkipIntroChange(value: Boolean) {
        LaunchOptions.setSkipIntro(activity, value)
        skipIntro = value
    }

    /**
     * The Home page's mod list: what the user-data Mods folder holds, with each mod's stored tick.
     *
     * <p>Re-read rather than cached, because a player drops a mod in with a file manager and expects
     * the page to show it: [refreshMods] is what the Refresh button and every return to the launcher
     * call.  The folder is made here so the page always has a path to name.
     */
    private fun readMods(): List<LauncherMod> {
        ModsStore.ensureFolder()
        return ModsStore.entries(activity).map { entry ->
            LauncherMod(entry.name, entry.title, entry.enginePath, entry.enabled, entry.order)
        }
    }

    /** Re-reads the Mods folder; the ticks are the store's, so they survive the re-read. */
    fun refreshMods() {
        modsFolder = ModsStore.userDataRoot()?.let { Mods.folder(it)?.absolutePath }
        mods = readMods()
    }

    /**
     * Shows what an import answered, and re-reads the list when it installed something.
     *
     * <p>Called from the Activity on the UI thread: [message] is the sentence the player reads under
     * the list, and [installed] says whether a new entry has to be drawn.
     */
    fun showModsNote(message: String?, installed: Boolean) {
        modsNote = message
        if (installed) {
            refreshMods()
        }
    }

    /** True while an import runs; the card's buttons are disabled for the duration. */
    fun setModsBusy(busy: Boolean) {
        modsImporting = busy
    }

    /** One mod's switch: stored for the next start, like the two launch switches beside it. */
    private fun onModChange(name: String, enabled: Boolean) {
        ModsStore.setEnabled(activity, name, enabled)
        mods = readMods()
    }

    /**
     * One mod's arrow: its place in the load stack moves by [delta], -1 towards the base game.
     *
     * <p>The order is the merge order, so this is the one control that decides which of two mods
     * shipping the same file a player sees; the store keeps it with the ticks.
     */
    private fun onModMove(name: String, delta: Int) {
        ModsStore.move(activity, name, delta)
        mods = readMods()
    }

    /** Every tick off in one tap: the next start loads the stock game. */
    private fun onModsClear() {
        ModsStore.clear(activity)
        mods = readMods()
    }

    private fun onTestGraphics(value: String) {
        if (graphicsTesting != null) {
            return
        }
        val backend = GraphicsBackendValue.normalise(value)
        if (!GraphicsSettings.supportsBackend(backend)) {
            graphicsResults = graphicsResults + (backend to
                GraphicsBackendValue.unsupportedReport(graphicsBackends, backend))
            return
        }
        graphicsTesting = backend
        callbacks.onTestGraphics(backend)
    }

    /** The probe's report came back; keep it and clear the "testing" line. */
    fun finishGraphicsTest(backend: String, report: String) {
        GraphicsSettings.setResult(activity, backend, report)
        graphicsResults = readGraphicsResults(activity)
        graphicsTesting = null
    }

    /** Re-reads the stores after the Activity returns from the probe or the game. */
    fun refreshGraphics() {
        graphicsBackend = GraphicsSettings.backend(activity)
        graphicsResolution = GraphicsSettings.resolution(activity)
        graphicsScaling = GraphicsSettings.scaling(activity)
        graphicsQuality = GameOptionsFile.readGraphicsQuality(activity)
        graphicsCameraZoomOut = GraphicsSettings.cameraZoomOut(activity)
        graphicsCameraZoomIn = GraphicsSettings.cameraZoomIn(activity)
        graphicsFrameRate = GameOptionsFile.readFrameRate(activity)
        graphicsResults = readGraphicsResults(activity)
    }

    private fun readGraphicsResults(context: android.content.Context): Map<String, String> {
        val results = HashMap<String, String>()
        for (backend in GraphicsSettings.bundledBackends(context)) {
            val report = GraphicsSettings.result(context, backend)
            if (report.isNotEmpty()) {
                results[backend] = report
            }
        }
        return results
    }

    private fun onAppearanceChange(
        mode: AppearanceMode,
        useDynamicColor: Boolean,
        style: ThemeStyle,
        useBattleBackdrop: Boolean,
    ) {
        appearance = mode
        dynamicColor = useDynamicColor
        themeStyle = style
        battleBackdrop = useBattleBackdrop
        AppearanceStore.save(activity, mode, useDynamicColor, style, useBattleBackdrop)
    }

    private fun onLanguageChange(value: String) {
        if (language == value || state.staging) {
            return
        }
        language = value
        AppLanguage.set(activity, value)
        // The game's words are the same choice: the engine's own TextLanguage is written here, so the
        // in-game options page shows what the launcher shows, and the next launch passes it back as
        // -language (NativeActivity, before the first menu is drawn).
        GameOptionsFile.writeTextLanguage(activity, AppLanguage.optionIndex(activity))
        // Recreate the Activity so every resource lookup and the Compose layout direction use the
        // new locale.  The preference is already persisted, so the new instance reads it back.
        activity.recreate()
    }

    /**
     * Publishes the Activity's state to the Compose tree.
     *
     * <p>Every argument is a value the Activity read from the backend, never a value this class
     * derived: [status] is the branch its own status refresh took, [folderName] the display name it
     * remembered, [enginePath] the real path the engine will be rooted at.
     */
    fun render(
        status: LauncherStatus,
        headline: String,
        detail: String,
        folderName: String?,
        enginePath: String?,
        staging: Boolean,
        progressCopied: Long,
        progressTotal: Long,
        canLaunch: Boolean,
        canClear: Boolean,
        canPickGenerals: Boolean,
        zeroHourLabel: String?,
        zeroHourDetail: String,
        zeroHourOk: Boolean,
        generalsLabel: String?,
        generalsDetail: String,
        generalsOk: Boolean,
        artLabel: String?,
        artDetail: String,
        artOk: Boolean,
        logsAvailable: Boolean,
        testBuild: Boolean,
    ) {
        state = LauncherUiState(
            status = status,
            headline = headline,
            detail = detail,
            folderName = folderName,
            enginePath = enginePath,
            staging = staging,
            progressCopied = progressCopied,
            progressTotal = progressTotal,
            canLaunch = canLaunch,
            canClear = canClear,
            canPickGenerals = canPickGenerals,
            zeroHourLabel = zeroHourLabel,
            zeroHourDetail = zeroHourDetail,
            zeroHourOk = zeroHourOk,
            generalsLabel = generalsLabel,
            generalsDetail = generalsDetail,
            generalsOk = generalsOk,
            artLabel = artLabel,
            artDetail = artDetail,
            artOk = artOk,
            logsAvailable = logsAvailable,
            testBuild = testBuild,
        )
    }

    /**
     * Publishes the two touchscreen switches and the Menu layout row.
     *
     * <p>Kept apart from [render] because they are not part of the installation state: a touch
     * preference does not change with the folder, and re-rendering the whole launcher for a switch
     * would also re-read the staging progress.  Called by the Activity after it has read the stores,
     * on the UI thread.
     */
    fun renderTouchControls(
        buttonsEnabled: Boolean,
        toolboxEnabled: Boolean,
        debugEnabled: Boolean = false,
        debugAvailable: Boolean = false,
        menuLayoutVertical: Boolean = false,
    ) {
        touchButtonsEnabled = buttonsEnabled
        this.toolboxEnabled = toolboxEnabled
        touchDebugEnabled = debugEnabled
        touchDebugAvailable = debugAvailable
        this.menuLayoutVertical = menuLayoutVertical
    }
}
