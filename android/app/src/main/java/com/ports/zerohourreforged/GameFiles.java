/*
 * GameFiles for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The installation's game files, synced against the list this build trusts.
 *
 * <p>Two lists, one meaning.  A build that names {@link BuildConfig#GAME_FILES_URL} reads that list
 * over HTTPS and fetches the bytes from the addresses it gives; every other build uses the list the
 * APK carries beside its own overlay ({@code assets/overlay-manifest.txt}), whose bytes come out of
 * the same APK.  The second is why a repair works with no network at all: the files a release ships
 * are in the APK already.
 *
 * <p>Whatever the source, {@link GameFileSync} makes the rules: a file whose bytes differ is
 * replaced, its old bytes are copied into {@code USER_DATA/Reforged/Archived/gamefiles-<stamp>} at
 * their own relative path first, and a file that cannot be brought in is left alone and reported.
 * Nothing is refused and nothing is deleted - a player's edited copy is kept, not objected to.
 *
 * <p>The sync writes into the folder the player picked.  A file the APK's overlay also ships is read
 * from the overlay first, so this repairs the installation itself - the loose {@code Data/},
 * {@code Art/} and {@code Window/} files of a repack, and the base game's archives - and never
 * fights the overlay the engine extracts.
 *
 * <p>Two things keep a pick from becoming work every time.  The sync keeps a record of what it left
 * ({@code config/gamefiles/}), so an installation it already synced is proven untouched by a stat
 * instead of a hash - a folder picked twice reads nothing and writes nothing.  And before a byte is
 * fetched, the application's own overlay is asked for it: picking a second installation copies the
 * files out of the phone instead of downloading them again.
 */
public final class GameFiles {

    private static final String TAG = "GeneralsAndroid";

    /** Where replaced copies are kept, below the user-data root. */
    static final String ARCHIVE_DIR = "Archived";

    /** How long the list and each file may take before the sync gives up, in milliseconds. */
    private static final int CONNECT_TIMEOUT = 15000;
    private static final int READ_TIMEOUT = 30000;

    private GameFiles() {
    }

    /** What one sync came to: a report, or the reason there is none. */
    public static final class Result {
        public final GameFileSync.Report report;
        public final String problem;

        Result(GameFileSync.Report report, String problem) {
            this.report = report;
            this.problem = problem;
        }
    }

    /**
     * Syncs {@code folder} against the list, keeping what it replaces under
     * {@code sharedRoot}/Documents/Generals/Reforged/Archived.  Never throws: a list that cannot be
     * read, a network that is down or a file that cannot be written is a {@link Result#problem} or a
     * failure inside the report, never an exception for the launcher to handle.
     */
    public static Result sync(Context context, File folder, File sharedRoot) {
        final Listing listing;
        try {
            listing = listing(context);
        } catch (IOException e) {
            Log.w(TAG, "GAME_FILES: the list could not be read: " + e.getMessage());
            return new Result(null, e.getMessage());
        }
        if (listing.entries.isEmpty()) {
            Log.w(TAG, "GAME_FILES: the list names no file; nothing to sync");
            return new Result(null, null);
        }
        final File archive = new File(AppStorage.userDataRoot(sharedRoot), ARCHIVE_DIR);
        final String stamp = "gamefiles-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
                .format(new Date());
        final GameFileSync.Report report = GameFileSync.run(folder, archive, stamp,
                listing.entries, source(context), record(context, folder), copies(context));
        keepRecord(context, folder, listing.digest, report);
        Log.i(TAG, "GAME_FILES: " + folder.getAbsolutePath() + " -> " + report
                + (report.archived != null ? ", old copies in " + report.archived : ""));
        for (String failure : report.failures) {
            Log.w(TAG, "GAME_FILES: " + failure);
        }
        return new Result(report, null);
    }

    /** A list this build trusts and the name that tells it from another. */
    static final class Listing {
        final List<GameFileSync.Entry> entries;
        final String digest;

        Listing(List<GameFileSync.Entry> entries) {
            this.entries = entries;
            this.digest = GameFileSync.digestOf(entries);
        }
    }

    /** The list this build trusts: the remote one when the build names it, else the APK's own. */
    static Listing listing(Context context) throws IOException {
        final String url = BuildConfig.GAME_FILES_URL == null ? "" : BuildConfig.GAME_FILES_URL.trim();
        if (!url.isEmpty()) {
            if (!url.startsWith("https://")) {
                throw new IOException("the game-file list is not an https address: " + url);
            }
            final byte[] list = fetch(url);
            return new Listing(GameFileSync.parseManifest(GameFileSync.text(list), baseOf(url)));
        }
        try (InputStream input = context.getAssets().open(GameFileSync.OVERLAY_MANIFEST)) {
            return new Listing(GameFileSync.parseOverlayManifest(
                    GameFileSync.text(GameFileSync.readAll(input)), "Assets/"));
        }
    }

