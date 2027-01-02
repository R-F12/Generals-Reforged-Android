/*
 * AppLanguage for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * The launcher's language preference, which is also the game's.
 *
 * <p>The choice is one of {@link GameLanguage}'s languages, or {@link #SYSTEM} to follow the device.
 * It is persisted in the launcher's own preferences, and it is applied twice: {@link #wrap} gives
 * every Activity the matching resources and layout direction, so the {@code values-<tag>} sets and
 * Compose's automatic RTL layout take effect, and the same value names the language the game is
 * started in - {@link #engineName} for the engine's {@code -language} switch and {@link #optionIndex}
 * for {@code TextLanguage} in its {@code Options.ini} (see {@link GameOptionsFile}).  A launcher in
 * Arabic over a game in English was the old behaviour, and nobody chose it.
 *
 * <p>Every language the engine has a translation for has a translated launcher set, so the screens
 * that lead into the game speak the language the game will.  English is the fallback: a stored value
 * that names no language, and a device in a language the game was never translated into, read
 * English rather than a boxed or half-translated interface.
 */
public final class AppLanguage {

    /** Follow the device, for the launcher's resources and the game's words alike. */
    public static final String SYSTEM = GameLanguage.SYSTEM;

    /** The two engine names the launcher's own tests and previews name a language with. */
    public static final String ENGLISH = "english";
    public static final String ARABIC = "arabic";

    private static final String PREFERENCES = "launcher_language";
    private static final String KEY_LANGUAGE = "language";

    private AppLanguage() {
    }

    /** The stored choice, or {@link #SYSTEM} when none was made. */
    public static String current(Context context) {
        if (context == null) {
            return SYSTEM;
        }
        return GameLanguage.normalise(preferences(context).getString(KEY_LANGUAGE, SYSTEM));
    }

    /** Stores an explicit choice, or {@link #SYSTEM}; a value with no language behind it is SYSTEM. */
    public static void set(Context context, String language) {
        if (context == null) {
            return;
        }
        preferences(context).edit().putString(KEY_LANGUAGE, GameLanguage.normalise(language)).apply();
    }

    /**
     * The engine's name for the language this launcher is in - {@code -language}'s argument.  A
     * system choice is resolved against the device's own language, so an Arabic or Persian phone
     * starts that game, and a language the game has no text for starts English.
     */
    public static String engineName(Context context) {
        return GameLanguage.engineName(current(context), deviceTag());
    }

    /** The engine's {@code TextLanguage} index for the same choice, for {@code Options.ini}. */
    public static int optionIndex(Context context) {
        return GameLanguage.optionIndex(current(context), deviceTag());
    }

    /**
     * The context an Activity should attach: the same context for {@link #SYSTEM}, otherwise one
     * configured with the chosen locale and layout direction.  Every language the game has is also
     * translated here, so this reaches real strings; a stored value that names none of them keeps
     * the resources the device would have picked anyway.
     */
    public static Context wrap(Context context) {
        String language = current(context);
        if (context == null || SYSTEM.equals(language)) {
            return context;
        }
        Locale locale = Locale.forLanguageTag(GameLanguage.tagOf(GameLanguage.indexOf(language)));
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(locale);
        configuration.setLayoutDirection(locale);
        return context.createConfigurationContext(configuration);
    }

    private static String deviceTag() {
        return Locale.getDefault().getLanguage();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
