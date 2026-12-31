/*
 * ModsStore for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The mods the player ticked on the Home page, in the order the next start loads them, and the list
 * the page draws.
 *
 * <p>The order is the merge order, not a display order: the engine loads each {@code -mod} over the
 * ones before it ({@code ArchiveFileSystem::loadMods}), so two mods that ship the same file resolve to
 * the one loaded last.  The page therefore draws the ticked mods first, numbered by the order they
 * load in, and the arrows on a row are how that order is changed.  {@link Mods} holds the rules; this
 * class is where they are kept.
 *
 * <p>Its own preferences file, and {@code MODE_PRIVATE}, like {@link LaunchOptions}: the launcher
 * writes this and {@link NativeActivity} reads it when it builds SDL's arguments, before the game
 * process starts.  The engine loads mods while it parses its command line, so a running session
 * cannot gain or lose one, and nothing here is ever written into the game's own {@code Options.ini}.
 *
 * <p>One key holds the whole stack, one name a line, which is what makes the order a single fact: a
 * tick written from one row cannot reorder another.  A player who ticked mods before the stack
 * existed keeps them - the old per-name booleans are folded into the stack once, in the order the
 * list drew them - and the old keys are removed so there is only ever one answer.
 *
 * <p>The list itself is not stored: it is read from the {@code Mods} folder every time the page is
 * drawn, because a player drops a folder in there with a file manager and expects the launcher to
 * show it.  Only the ticks and their order are a preference.
 */
public final class ModsStore {

    private static final String PREFERENCES = "mods";

    /** The stack, one name a line, in load order: the last name is loaded last, and so wins. */
    private static final String STACK = "stack";

    /** The key each mod's tick had before the stack existed: one boolean per mod name. */
    private static final String LEGACY_PREFIX = "enabled:";

    private ModsStore() {
    }

    /** The user-data directory the engine reads mods from, or null when shared storage is missing. */
    public static File userDataRoot() {
        final File shared = Environment.getExternalStorageDirectory();
        return shared == null ? null : AppStorage.userDataRoot(shared);
    }

    /**
     * Every mod in the folder: the ticked ones first in the order they load, then the rest as the
     * folder lists them.  Never null.
     */
    public static List<Entry> entries(Context context) {
        final File root = userDataRoot();
        final List<String> stack = Mods.present(root, stack(context));
        final List<Mods.Mod> scanned = Mods.scan(root);
        final List<Entry> entries = new ArrayList<>();
        for (int order = 0; order < stack.size(); ++order) {
            final String name = stack.get(order);
            for (Mods.Mod mod : scanned) {
                if (mod.name.equals(name)) {
                    entries.add(new Entry(mod.name, mod.title, mod.enginePath, order + 1));
                    break;
                }
            }
        }
        for (Mods.Mod mod : scanned) {
            if (!stack.contains(mod.name)) {
                entries.add(new Entry(mod.name, mod.title, mod.enginePath, 0));
            }
        }
        return entries;
    }

    /**
     * Makes the {@code Mods} folder, so the page can name a place to put a mod.  Answers whether the
     * folder is there; a player without shared storage gets false and the page says nothing about it.
     */
    public static boolean ensureFolder() {
        return Mods.ensureFolder(userDataRoot());
    }

    /** Whether one mod is ticked.  A mod that is no longer in the folder still answers. */
    public static boolean enabled(Context context, String name) {
        return name != null && stack(context).contains(name);
    }

    /**
     * Ticks or unticks one mod; the engine reads the answer at the next start.
     *
     * <p>Ticking puts the mod at the end of the stack, where it is loaded last and so wins over what is
     * already there; the arrows on the row move it afterwards.
     */
    public static void setEnabled(Context context, String name, boolean enabled) {
        if (name == null || !Mods.isSafeName(name)) {
            return;
        }
        write(context, Mods.toggle(stack(context), name, enabled));
    }

    /** Moves one ticked mod by {@code delta} places in the stack: -1 towards the base game. */
    public static void move(Context context, String name, int delta) {
        if (name == null || !Mods.isSafeName(name)) {
            return;
        }
        write(context, Mods.move(stack(context), name, delta));
    }

    /** Unticks every mod: the next start loads the stock game and nothing else. */
    public static void clear(Context context) {
        write(context, new ArrayList<String>());
    }

    /**
     * The stack as stored, one name a line, before the folder is consulted: what the page numbers, and
     * what {@link #enabledEnginePaths} turns into {@code -mod} pairs.
     */
    public static List<String> stack(Context context) {
        final SharedPreferences preferences = preferences(context);
        final String saved = preferences.getString(STACK, null);
        if (saved != null) {
            return Mods.stack(saved);
        }
        final List<String> migrated = new ArrayList<>();
        for (Mods.Mod mod : Mods.scan(userDataRoot())) {
            if (preferences.getBoolean(LEGACY_PREFIX + mod.name, false)) {
                migrated.add(mod.name);
            }
        }
        final SharedPreferences.Editor editor = preferences.edit();
        editor.putString(STACK, Mods.saved(migrated));
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(LEGACY_PREFIX)) {
                editor.remove(key);
            }
        }
        editor.apply();
        return migrated;
    }

    /**
     * The engine paths of the ticked mods, for {@link LaunchArguments}: {@code Mods\ShockWave} and the
     * like, in the order they load.  A tick for a mod that has since been deleted is dropped here
     * rather than handed to a start that would refuse it.
     */
    public static List<String> enabledEnginePaths(Context context) {
        return Mods.enginePathsOfStack(userDataRoot(), stack(context));
    }

    private static void write(Context context, List<String> stack) {
        preferences(context).edit().putString(STACK, Mods.saved(stack)).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    /** One row of the Home page's list: a mod, its place in the stack, and whether it loads. */
    public static final class Entry {

        /** The entry's own name, which is the key its place is stored under. */
        public final String name;

        /** The name the player reads. */
        public final String title;

        /** The engine's spelling, relative to the user-data directory. */
        public final String enginePath;

        /** 1 for the mod loaded first, up to the stack's size; 0 when the next start does not load it. */
        public final int order;

        /** Whether the next start passes it as {@code -mod}. */
        public final boolean enabled;

        Entry(String name, String title, String enginePath, int order) {
            this.name = name;
            this.title = title;
            this.enginePath = enginePath;
            this.order = order;
            this.enabled = order > 0;
        }
    }
}
