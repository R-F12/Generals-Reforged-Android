/*
 * FrameRateLimits for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

/**
 * The picture cap a phone offers, as the engine's {@code FrameRateLimit} levels.
 *
 * <p>{@code Options.ini} stores a <em>level</em>, never a rate, and a level never moves: 144 is 2, 120
 * is 3, 60 is 4, 30 is 7 and 90 is 8, in the order they were added. The phone's box lists five of
 * them, fastest first - 144, 120, 90, 60, 30 - and that list is
 * {@code ThePhoneFrameRateLimitEntries} in {@code Common/OptionsCatalog.cpp}; this class is the same
 * list on the launcher's side, so the slider cannot offer a rate the engine would clamp away.
 *
 * <p>No Off: the engine's phone box has no such row, so a phone always holds a cap. The desktop's box
 * is not this list - it also has 240, 180 and 165, which a phone's panel cannot show and which heat it
 * for nothing.
 *
 * <p>Pure Java, no {@code android.*}: the host tests in {@code Tests/android-storage} drive these
 * levels and {@link OptionsIni} without a device.
 */
public final class FrameRateLimits {

    /** The level the launcher opens on, and what a file naming none of the phone's rates reads as. */
    public static final int DEFAULT = 4;

    /**
     * The phone's box, entry to level, fastest first. Entry order is what the slider moves along, so
     * the leftmost position is the fastest rate.
     */
    private static final int[] LEVELS = {2, 3, 8, DEFAULT, 7};

    private static final int[] RATES = {144, 120, 90, 60, 30};

    private FrameRateLimits() {
    }

    /** How many positions the slider has. */
    public static int entries() {
        return LEVELS.length;
    }

    /** The level at a slider position, clamped to the ends. */
    public static int levelAt(int entry) {
        return LEVELS[Math.max(0, Math.min(entry, LEVELS.length - 1))];
    }

    /** The pictures a second at a slider position. */
    public static int rateAt(int entry) {
        return RATES[Math.max(0, Math.min(entry, RATES.length - 1))];
    }

    /** The slider position a stored level sits at; a level the box has no row for sits at 60's. */
    public static int entryOf(int level) {
        final int normalised = normalise(level);
        for (int entry = 0; entry < LEVELS.length; entry++) {
            if (LEVELS[entry] == normalised) {
                return entry;
            }
        }
        return entryOf(DEFAULT);
    }

    /** The pictures a second a stored level asks for, 0 when the level is no row of the box. */
    public static int rateOf(int level) {
        for (int entry = 0; entry < LEVELS.length; entry++) {
            if (LEVELS[entry] == level) {
                return RATES[entry];
            }
        }
        return 0;
    }

    /**
     * A stored level as this box can show it: one of the five stays, anything else - Off, 240, 180 or
     * 165 from a desktop's file, or a number no engine wrote - reads as 60, which is the fastest row
     * the phone keeps. The engine's own {@code clampOptionValue} does the same.
     */
    public static int normalise(int level) {
        return rateOf(level) > 0 ? level : DEFAULT;
    }
}
