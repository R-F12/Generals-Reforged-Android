/*
 * GraphicsQuality for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The game's own detail preset and the per-setting levels a phone gets in the launcher.
 *
 * <p>Everything here is the engine's, not the launcher's: {@code StaticGameLOD} is the preset
 * {@code GameLODManager::init} applies before the first frame, and each detail row is one of the
 * keys {@code OptionPreferences} reads under the {@code Custom} preset
 * ({@code GameLODManager::init}'s Custom block, written by the in-game options page only when the
 * Custom entry is chosen).  The launcher writes the same lines into the same {@code Options.ini}
 * that the options screen writes, so a choice made here is the choice the game shows and runs with,
 * and the game's own page can change it back.
 *
 * <p>Each preset's column is the {@code TheGraphicsQualityTable} column at that preset's step
 * ({@code TheGraphicsQualityAnchors}: Low 0, Medium 4, High 7, Ultra 10).  The table is the one
 * place the price of a setting is written down, so a phone's preset must not be a second opinion of
 * it: {@code StorageTests} reads the table out of {@code OptionsCatalog.cpp} and fails if these
 * columns drift from it.  {@link #VERY_LOW} is the one level with no column of its own: the table's
 * cheapest step is Low's, so Very Low is the rows below Low's, written as the engine's Custom preset.
 *
 * <p>The levels are also the picture the game's art is in.  Very Low to High are the Classic look -
 * EA's 2003 art and light and EA's water - and Ultra is the Reforged one: the upscaled archives,
 * the Reforged light and the fork's modern water, which is the step the quality table gives the
 * surface path to ({@code ComboBoxWaterStyle}).  {@link #levelKeys} is what writes that, so a player
 * who moves the level down from Ultra gets the Classic picture back instead of Reforged art over
 * shadows that were turned off.
 *
 * <p>Settings a phone clamps are deliberately absent from the rows - the particle cap, anisotropic
 * filtering, the shadow map's resolution, multisampling and bloom.  A row here has to be one the
 * engine will honour on this device, or the launcher would offer a level nothing applies.
 *
 * <p>Pure Java on purpose (no {@code android.*}): {@code Tests/android-storage} runs this on the
 * host.
 */
public final class GraphicsQuality {

    /** The cheapest level: below the table's own floor, so it is written as the engine's Custom. */
    public static final String VERY_LOW = "verylow";

    /** The four presets the quality table has columns for, fastest first. */
    public static final String LOW = "low";
    public static final String MEDIUM = "medium";
    public static final String HIGH = "high";
    public static final String ULTRA = "ultra";

    /** A mix of the rows below: what the game's own page leaves once a setting is changed there. */
    public static final String CUSTOM = "custom";

    /** The engine's key for the preset, read by {@code OptionPreferences::getStaticGameDetail}. */
    public static final String PRESET_KEY = "StaticGameLOD";

    /**
     * The engine's key for the quality slider's own step: a column of {@code TheGraphicsQualityTable},
     * 0 to 10.  The in-game page writes it whenever the slider or the detail box moves, and the engine
     * reads it for two things the preset line cannot answer - which step the page draws the slider at,
     * and whether a phone keeps the fork's Reforged picture ({@code phoneKeepsTheReforgedPicture},
     * which asks for this value's top step).
     */
    public static final String QUALITY_KEY = "GraphicsQuality";

    /**
     * The engine's key for the art: on is EA's 2003 picture, off the Reforged one.  Every level writes
     * it because the archives are mounted from this line before the engine exists, and the in-game
     * detail box untickes its Classic box at Ultra for the same reason.
     */
    public static final String CLASSIC_ART_KEY = "ClassicGraphics";

    /** The engine's key for Classic or Reforged light, which Classic art forces to Classic. */
    public static final String LIGHTING_KEY = "LightingStyle";

    /** The engine's key for the surface path: 0 is EA's water, 1 the fork's modern one. */
    public static final String WATER_STYLE_KEY = "WaterStyle";

    /** The engine's key for the clean FFT waves, which only the modern water draws. */
    public static final String CLEAN_WATER_KEY = "CleanFftWater";

