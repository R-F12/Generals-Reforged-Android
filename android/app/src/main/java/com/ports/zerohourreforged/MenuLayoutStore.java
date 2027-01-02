/*
 * MenuLayoutStore for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The launcher's Menu layout preference: where the game's shell menus stand.
 *
 * <p>Two layouts, both the engine's own: {@link LaunchArguments#MENU_LAYOUT_HORIZONTAL} puts the bar
 * across the top of every menu page, which is how every build before this one drew it, and
 * {@link LaunchArguments#MENU_LAYOUT_VERTICAL} puts it down the screen's right side, where a thumb
 * resting on the phone reaches it, and lays every page out clear of it.  The choice travels to the
 * engine as {@code -menuLayout} and nothing else reads it: the engine keeps no copy in
 * {@code Options.ini}, so the launcher is the only record and every start carries it.
 *
 * <p>Kept in the launcher's own preferences beside the language, not in the touch controls' file:
 * the touch editor rewrites that whole file when it saves a layout, and a preference stored there
 * would be thrown away by an editor that never asked about it.
 */
public final class MenuLayoutStore {

    private static final String PREFERENCES = "launcher_menu_layout";
    private static final String KEY_LAYOUT = "layout";

    private MenuLayoutStore() {
    }

    /** The stored choice, or the horizontal layout every build before this one had. */
    public static String current(Context context) {
        if (context == null) {
            return LaunchArguments.MENU_LAYOUT_HORIZONTAL;
        }
        return LaunchArguments.normaliseMenuLayout(preferences(context).getString(KEY_LAYOUT,
                LaunchArguments.MENU_LAYOUT_HORIZONTAL));
    }

    /** Stores a layout; a name that is neither one reads as the horizontal layout. */
    public static void set(Context context, String layout) {
        if (context == null) {
            return;
        }
        preferences(context).edit()
                .putString(KEY_LAYOUT, LaunchArguments.normaliseMenuLayout(layout)).apply();
    }

    /** Whether the menus are down the screen's right side. */
    public static boolean isVertical(Context context) {
        return LaunchArguments.MENU_LAYOUT_VERTICAL.equals(current(context));
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
