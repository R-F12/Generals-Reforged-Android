/*
 * SetupActivity for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import androidx.activity.ComponentActivity;

import java.io.File;

import com.ports.zerohourreforged.ui.LauncherHost;
import com.ports.zerohourreforged.ui.screens.launcher.LauncherStatus;

/**
 * The launcher: authorize shared storage, choose the folder Zero Hour is installed in, start the
 * game.
 *
 * <p>This is the one screen outside the game, and it exists because the engine's file access is
 * POSIX: it {@code chdir}s into its install root and opens archives with {@code open}/{@code stat},
 * so it needs a real directory, not the {@code content://} URI a SAF picker returns.
 * {@link StorageAccess} holds the "All files access" grant; {@link GameFolderPickerActivity} is a
 * real-path browser; and the engine is rooted at the path the player chose.  The installation is
 * read where it is: nothing is copied into the app.
 *
 * <p>The order is deliberate: the authorization screen comes before the folder picker, and the
 * picker is only opened when the grant is held.  The chosen path is persisted
 * ({@link GameFolderStore}) and re-validated on every launch; a revoked grant sends the player
 * back through the authorization step.
 *
 * <p>The game is started when the selected folder contains Zero Hour's {@code INIZH.big}, and only
 * after {@link GameBootstrap} has prepared the application directories and the
 * {@code zerohourReforged} user-data directory.  Missing original Generals companions are shown as
 * an optional warning, not treated as a launch failure.  Every failure is shown here, in words,
 * with the path it concerns.
 */
public class SetupActivity extends ComponentActivity implements LauncherHost.Callbacks {

    private static final String TAG = "GeneralsAndroid";

    private static final int REQUEST_PICK_FOLDER = 0x5a01;
    private static final int REQUEST_PICK_GENERALS = 0x5a02;
    private static final int REQUEST_GRAPHICS_PROBE = 0x5a03;
    private static final int REQUEST_IMPORT_ARCHIVE = 0x5a04;
    private static final int REQUEST_IMPORT_FOLDER = 0x5a05;

    /** A storage failure the game activity found while preparing to start the engine. */
    public static final String EXTRA_STORAGE_FAILURE =
            "com.ports.zerohourreforged.storage_failure";

    private LauncherHost host;

    /** The backend whose probe is running, so its report is filed under the right name. */
    private String probeBackend = GraphicsBackendValue.VULKAN;

    // The state the Compose screen renders. Written on the UI thread only.
    private LauncherStatus status = LauncherStatus.NO_FOLDER;
    private String headline = "";
    private String detail = "";
    private String folderName;
    private String enginePath;
    private boolean canLaunch;
    private boolean canClear;
    private boolean canPickGenerals;
    private String zeroHourLabel;
    private String zeroHourDetail = "";
    private boolean zeroHourOk;
    private String generalsLabel;
    private String generalsDetail = "";
    private boolean generalsOk;
    private String artLabel;
    private String artDetail = "";
    private boolean artOk;
    private boolean logsAvailable = true;

    /** A picker was requested; it opens when the authorization screen comes back granted. */
    private boolean pendingPick;
    private boolean pendingGenerals;

    /** A start is in flight: the launcher keeps showing the ready state until it comes back. */
    private boolean launchInFlight;

    /**
     * The journal attempt already reported, so returning to the launcher does not repeat the
     * dialog.  Only an outcome that was actually reported is remembered: a start that is still in
     * progress has to be judged again when the launcher comes back.
     */
    private String shownJournalKey = "";

    private volatile boolean destroyed;

    /**
     * What the last game-file sync came to, for the status card; null when it had nothing
     * to say.  The sync runs after a folder is picked and on its own thread, so this is
     * written before {@link #refreshStatus()} is called again and read only on the UI thread.
     */
    private volatile String gameFilesNote;

    /** True while a sync thread runs, so two folder picks cannot write the same files at once. */
    private static final java.util.concurrent.atomic.AtomicBoolean SYNCING =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** True while a mod import runs: one import at a time, and the card's buttons say so. */
    private static final java.util.concurrent.atomic.AtomicBoolean MOD_IMPORTING =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** A mod folder was asked for before the storage grant arrived. */
    private boolean pendingModFolder;