    /** The engine's key for the splash and rings where a blast meets water. */
    public static final String WATER_SPLASHES_KEY = "WaterSplashes";

    private static final String[] PRESETS = {VERY_LOW, LOW, MEDIUM, HIGH, ULTRA, CUSTOM};
    private static final String[] PRESET_COLUMNS = {VERY_LOW, LOW, MEDIUM, HIGH, ULTRA};
    private static final String[] ENGINE_PRESETS = {"Custom", "Low", "Medium", "High", "Ultra",
            "Custom"};

    /**
     * {@code TheGraphicsQualityAnchors}: the step of the quality table each named preset's column is
     * at, in {@link #PRESET_COLUMNS}'s order.  {@code StorageTests} holds the four the table has to
     * the engine's own; Very Low shares Low's, which is the table's cheapest.
     */
    private static final int[] ANCHORS = {0, 0, 4, 7, 10};

    /** A binary gigabyte, the unit the platform reports memory in. */
    private static final long GIB = 1024L * 1024L * 1024L;

    /**
     * The columns of each row, in the order of {@link #PRESET_COLUMNS}: the value the quality table
     * holds at that preset's step, and for {@link #VERY_LOW} the cheapest value the row has.
     * {@code StorageTests} holds the four the table has to the table.
     */
    private static final List<Detail> DETAILS = Collections.unmodifiableList(Arrays.asList(
            // The sun's map: nothing below High pays for it (TheGraphicsQualityTable, Check3DShadows)
            new Detail("shadows3d", "UseShadowVolumes", "Check3DShadows", 0, 1, false,
                    new int[] {0, 0, 0, 1, 1}),
            // EA's flat shadows under a unit: free at Medium and up
            new Detail("shadows2d", "UseShadowDecals", "Check2DShadows", 0, 1, false,
                    new int[] {0, 0, 1, 1, 1}),
            // The texture slider runs the other way: the table holds its position, the engine the
            // reduction, which is 2 - position (applyGraphicsQualityStep).  Very Low is the table's
            // position 0, which no step has.
            new Detail("textures", "TextureReduction", "LowResSlider", 0, 2, true,
                    new int[] {2, 1, 0, 0, 0}),
            // The ground's light map, the light every map is baked with
            new Detail("groundLighting", "UseLightMap", "CheckGroundLighting", 0, 1, false,
                    new int[] {0, 0, 1, 1, 1}),
            // The soft edge where water meets the shore
            new Detail("waterEdge", "ShowSoftWaterEdge", "CheckSmoothWater", 0, 1, false,
                    new int[] {0, 0, 1, 1, 1}),
            // Infantry shadows come with the sun's map, which is why they wait for High
            new Detail("infantryShadows", "UseShadowVolumesForSkins", "CheckInfantryShadows", 0, 1,
                    false, new int[] {0, 0, 0, 1, 1}),
            // Build-ups and animations instead of the finished model
            new Detail("extraAnimations", "ExtraAnimations", "CheckExtraAnimations", 0, 1, false,
                    new int[] {0, 0, 1, 1, 1})));

    /** The words {@code UserPreferences} reads as on, and as off. */
    private static final String[] TRUE_WORDS = {"yes", "true", "on", "y", "t", "1"};
    private static final String[] FALSE_WORDS = {"no", "false", "off", "n", "f", "0"};

    private GraphicsQuality() {
    }

    /** Every preset the launcher offers, fastest first, {@link #CUSTOM} last. */
    public static List<String> presets() {
        return Collections.unmodifiableList(Arrays.asList(PRESETS));
    }

    /** The rows of the detail section, in draw order. */
    public static List<Detail> details() {
        return DETAILS;
    }

    /** The row named {@code name}, or null. */
    public static Detail detail(String name) {
        for (Detail detail : DETAILS) {
            if (detail.name.equals(name)) {
                return detail;
            }
        }
        return null;
    }

