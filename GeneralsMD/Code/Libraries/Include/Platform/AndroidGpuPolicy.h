/*
**	Copyright 2026 İlyas Akın
**	Additional terms under GNU GPL section 7 apply: see LICENSE.md.
**
**	This program is free software: you can redistribute it and/or modify
**	it under the terms of the GNU General Public License as published by
**	the Free Software Foundation, either version 3 of the License, or
**	(at your option) any later version.
**
**	This program is distributed in the hope that it will be useful,
**	but WITHOUT ANY WARRANTY; without even the implied warranty of
**	MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**	GNU General Public License for more details.
**
**	You should have received a copy of the GNU General Public License
**	along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL section 7 apply: see LICENSE.md.

#ifndef ANDROIDGPUPOLICY_H
#define ANDROIDGPUPOLICY_H

#include <cstddef>

/*
** The driver faults this fork works around on Android, and the one place that decides whether a
** workaround is in force.
**
** A Mali driver's CSF firmware faults - Vulkan reports GROUP_ERROR_FATAL or DATA_INVALID_FAULT, the
** screen flickers and the frame stalls for tens of milliseconds - on three things the Reforged
** picture asks for:
**
**   - sampling the sun's D32_FLOAT shadow depth target, which the shadow receiver reads back;
**   - sampling a snapshot of the scene's depth, which the ambient occlusion, the atmosphere, the
**     water foam and the hazard cloud's soft particles read;
**   - linear filtering of a 32-bit float texture, which the water's FFT, the sun's smoke and the
**     ground the GPU particles read.
**
** None of the three is a platform question: an Adreno or a PowerVR phone runs all three, so this is
** a device policy, and the device is the driver's name (SDL_GetGPUDeviceProperties, SDL 3.4).  A
** driver that cannot be named is treated as Mali - a picture missing a feature is recoverable where
** a faulted queue is not.  An override takes the feature back for a device where nothing faults:
** ZH_SUN_SHADOW_DEPTH=1, ZH_SCENE_DEPTH=1, ZH_FLOAT_FILTER=1.
**
** The functions below are pure: a name and an override string in, an answer out.  That is what lets
** a host test pin every answer without SDL, a device or a driver (Tests/run_android_gpu_policy_test.sh).
*/

enum AndroidGpuWorkaround
{
        ANDROID_GPU_SUN_SHADOW_DEPTH = 0,       ///< sampling the sun's shadow depth target
        ANDROID_GPU_SCENE_DEPTH,                ///< sampling a snapshot of the scene's depth
        ANDROID_GPU_FLOAT_FILTER,               ///< linear filtering of a 32-bit float texture
        ANDROID_GPU_WORKAROUND_COUNT
};

/// Whether this build is the Android app: the workarounds never apply to a desktop build.
inline bool Android_Gpu_Build_Is_Android(void)
{
#if defined(__ANDROID__)
        return true;
#else
        return false;
#endif
}

/// Whether the driver's own device name reads as a Mali one.  SDL's manual warns that the string is
/// inconsistent between drivers; the match is a lowercase substring, which is the whole claim made.
inline bool Android_Gpu_Name_Is_Mali(const char *deviceName)
{
        static const char KEY[] = "mali";
        if (deviceName == NULL) {
                return false;
        }
        for (const char *at = deviceName; *at != '\0'; ++at) {
                unsigned index = 0;
                while (KEY[index] != '\0' && at[index] != '\0'
                        && (at[index] | 0x20) == KEY[index]) {
                        ++index;
                }
                if (KEY[index] == '\0') {
                        return true;
                }
        }
        return false;
}

/// The variable that takes a workaround's feature back on a device where the fault does not happen.
inline const char *Android_Gpu_Override_Name(AndroidGpuWorkaround which)
{
        switch (which) {
        case ANDROID_GPU_SUN_SHADOW_DEPTH: return "ZH_SUN_SHADOW_DEPTH";
        case ANDROID_GPU_SCENE_DEPTH: return "ZH_SCENE_DEPTH";
        case ANDROID_GPU_FLOAT_FILTER: return "ZH_FLOAT_FILTER";
        default: return "";
        }
}

/// Whether the workaround is in force: the Android app, on a Mali driver, and no "1" in the
/// override that names the feature it takes back.
inline bool Android_Gpu_Workaround_In_Force(bool androidBuild, bool maliDriver,
        const char *overrideValue)
{
        if (!androidBuild || !maliDriver) {
                return false;
        }
        return !(overrideValue != NULL && overrideValue[0] == '1');
}

#endif // ANDROIDGPUPOLICY_H
