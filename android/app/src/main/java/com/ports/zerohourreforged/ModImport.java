/*
 * ModImport for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Copies a mod a player picked - a {@code .zip} archive, a {@code .big} file, or a folder - into the
 * {@code Mods} folder under its own name.
 *
 * <p>What the player picks is untrusted input, so nothing is written where it will be read until all
 * of it has been checked. An import copies into {@code Mods/.installing/<uuid>}, and only a complete
 * copy is moved into place, by one rename inside the same folder: a failed or interrupted import
 * leaves the list exactly as it was, never half a mod. A name that is already taken becomes
 * {@code Name (2)} rather than replacing what is there, because the mod a player already has is
 * rarely the one they meant to overwrite.
 *
 * <p>An archive is checked as it is unpacked: an entry may not leave the folder it is unpacked into
 * (neither {@code ..} nor an absolute path, on either separator), the same path may not appear
 * twice, and the copy is stopped past {@link #MAX_FILES} files, {@link #MAX_BYTES} bytes or
 * {@link #MAX_DEPTH} levels. Those limits are what keep a zip bomb - a few hundred kilobytes that
 * expand to a full disk - from filling the phone before the player can see anything.
 *
 * <p>A mod is named after the folder it unpacks to, or after the archive when it unpacks to loose
 * files at its top: {@code ShockWave-1.2.zip} holding {@code ShockWave/} becomes {@code ShockWave},
 * and one holding {@code mod.json} and {@code Art.big} at its top becomes {@code ShockWave-1.2}.
 *
 * <p>Pure Java, no {@code android.*}: {@code Tests/android-storage} runs this on the host.
 * {@link ModImporter} is the Android half - it reads the picked URI's name and stream and calls
 * here - and {@code SetupActivity} runs it off the UI thread.
 */
public final class ModImport {

    /** Where an import is assembled before it is moved into place. Hidden from {@link Mods#scan}. */
    public static final String STAGING_DIR = ".installing";

    /** The most a single import may unpack to: a phone mod is tens of megabytes, not gigabytes. */
    public static final long MAX_BYTES = 4L * 1024L * 1024L * 1024L;

    /** The most files one import may create, for the same reason. */
    public static final int MAX_FILES = 20000;

    /** The deepest folder tree one import may create. */
    public static final int MAX_DEPTH = 32;

    /** The longest name an imported mod may take; longer ones are cut rather than refused. */
    private static final int MAX_NAME = 64;

    private static final int BUFFER = 64 * 1024;

    /** How long a staging folder may sit before it is treated as an import that died. */
    private static final long STALE_MILLIS = 60L * 60L * 1000L;

    private ModImport() {
    }

    /** Why an import was refused, in terms the launcher can turn into one sentence. */
    public enum Reason {
        /** Not a {@code .zip}, not a {@code .big}, and not a folder of files. */
        UNSUPPORTED,
        /** The archive could not be read, or held nothing that could be installed. */
        BROKEN,
        /** An entry tried to leave the folder it was being unpacked into. */
        UNSAFE,
        /** More files, more levels or more bytes than {@link #MAX_FILES} and its neighbours allow. */
        TOO_LARGE,
    }

    /** An import that was refused. The player can act on {@link #reason}; {@link #getMessage} is log detail. */
    public static final class Refused extends IOException {

        private static final long serialVersionUID = 1L;

        public final Reason reason;

        Refused(Reason reason, String detail) {
            super(detail);
            this.reason = reason;
        }
    }

    /** What was installed: the entry's name in the list, and how much of it there is. */
    public static final class Result {

        /** The name the new entry has in the {@code Mods} folder, which is what the list draws. */
        public final String name;

        /** How many files were written. */
        public final int files;

        /** How many bytes were written. */
        public final long bytes;

        Result(String name, int files, long bytes) {
            this.name = name;
            this.files = files;
            this.bytes = bytes;
        }
    }

