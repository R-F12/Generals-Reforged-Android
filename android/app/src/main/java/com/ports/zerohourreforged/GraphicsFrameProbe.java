/*
 * GraphicsFrameProbe for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.util.Log;

/**
 * The launcher's own renderer test: what the GPU is, and how fast a frame comes back.
 *
 * <p>The full APK tests a renderer by starting the engine's probe, because the engine is the thing
 * whose frame rate matters. A lightweight test APK has no engine, so the same page - and the same
 * question - would have no answer; this runs the two probes that need nothing but a driver:
 * {@link GlesFrameProbe} through EGL, and {@link NativeVulkanProbe#frameTest(int)} through
 * {@code libgpuinfo.so}. Both draw offscreen, off the UI thread, and answer in the shape
 * {@link GraphicsFrameReport} defines, so the page shows GPU name, frame time and frames per second
 * either way and cannot tell which probe answered.
 *
 * <p>Offscreen is deliberate. Creating a window would need an Activity, a surface and the window
 * system's own timing, and the number would then be a compositor measurement instead of the
 * driver's. Nothing here presents, so nothing here can disturb the launcher or the game.
 */
final class GraphicsFrameProbe {

    private static final String TAG = "ZH.FrameProbe";

    /** Frames per test: long enough to average out the first-frame cost, short enough to wait for. */
    static final int FRAMES = GlesFrameProbe.DEFAULT_FRAMES;

    private GraphicsFrameProbe() {
    }

    /**
     * Whether {@code backend} can be tested at all in this APK: OpenGL ES is part of the platform,
     * Vulkan needs the probe library.
     */
    static boolean available(String backend) {
        if (GraphicsBackendValue.isGles(backend)) {
            return true;
        }
        return NativeVulkanProbe.canRunFrameTest();
    }

    /**
     * Runs one backend's frame test on the calling thread. Never throws: a backend that cannot run
     * answers with a report that says so.
     */
    static String run(String backend, int frames) {
        final String tested = GraphicsBackendValue.normalise(backend);
        Log.i(TAG, "frame probe: " + tested + ", " + frames + " frames");
        try {
            if (GraphicsBackendValue.GLES.equals(tested)) {
                return GlesFrameProbe.run(frames);
            }
            return NativeVulkanProbe.frameTest(frames);
        } catch (Throwable t) {
            Log.w(TAG, "frame probe: " + tested + " threw", t);
            final String message = t.getMessage();
            return GraphicsFrameReport.failed(tested, "run the probe",
                    message == null || message.trim().isEmpty()
                            ? t.getClass().getSimpleName()
                            : t.getClass().getSimpleName() + ": " + message);
        }
    }
}
