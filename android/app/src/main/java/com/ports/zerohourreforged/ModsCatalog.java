/*
 * ModsCatalog for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The player's mods: one folder each under {@code USER_DATA_STORAGE/Mods}, read in place.
 *
 * <p>A mod is a directory holding the mod's own {@code .big} archives and/or its loose files laid
 * out the way the game lays out its data ({@code Data/INI/...}, {@code Art/...}), plus an optional
 * {@code mod.json} naming it and an optional picture.  Nothing is ever copied into the game folder:
 * the engine is started with {@code -mod <absolute folder>/} for each mod the player turned on, and
 * mounts that folder's archives and loose files above its own for that run only
 * ({@code CommandLine.cpp}'s {@code addMod}, {@code ArchiveFileSystem::loadMods},
 * {@code FileSystem::modLooseFile}).  {@code posixpath.h} names "a -mod folder" as one of the
 * engine's deliberate absolute paths, which is what makes a read path outside the install possible
 * at all - and the install root is opened read-only, so a mod could not live in it anyway.
 *
 * <p>The order is the player's: the entry at the top of the list wins where two mods ship the same
 * file, which is why {@link #engineFolders} hands the engine the list reversed - a later
 * {@code -mod} wins over an earlier one.
 *
 * <p>Pure Java on purpose (no {@code android.*}): {@code Tests/android-storage/StorageTests} scans
 * real directories on the host, so the rules - a direct child only, no symbolic links, a manifest
 * that cannot point outside its own folder - are checked rather than assumed.
 */
public final class ModsCatalog {

    /** The folder under USER_DATA_STORAGE that holds one directory per mod. */
    public static final String MODS_DIR = "Mods";

    /** The manifest the engine itself reads for a mod's name, id and version. */
    public static final String MANIFEST = "mod.json";

    /** The switch each enabled mod is passed as; the engine's own {@code -mod}. */
    public static final String MOD_OPTION = "-mod";

    /** Bounds on the walk of one mod folder: a stray huge tree must not stall the launcher. */
    private static final int MAX_ENTRIES = 4000;
    private static final int MAX_DEPTH = 4;
    private static final long MAX_MANIFEST_BYTES = 64 * 1024;
    private static final int MAX_NAME = 80;
    private static final int MAX_DESCRIPTION = 400;

    private static final String[] PICTURE_NAMES = {"cover", "preview", "logo", "icon"};
    private static final String[] PICTURE_EXTENSIONS = {".png", ".jpg", ".jpeg", ".webp"};
    private static final String[] READMES = {"readme.txt", "readme.md", "readme.markdown"};

    private ModsCatalog() {
    }

    /** One mod folder, as the Mods page and the launch line need it. */
    public static final class Mod {
        /** The folder itself; the engine is given this path. */
        public final File dir;
        /** The folder's own name, which is how the player's choice is remembered. */
        public final String folder;
        /** The manifest's name, else the folder's name. */
        public final String name;
        /** The manifest's id, or "" when it has none. */
        public final String id;
        /** The manifest's version, or "" when it has none. */
        public final String version;
        /** The manifest's author, or "" when it has none. */
        public final String author;
        /** The manifest's description, else the readme's first line, else "". */
        public final String description;
        /** The cover picture, or null when the folder has none. */
        public final File picture;
        /** How many {@code .big} archives the folder holds, at any depth. */
        public final int archives;
        /** How many other files it holds: the loose data a mod overrides file by file. */
        public final int files;
        /** Whether the player turned it on; written by the caller, never by the scan. */
        public boolean enabled;

        Mod(File dir, String folder, String name, String id, String version, String author,
                String description, File picture, int archives, int files) {
            this.dir = dir;
            this.folder = folder;
            this.name = name;
            this.id = id;
            this.version = version;
            this.author = author;
            this.description = description;
            this.picture = picture;
            this.archives = archives;
            this.files = files;
        }

