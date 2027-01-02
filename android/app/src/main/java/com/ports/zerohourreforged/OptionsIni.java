/*
 * OptionsIni for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The line-level rules for the engine's {@code Options.ini}: which line a key is on, what it holds,
 * and the file with one key rewritten.
 *
 * <p>The engine's file is the player's too - the in-game options page writes it, and a hand edit is
 * allowed - so nothing here rewrites the file wholesale.  A key is replaced where it already stands,
 * a duplicate collapses to one line (the engine keeps preferences in a map, so a second line would
 * be an ambiguity nobody chose), and every other line, comment and blank line is left alone.  A key
 * the file does not have is appended.
 *
 * <p>Pure Java on purpose (no {@code android.*}): {@code Tests/android-storage} drives these rules,
 * and {@link GameOptionsFile} is the Android half that reads and writes the file with them.
 */
public final class OptionsIni {

    /** The engine's key for the screen fit: 1 keeps the picture's shape, 0 stretches it. */
    static final String SCALING_KEY = "FullscreenScaling";

    /** The engine's key for the render size, as {@code width height}. */
    static final String RESOLUTION_KEY = "Resolution";

    /**
     * The engine's key for the language the words are in: a {@code TextLanguageType} index, 0 English
     * to 7 Persian.  The launcher's Language setting writes it and every launch passes the same
     * language as {@code -language}, so the two screens cannot disagree.
     */
    static final String LANGUAGE_KEY = "TextLanguage";

    /**
     * The engine's key for the picture cap: a {@code FrameRateLimit} level, not a rate.  The engine's
     * own options page writes the same line, so the launcher and the game cannot disagree about it.
     */
    static final String FRAME_RATE_KEY = "FrameRateLimit";

    private OptionsIni() {
    }

    /**
     * The new line list for the language, by {@code TextLanguageType} index.  The engine clamps the
     * value to its own range, so nothing here second-guesses a number it wrote itself.
     */
    static List<String> updateLanguage(List<String> lines, int index) {
        return withKey(lines, LANGUAGE_KEY, Integer.toString(index));
    }

    /**
     * The new line list for the picture cap, by level.  A level the phone's box has no row for is
     * written as 60's rather than as a rate the engine would clamp away at the next start.
     */
    static List<String> updateFrameRate(List<String> lines, int level) {
        return withKey(lines, FRAME_RATE_KEY, Integer.toString(FrameRateLimits.normalise(level)));
    }

    /** The picture cap a file names, as a level: {@link FrameRateLimits#DEFAULT} when it names none. */
    static int readFrameRate(List<String> lines) {
        if (lines == null) {
            return FrameRateLimits.DEFAULT;
        }
        for (String line : lines) {
            if (!FRAME_RATE_KEY.equalsIgnoreCase(keyOf(line))) {
                continue;
            }
            final String value = line.substring(line.indexOf('=') + 1).trim();
            try {
                return FrameRateLimits.normalise(Integer.parseInt(value));
            } catch (NumberFormatException e) {
                return FrameRateLimits.DEFAULT;
            }
        }
        return FrameRateLimits.DEFAULT;
    }

    /**
     * The file's lines.  A trailing newline produces one empty element; it is not a blank line of
     * its own.
     */
    static List<String> linesOf(String text) {
        final List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        final String[] split = text.split("\r?\n", -1);
        for (int i = 0; i < split.length; i++) {
            if (i == split.length - 1 && split[i].isEmpty()) {
                break;
            }
            lines.add(split[i]);
        }
        return lines;
    }

    /**
     * The new line list for the render size.  Automatic removes the key: with no {@code Resolution}
     * line the engine resolves the panel's own size, which is what Automatic means.
     */
    static List<String> updateResolution(List<String> lines, String resolution) {
        final String normalised = DisplayResolution.normalise(resolution);
        if (DisplayResolution.isAuto(normalised)) {
            return withoutKey(lines, RESOLUTION_KEY);
        }
        return withKey(lines, RESOLUTION_KEY,
                DisplayResolution.width(normalised) + " " + DisplayResolution.height(normalised));
    }

    /** The new line list for the screen fit, which is always a line: both choices are the player's. */
    static List<String> updateScaling(List<String> lines, String scaling) {
        return withKey(lines, SCALING_KEY, DisplayScaling.engineValue(scaling));
    }

    /**
     * The new line list for the graphics levels: the preset's own line and one line per detail row.
     *
     * <p>The engine applies a preset's columns over the rows, so a preset line alone would leave the
     * rows saying something the picture does not - and a later switch to Custom would start from
     * them.  Writing both keeps the file describing the picture that is actually drawn.
     *
     * <p>The slider's own step goes with them, and it is what makes the preset reach the rest of the
     * table: a phone keeps the fork's Reforged picture - the modern water, the ambient occlusion, the
     * sun shafts, the bloom - only at the top step, and the in-game page draws its slider at the step
     * this line names, so without it a launcher set to Ultra would run a High picture and the game
     * would call the player's choice Custom.  A Custom picture writes no step: the game's own page
     * changed one of the rows, and the picture the rest of the table draws is not this file's to
     * decide.
     */
    static List<String> updateGraphics(List<String> lines, GraphicsQuality.Choice choice) {
        List<String> updated = withKey(lines, GraphicsQuality.PRESET_KEY,
                GraphicsQuality.enginePreset(choice.preset));
        final int anchor = GraphicsQuality.anchor(choice.preset);
        if (anchor >= 0) {
            updated = withKey(updated, GraphicsQuality.QUALITY_KEY, Integer.toString(anchor));
        }
        for (GraphicsQuality.Detail detail : GraphicsQuality.details()) {
            updated = withKey(updated, detail.key, format(detail, choice.value(detail.name)));
        }
        // The art, the light and the water path are the level's too, not only its rows: Classic below
        // Ultra, Reforged at it.  A Custom picture leaves them as the game's own page set them.
        for (Map.Entry<String, String> key : GraphicsQuality.levelKeys(choice.preset).entrySet()) {
            updated = withKey(updated, key.getKey(), key.getValue());
        }
        return updated;
    }

    /** What an {@code Options.ini} says about the detail levels. */
    static GraphicsQuality.Choice readGraphics(List<String> lines) {
        return GraphicsQuality.read(lines);
    }

    /** A detail row's value as the engine stores it: a word for a check box, a number for a slider. */
    private static String format(GraphicsQuality.Detail detail, int value) {
        if (detail.entries() == 2) {
            return value != 0 ? "yes" : "no";
        }
        return Integer.toString(detail.normalise(value));
    }

    static List<String> withKey(List<String> lines, String key, String value) {
        final List<String> updated = new ArrayList<>(lines.size() + 1);
        boolean wrote = false;
        for (String line : lines) {
            if (!key.equalsIgnoreCase(keyOf(line))) {
                updated.add(line);
                continue;
            }
            if (!wrote) {
                updated.add(key + " = " + value);
                wrote = true;
            }
        }
        if (!wrote) {
            updated.add(key + " = " + value);
        }
        return updated;
    }

    static List<String> withoutKey(List<String> lines, String key) {
        final List<String> updated = new ArrayList<>(lines.size());
        for (String line : lines) {
            if (!key.equalsIgnoreCase(keyOf(line))) {
                updated.add(line);
            }
        }
        return updated;
    }

    private static String keyOf(String line) {
        if (line == null) {
            return "";
        }
        final int separator = line.indexOf('=');
        return separator < 0 ? "" : line.substring(0, separator).trim();
    }
}
