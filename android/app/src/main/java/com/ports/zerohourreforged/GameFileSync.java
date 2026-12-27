/*
 * GameFileSync for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The game files a list names, brought into an installation - and the copy that was there kept.
 *
 * <p>The launcher syncs an installation against a file list after the player picks the folder: every
 * listed file whose bytes differ is replaced by the listed copy, and the bytes that were there are
 * copied into an archive folder first.  Nothing is ever deleted, and a file that cannot be brought
 * in is left exactly as it was and reported - an install is never refused over a file the player
 * can keep playing on.
 *
 * <p>Two lists are understood, and they mean the same thing to this class:
 * <ul>
 * <li>the service's JSON list, {@code {"files":[{"path","sha256","url"},...]}}, whose {@code url}
 *     (or {@code baseUrl} + {@code path}) is where the bytes come from; and</li>
 * <li>{@code overlay-manifest.txt}, the list the APK ships beside its own overlay, whose lines are
 *     {@code path<TAB>size<TAB>sha256}.</li>
 * </ul>
 *
 * <p>The bytes are only written once their own sha256 matches the list's: a proxy page, a partial
 * download or the wrong release leaves the installation untouched instead of half-replaced.  A path
 * outside the folder, an absolute path or a name that is not ASCII is refused, so a list can never
 * write above the installation the player picked.
 *
 * <p>Pure Java on purpose (no {@code android.*}): {@code Tests/android-storage} drives these rules on
 * the build host, and {@link GameFiles} is the Android half that reads the list and the bytes.
 */
public final class GameFileSync {

    /** The list the APK carries beside {@code assets/Assets}; see {@code android-packages.sh}. */
    public static final String OVERLAY_MANIFEST = "overlay-manifest.txt";

    /** A list that names more than this is refused outright: no release is that big. */
    static final int MAX_ENTRIES = 20000;

    /** One file of a list: where it goes, what it must hold, and where the bytes are. */
    public static final class Entry {
        public final String path;
        public final String sha256;
        public final String url;

        Entry(String path, String sha256, String url) {
            this.path = path;
            this.sha256 = sha256;
            this.url = url;
        }

        @Override
        public String toString() {
            return path;
        }
    }

    /** Where an entry's bytes come from: the network, the APK, a test. */
    public interface Source {
        byte[] read(String url) throws IOException;
    }

    /** What one file's sync came to. */
    public enum Outcome {
        /** The file already holds the listed bytes. */
        CURRENT,
        /** The file was replaced, and its old bytes are in the archive. */
        REPLACED,
        /** The file was not there, and now is. */
        ADDED,
        /** Nothing was written: the bytes could not be read, or were not the ones listed. */
        FAILED,
        /** The entry names a path this class will not write. */
        REFUSED
    }

    /** What a whole sync came to, for the status line and the log. */
    public static final class Report {
        public final int checked;
        public final int current;
        public final int replaced;
        public final int added;
        public final int failed;
        public final int refused;
        public final List<String> failures;
        /** Where the replaced copies were kept, or null when nothing was replaced. */
        public final File archived;

        Report(int checked, int current, int replaced, int added, int failed, int refused,
                List<String> failures, File archived) {
            this.checked = checked;
            this.current = current;
            this.replaced = replaced;
            this.added = added;
            this.failed = failed;
            this.refused = refused;
            this.failures = failures;
            this.archived = archived;
        }

        /** How many files the sync wrote. */
        public int written() {
            return replaced + added;
        }

        /** True when every listed file already held the listed bytes. */
        public boolean upToDate() {
            return written() == 0 && failed == 0 && refused == 0;
        }

        @Override
        public String toString() {
            return checked + " listed, " + written() + " written (" + replaced + " replaced, "
                    + added + " added), " + current + " already current, " + failed + " failed, "
                    + refused + " refused";
        }
    }

