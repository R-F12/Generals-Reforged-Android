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
import java.util.Collections;
import java.util.List;

/**
 * Which mods are on and in what order, kept beside the launcher's other preferences.
 *
 * <p>The mods themselves live in {@code USER_DATA_STORAGE/Mods} and are never touched here; this
 * class only remembers the player's two choices - a switch per folder and the order the list is in -
 * and hands {@link NativeActivity} the folders to pass as {@code -mod}.  {@link ModsCatalog} does
 * the reading and the ordering rules, so they can be tested without a device.
 *
 * <p>The order is the list's own: the entry at the top wins where two mods ship the same file.  The
 * engine is given the enabled folders reversed, because a later {@code -mod} wins there.
 */
public final class ModsStore {

    private static final String PREFERENCES = "mods";
    private static final String KEY_ORDER = "order";
    private static final String KEY_ENABLED = "enabled";

    private ModsStore() {
    }

    /** {@code USER_DATA_STORAGE/Mods}, made when it is missing so the player can find it. */
    public static File modsRoot(Context context) {
        File shared = Environment.getExternalStorageDirectory();
        if (shared == null) {
            return null;
        }
        File root = ModsCatalog.root(shared);
        if (!root.isDirectory()) {
            // A player who has not granted All-files access yet, or a phone that mounts no shared
            // storage, cannot be given a folder; the page then says where it would have been.
            //noinspection ResultOfMethodCallIgnored
            root.mkdirs();
        }
        return root;
    }

    /** The mods folder's path for the page, or "" when the phone has no shared storage. */
    public static String modsRootPath(Context context) {
        File shared = Environment.getExternalStorageDirectory();
        return shared == null ? "" : ModsCatalog.root(shared).getAbsolutePath();
    }

    /** Every mod in the folder, in the player's order, with its switch applied. */
    public static List<ModsCatalog.Mod> mods(Context context) {
        List<ModsCatalog.Mod> scanned = ModsCatalog.scan(modsRoot(context));
        SharedPreferences preferences = preferences(context);
        return ModsCatalog.arrange(scanned,
                ModsCatalog.splitNames(preferences.getString(KEY_ORDER, "")),
                ModsCatalog.nameSet(preferences.getString(KEY_ENABLED, "")));
    }

    /** The enabled folders as the engine's {@code -mod} values, lowest priority first. */
    public static List<String> engineModFolders(Context context) {
        return ModsCatalog.engineFolders(mods(context));
    }

    /** Whether any mod is on, which is what keeps the online service off. */
    public static boolean anyEnabled(Context context) {
        for (ModsCatalog.Mod mod : mods(context)) {
            if (mod.enabled) {
                return true;
            }
        }
        return false;
    }

    /** Turns one mod on or off, keeping the order the list is in now. */
    public static void setEnabled(Context context, String folder, boolean enabled) {
        if (folder == null || folder.isEmpty()) {
            return;
        }
        List<ModsCatalog.Mod> arranged = mods(context);
        List<String> on = new ArrayList<>(
                ModsCatalog.splitNames(preferences(context).getString(KEY_ENABLED, "")));
        on.remove(folder);
        if (enabled) {
            on.add(folder);
        }
        preferences(context).edit()
                .putString(KEY_ORDER, ModsCatalog.orderValue(arranged))
                .putString(KEY_ENABLED, ModsCatalog.joinNames(on))
                .apply();
    }

    /** Moves one mod up ({@code -1}) or down ({@code +1}) in the list. */
    public static void move(Context context, String folder, int delta) {
        List<ModsCatalog.Mod> arranged = mods(context);
        int from = -1;
        for (int i = 0; i < arranged.size(); i++) {
            if (arranged.get(i).folder.equals(folder)) {
                from = i;
                break;
            }
        }
        int to = from + delta;
        if (from < 0 || to < 0 || to >= arranged.size()) {
            return;
        }
        Collections.swap(arranged, from, to);
        preferences(context).edit()
                .putString(KEY_ORDER, ModsCatalog.orderValue(arranged))
                .apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