        /** Whether the engine would find anything to mount: an archive, or loose files. */
        public boolean ready() {
            return archives > 0 || files > 0;
        }
    }

    /** {@code USER_DATA_STORAGE/Mods}. */
    public static File root(File externalStorageRoot) {
        return new File(AppStorage.userDataRoot(externalStorageRoot), MODS_DIR);
    }

    /**
     * Every mod in {@code modsRoot}, in the scan's own order (by display name, then folder name).
     *
     * <p>Only direct children count, a symbolic link is never followed - a link would let a folder
     * outside the player's own tree pose as a mod, and the engine opens whatever path it is given -
     * and a hidden folder is not a mod.  A folder with no manifest and no readme still appears: the
     * player put it there, and the page says what it is missing rather than hiding it.
     */
    public static List<Mod> scan(File modsRoot) {
        List<Mod> mods = new ArrayList<>();
        if (modsRoot == null) {
            return mods;
        }
        File[] children = modsRoot.listFiles();
        if (children == null) {
            return mods;
        }
        for (File child : children) {
            if (child == null || !isRealDirectory(child)) {
                continue;
            }
            String folder = child.getName();
            if (folder.isEmpty() || folder.charAt(0) == '.' || folder.indexOf('/') >= 0
                    || folder.indexOf('\\') >= 0 || folder.indexOf('\n') >= 0) {
                continue;
            }
            mods.add(read(child, folder));
        }
        mods.sort(Comparator
                .comparing((Mod mod) -> mod.name.toLowerCase(Locale.ROOT))
                .thenComparing(mod -> mod.folder));
        return mods;
    }

    /**
     * {@code scanned} in the player's order, with each mod's switch applied.
     *
     * <p>A folder the saved order does not name - one just copied in - goes after the named ones, in
     * the scan's order, so nothing the player has not seen yet jumps to the top.
     */
    public static List<Mod> arrange(List<Mod> scanned, List<String> order, Set<String> enabled) {
        List<Mod> arranged = new ArrayList<>(scanned);
        Set<String> on = enabled == null ? Collections.<String>emptySet() : enabled;
        for (Mod mod : arranged) {
            mod.enabled = on.contains(mod.folder);
        }
        final List<String> priority = order == null ? Collections.<String>emptyList() : order;
        arranged.sort((left, right) -> {
            int a = priority.indexOf(left.folder);
            int b = priority.indexOf(right.folder);
            if (a >= 0 && b >= 0) {
                return Integer.compare(a, b);
            }
            if (a >= 0) {
                return -1;
            }
            if (b >= 0) {
                return 1;
            }
            return 0;
        });
        return arranged;
    }

    /**
     * The enabled mods' folders as the engine's {@code -mod} values, lowest priority first.
     *
     * <p>Reversed on purpose: a later {@code -mod} wins over an earlier one, so the entry the player
     * put at the top of the list has to be the last one on the command line.
     */
    public static List<String> engineFolders(List<Mod> modsInPriorityOrder) {
        List<String> folders = new ArrayList<>();
        if (modsInPriorityOrder == null) {
            return folders;
        }
        for (int i = modsInPriorityOrder.size(); i-- > 0; ) {
            Mod mod = modsInPriorityOrder.get(i);
            if (mod.enabled) {
                folders.add(engineFolder(mod.dir));
            }
        }
        return folders;
    }

    /** One folder as the engine wants it: absolute, and ending in a separator so it reads as one. */
    public static String engineFolder(File dir) {
        String path = dir.getAbsolutePath();
        return path.endsWith("/") || path.endsWith("\\") ? path : path + "/";
    }

    /** The enabled mods' display names, for the log line beside the launch. */
    public static List<String> enabledNames(List<Mod> mods) {
        List<String> names = new ArrayList<>();
        for (Mod mod : mods) {
            if (mod.enabled) {
                names.add(mod.name);
            }
        }
        return names;
    }