    // --- Lifecycle ------------------------------------------------------------------------

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguage.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "SetupActivity.onCreate: savedState=" + (savedInstanceState != null)
                + " commit=" + BuildConfig.SOURCE_COMMIT);
        // Before anything the launcher owns is built: a repackaged APK gets the warning and no
        // menus at all, not a launcher that is only partly disabled.
        BuildIntegrity.Verdict integrity = AppIntegrity.verdict(this);
        if (integrity.isTampered()) {
            Log.e(TAG, "INTEGRITY: refusing to start the launcher: " + AppIntegrity.describe(this));
            TamperActivity.show(this, integrity);
            return;
        }
        host = new LauncherHost(this, this);
        host.install();
        refreshStatus();
        refreshTouchControls();
        String failure = getIntent() != null
                ? getIntent().getStringExtra(EXTRA_STORAGE_FAILURE) : null;
        if (failure != null && !failure.isEmpty()) {
            showProblem(failure);
        } else if (savedInstanceState == null) {
            // A fresh start, not a rotation: ask for the grant now rather than making the player
            // find the folder button first.  StorageAsk decides whether this launch is one of the
            // two that asks - the first, or one where the folder went away.
            askForStorageAtStartup();
        }
    }

    /**
     * The start-up ask: the storage grant on the first launch of this install, and again on a later
     * one where the app can no longer read what it was reading - the folder deleted, moved or
     * emptied, or the grant withdrawn.
     *
     * <p>{@link StorageAsk} owns when; this owns the words.  A first run and a withdrawn grant are
     * the explanation {@link StorageAccess#request} already has, and a folder that went away gets
     * its own, because "grant access" is not what is wrong with it.
     *
     * <p>A first run continues into the folder picker once the grant is held: the two steps are one
     * setup, and the player who has just been told why the app needs the folders should not have to
     * find the button that uses them.
     */
    private void askForStorageAtStartup() {
        if (host == null) {
            return;
        }
        StorageAsk.Ask ask = StorageAskStore.atStartup(this, status == LauncherStatus.READY);
        if (ask == StorageAsk.Ask.NONE) {
            return;
        }
        final boolean firstRun = ask == StorageAsk.Ask.FIRST_RUN;
        if (firstRun && StorageAccess.hasAccess(this)) {
            // Granted already (from Settings, or before this screen existed): nothing to ask for,
            // and the folder is the step that is missing.
            Log.i(TAG, "SELECTED_GAME_STORAGE: first run with the grant held; opening the picker");
            openPicker(false);
            return;
        }
        int message = ask == StorageAsk.Ask.FILES_GONE
                ? R.string.setup_permission_explanation_files_gone
                : R.string.setup_permission_explanation;
        host.showPermissionExplanation(getString(message), () -> {
            pendingPick = firstRun;
            pendingGenerals = false;
            StorageAccess.request(this);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (host == null) {
            // The integrity check refused this build, so there is no launcher to refresh: the
            // warning screen is what is on top, and it is already drawn.
            return;
        }
        launchInFlight = false;
        refreshTouchControls();
        host.refreshGraphics();
        GameLaunchGate.launcherResumed();
        reportUnfinishedStart();
        if (pendingPick) {
            boolean generals = pendingGenerals;
            pendingPick = false;
            pendingGenerals = false;
            if (StorageAccess.hasAccess(this)) {
                Log.i(TAG, "SELECTED_GAME_STORAGE: access granted; opening the folder picker");
                openPicker(generals);
                return;
            }
            Log.w(TAG, "SELECTED_GAME_STORAGE: access still " + StorageAccess.describe(this));
            showProblem(getString(R.string.setup_detail_permission_required));
        }
        refreshStatus();
        Log.i(TAG, "SetupActivity.onResume");
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        // The launcher's Online controller owns a coroutine scope and, while its page is open, a
        // network callback.  Both belong to this Activity.
        if (host != null) {
            host.close();
        }
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String failure = intent != null ? intent.getStringExtra(EXTRA_STORAGE_FAILURE) : null;
        refreshStatus();
        if (failure != null && !failure.isEmpty()) {
            showProblem(failure);
        }
    }

    // --- The folder picker ----------------------------------------------------------------

    /** Authorization first, picker second: the order the player needs it in. */
    private void requestFolder(boolean generals) {
        if (!StorageAccess.hasAccess(this)) {
            Log.i(TAG, "SELECTED_GAME_STORAGE: asking for access before the picker");
            host.showPermissionExplanation(getString(R.string.setup_permission_explanation), () -> {
                pendingPick = true;
                pendingGenerals = generals;
                StorageAccess.request(this);
            });
            return;
        }
        openPicker(generals);
    }

    private void openPicker(boolean generals) {
        Intent intent = new Intent(this, GameFolderPickerActivity.class);
        if (generals) {
            intent.putExtra(GameFolderPickerActivity.EXTRA_TITLE,
                    getString(R.string.setup_select_generals_folder));
            // The base game is usually the folder beside Zero Hour's, and this picker opens by
            // itself after a Zero Hour folder is accepted: start it where the player already is.
            File game = GameFolderStore.gamePath(this);
            File beside = game != null ? game.getParentFile() : null;
            if (beside != null) {
                intent.putExtra(GameFolderPickerActivity.EXTRA_START_PATH, beside.getAbsolutePath());
            }
        }
        startActivityForResult(intent, generals ? REQUEST_PICK_GENERALS : REQUEST_PICK_FOLDER);
    }

    /**
     * The Android 10 storage grant arrives here; {@link #onResume} would see the answer too, but the
     * picker is opened from this callback so a grant and the folder it was asked for are one step.
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == StorageAccess.REQUEST_STORAGE && pendingModFolder) {
            pendingModFolder = false;
            if (StorageAccess.hasAccess(this)) {
                openModFolderPicker();
            }
            return;
        }
        if (requestCode != StorageAccess.REQUEST_STORAGE || !pendingPick) {
            return;
        }
        if (!StorageAccess.hasAccess(this)) {
            // onResume reports it; the dialog is dismissed and the explanation is shown once.
            return;
        }
        boolean generals = pendingGenerals;
        pendingPick = false;
        pendingGenerals = false;
        Log.i(TAG, "SELECTED_GAME_STORAGE: access granted; opening the folder picker");
        openPicker(generals);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_GRAPHICS_PROBE) {
            finishGraphicsProbe();
            return;
        }
        if (requestCode == REQUEST_IMPORT_ARCHIVE || requestCode == REQUEST_IMPORT_FOLDER) {
            onModPicked(requestCode, resultCode, data);
            return;
        }
        if (requestCode != REQUEST_PICK_FOLDER && requestCode != REQUEST_PICK_GENERALS) {
            return;
        }
        if (resultCode != RESULT_OK || data == null) {
            refreshStatus();
            return;
        }
        String path = data.getStringExtra(GameFolderPickerActivity.EXTRA_SELECTED_PATH);
        if (path == null || path.isEmpty()) {
            refreshStatus();
            return;
        }
        File folder = new File(path);
        boolean generals = requestCode == REQUEST_PICK_GENERALS;
        if (generals) {
            if (!GameFolderValidator.isGeneralsFolder(folder)) {
                showProblem(getString(R.string.setup_generals_not_valid,
                        GameFolderValidator.BASE_GAME_ARCHIVE));
                refreshStatus();
                return;
            }
            GameFolderStore.rememberGenerals(this, folder);
            Log.i(TAG, "SELECTED_GAME_STORAGE: base game " + path);
        } else {
            GameFolderStore.remember(this, folder);
            Log.i(TAG, "SELECTED_GAME_STORAGE: Zero Hour " + path);
            syncGameFiles(folder);
        }
        refreshStatus();
        if (generals) {
            return;
        }
        GameFolderValidator.Verdict verdict = GameFolderStore.validation(this);
        if (verdict.result == GameFolderValidator.Result.NO_BASE_GAME) {
            // Zero Hour is in place and the base game is not beside it, so the picker for it opens
            // now: the installation is not whole and Play stays off until it is.
            Log.i(TAG, "SELECTED_GAME_STORAGE: no base game beside Zero Hour; asking for its folder");
            requestFolder(true);
            return;
        }
        if (!verdict.isComplete()) {
            showProblem(localizedVerdict(verdict, folder));
        }
    }

    /**
     * Brings the picked installation in line with the list this build trusts, and keeps what it
     * replaces.
     *
     * <p>Runs on its own thread: the list is read out of the APK or over HTTPS, and every listed
     * file's sha256 is read, which is not work for the UI thread.  A sync never blocks a launch and
     * never refuses a folder: the files it cannot bring in are reported in the status card, and the
     * installation plays on as it was.  The old copies land in
     * {@code USER_DATA/Reforged/Archived/gamefiles-<stamp>}, so an edit the player made is kept
     * rather than lost.
     */
    private void syncGameFiles(File folder) {
        final File shared = Environment.getExternalStorageDirectory();
        if (shared == null) {
            return;
        }
        // One at a time: two syncs over the same installation would archive and write the same
        // paths against each other.
        if (!SYNCING.compareAndSet(false, true)) {
            Log.i(TAG, "GAME_FILES: a sync is already running; not starting a second");
            return;
        }
        final Context app = getApplicationContext();
        Log.i(TAG, "GAME_FILES: syncing " + folder.getAbsolutePath());
        new Thread(() -> {
            String note;
            try {
                note = describeGameFiles(GameFiles.sync(app, folder, shared));
            } catch (Throwable e) {
                // An uncaught exception on this thread would end the launcher, and a sync is never
                // worth that: it is reported like any other file the sync could not bring in.
                Log.e(TAG, "GAME_FILES: the sync failed", e);
                note = getString(R.string.setup_game_files_unreadable, String.valueOf(e));
            } finally {
                SYNCING.set(false);
            }
            final String result = note;
            runOnUiThread(() -> {
                if (destroyed) {
                    return;
                }
                gameFilesNote = result;
                refreshStatus();
            });
        }, "game-files-sync").start();
    }

    /**
     * The status card's line for a sync, or null when there is nothing worth saying.
     *
     * <p>Silent when every listed file was already current: a player who picked the folder again
     * does not need to be told the installation did not change.  What was written is named first,
     * then what could not be, so a partial sync never reads as a failed one.
     */
    private String describeGameFiles(GameFiles.Result result) {
        if (result == null) {
            return null;
        }
        if (result.problem != null) {
            return getString(R.string.setup_game_files_unreadable, result.problem);
        }
        final GameFileSync.Report report = result.report;
        if (report == null) {
            return null;
        }
        final int unsynced = report.failed + report.refused;
        final String trouble = unsynced == 0 ? null
                : getString(R.string.setup_game_files_incomplete, unsynced,
                        report.failures.isEmpty() ? getString(R.string.setup_game_files_refused)
                                : report.failures.get(0));
        final String written;
        if (report.written() == 0) {
            written = null;
        } else if (report.archived != null) {
            written = getString(R.string.setup_game_files_synced, report.replaced, report.added,
                    report.archived.getAbsolutePath());
        } else {
            written = getString(R.string.setup_game_files_added, report.added);
        }
        if (written == null) {
            return trouble;
        }
        return trouble == null ? written : written + "\n" + trouble;
    }

    // --- The transition to the game -------------------------------------------------------

    /**
     * Turns the journal of the last launch attempt into a launcher error, or into nothing.
     *
     * <p>The game and the launcher are different processes, so a crash in the game cannot throw
     * into this Activity.  The journal is the only reliable evidence for a process that was killed
     * before it could write a crash report.
     *
     * <p>Only the attempt the launcher actually started is judged ({@link GameRunJournal#session}),
     * and a start-up failure is reported only when the evidence says the engine never got going.
     * A session that reached {@code ENGINE_READY} or presented a frame is a game that ran: its
     * missing final record (a force-stop, a killed process) is reported as unknown, never as a
     * failed start.
     */
    private void reportUnfinishedStart() {
        File external = getExternalFilesDir(null);
        GameRunJournal.Session session = GameRunJournal.session(external);
        if (session == null || session.last == null) {
            return;
        }
        // A start the launcher itself could not make (validation, startActivity) is already on
        // screen: its records are this process's, not a game process's.
        if (session.gamePid == android.os.Process.myPid()) {
            return;
        }
        String key = session.key();
        if (key.equals(shownJournalKey) || session.last.ageMillis() > 10 * 60 * 1000L) {
            return;
        }
        boolean alive = isGameProcessAlive(session.gamePid);
        GameRunJournal.Outcome outcome = session.outcome(alive);
        switch (outcome) {
            case FAILED: {
                GameRunJournal.Run failure = session.failure != null ? session.failure : session.last;
                shownJournalKey = key;
                Log.e(TAG, "GAME_START_FAILED: " + failure.state + " " + failure.detail);
                showProblem(getString(R.string.setup_error_game_start_failed, explainRun(failure)));
                break;
            }
            case ENDED_BEFORE_ENGINE:
                shownJournalKey = key;
                Log.e(TAG, "GAME_START_INCOMPLETE: " + session.last.state + " " + session.last.detail);
                showProblem(getString(R.string.setup_error_game_process_ended, explainRun(session.last)));
                break;
            case ENDED_BEFORE_LOOP:
                shownJournalKey = key;
                Log.e(TAG, "GAME_START_INCOMPLETE: " + session.last.state + " " + session.last.detail);
                showProblem(getString(R.string.setup_error_game_main_loop_ended, explainRun(session.last)));
                break;
            case UNKNOWN:
                // The engine ran and the process is gone with no final record: a force-stop, a
                // kill, process death.  Not a failed start, so no dialog; the reason is in the log.
                shownJournalKey = key;
                Log.w(TAG, "GAME_PROCESS_ENDED_UNKNOWN: the engine had run; last="
                        + session.last.state + " " + session.last.detail);
                break;
            case SUCCEEDED:
                shownJournalKey = key;
                Log.i(TAG, "GAME_SESSION_ENDED: " + session.last.state + " " + session.last.detail);
                break;
            case RUNNING:
            case STILL_STARTING:
            case NOTHING:
            default:
                // Still starting or still playing.  Not remembered: the next resume must judge it
                // again, once there is something new to judge.
                Log.i(TAG, "GAME_SESSION_ACTIVE: " + session.last.state + " " + session.last.detail);
                break;
        }
    }

    private String explainRun(GameRunJournal.Run run) {
        String stage = run.state;
        String detail = run.detail == null ? "" : run.detail.trim();
        if (detail.length() > 600) {
            detail = detail.substring(0, 600) + "...";
        }
        return getString(R.string.setup_error_last_stage, stage)
                + (detail.isEmpty() ? "" : "\n" + detail)
                + "\n\n" + getString(R.string.setup_error_launcher_log);
    }

    /**
     * Whether {@code pid} still belongs to this app.  PIDs are reused, so checking the package
     * name in /proc is the guard against killing an unrelated process.
     */
    private boolean isGameProcessAlive(int pid) {
        if (pid <= 0) {
            return false;
        }
        try {
            File cmdline = new File("/proc/" + pid + "/cmdline");
            if (!cmdline.isFile()) {
                return false;
            }
            StringBuilder text = new StringBuilder();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.FileReader(cmdline))) {
                int c;
                while ((c = reader.read()) >= 0) {
                    text.append(c == 0 ? ' ' : (char) c);
                }
            }
            String command = text.toString().trim();
            // Only the game process is reclaimable.  The launcher itself has the bare package
            // name; killing that would close the UI.
            return command.equals(getPackageName() + ":game")
                    || command.startsWith(getPackageName() + ":game");
        } catch (RuntimeException | java.io.IOException e) {
            return false;
        }
    }

    /**
     * Reclaims the old :game process before a new deliberate launch.  A failed start leaves the
     * process alive so Android does not consider its Activity launch incomplete and restart it;
     * the next explicit launch is the safe place to end that process.  A process that is still
     * running the game, or still starting it, is never killed.
     */
    private boolean reclaimStaleGameProcess() {
        GameRunJournal.Session session = GameRunJournal.session(getExternalFilesDir(null));
        int pid = session != null ? session.gamePid : 0;
        if (pid <= 0 || pid == android.os.Process.myPid() || !isGameProcessAlive(pid)) {
            return true;
        }
        GameRunJournal.Outcome outcome = session.outcome(true);
        if (outcome == GameRunJournal.Outcome.RUNNING
                || outcome == GameRunJournal.Outcome.STILL_STARTING) {
            Log.i(TAG, "a game process is still alive at stage "
                    + (session.last != null ? session.last.state : "unknown")
                    + "; refusing to start another");
            showProblem(getString(R.string.setup_error_game_running));
            return false;
        }
        Log.i(TAG, "reclaiming stale :game process pid=" + pid + " outcome=" + outcome);
        try {
            android.os.Process.killProcess(pid);
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "could not reclaim pid=" + pid, e);
            showProblem(getString(R.string.setup_error_reclaim_failed));
            return false;
        }
    }

    private void journal(String state, String detail) {
        journal("", state, detail);
    }

    private void journal(String runId, String state, String detail) {
        try {
            GameRunJournal.record(getExternalFilesDir(null), state,
                    android.os.Process.myPid(), runId, detail);
        } catch (RuntimeException e) {
            Log.e(TAG, "could not record " + state, e);
        }
    }

    /**
     * Starts the game.  [onlineSwitches] is the line the engine parses as its arguments - the Online
     * page's `-online host:port -onlinelogin`, plus `-onlineuser <login>` when a session is
     * remembered, and `-onlinepass <password>` on the first start after the site sign-in - or null
     * for an offline start from the Home page.  SDL hands it to the engine's argv one argument at a
     * time (`LaunchArguments`), so it reaches CommandLine.cpp exactly as written here.  The
     * password is redacted from the log and the run journal.
     */
    private void launchGame(String onlineSwitches) {
        if (launchInFlight) {
            Log.i(TAG, "a launch is already in flight: not starting the game again");
            return;
        }
        final String backend = GraphicsSettings.backend(this);
        if (!EngineLibraries.available(this, backend)) {
            // A lightweight test build, or an installation whose engine library is gone: there is
            // no native code to start, so say why here rather than let the game process die.
            Log.e(TAG, "ENGINE_LIBRARY: " + EngineLibraries.engineLibraryFileName(backend)
                    + " is not in this APK; not starting the game");
            journal(GameRunJournal.FAILED, "engine library absent from the APK");
            showProblem(getString(BuildConfig.TEST_BUILD
                    ? R.string.test_build_engine_missing
                    : R.string.setup_error_engine_missing));
            return;
        }
        if (!GameFolderStore.isReady(this)) {
            refreshStatus();
            return;
        }
        if (!reclaimStaleGameProcess()) {
            refreshStatus();
            return;
        }
        if (!GameLaunchGate.beginLaunch()) {
            Log.i(TAG, "a game launch is already in flight: ignoring the second tap");
            return;
        }
        launchInFlight = true;
        GameBootstrap.Result prepared = GameBootstrap.prepare(this);
        if (!prepared.ok) {
            launchInFlight = false;
            GameLaunchGate.cancelLaunch();
            journal(GameRunJournal.FAILED, "launcher prepare: " + prepared.failure);
            Log.e(TAG, "storage is not ready to launch: " + prepared.failure);
            showProblem(prepared.failure);
            refreshStatus();
            return;
        }
        // First run: name the level this device is recommended in Options.ini before the engine
        // reads it, so its first launch draws at that level rather than the template's High.
        GameOptionsFile.seedGraphicsQuality(this);
        try {
            // The run id ties every record the game process writes to this press of Play, and the
            // monotonic launch time lets the game report each stage as a duration since it.  Both
            // are recorded here first, so the journal names the attempt even if the activity never
            // starts.
            final String runId = GameRunJournal.newRunId();
            final long launchNanos = SystemClock.elapsedRealtimeNanos();
            journal(runId, GameRunJournal.LAUNCH_REQUESTED,
                    "root=" + prepared.gameRoot.getAbsolutePath() + " launch_ns=" + launchNanos);
            Intent intent = new Intent(this, NativeActivity.class);
            intent.putExtra(GameRunJournal.EXTRA_RUN_ID, runId);
            intent.putExtra(GameRunJournal.EXTRA_LAUNCH_NANOS, launchNanos);
            if (onlineSwitches != null && !onlineSwitches.trim().isEmpty()) {
                // Read by NativeActivity.getArguments() and passed to the engine as argv.
                intent.putExtra(LaunchArguments.EXTRA_ARGS, onlineSwitches);
                final String loggedSwitches = LaunchArguments.redactOnlinePassword(onlineSwitches);
                journal(runId, GameRunJournal.LAUNCH_REQUESTED, "online: " + loggedSwitches);
                Log.i(TAG, "ONLINE: starting the game with " + loggedSwitches);
            }
            startActivity(intent);
            Log.i(TAG, "started the game at " + prepared.gameRoot.getAbsolutePath() + " run=" + runId);
        } catch (RuntimeException e) {
            launchInFlight = false;
            GameLaunchGate.cancelLaunch();
            journal(GameRunJournal.FAILED, "launcher startActivity: " + e.getClass().getName()
                    + ": " + e.getMessage());
            Log.e(TAG, "could not start the game", e);
            showProblem(getString(R.string.setup_error_start_game, e.getMessage()));
            refreshStatus();
        }
    }

    /** Forgets the selected folder.  Nothing on disk is deleted: the player's installation is theirs. */
    private void clearFolder() {
        GameFolderStore.clear(this);
        refreshStatus();
    }

    // --- State ----------------------------------------------------------------------------

    /** Reads the stored folder and the grant, and publishes what they say. */
    private void refreshStatus() {
        if (launchInFlight) {
            return;
        }
        boolean access = StorageAccess.hasAccess(this);
        File game = GameFolderStore.gamePath(this);
        File generals = GameFolderStore.generalsPath(this);

        if (game == null) {
            folderName = null;
            enginePath = null;
            canLaunch = false;
            canClear = false;
            canPickGenerals = false;
            int pathProblemResource = GameFolderStore.gamePathProblemResource(this);
            if (pathProblemResource != 0) {
                File resolved = GameFolderStore.gamePath(this);
                String pathProblem = getString(pathProblemResource,
                        resolved != null ? resolved.getAbsolutePath() : "");
                status = LauncherStatus.INVALID;
                headline = getString(R.string.setup_error_folder_inaccessible);
                detail = pathProblem;
                canClear = true;
                Log.e(TAG, "SELECTED_GAME_STORAGE: " + pathProblem);
            } else if (!access) {
                status = LauncherStatus.PERMISSION_LOST;
                headline = getString(R.string.setup_status_permission_required);
                detail = getString(R.string.setup_detail_permission_required);
            } else {
                status = LauncherStatus.NO_FOLDER;
                headline = getString(R.string.setup_status_no_folder);
                detail = getString(R.string.setup_detail_no_folder);
            }
            publish();
            return;
        }

        folderName = game.getName();
        if (!access) {
            status = LauncherStatus.PERMISSION_LOST;
            enginePath = null;
            headline = getString(R.string.setup_status_permission_revoked);
            detail = getString(R.string.setup_detail_permission_revoked);
            canLaunch = false;
            canClear = true;
            canPickGenerals = false;
            publish();
            return;
        }

        File art = Environment.getExternalStorageDirectory() != null
                ? AppStorage.artDir(Environment.getExternalStorageDirectory()) : null;
        // Verifying the art reads every archive, so the answer is cached in the app's own storage
        // and only recomputed when a file's size or modification time changes.  This runs on the UI
        // thread: without the cache, a refresh with the fork's art installed froze the launcher.
        File appStorage = getExternalFilesDir(null);
        File artCache = appStorage != null ? AppStorage.artVerifyCache(appStorage) : null;
        GameFolderValidator.Report report = GameFolderValidator.inspect(game, generals, art, artCache);
        applyReport(report);
        GameFolderValidator.Verdict verdict = report.verdict;
        Log.i(TAG, "GAME_FOLDER_VALIDATION: " + game.getAbsolutePath() + " -> " + verdict.result
                + " zeroHour=" + (report.zeroHour != null && report.zeroHour.ok())
                + " generals=" + (report.generals != null && report.generals.ok()));
        switch (verdict.result) {
            case OK:
                status = LauncherStatus.READY;
                enginePath = game.getAbsolutePath();
                headline = getString(R.string.setup_status_ready, folderName);
                detail = getString(R.string.setup_detail_source, enginePath);
                canLaunch = verdict.isComplete();
                canClear = true;
                canPickGenerals = false;
                break;
            case NO_BASE_GAME:
                // Zero Hour is there and the base game is not: the installation is not whole, so the
                // player is not let in.  Play stays off, the base game's folder is offered, and the
                // gate itself is GameFolderValidator.Verdict.isComplete().
                status = LauncherStatus.INCOMPLETE;
                enginePath = game.getAbsolutePath();
                headline = getString(R.string.setup_status_incomplete, folderName);
                detail = getString(R.string.setup_detail_no_base_game)
                        + separateGeneralsNote(generals);
                canLaunch = verdict.isComplete();
                canClear = true;
                canPickGenerals = true;
                break;
            case NO_ZERO_HOUR:
            case NOT_A_FOLDER:
            default:
                status = LauncherStatus.INVALID;
                enginePath = null;
                headline = getString(R.string.setup_status_invalid, folderName);
                detail = localizedVerdict(verdict, game);
                canLaunch = false;
                canClear = true;
                canPickGenerals = false;
                break;
        }
        publish();
    }

    /** Publishes the three independent states the launcher shows, from the validator's report. */
    private void applyReport(GameFolderValidator.Report report) {
        if (report == null) {
            zeroHourLabel = null;
            generalsLabel = null;
            artLabel = null;
            return;
        }
        zeroHourLabel = getString(R.string.setup_data_zero_hour);
        zeroHourOk = report.zeroHour != null && report.zeroHour.ok();
        zeroHourDetail = localizedCheck(report.zeroHour, true);

        generalsLabel = getString(R.string.setup_data_base_game);
        generalsOk = report.generals != null && report.generals.ok();
        generalsDetail = generalsOk
                ? getString(R.string.setup_data_contains,
                        GameDataRequirements.BASE_GAME_ARCHIVE,
                        GameDataRequirements.BASE_GAME_WATER,
                        GameDataRequirements.BASE_GAME_TERRAIN)
                : localizedCheck(report.generals, false);

        artLabel = getString(R.string.setup_data_art);
        artOk = report.art != null && report.art.installed();
        artDetail = localizedArt(report.art);
    }

    /** The localized result of one data check, including the folder it inspected. */
    private String localizedCheck(GameDataRequirements.Check check, boolean zeroHour) {
        if (check == null) {
            return getString(zeroHour ? R.string.setup_error_zero_hour_not_inspected
                    : R.string.setup_error_generals_not_inspected);
        }
        switch (check.state) {
            case OK:
                return getString(R.string.setup_data_present, check.archive);
            case MISSING:
                return check.folderPath != null
                        ? getString(R.string.setup_data_missing_from, check.archive, check.folderPath)
                        : getString(R.string.setup_data_missing_generic, check.archive);
            case UNREADABLE:
                return check.folderPath != null
                        ? getString(R.string.setup_data_cannot_enumerate, check.folderPath)
                        : getString(R.string.setup_data_not_readable);
            case INVALID:
            default:
                return check.folderPath != null
                        ? getString(R.string.setup_data_invalid_file, check.archive, check.folderPath)
                        : getString(R.string.setup_data_invalid_generic, check.archive);
        }
    }

    /** The localized Reforged art state, with the manifest names that are missing or damaged. */
    private String localizedArt(ReforgedArt.Report art) {
        if (art == null) {
            return getString(R.string.setup_data_not_inspected);
        }
        String detail;
        switch (art.state) {
            case VERIFIED:
                detail = getString(R.string.setup_data_art_verified, art.expected);
                break;
            case PARTIAL:
                detail = getString(R.string.setup_data_art_partial, art.missing.size(), art.expected);
                break;
            case INSTALLED:
                detail = getString(R.string.setup_data_art_installed, art.archives);
                break;
            case NOT_INSTALLED:
            default:
                detail = getString(R.string.setup_data_art_not_installed);
                break;
        }
        if (!art.missing.isEmpty()) {
            detail += "\n" + getString(R.string.setup_data_art_missing,
                    String.join(", ", art.missing));
        }
        return detail;
    }

    /** The words for a folder verdict, in the launcher's current language. */
    private String localizedVerdict(GameFolderValidator.Verdict verdict, File folder) {
        String path = folder != null ? folder.getAbsolutePath() : "";
        GameFolderValidator.Result result = verdict != null
                ? verdict.result : GameFolderValidator.Result.NOT_A_FOLDER;
        switch (result) {
            case NO_ZERO_HOUR:
                return getString(R.string.setup_error_no_zero_hour,
                        GameFolderValidator.ZERO_HOUR_ARCHIVE, path);
            case NO_BASE_GAME:
                return getString(R.string.setup_error_no_base_game,
                        GameFolderValidator.BASE_GAME_ARCHIVE,
                        GameDataRequirements.BASE_GAME_TERRAIN);
            case NOT_A_FOLDER:
                return getString(R.string.setup_error_not_folder, path);
            case OK:
            default:
                return "";
        }
    }

    /** What to add when Zero Hour is there but the base game it needs is not. */
    private String separateGeneralsNote(File generals) {
        if (generals == null) {
            return "";
        }
        return "\n\n" + getString(R.string.setup_generals_folder_missing_archive,
                generals.getName(), GameFolderValidator.BASE_GAME_ARCHIVE);
    }

    /** Publishes the current state to the Compose tree. */
    private void publish() {
        if (destroyed) {
            return;
        }
        // The one place every state passes through: a ready launcher is a folder this install read,
        // so a later loss of it is something that happened rather than a setup that never finished.
        if (status == LauncherStatus.READY) {
            StorageAskStore.noteWorked(this);
        }
        final String note = gameFilesNote;
        final String body = note == null || note.isEmpty()
                ? detail : (detail == null || detail.isEmpty() ? note : detail + "\n\n" + note);
        host.render(status, headline, body, folderName, enginePath,
                false, 0, 0, canLaunch, canClear, canPickGenerals,
                zeroHourLabel, zeroHourDetail, zeroHourOk,
                generalsLabel, generalsDetail, generalsOk,
                artLabel, artDetail, artOk, logsAvailable, isTestBuildWithoutEngine());
    }

    private void showProblem(String message) {
        host.showError(message);
    }

    /**
     * A test build whose APK has no engine library: the launcher is fully usable, the game is not.
     *
     * <p>Both halves are required. {@link BuildConfig#TEST_BUILD} alone would also be true of a test
     * build that did get the libraries, and a missing library alone can be a damaged installation -
     * which deserves the reinstall message, not "this is a test build".
     */
    private boolean isTestBuildWithoutEngine() {
        return BuildConfig.TEST_BUILD && !EngineLibraries.available(this);
    }

    // --- LauncherHost.Callbacks -----------------------------------------------------------

    @Override
    public void onSelectFolder() {
        requestFolder(false);
    }

    @Override
    public void onSelectGeneralsFolder() {
        requestFolder(true);
    }

    @Override
    public void onLaunchGame() {
        launchGame(null);
    }

    /**
     * The Online page's start: the game dials the server the player picked and opens its own login,
     * which resumes the session this phone remembers, or signs in once with the password the site
     * sign-in handed over.
     */
    @Override
    public void onLaunchGameOnline(String switches) {
        launchGame(switches);
    }

    @Override
    public void onClearFolder() {
        clearFolder();
    }

    /**
     * The mods list's first import button: the system file picker, which needs no storage
     * permission - its grant covers the one file the player picks, and only for this call.
     */
    @Override
    public void onImportModArchive() {
        if (MOD_IMPORTING.get()) {
            return;
        }
        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // Everything, then a refusal that names what is accepted: providers disagree about the MIME
        // type of a .zip and of a .big, and a filter that hides the file the player has is worse
        // than one sentence after the pick.
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQUEST_IMPORT_ARCHIVE);
        } catch (android.content.ActivityNotFoundException e) {
            Log.w(TAG, "MOD_IMPORT: no document picker", e);
            host.showModsNote(getString(R.string.mods_import_no_picker), false);
        }
    }

    /**
     * The mods list's second import button: the real-path folder browser, because a mod that is a
     * folder tree is copied with ordinary file access like the game folder itself.
     */
    @Override
    public void onImportModFolder() {
        if (MOD_IMPORTING.get()) {
            return;
        }
        if (!StorageAccess.hasAccess(this)) {
            host.showPermissionExplanation(getString(R.string.setup_permission_explanation), () -> {
                pendingModFolder = true;
                StorageAccess.request(this);
            });
            return;
        }
        openModFolderPicker();
    }

    private void openModFolderPicker() {
        startActivityForResult(new Intent(this, GameFolderPickerActivity.class)
                .putExtra(GameFolderPickerActivity.EXTRA_TITLE, getString(R.string.mods_picker_title)),
                REQUEST_IMPORT_FOLDER);
    }

    /** What the player picked for the mods list, or nothing when they backed out. */
    private void onModPicked(int requestCode, int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == REQUEST_IMPORT_ARCHIVE) {
            final android.net.Uri uri = data.getData();
            if (uri == null) {
                showImportRefused(getString(R.string.mods_import_reason_broken));
                return;
            }
            Log.i(TAG, "MOD_IMPORT: picked " + uri);
            startModImport(() -> ModImporter.importArchive(this, uri), null);
            return;
        }
        final String path = data.getStringExtra(GameFolderPickerActivity.EXTRA_SELECTED_PATH);
        if (path == null || path.isEmpty()) {
            showImportRefused(getString(R.string.mods_import_reason_broken));
            return;
        }
        final File folder = new File(path);
        Log.i(TAG, "MOD_IMPORT: picked folder " + path);
        startModImport(() -> ModImporter.importFolder(this, folder), folder.getName());
    }

    /**
     * Copies a mod on a thread of its own: unpacking a few hundred megabytes on the UI thread would
     * freeze the launcher, and the list has to keep drawing the busy state while it runs.
     */
    private void startModImport(java.util.concurrent.Callable<ModImporter.Outcome> work,
                                String label) {
        if (!MOD_IMPORTING.compareAndSet(false, true)) {
            return;
        }
        host.setModsBusy(true);
        if (label != null) {
            host.showModsNote(getString(R.string.mods_import_working, label), false);
        }
        final Thread worker = new Thread(() -> {
            ModImporter.Outcome outcome = null;
            try {
                outcome = work.call();
            } catch (Exception e) {
                Log.w(TAG, "MOD_IMPORT: the import threw", e);
            }
            final ModImporter.Outcome result = outcome;
            runOnUiThread(() -> finishModImport(result));
        }, "mod-import");
        worker.start();
    }

    /** Draws what the import came to, and re-reads the list when it installed something. */
    private void finishModImport(ModImporter.Outcome result) {
        MOD_IMPORTING.set(false);
        if (destroyed) {
            return;
        }
        host.setModsBusy(false);
        if (result != null && result.ok) {
            host.showModsNote(getString(R.string.mods_import_done, result.name), true);
            return;
        }
        final ModImport.Reason reason = result == null ? ModImport.Reason.BROKEN : result.reason;
        showImportRefused(getString(ModImporter.reasonText(reason)));
    }

    private void showImportRefused(String reason) {
        host.setModsBusy(false);
        host.showModsNote(getString(R.string.mods_import_failed, reason), false);
    }

    /**
     * The backend changed.  The store is already written by the host; a running game keeps the
     * device it made, so the change is for the next launch and the section says so.
     */
    @Override
    public void onGraphicsBackendChange(String backend) {
        Log.i(TAG, "GRAPHICS: backend saved as " + backend + " for the next launch");
    }

    /**
     * Runs one backend's real test in its own SDLActivity and returns.  A separate activity rather
     * than a native call here: the probe needs SDL's surface and SDL_main's thread, which only an
     * SDLActivity has, and it must run without a validated game folder.
     */
    @Override
    public void onTestGraphics(String backend) {
        probeBackend = GraphicsBackendValue.normalise(backend);
        final java.util.List<String> bundled = GraphicsSettings.bundledBackends(this);
        if (!GraphicsSettings.supportsBackend(this, probeBackend)) {
            // Reject before starting an SDLActivity: a single-renderer APK cannot host the other
            // renderer's probe, and a unified APK carries both.  The report names the capability.
            Log.w(TAG, "GRAPHICS: " + probeBackend + " is not in this APK; bundled=" + bundled);
            host.finishGraphicsTest(probeBackend,
                    GraphicsBackendValue.unsupportedReport(bundled, probeBackend));
            return;
        }
        if (!EngineLibraries.available(this, probeBackend)) {
            // The engine's probe is SDL_main inside libgenerals.so, so a build without the engine
            // has no version of it.  The question the page asks - what is this GPU, and how fast
            // does a frame come back - is still answerable: the launcher's own frame probe draws
            // offscreen and needs only the driver.  A build that has the engine keeps using the
            // engine's probe, because that is the frame rate that matters.
            Log.i(TAG, "GRAPHICS: no engine library in this APK; running the launcher's own "
                    + probeBackend + " frame test");
            runFrameProbe(probeBackend);
            return;
        }
        Log.i(TAG, "GRAPHICS: testing " + probeBackend);
        endStaleProbeProcess();
        try {
            Intent intent = new Intent(this, GraphicsProbeActivity.class);
            intent.putExtra(GraphicsProbeActivity.EXTRA_BACKEND, probeBackend);
            startActivityForResult(intent, REQUEST_GRAPHICS_PROBE);
        } catch (RuntimeException e) {
            Log.e(TAG, "GRAPHICS: could not start the " + probeBackend + " test", e);
            host.finishGraphicsTest(probeBackend,
                    "FAIL\nbackend: " + probeBackend + "\nstage: launch\nerror: "
                            + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /**
     * Runs the launcher's own frame test for [backend] on a worker thread and posts the report back.
     *
     * <p>A thread of its own, not the UI thread: an EGL context is bound to the thread that created
     * it, and a driver that takes a second to answer must not freeze the page the player is looking
     * at.  The host is told on the UI thread, which is where its Compose state may be written.
     */
    private void runFrameProbe(String backend) {
        final String tested = backend;
        final Thread worker = new Thread(() -> {
            String report;
            try {
                report = GraphicsFrameProbe.run(tested, GraphicsFrameProbe.FRAMES);
            } catch (Throwable t) {
                Log.w(TAG, "GRAPHICS: the " + tested + " frame test threw", t);
                report = GraphicsFrameReport.failed(tested, "run the probe",
                        t.getClass().getSimpleName() + ": " + t.getMessage());
            }
            final String answer = report;
            Log.i(TAG, "GRAPHICS: " + tested + " frame test finished: "
                    + answer.substring(0, Math.min(24, answer.length())));
            runOnUiThread(() -> host.finishGraphicsTest(tested, answer));
        }, "zh-frame-probe-" + tested);
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * A :probe process left from an earlier test cannot run SDL_main again (SDLActivity exits from
     * onCreate), so it is ended before the next test is started.  Only this app's own :probe.
     */
    private void endStaleProbeProcess() {
        try {
            android.app.ActivityManager manager =
                    (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (manager == null || manager.getRunningAppProcesses() == null) {
                return;
            }
            for (android.app.ActivityManager.RunningAppProcessInfo info : manager.getRunningAppProcesses()) {
                if (GameRunJournal.isProbeProcess(info.processName)
                        && info.processName.startsWith(getPackageName())
                        && info.pid != android.os.Process.myPid()) {
                    Log.i(TAG, "GRAPHICS: ending the previous test process pid=" + info.pid);
                    android.os.Process.killProcess(info.pid);
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "GRAPHICS: could not check for an old test process", e);
        }
    }

    /** Reads the report the probe wrote and shows it; a missing report is a failure, not a pass. */
    private void finishGraphicsProbe() {
        String report = "";
        String appStorage = GameBootstrap.appStoragePath(this);
        if (appStorage != null && !appStorage.isEmpty()) {
            java.io.File file = new java.io.File(new java.io.File(appStorage, AppStorage.CONFIG_DIR),
                    "graphics-probe-" + probeBackend + ".txt");
            try {
                byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
                report = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                Log.w(TAG, "GRAPHICS: no report at " + file, e);
            }
        }
        if (report.isEmpty()) {
            report = "FAIL\nbackend: " + probeBackend
                    + "\nstage: report\nerror: the test wrote no report (it may have crashed or timed out)";
        }
        Log.i(TAG, "GRAPHICS: " + probeBackend + " test finished: "
                + report.substring(0, Math.min(24, report.length())));
        host.finishGraphicsTest(probeBackend, report);
    }

    @Override
    public void onShowRequirements() {
        startActivity(new Intent(this, CompatibilityActivity.class));
    }

    @Override
    public void onShowLogs() {
        LogFiles.launcher(getExternalFilesDir(null), "LOGS: viewer requested from the launcher");
        startActivity(new Intent(this, LogViewerActivity.class));
    }

    // --- Touch controls -------------------------------------------------------------------

    /**
     * The game the touch preferences belong to. This launcher starts Zero Hour; the separately
     * chosen base game is data that Zero Hour reads, not a second game with a layout of its own.
     * The key is still passed around, because the toolbox stores its settings per game and a
     * second game, if one is ever added here, must not inherit this one's placement.
     */
    static String getSelectedGame(Context context) {
        return "zh";
    }

    /**
     * Reads both touch switches from the stores the game itself reads, and shows them.
     *
     * <p>Read rather than remembered: the in-game toolbox can change them while a match runs, and
     * the launcher is the second opinion on what they are. A store that cannot be read leaves the
     * switches as they were - the launcher must still open.
     */
    private void refreshTouchControls() {
        if (destroyed || host == null) {
            return;
        }
        try {
            TouchControlConfig config = TouchControlConfig.load(this);
            ToolboxConfig toolbox = ToolboxConfig.load(this, getSelectedGame(this));
            boolean debugAvailable = GameFolderStore.gamePath(this) != null;
            host.renderTouchControls(config.enabled, toolbox.enabled,
                    debugAvailable && TouchDebugMarker.isEnabled(this), debugAvailable,
                    MenuLayoutStore.isVertical(this));
        } catch (RuntimeException e) {
            Log.e(TAG, "could not read the touch preferences", e);
        }
    }

    @Override
    public void onTouchButtonsChange(boolean enabled) {
        try {
            TouchControlConfig config = TouchControlConfig.load(this);
            config.enabled = enabled;
            config.save(this);
        } catch (RuntimeException e) {
            Log.e(TAG, "could not save the shortcut-button switch", e);
        }
        refreshTouchControls();
    }

    /**
     * Stores where the game's menus stand.  The engine reads the switch at the next start, before it
     * builds its first menu, so a session already running keeps the layout it began with.
     */
    @Override
    public void onMenuLayoutChange(boolean vertical) {
        MenuLayoutStore.set(this, vertical
                ? LaunchArguments.MENU_LAYOUT_VERTICAL : LaunchArguments.MENU_LAYOUT_HORIZONTAL);
        refreshTouchControls();
    }

    @Override
    public void onToolboxChange(boolean enabled) {
        String game = getSelectedGame(this);
        try {
            ToolboxConfig.migrate(this, game);
            ToolboxConfig config = ToolboxConfig.load(this, game);
            config.enabled = enabled;
            config.save(this, game);
        } catch (RuntimeException e) {
            Log.e(TAG, "could not save the toolbox switch", e);
        }
        refreshTouchControls();
    }

    @Override
    public void onOpenTouchEditor() {
        startActivity(new Intent(this, TouchControlsActivity.class));
    }

    /**
     * Writes or removes the marker file the native gesture layer reads for its diagnostics. The
     * switch is re-read afterwards, so a folder that could not be written leaves it showing what
     * the engine will really see.
     */
    @Override
    public void onTouchDebugChange(boolean enabled) {
        if (!TouchDebugMarker.setEnabled(this, enabled)) {
            Log.w(TAG, "could not " + (enabled ? "create " : "delete ") + TouchDebugMarker.FILE_NAME);
        }
        refreshTouchControls();
    }

    /**
     * Throws the touch layout away and puts the default one back. The toolbox settings go with it:
     * its default-layout snapshot would otherwise restore the very layout the player just cleared.
     * Both stores are then re-read, so the switches show what the game will actually do.
     */
    @Override
    public void onResetTouchLayout() {
        try {
            TouchControlConfig.reset(this);
            ToolboxConfig.reset(this, getSelectedGame(this));
        } catch (RuntimeException e) {
            Log.e(TAG, "could not reset the touch layout", e);
        }
        refreshTouchControls();
    }
}
