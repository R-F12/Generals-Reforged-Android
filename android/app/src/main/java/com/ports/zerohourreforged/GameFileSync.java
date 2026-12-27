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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * <p>Two things keep that from becoming work every time the folder is picked.  A {@link Record}
 * left by the last sync proves an untouched file by its stat, so an installation that is already in
 * step is not read at all.  And a {@link Copies} provider is asked before the source, so bytes the
 * device already holds are copied out of the phone instead of fetched again.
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

    /** The first line of a sync record; a record written by another version is not read. */
    private static final String RECORD_VERSION = "#version 1";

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

    /**
     * Bytes for a listed file that are already on the device, asked before {@link Source}.
     *
     * <p>This is what stops a second installation, or a folder picked again after a reinstall,
     * from fetching files the phone already holds: the application's own overlay is read instead
     * of the network.  A provider returns null for anything it cannot vouch for, and whatever it
     * returns is hashed against the list before a byte is written, so a provider can be wrong
     * about a file but cannot make the sync write the wrong bytes.
     */
    public interface Copies {
        byte[] read(String path, String sha256) throws IOException;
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
        /** Files the record proved untouched, without reading them. */
        public final int trusted;
        /** Files read out of the device instead of the source. */
        public final int reused;
        public final List<String> failures;
        /** Where the replaced copies were kept, or null when nothing was replaced. */
        public final File archived;
        /** The installation as this sync left it, for the next sync's record. */
        public final List<Stamp> stamps;

        Report(int checked, int current, int replaced, int added, int failed, int refused,
                int trusted, int reused, List<String> failures, File archived, List<Stamp> stamps) {
            this.checked = checked;
            this.current = current;
            this.replaced = replaced;
            this.added = added;
            this.failed = failed;
            this.refused = refused;
            this.trusted = trusted;
            this.reused = reused;
            this.failures = failures;
            this.archived = archived;
            this.stamps = stamps;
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
                    + added + " added), " + current + " already current (" + trusted
                    + " proven by the record), " + reused + " read from the device, " + failed
                    + " failed, " + refused + " refused";
        }
    }

    /** One file as a sync left it: how big it was, when it was written, and what it held. */
    public static final class Stamp {
        public final String path;
        public final long size;
        public final long modified;
        public final String sha256;

        public Stamp(String path, long size, long modified, String sha256) {
            this.path = path;
            this.size = size;
            this.modified = modified;
            this.sha256 = sha256;
        }

        @Override
        public String toString() {
            return path;
        }
    }

    /**
     * What one sync left behind, per file, so the next one can prove an untouched file by its stat.
     *
     * <p>Three numbers have to agree before a file is trusted - its size, its modification time and
     * the hash the list names - and a fourth, its own modification time, has to be readable at all.
     * This is the rule the engine's extraction of the APK overlay already follows, for the same
     * reason: hashing an installation on every launch reads hundreds of megabytes to learn nothing,
     * and the sync runs every time a folder is picked.  It carries the engine's edge as well: a file
     * edited in place to the same size with its modification time put back is trusted.
     *
     * <p>{@link #list} names the list the stamps belong to.  Stamps under another list are never
     * used, because a record is evidence about the list it was made from and nothing else.
     */
    public static final class Record {
        public final String list;
        public final List<Stamp> stamps;
        private final Map<String, Stamp> byPath;

        public Record(String list, List<Stamp> stamps) {
            this.list = list == null ? "" : list;
            this.stamps = stamps == null ? new ArrayList<>() : new ArrayList<>(stamps);
            this.byPath = new HashMap<>();
            for (Stamp stamp : this.stamps) {
                this.byPath.put(stamp.path, stamp);
            }
        }

        /** The stamp for {@code path}, or null when this record never saw it. */
        public Stamp find(String path) {
            return byPath.get(path);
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

    /**
     * A name for a list: the sha256 of its paths and hashes, in order.
     *
     * <p>Two builds whose lists differ in a path, a hash or their number get different names, and a
     * list rewritten with different whitespace or a new comment keeps its own - which is what makes
     * a record usable across a reformatted manifest and useless across a changed one.
     */
    public static String digestOf(List<Entry> entries) {
        final StringBuilder text = new StringBuilder();
        if (entries != null) {
            for (Entry entry : entries) {
                text.append(entry.path).append('\t').append(entry.sha256).append('\n');
            }
        }
        return sha256(bytes(text.toString()));
    }

    /** {@code record} as the text its file holds: its version, the list's name, then one line each. */
    public static String format(Record record) {
        final StringBuilder text = new StringBuilder();
        text.append(RECORD_VERSION).append('\n');
        text.append("#list ").append(record.list).append('\n');
        for (Stamp stamp : record.stamps) {
            text.append(stamp.size).append('\t').append(stamp.modified).append('\t')
                    .append(stamp.sha256).append('\t').append(stamp.path).append('\n');
        }
        return text.toString();
    }

    /**
     * {@code text} as a {@link Record}, or null when it is not one this build can trust.
     *
     * <p>A record only ever saves work: one that cannot be read costs a hash of the installation,
     * never a wrong write.  So anything doubtful - no version line, no list name, a line that is
     * not {@code size, time, hash, path}, or a path the sync would refuse anyway - drops the whole
     * record rather than part of it.
     */
    public static Record read(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String list = "";
        boolean versioned = false;
        final List<Stamp> stamps = new ArrayList<>();
        for (String line : text.split("\r?\n")) {
            if (line.isEmpty()) {
                continue;
            }
            if (line.charAt(0) == '#') {
                if (line.startsWith(RECORD_VERSION)) {
                    versioned = true;
                } else if (line.startsWith("#list ")) {
                    list = line.substring("#list ".length()).trim();
                }
                continue;
            }
            final String[] fields = line.split("\t");
            if (fields.length != 4 || !fields[2].matches("[0-9a-fA-F]{64}") || !safePath(fields[3])) {
                return null;
            }
            final long size;
            final long modified;
            try {
                size = Long.parseLong(fields[0]);
                modified = Long.parseLong(fields[1]);
            } catch (NumberFormatException e) {
                return null;
            }
            stamps.add(new Stamp(fields[3], size, modified, fields[2].toLowerCase(Locale.ROOT)));
        }
        if (!versioned || list.isEmpty()) {
            return null;
        }
        return new Record(list, stamps);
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
        return run(folder, archiveRoot, stamp, entries, source, null, null);
    }

    /**
     * The same sync, told what the last one left ({@code known}) and what the device already holds
     * ({@code copies}).
     *
     * <p>{@code known} is only evidence about its own list: a record made from another list is
     * ignored whole.  {@code copies} is asked before {@code source}, so a file the phone already
     * holds is read from the phone instead of fetched - and a provider that hands back something
     * else still cannot put it in the installation, because the bytes are hashed first.
     *
     * <p>The report carries the installation as this sync left it, so the caller can keep it as the
     * next sync's record.  A file that was not reached is simply absent from those stamps, which
     * makes the next sync look at it again - the safe direction for a partial run.
     */
    public static Report run(File folder, File archiveRoot, String stamp, List<Entry> entries,
            Source source, Record known, Copies copies) {
        final Record record = known != null && known.list.equals(digestOf(entries)) ? known : null;
        int current = 0;
        int replaced = 0;
        int added = 0;
        int refused = 0;
        int trusted = 0;
        int reused = 0;
        final List<String> failures = new ArrayList<>();
        final List<Stamp> stamps = new ArrayList<>(entries.size());
        File archived = null;
        int checked = 0;
        for (Entry entry : entries) {
            if (!safePath(entry.path) || entry.sha256 == null || entry.sha256.length() != 64) {
                refused++;
                continue;
            }
            checked++;
            final File target = new File(folder, entry.path.replace('\\', '/'));
            final boolean present = target.isFile();
            final long size = present ? target.length() : -1;
            final long modified = present ? target.lastModified() : -1;

            // The record proves an untouched file by its stat alone: same size, same write time,
            // same listed hash.  This is what keeps the installation from being read again on every
            // folder pick, and what keeps a stable installation from growing a new archive.
            final Stamp prior = record == null ? null : record.find(entry.path);
            if (prior != null && modified > 0 && prior.modified == modified && prior.size == size
                    && entry.sha256.equals(prior.sha256)) {
                current++;
                trusted++;
                stamps.add(prior);
                continue;
            }

            final String existing = present ? sha256(target) : null;
            if (present && entry.sha256.equals(existing)) {
                current++;
                stamps.add(new Stamp(entry.path, size, modified, entry.sha256));
                continue;
            }
            try {
                byte[] data = copies == null ? null : copies.read(entry.path, entry.sha256);
                if (data != null && !entry.sha256.equals(sha256(data))) {
                    data = null;
                }
                if (data != null) {
                    reused++;
                } else {
                    data = source.read(entry.url);
                }
                if (data == null || !entry.sha256.equals(sha256(data))) {
                    failures.add(entry.path + ": the copy sent is not the one the list names");
                    continue;
                }
                if (present) {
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
                stamps.add(new Stamp(entry.path, target.length(), target.lastModified(),
                        entry.sha256));
            } catch (IOException e) {
                failures.add(entry.path + ": " + e.getMessage());
            }
        }
        return new Report(checked, current, replaced, added, failures.size(), refused, trusted,
                reused, failures, archived, stamps);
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
    static boolean write(File target, byte[] data) {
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