    /** Folder names joined for one preference value; a name can hold neither '\n' nor '/'. */
    public static String joinNames(List<String> names) {
        if (names == null || names.isEmpty()) {
            return "";
        }
        StringBuilder joined = new StringBuilder();
        for (String name : names) {
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            if (joined.length() > 0) {
                joined.append('\n');
            }
            joined.append(name.trim());
        }
        return joined.toString();
    }

    /** The inverse of {@link #joinNames}; an empty value is an empty list, never one blank name. */
    public static List<String> splitNames(String value) {
        List<String> names = new ArrayList<>();
        if (value == null) {
            return names;
        }
        for (String line : value.split("\n")) {
            String name = line.trim();
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        return names;
    }

    /** The string value of {@code key} in a small JSON document, unescaped, or "" when absent. */
    static String jsonString(String json, String key) {
        if (json == null || key == null || key.isEmpty()) {
            return "";
        }
        String needle = "\"" + key + "\"";
        int at = 0;
        while ((at = json.indexOf(needle, at)) >= 0) {
            int i = at + needle.length();
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) {
                i++;
            }
            if (i >= json.length() || json.charAt(i) != ':') {
                at = i;
                continue;
            }
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) {
                i++;
            }
            if (i >= json.length() || json.charAt(i) != '"') {
                at = i;
                continue;
            }
            StringBuilder value = new StringBuilder();
            for (i++; i < json.length(); i++) {
                char c = json.charAt(i);
                if (c == '"') {
                    return value.toString();
                }
                if (c != '\\') {
                    value.append(c);
                    continue;
                }
                if (++i >= json.length()) {
                    return "";
                }
                char escape = json.charAt(i);
                switch (escape) {
                    case 'n': value.append('\n'); break;
                    case 't': value.append('\t'); break;
                    case 'r': value.append('\r'); break;
                    case 'b': value.append('\b'); break;
                    case 'f': value.append('\f'); break;
                    case 'u':
                        if (i + 4 < json.length()) {
                            try {
                                value.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException e) {
                                return "";
                            }
                        }
                        break;
                    default: value.append(escape); break;
                }
            }
            return "";
        }
        return "";
    }

    private static Mod read(File dir, String folder) {
        String manifest = readText(new File(dir, MANIFEST), MAX_MANIFEST_BYTES);
        String name = clean(jsonString(manifest, "name"), MAX_NAME);
        String description = clean(jsonString(manifest, "description"), MAX_DESCRIPTION);
        File picture = picture(dir, jsonString(manifest, "image"));
        if (description.isEmpty()) {
            description = firstLine(dir, MAX_DESCRIPTION);
        }
        int[] counts = new int[3];
        count(dir, 0, counts, picture);
        return new Mod(dir, folder, name.isEmpty() ? folder : name, jsonString(manifest, "id").trim(),
                clean(jsonString(manifest, "version"), MAX_NAME),
                clean(jsonString(manifest, "author"), MAX_NAME), description, picture,
                counts[0], counts[1]);
    }

    /**
     * One directory: its archives and its other files, and the entries it took to find them.
     *
     * <p>A symbolic link is skipped rather than followed, and a file that is only the manifest, a
     * readme or the cover is not a loose file - a folder holding nothing else has nothing to mount.
     */
    private static void count(File dir, int depth, int[] counts, File picture) {
        if (depth > MAX_DEPTH || counts[2] >= MAX_ENTRIES) {
            return;
        }
        File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            if (counts[2] >= MAX_ENTRIES) {
                return;
            }
            counts[2]++;
            String name = entry.getName();
            if (name.startsWith(".")) {
                continue;
            }
            if (isRealDirectory(entry)) {
                count(entry, depth + 1, counts, picture);
                continue;
            }
            if (!entry.isFile() || Files.isSymbolicLink(entry.toPath())) {
                continue;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".big")) {
                counts[0]++;
                continue;
            }
            if (lower.equals(MANIFEST) || isReadme(lower) || sameFile(entry, picture)) {
                continue;
            }
            counts[1]++;
        }
    }

    /** The manifest's own picture when it names one inside the folder, else the usual names. */
    private static File picture(File dir, String named) {
        String wanted = named == null ? "" : named.trim();
        if (!wanted.isEmpty() && wanted.indexOf("..") < 0 && wanted.indexOf(':') < 0
                && wanted.charAt(0) != '/' && wanted.charAt(0) != '\\' && wanted.indexOf('\\') < 0) {
            File candidate = new File(dir, wanted);
            if (candidate.isFile() && AppStorage.isUnder(candidate, dir)) {
                return candidate;
            }
        }
        for (String base : PICTURE_NAMES) {
            for (String extension : PICTURE_EXTENSIONS) {
                for (String spelling : new String[] {base, capitalise(base)}) {
                    File candidate = new File(dir, spelling + extension);
                    if (candidate.isFile()) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    /** The first non-empty line of a readme beside the mod, or "" when there is none. */
    private static String firstLine(File dir, int limit) {
        for (String readme : READMES) {
            for (String spelling : new String[] {readme, capitalise(readme)}) {
                String text = readText(new File(dir, spelling), MAX_MANIFEST_BYTES);
                for (String line : text.split("\n")) {
                    String trimmed = clean(line.replaceFirst("^#+", ""), limit);
                    if (!trimmed.isEmpty()) {
                        return trimmed;
                    }
                }
            }
        }
        return "";
    }

    private static String capitalise(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static boolean isReadme(String lower) {
        for (String readme : READMES) {
            if (lower.equals(readme)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sameFile(File left, File right) {
        return right != null && left.getAbsolutePath().equals(right.getAbsolutePath());
    }

    private static boolean isRealDirectory(File file) {
        return file.isDirectory() && !Files.isSymbolicLink(file.toPath());
    }

    /** One line of display text: whitespace collapsed, control characters dropped, length capped. */
    private static String clean(String text, int limit) {
        if (text == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < text.length() && clean.length() < limit; i++) {
            char c = text.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                space = clean.length() > 0;
                continue;
            }
            if (Character.isWhitespace(c)) {
                space = clean.length() > 0;
                continue;
            }
            if (space) {
                clean.append(' ');
                space = false;
            }
            clean.append(c);
        }
        return clean.toString().trim();
    }

    /** A file as UTF-8 text, at most {@code limit} bytes, without a byte-order mark. */
    static String readText(File file, long limit) {
        if (file == null || !file.isFile()) {
            return "";
        }
        try (FileInputStream stream = new FileInputStream(file)) {
            long size = Math.min(file.length(), limit);
            byte[] bytes = new byte[(int) Math.max(size, 0)];
            int read = 0;
            while (read < bytes.length) {
                int step = stream.read(bytes, read, bytes.length - read);
                if (step <= 0) {
                    break;
                }
                read += step;
            }
            String text = new String(bytes, 0, read, StandardCharsets.UTF_8);
            return text.length() > 0 && text.charAt(0) == '\ufeff' ? text.substring(1) : text;
        } catch (IOException e) {
            return "";
        }
    }

    /** The enabled folders' names, as one preference value. */
    public static String enabledValue(List<Mod> mods) {
        List<String> names = new ArrayList<>();
        for (Mod mod : mods) {
            if (mod.enabled) {
                names.add(mod.folder);
            }
        }
        return joinNames(names);
    }

    /** The folders' names in their order, as one preference value. */
    public static String orderValue(List<Mod> mods) {
        List<String> names = new ArrayList<>();
        for (Mod mod : mods) {
            names.add(mod.folder);
        }
        return joinNames(names);
    }

    /** A set of the names in one preference value, for {@link #arrange}. */
    public static Set<String> nameSet(String value) {
        return new HashSet<>(splitNames(value));
    }
}