    /**
     * Imports a picked file: a {@code .zip} is unpacked, a {@code .big} is copied as it is.
     *
     * @param content the file's bytes. Read to the end and closed by this method.
     * @param displayName the name the file was picked under, which decides what happens to it and
     *   what the mod is called when it unpacks to loose files.
     * @param modsRoot the {@code Mods} folder. Created if it is not there.
     */
    public static Result importArchive(InputStream content, String displayName, File modsRoot)
            throws IOException {
        final String name = displayName == null ? "" : displayName.trim();
        final String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".zip")) {
            return importZip(content, name, modsRoot);
        }
        if (lower.endsWith(Mods.ARCHIVE_SUFFIX)) {
            return importBig(content, name, modsRoot);
        }
        throw new Refused(Reason.UNSUPPORTED, "not a .zip or a .big: " + name);
    }

    /**
     * Imports a folder the player picked, copying the whole tree under {@code Mods}.
     *
     * @param source the folder. Its own name is the name the mod takes.
     * @param modsRoot the {@code Mods} folder.
     */
    public static Result importFolder(File source, File modsRoot) throws IOException {
        if (source == null || !source.isDirectory()) {
            throw new Refused(Reason.BROKEN, "not a folder");
        }
        final File root = requireRoot(modsRoot);
        final File stage = stage(root);
        final Stats stats = new Stats();
        try {
            copyTree(source, stage, 0, stats);
            if (stats.files == 0) {
                throw new Refused(Reason.BROKEN, "the folder is empty");
            }
            return install(stage, sanitizeName(source.getName()), false, root, stats);
        } catch (IOException | RuntimeException e) {
            deleteTree(stage);
            throw e;
        }
    }

    private static Result importZip(InputStream content, String displayName, File modsRoot)
            throws IOException {
        final File root = requireRoot(modsRoot);
        final File stage = stage(root);
        final Stats stats = new Stats();
        try (InputStream raw = content;
             ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw, BUFFER))) {
            final Set<String> seen = new HashSet<>();
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                final String entryName = entry.getName();
                if (entryName == null || entryName.isEmpty()) {
                    continue;
                }
                if (normalize(entryName).isEmpty()) {
                    continue;
                }
                // The raw name, so an absolute one is refused rather than quietly re-rooted.
                final File dest = safeEntry(stage, entryName);
                if (!seen.add(dest.getCanonicalPath())) {
                    throw new Refused(Reason.UNSAFE, "the archive holds " + entryName + " twice");
                }
                if (entry.isDirectory()) {
                    mkdirs(dest);
                    continue;
                }
                stats.file();
                mkdirs(dest.getParentFile());
                copy(zip, dest, stats);
            }
        } catch (Refused e) {
            deleteTree(stage);
            throw e;
        } catch (IOException e) {
            deleteTree(stage);
            throw new Refused(Reason.BROKEN, "the archive could not be read: " + e.getMessage());
        } catch (RuntimeException e) {
            deleteTree(stage);
            throw e;
        }
        if (stats.files == 0) {
            deleteTree(stage);
            throw new Refused(Reason.BROKEN, "the archive is empty");
        }
        // A .big zipped on its own: install the file, not a folder holding it.
        final File single = singleFile(stage);
        if (single != null && single.getName().toLowerCase(Locale.ROOT).endsWith(Mods.ARCHIVE_SUFFIX)) {
            return install(stage, sanitizeName(bare(single.getName())), true, root, stats);
        }
        final File unpacked = singleDirectory(stage);
        final String preferred = unpacked == null
                ? sanitizeName(bare(displayName))
                : sanitizeName(unpacked.getName());
        return install(stage, preferred, false, root, stats);
    }

    private static Result importBig(InputStream content, String displayName, File modsRoot)
            throws IOException {
        final File root = requireRoot(modsRoot);
        final File stage = stage(root);
        final Stats stats = new Stats();
        try (InputStream raw = content) {
            final String fileName = sanitizeName(displayName);
            stats.file();
            final File dest = new File(stage, fileName);
            mkdirs(stage);
            copy(raw, dest, stats);
            return install(stage, sanitizeName(bare(fileName)), true, root, stats);
        } catch (IOException | RuntimeException e) {
            deleteTree(stage);
            throw e;
        }
    }

    /**
     * Moves what was assembled into place: the staged folder, or the single staged archive, becomes
     * {@code Mods/<unique name>} by one rename, and the staging folder goes.
     */
    private static Result install(File stage, String requested, boolean archive, File root,
                                  Stats stats) throws IOException {
        final File source;
        final File target;
        if (archive) {
            final File staged = singleFile(stage);
            if (staged == null) {
                deleteTree(stage);
                throw new Refused(Reason.BROKEN, "the archive did not survive the copy");
            }
            source = staged;
            target = uniqueTarget(root, requested + Mods.ARCHIVE_SUFFIX);
        } else {
            final File inner = singleDirectory(stage);
            source = inner == null ? stage : inner;
            target = uniqueTarget(root, requested);
        }
        if (!source.renameTo(target)) {
            deleteTree(stage);
            throw new Refused(Reason.BROKEN, "could not move the import into " + root);
        }
        // The staging folder, and the wrapper folder a flattened archive left empty.
        if (!stage.equals(source)) {
            deleteTree(stage);
        }
        return new Result(target.getName(), stats.files, stats.bytes);
    }

    /**
     * The name an import takes: the one it was picked under, with everything a file system or the
     * engine would read as something else taken out.
     *
     * <p>Separators, colons and control characters would make the name more than one path
     * component - the engine reads {@code Mods\<name>} - and a leading dot would hide the mod from
     * {@link Mods#scan}. Nothing here refuses a name; a player who picked something odd gets a
     * usable one.
     */
    public static String sanitizeName(String raw) {
        if (raw == null) {
            return "Mod";
        }
        String name = raw.trim();
        final StringBuilder safe = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); ++i) {
            final char c = name.charAt(i);
            safe.append(c < ' ' || c == '/' || c == '\\' || c == ':' || c == '*'
                    || c == '?' || c == '"' || c == '<' || c == '>' || c == '|' ? '_' : c);
        }
        name = safe.toString();
        while (name.startsWith(".")) {
            name = name.substring(1);
        }
        name = name.trim();
        if (name.length() > MAX_NAME) {
            name = name.substring(0, MAX_NAME).trim();
        }
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return "Mod";
        }
        return name;
    }

    /**
     * A name in {@code root} nothing else uses: {@code name}, then {@code name (2)}, {@code name (3)}.
     *
     * <p>Never an overwrite. Two versions of one mod are two entries the player can tell apart by
     * the path under the title, and the one already ticked keeps working.
     */
    public static File uniqueTarget(File root, String name) {
        File candidate = new File(root, name);
        if (!candidate.exists()) {
            return candidate;
        }
        final int dot = name.lastIndexOf('.');
        final String stem = dot > 0 ? name.substring(0, dot) : name;
        final String suffix = dot > 0 ? name.substring(dot) : "";
        for (int index = 2; index < 1000; ++index) {
            candidate = new File(root, stem + " (" + index + ")" + suffix);
            if (!candidate.exists()) {
                return candidate;
            }
        }
        return new File(root, stem + " (" + UUID.randomUUID() + ")" + suffix);
    }

    /**
     * Where one archive entry goes, or a refusal.
     *
     * <p>The one rule that matters: the answer must stay inside {@code root}. An entry called
     * {@code ../../databases/x} or {@code /data/local/x} is refused rather than clamped, because an
     * archive that tries is not a mod anybody meant to install.
     */
    static File safeEntry(File root, String entryName) throws Refused {
        if (entryName.startsWith("/") || entryName.startsWith("\\")) {
            throw new Refused(Reason.UNSAFE, "entry is an absolute path: " + entryName);
        }
        final String relative = normalize(entryName);
        if (relative.isEmpty() || relative.equals(".") || relative.equals("..")) {
            throw new Refused(Reason.UNSAFE, "empty entry");
        }
        final String[] parts = relative.split("/");
        if (parts.length > MAX_DEPTH) {
            throw new Refused(Reason.TOO_LARGE, "more than " + MAX_DEPTH + " levels: " + entryName);
        }
        File target = root;
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                throw new Refused(Reason.UNSAFE, "entry leaves the folder: " + entryName);
            }
            if (!Mods.isSafeName(part)) {
                throw new Refused(Reason.UNSAFE, "entry is not one name: " + entryName);
            }
            target = new File(target, part);
        }
        try {
            if (!target.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) {
                throw new Refused(Reason.UNSAFE, "entry leaves the folder: " + entryName);
            }
        } catch (IOException e) {
            throw new Refused(Reason.UNSAFE, "entry cannot be resolved: " + entryName);
        }
        return target;
    }

    /** An archive entry's path with one separator and no leading, trailing or doubled ones. */
    static String normalize(String entryName) {
        String relative = entryName.replace('\\', '/').trim();
        while (relative.startsWith("/")) {
            relative = relative.substring(1);
        }
        while (relative.endsWith("/")) {
            relative = relative.substring(0, relative.length() - 1);
        }
        while (relative.contains("//")) {
            relative = relative.replace("//", "/");
        }
        return relative;
    }

    private static void copyTree(File source, File dest, int depth, Stats stats) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new Refused(Reason.TOO_LARGE, "more than " + MAX_DEPTH + " levels");
        }
        final File[] children = source.listFiles();
        if (children == null) {
            throw new Refused(Reason.BROKEN, "could not read " + source);
        }
        mkdirs(dest);
        for (File child : children) {
            final File target = new File(dest, sanitizeName(child.getName()));
            if (child.isDirectory()) {
                copyTree(child, target, depth + 1, stats);
            } else if (child.isFile()) {
                stats.file();
                try (InputStream in = new BufferedInputStream(new FileInputStream(child), BUFFER)) {
                    copy(in, target, stats);
                }
            }
        }
    }

    private static void copy(InputStream in, File dest, Stats stats) throws IOException {
        mkdirs(dest.getParentFile());
        try (OutputStream out = new FileOutputStream(dest)) {
            final byte[] buffer = new byte[BUFFER];
            int read;
            while ((read = in.read(buffer)) > 0) {
                stats.add(read);
                out.write(buffer, 0, read);
            }
        }
    }

    private static void mkdirs(File dir) throws Refused {
        if (dir == null || dir.isDirectory()) {
            return;
        }
        if (!dir.mkdirs() && !dir.isDirectory()) {
            throw new Refused(Reason.BROKEN, "could not create " + dir);
        }
    }

    private static File requireRoot(File modsRoot) throws IOException {
        if (modsRoot == null) {
            throw new Refused(Reason.BROKEN, "no Mods folder");
        }
        if (!modsRoot.isDirectory() && !modsRoot.mkdirs() && !modsRoot.isDirectory()) {
            throw new Refused(Reason.BROKEN, "could not create " + modsRoot);
        }
        return modsRoot;
    }

    private static File stage(File modsRoot) throws IOException {
        final File staging = new File(modsRoot, STAGING_DIR);
        if (!staging.isDirectory() && !staging.mkdirs() && !staging.isDirectory()) {
            throw new Refused(Reason.BROKEN, "could not create " + staging);
        }
        cleanupStale(staging);
        final File stage = new File(staging, UUID.randomUUID().toString());
        if (!stage.mkdirs()) {
            throw new Refused(Reason.BROKEN, "could not create " + stage);
        }
        return stage;
    }

    /**
     * Removes staging folders an interrupted import left behind. Never touches an installed mod, and
     * never an import that is running: an import that has not finished in an hour is not running.
     */
    static void cleanupStale(File staging) {
        final File[] stale = staging.listFiles();
        if (stale == null) {
            return;
        }
        final long cutoff = System.currentTimeMillis() - STALE_MILLIS;
        for (File entry : stale) {
            if (entry.lastModified() < cutoff) {
                deleteTree(entry);
            }
        }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        final File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static File singleDirectory(File stage) {
        final List<File> entries = entries(stage);
        if (entries.size() == 1 && entries.get(0).isDirectory()) {
            return entries.get(0);
        }
        return null;
    }

    private static File singleFile(File stage) {
        final List<File> entries = entries(stage);
        if (entries.size() == 1 && entries.get(0).isFile()) {
            return entries.get(0);
        }
        return null;
    }

    private static List<File> entries(File stage) {
        final File[] children = stage.listFiles();
        final List<File> entries = new ArrayList<>();
        if (children != null) {
            for (File child : children) {
                entries.add(child);
            }
        }
        return entries;
    }

    /** A file name without its extension. */
    private static String bare(String fileName) {
        final int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    /** How much one import has written, and the point at which it is refused. */
    private static final class Stats {

        int files;
        long bytes;

        void file() throws Refused {
            ++files;
            if (files > MAX_FILES) {
                throw new Refused(Reason.TOO_LARGE, "more than " + MAX_FILES + " files");
            }
        }

        void add(long count) throws Refused {
            bytes += count;
            if (bytes > MAX_BYTES) {
                throw new Refused(Reason.TOO_LARGE, "more than " + MAX_BYTES + " bytes");
            }
        }
    }
}
