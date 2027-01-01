/*
 * SystemSummary for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

/**
 * The two facts a shared log is judged by: which build wrote it, and which render path it took.
 *
 * <p>A log alone does not say what produced it.  A Vulkan start-up failure and a GLES start-up
 * failure are followed in different code, and the same engine source behaves differently in two
 * builds of the same version, so a report without the build number and the render path costs a
 * round trip before it can be read at all.  This summary travels first inside the archive the log
 * viewer shares, and the viewer shows the same text above the logs.
 *
 * <p>The values are {@code key=value} lines, the shape the engine's own reports and the graphics
 * test use.  Pure Java (no {@code android.*}) so the format is host-tested without a device.
 */
public final class SystemSummary {

    /** The name the summary takes inside the archive. */
    public static final String FILE_NAME = "system-info.txt";

    private static final String UNKNOWN = "unknown";

    private SystemSummary() {
    }

    /**
     * The summary for one installation.
     *
     * @param versionName the APK's version name, as the player sees it.
     * @param buildNumber the APK's version code: what a release is identified by.
     * @param commit the engine source commit the APK was built from.
     * @param stamp the build's commit plus signer fingerprint, as the integrity check recorded it.
     * @param bundledBackends every renderer this APK contains, comma separated.
     * @param defaultBackend the renderer a fresh installation would start with.
     * @param renderPath the renderer the next launch uses: the render path these logs describe.
     * @param requestedBackend the preference the installation holds, which may name a renderer
     *   this APK does not contain.
     */
    public static String text(
            String versionName,
            int buildNumber,
            String commit,
            String stamp,
            String bundledBackends,
            String defaultBackend,
            String renderPath,
            String requestedBackend) {
        StringBuilder text = new StringBuilder();
        text.append("=== Zero Hour Reforged system information ===\n");
        text.append("version_name=").append(value(versionName)).append('\n');
        text.append("build_number=").append(buildNumber > 0 ? Integer.toString(buildNumber) : UNKNOWN)
                .append('\n');
        text.append("build_commit=").append(value(commit)).append('\n');
        text.append("build_stamp=").append(value(stamp)).append('\n');
        text.append("apk_graphics_backends=").append(value(bundledBackends)).append('\n');
        text.append("default_graphics_backend=").append(value(defaultBackend)).append('\n');
        text.append("render_path=").append(value(renderPath)).append('\n');
        text.append("render_path_requested=").append(value(requestedBackend)).append('\n');
        return text.toString();
    }

    /** A blank value is a missing value: the line stays, so a reader sees it was not recorded. */
    private static String value(String value) {
        return value == null || value.trim().isEmpty() ? UNKNOWN : value.trim();
    }
}
