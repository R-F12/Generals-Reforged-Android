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

import android.app.ActivityManager;
import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/**
 * The device facts the graphics recommendation is made from: the processor's core count and top
 * clock, and the total memory.
 *
 * <p>Only what the platform exposes without a driver is read here. The core count and the memory are
 * public API; the top clock is the fastest core's {@code cpuinfo_max_freq}, which most devices publish
 * under {@code /sys/devices/system/cpu}. A value the platform refuses is reported as
 * {@code 0}/negative so {@link GraphicsQuality#recommend} falls back to its middle tier instead of
 * guessing high.
 *
 * <p>{@link GraphicsQuality#recommend} holds the thresholds and is tested on the host; this class only
 * gathers the numbers, so it stays deliberately small.
 */
public final class DeviceHardware {

    private static final String TAG = "ZH.DeviceHardware";
    private static final String CPU_ROOT = "/sys/devices/system/cpu";

    private DeviceHardware() {
    }

    /** The detail preset to recommend for this device, from its processor and memory. */
    public static String recommendedPreset(Context context) {
        return GraphicsQuality.recommend(cpuCores(), maxCpuKHz(), totalRamBytes(context));
    }

    /** {@code Runtime.availableProcessors()}, the count the platform schedules on. */
    static int cpuCores() {
        return Runtime.getRuntime().availableProcessors();
    }

    /** The fastest core's maximum frequency in kHz, or -1 when the device does not publish one. */
    static long maxCpuKHz() {
        long max = -1;
        try {
            File[] cpus = new File(CPU_ROOT).listFiles();
            if (cpus == null) {
                return -1;
            }
            for (File cpu : cpus) {
                if (!cpu.getName().matches("cpu[0-9]+")) {
                    continue;
                }
                final long khz = readLong(new File(cpu, "cpufreq/cpuinfo_max_freq"));
                if (khz > max) {
                    max = khz;
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "could not read the CPU clock", e);
        }
        return max;
    }

    /** The device's total physical memory, or -1 when the platform refuses the query. */
    static long totalRamBytes(Context context) {
        if (context == null) {
            return -1;
        }
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) {
                return -1;
            }
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            manager.getMemoryInfo(info);
            return info.totalMem;
        } catch (RuntimeException e) {
            Log.w(TAG, "the platform refused a memory query", e);
            return -1;
        }
    }

    private static long readLong(File file) {
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            final String line = reader.readLine();
            return line == null ? -1 : Long.parseLong(line.trim());
        } catch (Exception e) {
            return -1;
        }
    }
}
