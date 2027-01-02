/*
 * GameLanguage for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

/**
 * The language the game's words are in, and the one choice behind both screens.
 *
 * <p>The engine keeps its own list: {@code TextLanguageType} in {@code Common/GlobalData.h}, and the
 * names {@code CommandLine.cpp}'s {@code -language} accepts for it.  English is the string table the
 * game shipped with and every other entry is a translation laid over it
 * ({@code GameText.cpp}'s {@code TheTextLanguageOverlays}), so Arabic and Persian are translations
 * and right-to-left interfaces rather than different installations.
 *
 * <p>This is the map between that list and the launcher's Language setting: one stored choice, turned
 * into the engine's name for the command line and into its index for {@code Options.ini}, so the
 * launcher and the game cannot name two languages.  The labels here are each language's own name, the
 * fallback for a picker that has no translated label to show; the launcher's own label resources
 * spell every name in the language it is drawing itself in, and
 * {@code Tools/verify-android-resources.py} holds the two lists to the same order.
 *
 * <p>Pure Java on purpose (no {@code android.*}): {@code Tests/android-storage} drives these rules on
 * the host, and {@link AppLanguage} is the Android half that stores the choice.
 */
public final class GameLanguage {

    /** The choice that follows the device, resolved by {@link #engineName(String, String)}. */
    public static final String SYSTEM = "system";

    /** {@code CommandLine.cpp}'s {@code -language} names, in {@code TextLanguageType}'s order. */
    static final String[] NAMES = {
        "english", "turkish", "german", "ukrainian", "russian", "french", "arabic", "persian",
    };

    /** What a picker shows when it has no translated label for the language: every name writes itself. */
    static final String[] LABELS = {
        "English", "Türkçe", "Deutsch", "Українська", "Русский", "Français", "العربية",
        "فارسی",
    };

    /** The locale each language is spelled in, for the launcher's own resources. */
    static final String[] TAGS = { "en", "tr", "de", "uk", "ru", "fr", "ar", "fa" };

    private GameLanguage() {
    }

    /** How many languages the engine has. */
    public static int count() {
        return NAMES.length;
    }

    /**
     * The index of {@code name}, or -1 for a name this build does not have.  The two-letter tags the
     * launcher stored before it offered the engine's own list are read as the language they name.
     */
    static int indexOf(String name) {
        if (name == null) {
            return -1;
        }
        final String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return -1;
        }
        final String legacy = legacyName(trimmed);
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equalsIgnoreCase(trimmed) || NAMES[i].equalsIgnoreCase(legacy)) {
                return i;
            }
        }
        return -1;
    }

    /** The engine's name for {@code index}, or "" when it has no such language. */
    public static String nameOf(int index) {
        return index >= 0 && index < NAMES.length ? NAMES[index] : "";
    }

    /** What a picker shows for {@code index}, or "" when it has no such language. */
    public static String labelOf(int index) {
        return index >= 0 && index < LABELS.length ? LABELS[index] : "";
    }

    /** The locale {@code index} is spelled in, or "" when it has no such language. */
    static String tagOf(int index) {
        return index >= 0 && index < TAGS.length ? TAGS[index] : "";
    }

    /**
     * The engine language a device's language tag asks for: Arabic for an Arabic phone, and the
     * engine's own entry for each tag it has.  A phone in a language the game was never translated
     * into reads the shipped English rather than nothing.
     */
    static int forLocaleTag(String tag) {
        if (tag != null) {
            final String trimmed = tag.trim();
            for (int i = 0; i < TAGS.length; i++) {
                if (TAGS[i].equalsIgnoreCase(trimmed)) {
                    return i;
                }
            }
        }
        return 0;
    }

    /**
     * The {@code -language} value {@code choice} asks for: the language it names, or - for
     * {@link #SYSTEM} - the one the device's {@code localeTag} asks for.  Never empty: the launcher
     * always starts the game in the language it is drawing itself in.
     */
    static String engineName(String choice, String localeTag) {
        final int index = indexOf(choice);
        return nameOf(index >= 0 ? index : forLocaleTag(localeTag));
    }

    /** The {@code TextLanguage} index {@code choice} asks for, as {@link #engineName} resolves it. */
    static int optionIndex(String choice, String localeTag) {
        final int index = indexOf(choice);
        return index >= 0 ? index : forLocaleTag(localeTag);
    }

    /** The choice a stored value stands for: an engine name, or {@link #SYSTEM}. */
    static String normalise(String choice) {
        final int index = indexOf(choice);
        return index >= 0 ? NAMES[index] : SYSTEM;
    }

    /** A two-letter tag read as the engine's name for it, or null when it names nothing special. */
    private static String legacyName(String tag) {
        if ("en".equalsIgnoreCase(tag)) {
            return "english";
        }
        if ("ar".equalsIgnoreCase(tag)) {
            return "arabic";
        }
        return null;
    }
}