    /** A stored id, or {@link #HIGH} - the shipped template's preset - for anything else. */
    public static String normalise(String preset) {
        if (preset == null) {
            return HIGH;
        }
        final String trimmed = preset.trim();
        for (String known : PRESETS) {
            if (known.equalsIgnoreCase(trimmed)) {
                return known;
            }
        }
        return HIGH;
    }

    /**
     * The preset to recommend for a device, from what the platform reports about it.
     *
     * <p>Two signals each decide a tier, and the recommendation takes the weaker of the two: a phone
     * is never told to run {@link #HIGH} for a strong processor when it has no memory to feed it, nor
     * for plenty of memory when the processor cannot keep up.
     *
     * <ul>
     *   <li><b>Budget</b> - {@link #LOW}: a small processor (four cores or a clock below 1.8 GHz) or
     *       about 6 GB of memory.</li>
     *   <li><b>Mid</b> - {@link #MEDIUM}: the common eight-core phone at about 8 GB.</li>
     *   <li><b>Strong</b> - {@link #HIGH}: eight cores at 2.4 GHz or more, and about 12 GB.</li>
     * </ul>
     *
     * <p>When a value is not reported this guesses the middle rather than the top, so an unknown
     * phone gets Medium and never High. {@link #ULTRA} is never recommended - it is High at its
     * widest, which the player may still pick.
     *
     * @param cpuCores {@code Runtime.availableProcessors()}, or 0/negative when unknown.
     * @param maxCpuKHz the fastest core's {@code cpuinfo_max_freq} in kHz, or 0/negative when unknown.
     * @param totalRamBytes the device's total memory, or 0/negative when unknown.
     */
    public static String recommend(int cpuCores, long maxCpuKHz, long totalRamBytes) {
        final int tier = Math.min(cpuTier(cpuCores, maxCpuKHz), ramTier(totalRamBytes));
        if (tier == 0) {
            return LOW;
        }
        if (tier == 2) {
            return HIGH;
        }
        return MEDIUM;
    }

    /** 0 budget, 1 mid, 2 strong from the cores and clock; 1 when neither is reported. */
    private static int cpuTier(int cores, long maxCpuKHz) {
        final Integer byClock = maxCpuKHz > 0
            ? (maxCpuKHz >= 2_400_000 ? 2 : maxCpuKHz < 1_800_000 ? 0 : 1) : null;
        final Integer byCores = cores > 0
            ? (cores >= 8 ? 2 : cores <= 4 ? 0 : 1) : null;
        if (byClock != null && byCores != null) {
            return Math.min(byClock, byCores);
        }
        if (byClock != null) {
            return byClock;
        }
        return byCores != null ? byCores : 1;
    }

    /** 0 budget, 1 mid, 2 strong from the total memory; 1 when it is not reported. */
    private static int ramTier(long totalRamBytes) {
        if (totalRamBytes <= 0) {
            return 1;
        }
        // The platform reports a little less than a phone advertises, so the cuts sit between the
        // marketed sizes: under 7 GiB is a 6 GB device, 7-11 GiB an 8 GB one, 11 GiB up a 12 GB one.
        if (totalRamBytes < 7L * GIB) {
            return 0;
        }
        if (totalRamBytes < 11L * GIB) {
            return 1;
        }
        return 2;
    }

    /**
     * The name the engine's {@code Options.ini} stores for {@code preset}: {@code Low}..{@code Custom}.
     * Very Low has no token of its own - the engine's lowest preset is Low - so it is stored as
     * {@code Custom} and its rows are what make it cheaper than Low.
     */
    public static String enginePreset(String preset) {
        return ENGINE_PRESETS[Arrays.asList(PRESETS).indexOf(normalise(preset))];
    }

    /**
     * The step of the quality table a named preset's column is at ({@code TheGraphicsQualityAnchors}),
     * or -1 for {@link #CUSTOM}.
     *
     * <p>This is the value the engine's {@code GraphicsQuality} line holds.  A preset writes it because
     * the preset line alone does not answer what the quality table's other columns are: a phone keeps
     * the fork's Reforged picture only at the top step, and the in-game page draws its slider at the
     * step this line names.  Custom has no column of its own - the player's rows are the picture - so
     * the line is left as it stands rather than invented.
     */
    public static int anchor(String preset) {
        final int index = Arrays.asList(PRESET_COLUMNS).indexOf(normalise(preset));
        return index < 0 ? -1 : ANCHORS[index];
    }

