/*
 * GameOptionsFile for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes the launcher's choices in the engine's {@code Options.ini}: the render size, the
 * screen fit, and the graphics levels (the detail preset and what each of its settings is).
 *
 * <p>The launcher already stores its own copy for its UI and passes {@code -xres/-yres} and the
 * camera caps on the command line.  {@code Options.ini} is the engine's persistent record of the
 * same choices: the in-game options screen reads and writes it, and a later start without the flags
 * would otherwise fall back to the engine's 800x600 default.  The screen fit has no flag at all -
 * {@code FullscreenScaling} is the engine's own key for it, 1 keeping the picture's shape with black
 * bars and 0 stretching it - so the file is the only place the renderer can read it from.  The
 * graphics levels have no flag either: {@code StaticGameLOD} and the detail rows are the engine's
 * own options, so the file is the whole channel.
 *
 * <p>Only those keys change; every other setting, comment and blank line is kept, because the file
 * is the player's as much as the launcher's - the line rules are {@link OptionsIni}'s, and the host
 * tests drive them.
 *
 * <p>A missing file is seeded from the APK's {@code Assets/DefaultOptions.ini} first.  Writing a
 * file that contains only {@code Resolution} would stop the engine's own first-run seed and lose
 * every default, so a missing template leaves the file alone.
 */
public final class GameOptionsFile {

    private static final String TAG = "GeneralsAndroid";

    static final String FILE_NAME = "Options.ini";
    static final String TEMPLATE_ASSET = "Assets/DefaultOptions.ini";

    private GameOptionsFile() {
    }

    /** The engine's user-data {@code Options.ini}, or null when shared storage is unavailable. */
    static File file(Context context) {
        final String path = GameBootstrap.userDataPath(context);
        return path == null ? null : new File(path, FILE_NAME);
    }

    /**
     * Persists the selected size.  Returns false only when the file could not be written; a missing
     * template or storage grant is logged and left for the engine's own first-run seed.
     */
    public static boolean writeResolution(Context context, String resolution) {
        return rewrite(context, "OPTIONS_RESOLUTION",
                lines -> OptionsIni.updateResolution(lines, resolution));
    }

    /**
     * The file-level half, separate from Android so the unit tests can drive it.  {@code template}
     * is used only when {@code options} does not exist.
     */
    static boolean writeResolution(File options, String template, String resolution) {
        return rewrite(options, template, "OPTIONS_RESOLUTION",
                lines -> OptionsIni.updateResolution(lines, resolution));
    }

    /** Persists the screen fit ({@code bars} or {@code stretch}), as {@link #writeResolution}. */
    public static boolean writeScaling(Context context, String scaling) {
        return rewrite(context, "OPTIONS_SCALING",
                lines -> OptionsIni.updateScaling(lines, scaling));
    }

    /** The file-level half of the screen fit, as {@link #writeResolution(File, String, String)}. */
    static boolean writeScaling(File options, String template, String scaling) {
        return rewrite(options, template, "OPTIONS_SCALING",
                lines -> OptionsIni.updateScaling(lines, scaling));
    }

    /** Persists the detail preset and every detail row, as {@link #writeResolution}. */
    public static boolean writeGraphicsQuality(Context context, GraphicsQuality.Choice choice) {
        return rewrite(context, "OPTIONS_GRAPHICS",
                lines -> OptionsIni.updateGraphics(lines, choice));
    }

    /**
     * Persists the language the words are in, by {@link GameLanguage} index.  This is the engine's
     * own {@code TextLanguage}: the in-game options page writes the same line and reads it back, so a
     * player who changes the language in the launcher finds the game's screen agreeing with it - and
     * every launch also passes the same language as {@code -language}, which is what a session reads
     * before the first menu is drawn.
     */
    public static boolean writeTextLanguage(Context context, int index) {
        if (index < 0 || index >= GameLanguage.count()) {
            return false;
        }
        return rewrite(context, "OPTIONS_LANGUAGE",
                lines -> OptionsIni.updateLanguage(lines, index));
    }

