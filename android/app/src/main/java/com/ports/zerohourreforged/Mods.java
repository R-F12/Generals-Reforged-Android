/*
 * Mods for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The mods a player has put in {@code <user data>/Mods}, and the engine switches that load them.
 *
 * <p>The engine has always been able to load a mod ({@code CommandLine.cpp}'s {@code -mod}): the
 * switch names a folder or a {@code .big}, relative to the user-data directory, and that mod's
 * armies, units and text join the stock game's instead of replacing them.  What the phone port never
 * had was a way to say which ones to load, so this is that list: one entry per folder or archive in
 * {@code Mods}, and {@link #enginePaths(File, Collection)} turns the ticked ones into the paths
 * {@link LaunchArguments} passes as {@code -mod} pairs.
 *
 * <p>A mod's display name is the engine's own: {@code mod.json}'s {@code name} and {@code version}
 * when the folder carries one (the engine reads the same two fields to title a session), and the
 * folder or archive name otherwise.  Reading it here means the player sees the name the game will
 * show in its version line rather than a directory's spelling.
 *
 * <p>Pure Java, no {@code android.*}: {@code Tests/android-storage} runs this on the host.  The
 * enabled set is a preference and lives in {@link ModsStore}.
 */
public final class Mods {

    /** The folder below the user-data directory, which is also how the engine spells it. */
    public static final String MODS_DIR = "Mods";

    /** {@code CommandLine.cpp}'s mod switch.  A full mod, not a patch over the one before it. */
    public static final String MOD_OPTION = "-mod";

    /** The metadata file the engine reads a mod's own name and version from. */
    public static final String MANIFEST = "mod.json";

    /** The extension a mod may ship as, one archive instead of a folder tree. */
    public static final String ARCHIVE_SUFFIX = ".big";