    /**
     * The stored id for an engine token, or an empty string when the game wrote something else.
     *
     * <p>Scanned from the last preset back because {@code Custom} is two presets' token: it is
     * {@link #CUSTOM}'s own, and it is what {@link #VERY_LOW} is written as.  Very Low is read back
     * from its rows, never from the token, so the token has to answer Custom.
     */
    public static String fromEnginePreset(String token) {
        if (token == null) {
            return "";
        }
        final String trimmed = token.trim();
        for (int i = PRESETS.length - 1; i >= 0; i--) {
            if (ENGINE_PRESETS[i].equalsIgnoreCase(trimmed)) {
                return PRESETS[i];
            }
        }
        return "";
    }

    /** Every detail value the preset {@code preset} puts on the rows, in draw order. */
    public static Map<String, Integer> values(String preset) {
        final String known = normalise(preset);
        final Map<String, Integer> values = new LinkedHashMap<>();
        for (Detail detail : DETAILS) {
            values.put(detail.name, detail.valueFor(known));
        }
        return values;
    }

    /**
     * What an {@code Options.ini} holds: the preset it names and the value of every row.  A file
     * without the preset line reads as {@link #HIGH}, the value the shipped
     * {@code DefaultOptions.ini} carries and a first run therefore gets; a row without its own line
     * reads as the preset's, which is what the engine applies.
     *
     * <p>{@link #VERY_LOW} has no engine token, so it is written as Custom with its rows and read
     * back from them: a Custom picture that is exactly Very Low's is Very Low.  Any other Custom
     * picture stays Custom, because that is what the game's own page made it.
     */
    public static Choice read(List<String> lines) {
        final String stored = value(lines, PRESET_KEY);
        final String named = stored == null ? "" : fromEnginePreset(stored);
        final String preset = named.isEmpty() ? HIGH : named;
        final Map<String, Integer> values = new LinkedHashMap<>();
        for (Detail detail : DETAILS) {
            final String line = value(lines, detail.key);
            final int fallback = detail.valueFor(preset);
            values.put(detail.name, line == null ? fallback : detail.parse(line, fallback));
        }
        if (CUSTOM.equals(preset) && values.equals(values(VERY_LOW))) {
            return new Choice(VERY_LOW, values);
        }
        return new Choice(preset, values);
    }

    /** The preset's own picture: every row at the preset's column. */
    public static Choice presetChoice(String preset) {
        final String known = normalise(preset);
        return new Choice(known, values(known));
    }

    /**
     * The keys a level owns beyond its rows: the art, the light and the water path, which are what
     * make the picture Classic or Reforged rather than merely cheaper or dearer.
     *
     * <p>Every level but {@link #ULTRA} is the Classic picture - EA's art, EA's light and EA's water -
     * and Ultra is the Reforged one, which is the step the quality table gives the modern water to
     * ({@code ComboBoxWaterStyle}'s only 1) and the step the in-game page unticks its Classic box at.
     * They are written for every level, not only for Ultra, so a player who moves down from Ultra
     * gets the Classic picture back instead of Reforged art under shadows turned off.
     *
     * <p>{@link #CUSTOM} owns none of them: a picture the game's own page made keeps the art, the
     * light and the water the player chose there.
     */
    public static Map<String, String> levelKeys(String preset) {
        final Map<String, String> keys = new LinkedHashMap<>();
        if (CUSTOM.equals(normalise(preset))) {
            return keys;
        }
        final boolean reforged = ULTRA.equals(normalise(preset));
        keys.put(CLASSIC_ART_KEY, reforged ? "no" : "yes");
        keys.put(LIGHTING_KEY, reforged ? "1" : "0");
        keys.put(WATER_STYLE_KEY, reforged ? "1" : "0");
        keys.put(CLEAN_WATER_KEY, reforged ? "yes" : "no");
        keys.put(WATER_SPLASHES_KEY, reforged ? "yes" : "no");
        return keys;
    }