    private static final Pattern OBJECT = Pattern.compile("\\{[^{}]*\\}");
    private static final Pattern PATH = Pattern.compile("\"path\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern HASH = Pattern.compile("\"sha256\"\\s*:\\s*\"([0-9a-fA-F]{64})\"");
    private static final Pattern URL = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"");

    private GameFileSync() {
    }

    // --- The lists -----------------------------------------------------------------------------

    /**
     * The service's JSON list: every object that names both a path and a sha256.  {@code baseUrl},
     * when given, is what a {@code url} field that is a bare path is resolved against - and is what
     * an entry without a {@code url} uses, so a list can be nothing but names and hashes.
     */
    public static List<Entry> parseManifest(String json, String baseUrl) {
        final List<Entry> entries = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return entries;
        }
        final String base = baseUrl == null ? "" : baseUrl;
        final Matcher objects = OBJECT.matcher(json);
        while (objects.find() && entries.size() < MAX_ENTRIES) {
            final String object = objects.group();
            final Matcher path = PATH.matcher(object);
            final Matcher hash = HASH.matcher(object);
            if (!path.find() || !hash.find()) {
                continue;
            }
            final Matcher url = URL.matcher(object);
            String location = url.find() ? url.group(1) : "";
            if (location.isEmpty() && !base.isEmpty()) {
                location = joins(base, path.group(1));
            }
            entries.add(new Entry(path.group(1), hash.group(1).toLowerCase(Locale.ROOT), location));
        }
        return entries;
    }

    /**
     * The APK's {@code overlay-manifest.txt}: an optional {@code #version} line, then
     * {@code path<TAB>size<TAB>sha256} per file.  {@code assetPrefix} is what each path is resolved
     * against to read its bytes out of the APK - {@code "Assets/"} for the overlay the engine
     * extracts.
     */
    public static List<Entry> parseOverlayManifest(String text, String assetPrefix) {
        final List<Entry> entries = new ArrayList<>();
        if (text == null) {
            return entries;
        }
        final String prefix = assetPrefix == null ? "" : assetPrefix;
        for (String line : text.split("\r?\n")) {
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            final String[] fields = line.split("\t");
            if (fields.length < 3 || fields[2].length() != 64) {
                continue;
            }
            final String hash = fields[2].toLowerCase(Locale.ROOT);
            if (!hash.matches("[0-9a-f]{64}")) {
                continue;
            }
            if (entries.size() >= MAX_ENTRIES) {
                break;
            }
            entries.add(new Entry(fields[0], hash, prefix + fields[0]));
        }
        return entries;
    }

    private static String joins(String base, String path) {
        if (base.isEmpty()) {
            return path;
        }
        return base.endsWith("/") ? base + path : base + "/" + path;
    }

    // --- The rules -----------------------------------------------------------------------------

    /**
     * Whether a listed path may be written below the installation: relative, ASCII, and no segment
     * that climbs out.  The engine's names are ASCII, so a name outside it is a list that has gone
     * wrong, not a file the game reads.
     */
    public static boolean safePath(String path) {
        if (path == null || path.isEmpty() || path.length() > 512) {
            return false;
        }
        if (path.charAt(0) == '/' || path.charAt(0) == '\\') {
            return false;
        }
        if (path.length() > 1 && path.charAt(1) == ':') {
            return false;
        }
        for (int i = 0; i < path.length(); i++) {
            final char c = path.charAt(i);
            if (c < 0x20 || c >= 0x7f) {
                return false;
            }
        }
        for (String segment : path.replace('\\', '/').split("/")) {
            if (segment.equals("..") || segment.equals(".")) {
                return false;
            }
        }
        return true;
    }

    /** The sha256 of some bytes, as 64 lower-case hex digits. */
    public static String sha256(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** The sha256 of a file, or null when it cannot be read. */
    public static String sha256(File file) {
        try (InputStream input = new FileInputStream(file)) {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] buffer = new byte[1 << 20];
            int n;
            while ((n = input.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
            }
            return hex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            return null;
        }
    }

    private static String hex(byte[] digest) {
        final StringBuilder text = new StringBuilder(64);
        for (byte b : digest) {
            text.append(Character.forDigit((b >> 4) & 0xf, 16));
            text.append(Character.forDigit(b & 0xf, 16));
        }
        return text.toString();
    }

    // --- The sync ------------------------------------------------------------------------------

    /**
     * Brings {@code folder} in line with {@code entries}.
     *
     * <p>{@code archiveRoot} + {@code stamp} is where a replaced file's old bytes are kept, at its
     * own relative path - so the player can put a modification back by hand, and nothing the sync
     * ever touched is lost.  A failed entry leaves its file as it was: the bytes are read and
     * verified in memory before anything is written.
     */
    public static Report run(File folder, File archiveRoot, String stamp, List<Entry> entries,
            Source source) {
        int current = 0;
        int replaced = 0;
        int added = 0;
        int refused = 0;
        final List<String> failures = new ArrayList<>();
        File archived = null;
        int checked = 0;
        for (Entry entry : entries) {
            if (!safePath(entry.path) || entry.sha256 == null || entry.sha256.length() != 64) {
                refused++;
                continue;
            }
            checked++;
            final File target = new File(folder, entry.path.replace('\\', '/'));
            final String existing = target.isFile() ? sha256(target) : null;
            if (target.isFile() && entry.sha256.equals(existing)) {
                current++;
                continue;
            }
            try {
                final byte[] data = source.read(entry.url);
                if (data == null || !entry.sha256.equals(sha256(data))) {
                    failures.add(entry.path + ": the copy sent is not the one the list names");
                    continue;
                }
                if (target.isFile()) {
                    final File kept = new File(new File(archiveRoot, stamp),
                            entry.path.replace('\\', '/'));
                    if (!copy(target, kept)) {
                        failures.add(entry.path + ": the old copy could not be kept");
                        continue;
                    }
                    archived = new File(archiveRoot, stamp);
                }
                if (!write(target, data)) {
                    failures.add(entry.path + ": the file could not be written");
                    continue;
                }
                if (existing == null) {
                    added++;
                } else {
                    replaced++;
                }
            } catch (IOException e) {
                failures.add(entry.path + ": " + e.getMessage());
            }
        }
        return new Report(checked, current, replaced, added, failures.size(), refused, failures,
                archived);
    }

    /** The old copy, at the same relative path under the archive folder. */
    private static boolean copy(File from, File to) {
        try {
            final File parent = to.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                return false;
            }
            try (InputStream input = new FileInputStream(from);
                    FileOutputStream output = new FileOutputStream(to)) {
                final byte[] buffer = new byte[1 << 20];
                int n;
                while ((n = input.read(buffer)) > 0) {
                    output.write(buffer, 0, n);
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Written beside the file and moved over it, so a reader sees one copy or the other. */
    private static boolean write(File target, byte[] data) {
        final File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return false;
        }
        final File scratch = new File(target.getPath() + ".zhsync");
        try (FileOutputStream output = new FileOutputStream(scratch)) {
            output.write(data);
        } catch (IOException e) {
            scratch.delete();
            return false;
        }
        if (target.isFile() && !target.delete()) {
            scratch.delete();
            return false;
        }
        if (!scratch.renameTo(target)) {
            scratch.delete();
            return false;
        }
        return true;
    }

    /** A whole manifest as bytes, for a {@link Source} that reads one file. */
    static byte[] bytes(String text) {
        return text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
    }

    /** A text asset or page, as one string, for a {@link Source} that returns bytes. */
    static String text(byte[] data) {
        return data == null ? "" : new String(data, StandardCharsets.UTF_8);
    }

    /** Reads a whole stream, for the Android half's asset and HTTP sources. */
    public static byte[] readAll(InputStream input) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final byte[] buffer = new byte[1 << 16];
        int n;
        while ((n = input.read(buffer)) > 0) {
            bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
    }
}