    /** The file-level half of {@link #writeTextLanguage(Context, int)}. */
    static boolean writeTextLanguage(File options, String template, int index) {
        if (index < 0 || index >= GameLanguage.count()) {
            return false;
        }
        return rewrite(options, template, "OPTIONS_LANGUAGE",
                lines -> OptionsIni.updateLanguage(lines, index));
    }

    /**
     * Persists the picture cap, by {@code FrameRateLimit} level ({@link FrameRateLimits}).  The
     * engine's own options page writes the same line, so this is a choice both screens read back.
     */
    public static boolean writeFrameRate(Context context, int level) {
        return rewrite(context, "OPTIONS_FRAME_RATE",
                lines -> OptionsIni.updateFrameRate(lines, level));
    }

    /** The file-level half of {@link #writeFrameRate(Context, int)}. */
    static boolean writeFrameRate(File options, String template, int level) {
        return rewrite(options, template, "OPTIONS_FRAME_RATE",
                lines -> OptionsIni.updateFrameRate(lines, level));
    }

    /** The picture cap the engine's file holds, as a level; {@link FrameRateLimits#DEFAULT} when none. */
    public static int readFrameRate(Context context) {
        final File options = file(context);
        if (options == null || !options.isFile()) {
            return FrameRateLimits.DEFAULT;
        }
        final List<String> lines = readLines(options);
        return lines == null ? FrameRateLimits.DEFAULT : OptionsIni.readFrameRate(lines);
    }

    /** The file-level half of {@link #readFrameRate(Context)}. */
    static int readFrameRate(File options) {
        final List<String> lines = options.isFile() ? readLines(options) : null;
        return lines == null ? FrameRateLimits.DEFAULT : OptionsIni.readFrameRate(lines);
    }

    /** The file-level half of the graphics levels, as {@link #writeResolution(File, String, String)}. */
    static boolean writeGraphicsQuality(File options, String template,
            GraphicsQuality.Choice choice) {
        return rewrite(options, template, "OPTIONS_GRAPHICS",
                lines -> OptionsIni.updateGraphics(lines, choice));
    }

    /**
     * What the engine's file says about the graphics levels.  A file that does not exist yet (the
     * first run) reads as the level this device is recommended, so the launcher opens on that level;
     * an existing file's {@code StaticGameLOD} is always respected.
     */
    public static GraphicsQuality.Choice readGraphicsQuality(Context context) {
        final File options = file(context);
        final String recommended = DeviceHardware.recommendedPreset(context);
        if (options == null) {
            Log.w(TAG, "OPTIONS_GRAPHICS: no user-data directory");
            return GraphicsQuality.presetChoice(recommended);
        }
        return readGraphicsQuality(options, recommended);
    }

    /**
     * The file-level half of {@link #readGraphicsQuality(Context)}.  A missing (or empty) file reads
     * as {@code firstRunPreset} - the level this device is recommended - while an existing file's
     * stored level is read back unchanged.
     */
    static GraphicsQuality.Choice readGraphicsQuality(File options, String firstRunPreset) {
        final List<String> lines = options.isFile() ? readLines(options) : null;
        return lines == null || lines.isEmpty()
                ? GraphicsQuality.presetChoice(firstRunPreset)
                : OptionsIni.readGraphics(lines);
    }

    /**
     * Seeds a first-run {@code Options.ini} with the level this device is recommended, so the very
     * first launch draws at that level instead of the template's High.  Does nothing when the file
     * already exists (the player's record wins) or when there is no template to seed from, in which
     * case the engine's own first-run seed still applies.
     */
    public static boolean seedGraphicsQuality(Context context) {
        final File options = file(context);
        if (options == null || options.isFile()) {
            return false;
        }
        return rewrite(context, "OPTIONS_SEED", lines -> lines);
    }

