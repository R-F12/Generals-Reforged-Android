/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2025 Electronic Arts Inc.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package com.ports.zerohourreforged;

import android.util.Log;

import java.util.Collections;
import java.util.List;

/**
 * The Vulkan half of GPU identification: one call into {@code libgpuinfo.so}, which creates a Vulkan
 * instance, enumerates the physical devices and destroys the instance again.
 *
 * <p>Kept as a thin wrapper so everything above it - parsing, classification, presentation - is
 * plain Java that runs in a host test.  The library is loaded lazily and once.
 *
 * <p>Nothing here is allowed to reach the player as an exception, and nothing here is allowed to
 * become an ambiguous answer either.  Each way the question can fail has its own
 * {@link VulkanProbeOutcome}: {@link VulkanProbeOutcome.Status#LIBRARY_UNAVAILABLE} when
 * {@code System.loadLibrary} throws (with its message kept, so a build that shipped without the
 * library is not mistaken for a device without Vulkan),
 * {@link VulkanProbeOutcome.Status#INSTANCE_CREATE_FAILED} and
 * {@link VulkanProbeOutcome.Status#ENUMERATION_FAILED} with the {@code VkResult} the loader
 * returned, and {@link VulkanProbeOutcome.Status#NO_DEVICE} only when the loader answered that it
 * has no physical device at all.
 */
final class NativeVulkanProbe {

    private static final String TAG = "ZH.GpuProbe";
    private static final String LIBRARY = "gpuinfo";

    /** Whether {@code System.loadLibrary} has been attempted, and with what outcome. */
    private static Boolean loaded;
    /** Why loading failed, kept for the diagnostic; null when it succeeded. */
    private static String loadFailure;

    private NativeVulkanProbe() {
    }

    /** The outcome of one enumeration: the devices found, and what the probe itself concluded. */
    static final class Result {
        /** The physical devices, in enumeration order; empty when none was found. */
        final List<VulkanDeviceInfo> devices;
        /** Why the probe ended as it did; never null. */
        final VulkanProbeOutcome outcome;

        Result(List<VulkanDeviceInfo> devices, VulkanProbeOutcome outcome) {
            this.devices = devices;
            this.outcome = outcome;
        }

        /** Whether the loader was asked and answered (with or without devices). */
        boolean probed() {
            return outcome.ran();
        }

        VulkanDeviceInfo best() {
            return VulkanDeviceInfo.best(devices);
        }
    }

    /** Enumerates the physical devices.  Never throws; see the class comment. */
    static Result enumerate() {
        if (!loadLibrary()) {
            return new Result(Collections.<VulkanDeviceInfo>emptyList(),
                    VulkanProbeOutcome.libraryUnavailable(loadFailure));
        }
        try {
            String[] encoded = nativeEnumerate();
            VulkanProbeReport report = VulkanProbeReport.parse(encoded);
            if (report.outcome.couldNotVerify()) {
                Log.w(TAG, "the Vulkan probe could not answer: " + report.outcome.diagnostic());
            } else {
                Log.i(TAG, "Vulkan probe: " + report.outcome.diagnostic()
                        + ", physical devices=" + report.devices.size());
            }
            return new Result(report.devices, report.outcome);
        } catch (Throwable t) {
            // A driver that crashes its own enumeration must not take the launcher with it, and a
            // failed call is "could not ask", never "no Vulkan".
            Log.w(TAG, "the Vulkan probe threw", t);
            return new Result(Collections.<VulkanDeviceInfo>emptyList(),
                    VulkanProbeOutcome.probeError(describe(t)));
        }
    }

    /** Whether the frame test can run at all: the same library, loaded the same way. */
    static boolean canRunFrameTest() {
        return loadLibrary();
    }

    /**
     * Runs the Vulkan frame test: a logical device, one offscreen image, one clear per frame with the
     * fence waited for between them, and the frames timed.
     *
     * <p>It is here, in {@code libgpuinfo.so}, because Android's SDK has no Java Vulkan binding, so a
     * launcher that wants to know how fast this device draws has to ask the loader itself - and a
     * build without the game engine has no other way to ask.  The answer is the text
     * {@link GraphicsFrameReport} defines, the same shape the OpenGL ES probe writes.
     *
     * <p>Never throws: an unloadable library, a driver that refuses a device and a driver that
     * crashes its own call are all reports, and each names its stage.
     */
    static String frameTest(int frames) {
        if (!loadLibrary()) {
            return GraphicsFrameReport.failed(GraphicsBackendValue.VULKAN, "load the library",
                    "lib" + LIBRARY + ".so is not in this APK: " + loadFailure);
        }
        try {
            final String report = nativeFrameTest(frames);
            if (report == null || report.trim().isEmpty()) {
                Log.w(TAG, "the Vulkan frame test returned nothing");
                return GraphicsFrameReport.failed(GraphicsBackendValue.VULKAN, "run the frames",
                        "the frame test returned no report");
            }
            Log.i(TAG, "Vulkan frame test: "
                    + report.substring(0, Math.min(24, report.length())).replace('\n', ' '));
            return report;
        } catch (Throwable t) {
            Log.w(TAG, "the Vulkan frame test threw", t);
            return GraphicsFrameReport.failed(GraphicsBackendValue.VULKAN, "run the frames",
                    describe(t));
        }
    }

    private static synchronized boolean loadLibrary() {
        if (loaded != null) {
            return loaded;
        }
        try {
            System.loadLibrary(LIBRARY);
            loaded = true;
            loadFailure = null;
        } catch (Throwable t) {
            // UnsatisfiedLinkError on a build without the library (Android Studio's own builds, the
            // lightweight test APK) and on a device whose loader cannot resolve it.  The message is
            // logged and kept: it names the library the APK is missing, which is the first thing to
            // check before blaming the device's Vulkan driver.
            Log.e(TAG, "lib" + LIBRARY + ".so could not be loaded: " + t, t);
            loaded = false;
            loadFailure = describe(t);
        }
        return loaded;
    }

    private static String describe(Throwable t) {
        String message = t.getMessage();
        String type = t.getClass().getSimpleName();
        return message == null || message.trim().isEmpty() ? type : type + ": " + message;
    }

    private static native String[] nativeEnumerate();

    /** Runs {@code frames} frames on the device and answers in the {@link GraphicsFrameReport} shape. */
    private static native String nativeFrameTest(int frames);
}