    /** The value the file holds for {@code key}, or null when it has no such line. */
    private static String value(List<String> lines, String key) {
        for (String line : lines) {
            final int separator = line == null ? -1 : line.indexOf('=');
            if (separator < 0 || !line.substring(0, separator).trim().equalsIgnoreCase(key)) {
                continue;
            }
            return line.substring(separator + 1).trim();
        }
        return null;
    }

    /** One detail row: the file's key, the quality table's control, and its column per level. */
    public static final class Detail {

        /** The launcher's own id, which its UI and stores are keyed by. */
        public final String name;

        /** The {@code Options.ini} key the engine reads. */
        public final String key;

        /** The control's name in {@code TheGraphicsQualityTable}, without the window. */
        public final String control;

        /** The lowest value the row holds. */
        public final int lo;

        /** The highest value the row holds. */
        public final int hi;

        private final boolean inverted;
        private final int[] byPreset;

        Detail(String name, String key, String control, int lo, int hi, boolean inverted,
                int[] byPreset) {
            this.name = name;
            this.key = key;
            this.control = control;
            this.lo = lo;
            this.hi = hi;
            this.inverted = inverted;
            this.byPreset = byPreset;
        }

        /**
         * What {@code preset} puts here.  Custom has no column of its own - its picture is the
         * file's rows - so it reads as the shipped template's, which is what a row the file leaves
         * out falls back to.
         */
        public int valueFor(String preset) {
            final int index = Arrays.asList(PRESET_COLUMNS)
                    .indexOf(GraphicsQuality.normalise(preset));
            return byPreset[index < 0 ? Arrays.asList(PRESET_COLUMNS).indexOf(HIGH) : index];
        }

        /** How many entries the row's control has: two for a check box, three for the texture slider. */
        public int entries() {
            return hi - lo + 1;
        }

        /** {@code value} inside the row's range. */
        public int normalise(int value) {
            return Math.max(lo, Math.min(hi, value));
        }

        /** The fraction of the preset's own column this value is, for a slider's own direction. */
        boolean isInverted() {
            return inverted;
        }

        /**
         * What the file's text holds.  A check box is stored as the word the engine writes
         * ({@code formatOptionValue}'s "yes"/"no") and read back the way {@code UserPreferences} reads
         * one - any of the words it accepts as on, and the rest as off - while a slider is a number.
         */
        private int parse(String text, int fallback) {
            final String trimmed = text.trim();
            if (entries() == 2) {
                for (String word : TRUE_WORDS) {
                    if (word.equalsIgnoreCase(trimmed)) {
                        return hi;
                    }
                }
                for (String word : FALSE_WORDS) {
                    if (word.equalsIgnoreCase(trimmed)) {
                        return lo;
                    }
                }
            }
            try {
                return normalise(Integer.parseInt(trimmed));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
    }

    /** The preset and the value of every row: one whole picture, as the file records it. */
    public static final class Choice {

        /** One of {@link #LOW}..{@link #CUSTOM}. */
        public final String preset;

        private final Map<String, Integer> values;

        Choice(String preset, Map<String, Integer> values) {
            this.preset = preset;
            this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }

        /** The value of the row named {@code name}; {@code 0} for a name no row has. */
        public int value(String name) {
            final Integer stored = values.get(name);
            return stored == null ? 0 : stored;
        }

        /** Whether the picture is the preset's own, which is what {@link #CUSTOM} is not. */
        public boolean isPreset() {
            return !CUSTOM.equals(preset);
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Choice)) {
                return false;
            }
            final Choice that = (Choice) other;
            return preset.equals(that.preset) && values.equals(that.values);
        }

        @Override
        public int hashCode() {
            return preset.hashCode() * 31 + values.hashCode();
        }

        @Override
        public String toString() {
            return preset + " " + new ArrayList<>(values.keySet()) + values.values();
        }
    }
}