    /**
     * The first-run half of the detail levels, shared by every write path: when {@code creating},
     * {@code lines} carry the template's High and this names {@code firstRunPreset} instead, so a
     * first change of any setting does not freeze the shipped level before the player chooses.  A
     * graphics write applied afterwards still wins.
     */
    static List<String> seedFirstRunGraphics(List<String> lines, boolean creating,
            String firstRunPreset) {
        if (!creating || lines == null) {
            return lines;
        }
        return OptionsIni.updateGraphics(lines, GraphicsQuality.presetChoice(firstRunPreset));
    }

    /** One rewrite of the file, applied to its lines. */
    private interface Rewriter {
        List<String> apply(List<String> lines);
    }

    private static boolean rewrite(Context context, String logTag, Rewriter rewriter) {
        final File options = file(context);
        if (options == null) {
            Log.w(TAG, logTag + ": no user-data directory");
            return false;
        }
        final boolean creating = !options.isFile();
        final String template = creating ? template(context) : null;
        if (creating && template == null) {
            Log.w(TAG, logTag + ": no " + options + " and no " + TEMPLATE_ASSET);
            return false;
        }
        List<String> current = creating ? OptionsIni.linesOf(template) : readLines(options);
        if (current == null) {
            return false;
        }
        // The file's first write names the recommended level before the requested change, so a
        // render size or screen fit change does not freeze the template's High before the player
        // has ever picked a level.  A graphics write below still overrides it.
        current = seedFirstRunGraphics(current, creating, DeviceHardware.recommendedPreset(context));
        final List<String> updated = rewriter.apply(current);
        if (updated.equals(current) && options.isFile()) {
            return true;
        }
        return writeLines(options, updated);
    }

    private static boolean rewrite(File options, String template, String logTag, Rewriter rewriter) {
        if (!options.isFile() && template == null) {
            Log.w(TAG, logTag + ": no " + options + " and no " + TEMPLATE_ASSET);
            return false;
        }
        final List<String> current = options.isFile()
                ? readLines(options)
                : OptionsIni.linesOf(template);
        if (current == null) {
            return false;
        }
        final List<String> updated = rewriter.apply(current);
        if (updated.equals(current) && options.isFile()) {
            return true;
        }
        return writeLines(options, updated);
    }

    private static List<String> readLines(File file) {
        final List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
            return lines;
        } catch (IOException e) {
            Log.w(TAG, "OPTIONS: cannot read " + file, e);
            return null;
        }
    }

    private static String template(Context context) {
        try (InputStream input = context.getAssets().open(TEMPLATE_ASSET)) {
            final StringBuilder text = new StringBuilder();
            final char[] buffer = new char[4096];
            try (InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                int read;
                while ((read = reader.read(buffer)) > 0) {
                    text.append(buffer, 0, read);
                }
            }
            return text.toString();
        } catch (IOException e) {
            Log.w(TAG, "OPTIONS: cannot read " + TEMPLATE_ASSET, e);
            return null;
        }
    }

    private static boolean writeLines(File file, List<String> lines) {
        final File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            Log.w(TAG, "OPTIONS: cannot create " + parent);
            return false;
        }
        final File temporary = new File(file.getPath() + ".tmp");
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(temporary), StandardCharsets.UTF_8)) {
            for (String line : lines) {
                writer.write(line);
                writer.write('\n');
            }
        } catch (IOException e) {
            temporary.delete();
            Log.w(TAG, "OPTIONS: cannot write " + temporary, e);
            return false;
        }
        try {
            java.nio.file.Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | UnsupportedOperationException atomicFailed) {
            try {
                java.nio.file.Files.move(
                        temporary.toPath(),
                        file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (IOException e) {
                temporary.delete();
                Log.w(TAG, "OPTIONS: cannot replace " + file, e);
                return false;
            }
        }
    }
}
