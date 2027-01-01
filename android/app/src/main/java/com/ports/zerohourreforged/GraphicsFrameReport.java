/*
 * GraphicsFrameReport for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.util.Locale;

/**
 * The text a frame test writes, in the protocol the launcher's System page already reads.
 *
 * <p>The engine's probe, the Vulkan frame test in {@code libgpuinfo.so} and the OpenGL ES frame test
 * in {@link GlesFrameProbe} all answer with the same shape: a verdict word on the first line
 * ({@code PASS}, {@code FAIL} or {@code UNSUPPORTED}) and then {@code key: value} lines the page
 * prints verbatim. Keeping the wording in one place is what makes "one renderer test" true: the page
 * cannot tell which of the three produced the answer, and neither can a bug report.
 *
 * <p>Pure Java, no {@code android.*}: the format is a contract, so it is asserted on the host rather
 * than only read on a phone. Nothing here rounds differently per device either - the numbers use
 * {@link Locale#ROOT}, because a comma decimal separator would turn a frame time into two fields.
 */
public final class GraphicsFrameReport {

    private GraphicsFrameReport() {
    }

    /**
     * A test that ran every frame it was asked for.
     *
     * @param backend  the renderer the frames came from: {@link GraphicsBackendValue#VULKAN} or
     *                 {@link GraphicsBackendValue#GLES}
     * @param device   the driver's own name for the device, never a guess
     * @param driver   the API and driver version string the device reported
     * @param width    the width of the frame that was drawn
     * @param height   the height of the frame that was drawn
     * @param frames   how many frames were timed
     * @param totalNanos the time all the frames took together
     * @param worstNanos the slowest single frame
     * @param method   what was actually measured, so the number cannot be read as a game benchmark
     */
    public static String passed(String backend, String device, String driver, int width, int height,
            int frames, long totalNanos, long worstNanos, String method) {
        final long safeTotal = Math.max(totalNanos, 0L);
        final long safeWorst = Math.max(worstNanos, 0L);
        final int safeFrames = Math.max(frames, 1);
        final double averageMillis = (safeTotal / (double) safeFrames) / 1000000.0;
        final double worstMillis = safeWorst / 1000000.0;
        final StringBuilder text = new StringBuilder(256);
        text.append("PASS\n");
        text.append("backend: ").append(backend).append('\n');
        text.append("device: ").append(value(device)).append('\n');
        text.append("driver: ").append(value(driver)).append('\n');
        text.append("size: ").append(width).append('x').append(height).append('\n');
        text.append("frames: ").append(safeFrames).append('\n');
        text.append("frame ms: ").append(millis(averageMillis)).append('\n');
        text.append("worst frame ms: ").append(millis(worstMillis)).append('\n');
        text.append("fps: ").append(rate(averageMillis)).append('\n');
        text.append("method: ").append(value(method)).append('\n');
        return text.toString();
    }

    /** A test that stopped at {@code stage}; {@code error} is the driver's own message. */
    public static String failed(String backend, String stage, String error) {
        final StringBuilder text = new StringBuilder(160);
        text.append("FAIL\n");
        text.append("backend: ").append(backend).append('\n');
        text.append("stage: ").append(value(stage)).append('\n');
        text.append("error: ").append(value(error)).append('\n');
        return text.toString();
    }

    /** A device that cannot run the backend at all, as opposed to failing one attempt. */
    public static String unsupported(String backend, String reason) {
        final StringBuilder text = new StringBuilder(128);
        text.append("UNSUPPORTED\n");
        text.append("backend: ").append(backend).append('\n');
        text.append("reason: ").append(value(reason)).append('\n');
        return text.toString();
    }

    /** A frame time in milliseconds, two decimals: enough to compare runs, short enough to read. */
    static String millis(double value) {
        if (!(value > 0.0) || Double.isInfinite(value) || Double.isNaN(value)) {
            return "n/a";
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** Frames per second implied by a milliseconds-per-frame average. */
    static String rate(double millis) {
        if (!(millis > 0.0) || Double.isInfinite(millis) || Double.isNaN(millis)) {
            return "n/a";
        }
        return String.format(Locale.ROOT, "%.1f", 1000.0 / millis);
    }

    /**
     * One report value, with newlines flattened: the page draws one line per field, so a driver that
     * answers with a line break in its name must not be able to forge another field.
     */
    private static String value(String text) {
        if (text == null || text.trim().isEmpty()) {
            return "unknown";
        }
        return text.replace('\r', ' ').replace('\n', ' ').trim();
    }
}
