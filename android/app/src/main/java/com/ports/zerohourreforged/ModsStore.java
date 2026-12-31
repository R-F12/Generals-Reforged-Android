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
 * The mods the player ticked on the Home page, and the list the page draws.
 *
 * <p>Its own preferences file, and {@code MODE_PRIVATE}, like {@link LaunchOptions}: the launcher
 * writes this and {@link NativeActivity} reads it when it builds SDL's arguments, before the game
 * process starts.  The engine loads mods while it parses its command line, so a running session
 * cannot gain or lose one, and nothing here is ever written into the game's own {@code Options.ini}.
 *
 * <p>The list itself is not stored: it is read from the {@code Mods} folder every time the page is
 * drawn, because a player drops a folder in there with a file manager and expects the launcher to
 * show it.  Only the ticks are a preference.
 */
public final class ModsStore {

    private static final String PREFERENCES = "mods";

    /** One stored key per ticked mod, holding the entry's own name. */
    private static final String ENABLED_PREFIX = "enabled:";

    private ModsStore() {
    }

    /** The user-data directory the engine reads mods from, or null when shared storage is missing. */
    public static File userDataRoot() {
        final File shared = Environment.getExternalStorageDirectory();
        return shared == null ? null : AppStorage.userDataRoot(shared);
    }

    /** Every mod in the folder, with the tick each one carries.  Never null. */
    public static List<Entry> entries(Context context) {
        final File root = userDataRoot();
        final SharedPreferences preferences = preferences(context);
        final List<Entry> entries = new ArrayList<>();
        for (Mods.Mod mod : Mods.scan(root)) {
            entries.add(new Entry(mod.name, mod.title, mod.enginePath,
                    preferences.getBoolean(ENABLED_PREFIX + mod.name, false)));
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
        return preferences(context).getBoolean(ENABLED_PREFIX + name, false);
    }

    /** Ticks or unticks one mod; the engine reads the answer at the next start. */
    public static void setEnabled(Context context, String name, boolean enabled) {
        if (name == null || !Mods.isSafeName(name)) {
            return;
        }
        preferences(context).edit().putBoolean(ENABLED_PREFIX + name, enabled).apply();
    }

    /**
     * The engine paths of the ticked mods, for {@link LaunchArguments}: {@code Mods\ShockWave} and
     * the like, in the order the page lists them.  A tick for a mod that has since been deleted is
     * dropped here rather than handed to a start that would refuse it.
     */
    public static List<String> enabledEnginePaths(Context context) {
        final File root = userDataRoot();
        final List<String> enabled = new ArrayList<>();
        for (Entry entry : entries(context)) {
            if (entry.enabled) {
                enabled.add(entry.name);
            }
        }
        return Mods.enginePaths(root, enabled);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    /** One row of the Home page's list: a mod, and whether the next start loads it. */
    public static final class Entry {

        /** The entry's own name, which is the key its tick is stored under. */
        public final String name;

        /** The name the player reads. */
        public final String title;

        /** The engine's spelling, relative to the user-data directory. */
        public final String enginePath;

        /** Whether the next start passes it as {@code -mod}. */
        public final boolean enabled;

        Entry(String name, String title, String enginePath, boolean enabled) {
            this.name = name;
            this.title = title;
            this.enginePath = enginePath;
            this.enabled = enabled;
        }
    }
}