    /** The directory a list's relative addresses resolve against: everything up to its last '/'. */
    static String baseOf(String url) {
        final int slash = url == null ? -1 : url.lastIndexOf('/');
        return slash <= "https://".length() ? "" : url.substring(0, slash);
    }

    /** The bytes of a listed file: out of the APK for an asset, over HTTPS for an address. */
    static GameFileSync.Source source(Context context) {
        return location -> {
            if (location == null || location.isEmpty()) {
                throw new IOException("the list names no address for this file");
            }
            if (location.startsWith("Assets/")) {
                try (InputStream input = context.getAssets().open(location)) {
                    return GameFileSync.readAll(input);
                }
            }
            if (!location.startsWith("https://")) {
                throw new IOException("only https addresses and the APK's own files are read: "
                        + location);
            }
            return fetch(location);
        };
    }

    /**
     * The files the phone already holds: the application's own overlay, the copy of {@code
     * assets/Assets} the engine extracted on the first launch.
     *
     * <p>Read before the network, so a second installation - or the same one after an app update
     * wiped its record - is filled from storage instead of a download.  Nothing is trusted on
     * faith: the bytes are returned only when their sha256 is the listed one, and the sync hashes
     * them again before it writes.
     */
    static GameFileSync.Copies copies(Context context) {
        final File overlay = overlay(context);
        if (overlay == null) {
            return (path, sha256) -> null;
        }
        return (path, sha256) -> {
            if (sha256 == null) {
                return null;
            }
            final File local = new File(overlay, path);
            if (!local.isFile()) {
                return null;
            }
            final byte[] data;
            try (InputStream input = new FileInputStream(local)) {
                data = GameFileSync.readAll(input);
            }
            return sha256.equals(GameFileSync.sha256(data)) ? data : null;
        };
    }

    /** The application's overlay, or null when Android did not provide an application directory. */
    private static File overlay(Context context) {
        final File files = context.getExternalFilesDir(null);
        return files == null ? null : AppStorage.overlayDir(files);
    }

    /**
     * What the last sync of {@code folder} left, or null when there is none for this list.
     *
     * <p>A record is read, never required: a missing, unreadable or outdated one costs a hash of the
     * installation, which is what every sync did before the record existed.
     */
    static GameFileSync.Record record(Context context, File folder) {
        final File file = recordFile(context, folder);
        if (file == null || !file.isFile()) {
            return null;
        }
        try (InputStream input = new FileInputStream(file)) {
            return GameFileSync.read(GameFileSync.text(GameFileSync.readAll(input)));
        } catch (IOException e) {
            Log.w(TAG, "GAME_FILES: the record could not be read: " + e.getMessage());
            return null;
        }
    }

    /** Keeps what this sync left, so the next one over the same folder reads nothing it needn't. */
    static void keepRecord(Context context, File folder, String digest, GameFileSync.Report report) {
        final File file = recordFile(context, folder);
        if (file == null || report == null) {
            return;
        }
        final File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            Log.w(TAG, "GAME_FILES: could not make " + parent.getAbsolutePath());
            return;
        }
        final String text = GameFileSync.format(new GameFileSync.Record(digest, report.stamps));
        if (!GameFileSync.write(file, GameFileSync.bytes(text))) {
            Log.w(TAG, "GAME_FILES: the record could not be written to " + file.getAbsolutePath());
        }
    }

    /**
     * The record's file for one installation, named by the folder's path so two installations do
     * not overwrite each other's.
     */
    private static File recordFile(Context context, File folder) {
        final File files = context.getExternalFilesDir(null);
        if (files == null || folder == null) {
            return null;
        }
        final String key = GameFileSync
                .sha256(GameFileSync.bytes(folder.getAbsolutePath()))
                .substring(0, 16);
        return new File(AppStorage.gameFilesRecordDir(files), key + ".stamps");
    }

    /** One HTTPS page or file, read whole; a refusal is an {@link IOException} naming the status. */
    private static byte[] fetch(String address) throws IOException {
        final HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setConnectTimeout(CONNECT_TIMEOUT);
            connection.setReadTimeout(READ_TIMEOUT);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "ZeroHourReforged-Android");
            final int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + status + " from " + address);
            }
            try (InputStream input = connection.getInputStream()) {
                return GameFileSync.readAll(input);
            }
        } finally {
            connection.disconnect();
        }
    }
}