    private static final Pattern JSON_NAME =
            Pattern.compile("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern JSON_VERSION =
            Pattern.compile("\"version\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private Mods() {
    }

    /** One loadable mod: what it is called and the path the engine's {@code -mod} takes. */
    public static final class Mod {

        /** The entry's own name: its folder's, or its archive's file name with {@code .big}. */
        public final String name;

        /** The name the player reads: {@code mod.json}'s title, or {@link #name}. */
        public final String title;

        /** The engine's spelling of the entry, relative to the user-data directory. */
        public final String enginePath;

        /** Whether this is one archive rather than a folder. */
        public final boolean archive;

        Mod(String name, String title, String enginePath, boolean archive) {
            this.name = name;
            this.title = title;
            this.enginePath = enginePath;
            this.archive = archive;
        }

        @Override
        public String toString() {
            return name + " -> " + enginePath;
        }
    }

    /** The {@code Mods} folder itself; the engine reads mods from here and nowhere else. */
    public static File folder(File userDataRoot) {
        return userDataRoot == null ? null : new File(userDataRoot, MODS_DIR);
    }

    /**
     * Makes the {@code Mods} folder so a player has somewhere to drop a mod, and answers whether it
     * is there afterwards.  Called when the launcher shows the list, never by {@link #scan}.
     */
    public static boolean ensureFolder(File userDataRoot) {
        final File folder = folder(userDataRoot);
        return folder != null && (folder.isDirectory() || folder.mkdirs());
    }

    /**
     * Every mod in the folder, sorted by the name the player reads.
     *
     * <p>A folder is a mod unless its name starts with a dot; an archive is one when it ends in
     * {@code .big}, in either case.  A name the engine would read as something else - one holding a
     * separator or a colon, or {@code .} or {@code ..} - is skipped rather than offered: the switch
     * built from it would point outside the folder.
     */
    public static List<Mod> scan(File userDataRoot) {
        final List<Mod> mods = new ArrayList<>();
        final File folder = folder(userDataRoot);
        final File[] entries = folder == null ? null : folder.listFiles();
        if (entries == null) {
            return mods;
        }
        for (File entry : entries) {
            final String fileName = entry.getName();
            if (fileName.isEmpty() || fileName.charAt(0) == '.' || !isSafeName(fileName)) {
                continue;
            }
            if (entry.isDirectory()) {
                mods.add(new Mod(fileName, titleOf(entry, fileName), enginePath(fileName), false));
                continue;
            }
            if (entry.isFile() && fileName.toLowerCase(Locale.ROOT).endsWith(ARCHIVE_SUFFIX)) {
                final String bare = fileName.substring(0, fileName.length() - ARCHIVE_SUFFIX.length());
                if (isSafeName(bare)) {
                    mods.add(new Mod(fileName, bare, enginePath(fileName), true));
                }
            }
        }
        Collections.sort(mods, (left, right) -> {
            final int byTitle = left.title.compareToIgnoreCase(right.title);
            return byTitle != 0 ? byTitle : left.name.compareTo(right.name);
        });
        return mods;
    }

    /**
     * The engine paths of the mods in {@code enabled}, in the order {@link #scan} lists them.
     *
     * <p>A ticked name that is no longer in the folder is left out rather than passed on: the engine
     * refuses a mod it cannot find, and a start that dies on a deleted folder is worse than a start
     * without it.  An empty answer leaves the command line exactly as it was.
     */
    public static List<String> enginePaths(File userDataRoot, Collection<String> enabled) {
        final List<String> paths = new ArrayList<>();
        if (enabled == null || enabled.isEmpty()) {
            return paths;
        }
        final Set<String> wanted = new HashSet<>(enabled);
        for (Mod mod : scan(userDataRoot)) {
            if (wanted.contains(mod.name)) {
                paths.add(mod.enginePath);
            }
        }
        return paths;
    }

    // --- the stack -------------------------------------------------------------------------

    /**
     * The ticked mods in load order, as the preference holds them: one name a line.
     *
     * <p>The order is the merge order.  The engine loads every {@code -mod} over the ones before it
     * ({@code ArchiveFileSystem::loadMods}: "a later -mod wins over an earlier one"), so the last name
     * here is the one whose files a player sees when two mods ship the same file.  Blank lines, repeats
     * and names the engine would refuse are dropped here rather than at the launch.
     */
    public static List<String> stack(String saved) {
        final List<String> names = new ArrayList<>();
        if (saved == null || saved.isEmpty()) {
            return names;
        }
        for (String line : saved.split("\n")) {
            final String name = line.trim();
            if (name.isEmpty() || !isSafeName(name) || names.contains(name)) {
                continue;
            }
            names.add(name);
        }
        return names;
    }

    /** {@link #stack(String)}'s other direction: one name a line, empty for an empty stack. */
    public static String saved(List<String> stack) {
        final StringBuilder text = new StringBuilder();
        if (stack != null) {
            for (String name : stack) {
                if (name == null || name.isEmpty()) {
                    continue;
                }
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(name);
            }
        }
        return text.toString();
    }

    /**
     * The stack with the entries the folder no longer holds dropped, order kept.
     *
     * <p>A mod the player deleted between two starts is not passed on: the engine refuses one it cannot
     * find, and a start that dies on a missing folder is worse than a start without it.
     */
    public static List<String> present(File userDataRoot, List<String> stack) {
        final List<String> kept = new ArrayList<>();
        if (stack == null || stack.isEmpty()) {
            return kept;
        }
        final Set<String> found = new HashSet<>();
        for (Mod mod : scan(userDataRoot)) {
            found.add(mod.name);
        }
        for (String name : stack) {
            if (found.contains(name) && !kept.contains(name)) {
                kept.add(name);
            }
        }
        return kept;
    }

    /**
     * The stack after one mod's switch: on puts it at the end, off takes it out.
     *
     * <p>At the end because that is where a newly ticked mod wins: it is loaded after everything already
     * in the stack, which is what a player who ticks a mod expects to see.  The arrows on the row are how
     * the order is changed afterwards ({@link #move}).
     */
    public static List<String> toggle(List<String> stack, String name, boolean enabled) {
        final List<String> names = new ArrayList<>();
        if (stack != null) {
            names.addAll(stack);
        }
        names.remove(name);
        if (enabled && name != null && isSafeName(name)) {
            names.add(name);
        }
        return names;
    }

    /**
     * The stack after moving one mod by {@code delta} places, -1 towards the base game.
     *
     * <p>A move past either end, or of a name that is not in the stack, answers the stack as it was:
     * the row is drawn at the end it already sits at, and a tap there does nothing.
     */
    public static List<String> move(List<String> stack, String name, int delta) {
        final List<String> names = new ArrayList<>();
        if (stack == null || name == null || delta == 0) {
            return names;
        }
        names.addAll(stack);
        final int from = names.indexOf(name);
        final int to = from < 0 ? -1 : from + delta;
        if (from < 0 || to < 0 || to >= names.size()) {
            return names;
        }
        names.remove(from);
        names.add(to, name);
        return names;
    }

    /** The {@code -mod} paths of a stack, in its order, with what the folder no longer holds gone. */
    public static List<String> enginePathsOfStack(File userDataRoot, List<String> stack) {
        final List<String> paths = new ArrayList<>();
        for (String name : present(userDataRoot, stack)) {
            paths.add(enginePath(name));
        }
        return paths;
    }

    /** The engine's spelling of one entry: its name below {@link #MODS_DIR}, with a backslash. */
    static String enginePath(String name) {
        return MODS_DIR + "\\" + name;
    }

    /** Whether {@code name} is one path component the engine will read inside the mods folder. */
    static boolean isSafeName(String name) {
        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")) {
            return false;
        }
        for (int i = 0; i < name.length(); ++i) {
            final char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c < ' ') {
                return false;
            }
        }
        return true;
    }

    /**
     * The name to draw for a folder: {@code mod.json}'s {@code name}, with its {@code version} after
     * it when it has one, as the engine's version line reads; the folder's own name when the file is
     * missing or names nothing.
     */
    private static String titleOf(File folder, String fallback) {
        final String json = readManifest(new File(folder, MANIFEST));
        if (json == null) {
            return fallback;
        }
        final String name = firstGroup(JSON_NAME, json);
        if (name.isEmpty()) {
            return fallback;
        }
        final String version = firstGroup(JSON_VERSION, json);
        return version.isEmpty() ? name : name + " " + version;
    }

    private static String readManifest(File file) {
        if (!file.isFile() || file.length() > 64 * 1024) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static String firstGroup(Pattern pattern, String text) {
        final Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).trim() : "";
    }
}
