/*
 * StorageAskStore for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

/**
 * Remembers what {@link StorageAsk} needs to tell a first launch from a folder that went away: that
 * the start-up ask has happened, that this install once had a folder it could read, and which
 * reason was shown last.
 *
 * <p>Two separate grants and folders are involved, and neither answers the question on its own:
 * {@link StorageAccess} says whether the grant is held now, {@link GameFolderStore} says whether the
 * picked folder is still there and still holds Zero Hour's archives.  A deleted folder and a
 * withdrawn grant both look like "cannot read the game", but they need different words, so they are
 * different reasons.
 */
public final class StorageAskStore {

    private static final String TAG = "GeneralsAndroid";
    private static final String PREFERENCES = "storage_ask";
    private static final String KEY_ASKED = "asked";
    private static final String KEY_WORKED = "worked";
    private static final String KEY_LAST_ASK = "last_ask";

    private StorageAskStore() {
    }

    /**
     * What the launcher should ask for as it comes up, given whether the picked folder validated.
     *
     * @param folderUsable the launcher's own verdict for the stored folder - it is there and holds
     *                     the archives - so the launcher does not inspect the folder twice
     */
    public static StorageAsk.Ask atStartup(Context context, boolean folderUsable) {
        if (context == null) {
            return StorageAsk.Ask.NONE;
        }
        StorageAsk.Facts facts = new StorageAsk.Facts();
        facts.hasAccess = StorageAccess.hasAccess(context);
        facts.folderChosen = GameFolderStore.sourceName(context) != null;
        facts.folderUsable = folderUsable;
        facts.askedBefore = preferences(context).getBoolean(KEY_ASKED, false);
        facts.workedBefore = preferences(context).getBoolean(KEY_WORKED, false);
        facts.lastAsk = parse(preferences(context).getString(KEY_LAST_ASK, null));

        StorageAsk.Ask ask = StorageAsk.decide(facts);
        if (ask == StorageAsk.Ask.NONE) {
            if (facts.hasAccess && facts.folderUsable) {
                noteWorked(context);
            }
            return ask;
        }
        // Recorded as the explanation is shown, not as the grant arrives: a player who reads it and
        // says no has answered, and the next launch must not ask again.
        noteAsked(context);
        noteLastAsk(context, ask);
        Log.i(TAG, "SELECTED_GAME_STORAGE: asking for the grant at start-up: " + ask
                + " (access=" + facts.hasAccess + " chosen=" + facts.folderChosen
                + " usable=" + facts.folderUsable + " worked=" + facts.workedBefore + ")");
        return ask;
    }

    /**
     * Records that this install reached a working state, so a later loss of the folder or the grant
     * is something that happened rather than a setup that never finished.  Also forgets the reason
     * last shown: a folder deleted a second time is worth asking about again.
     */
    public static void noteWorked(Context context) {
        if (context == null) {
            return;
        }
        SharedPreferences preferences = preferences(context);
        if (preferences.getBoolean(KEY_WORKED, false)
                && preferences.getString(KEY_LAST_ASK, null) == null) {
            return;
        }
        if (!preferences.edit().putBoolean(KEY_WORKED, true).remove(KEY_LAST_ASK).commit()) {
            Log.e(TAG, "SELECTED_GAME_STORAGE: could not record the working state");
        }
    }

    private static void noteAsked(Context context) {
        if (!preferences(context).edit().putBoolean(KEY_ASKED, true).commit()) {
            Log.e(TAG, "SELECTED_GAME_STORAGE: could not record the start-up ask");
        }
    }

    private static void noteLastAsk(Context context, StorageAsk.Ask ask) {
        if (!preferences(context).edit().putString(KEY_LAST_ASK, ask.name()).commit()) {
            Log.e(TAG, "SELECTED_GAME_STORAGE: could not record the reason shown");
        }
    }

    private static StorageAsk.Ask parse(String name) {
        if (name == null || name.trim().isEmpty()) {
            return StorageAsk.Ask.NONE;
        }
        try {
            return StorageAsk.Ask.valueOf(name.trim());
        } catch (IllegalArgumentException e) {
            // A value from an older or newer build is not a reason this one can repeat.
            return StorageAsk.Ask.NONE;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
