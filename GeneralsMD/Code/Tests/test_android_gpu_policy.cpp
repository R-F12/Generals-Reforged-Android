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

// The Android GPU policy: which driver name is a Mali one, which workaround is in force, and what
// an override does.  Pure functions, so this runs on the host with no SDL, device or driver.

#include "Platform/AndroidGpuPolicy.h"

#include <cstdio>
#include <cstring>

static int failures = 0;
static int checks = 0;

static void expect(bool ok, const char *what)
{
        ++checks;
        if (!ok) {
                std::fprintf(stderr, "FAIL %s\n", what);
                ++failures;
        }
}

int main()
{
        // The names a phone actually reports, and the ones that must not be read as Mali.
        expect(Android_Gpu_Name_Is_Mali("Mali-G52 MC2"), "a Mali-G52 is a Mali");
        expect(Android_Gpu_Name_Is_Mali("MALI-G78"), "the match ignores case");
        expect(Android_Gpu_Name_Is_Mali("ARM Mali-G610"), "a vendor prefix does not hide it");
        expect(Android_Gpu_Name_Is_Mali("Mali"), "the bare name is a Mali");
        expect(!Android_Gpu_Name_Is_Mali("Adreno (TM) 740"), "an Adreno is not a Mali");
        expect(!Android_Gpu_Name_Is_Mali("PowerVR Rogue GE8320"), "a PowerVR is not a Mali");
        expect(!Android_Gpu_Name_Is_Mali("Apple M2"), "a desktop GPU is not a Mali");
        expect(!Android_Gpu_Name_Is_Mali(""), "an empty name is not a Mali");
        expect(!Android_Gpu_Name_Is_Mali(NULL), "no name at all is not a Mali");
        expect(!Android_Gpu_Name_Is_Mali("ma"), "a prefix of the name is not the name");

        // Each workaround has its own override, and no two share one.
        for (int i = 0; i < (int)ANDROID_GPU_WORKAROUND_COUNT; ++i) {
                const char *name = Android_Gpu_Override_Name((AndroidGpuWorkaround)i);
                expect(name != NULL && name[0] != '\0', "every workaround names its override");
                for (int j = 0; j < i; ++j) {
                        expect(std::strcmp(name, Android_Gpu_Override_Name((AndroidGpuWorkaround)j)) != 0,
                                "no two workarounds share an override");
                }
        }
        expect(std::strcmp(Android_Gpu_Override_Name(ANDROID_GPU_SUN_SHADOW_DEPTH), "ZH_SUN_SHADOW_DEPTH") == 0,
                "the sun's shadow depth keeps its published name");
        expect(std::strcmp(Android_Gpu_Override_Name(ANDROID_GPU_SCENE_DEPTH), "ZH_SCENE_DEPTH") == 0,
                "the scene depth keeps its published name");
        expect(std::strcmp(Android_Gpu_Override_Name(ANDROID_GPU_FLOAT_FILTER), "ZH_FLOAT_FILTER") == 0,
                "the float filter keeps its published name");

        // In force on the phone whose driver faults, and nowhere else.
        expect(Android_Gpu_Workaround_In_Force(true, true, NULL), "a Mali phone with no override works around the fault");
        expect(!Android_Gpu_Workaround_In_Force(true, true, "1"), "ZH_...=1 takes the feature back");
        expect(Android_Gpu_Workaround_In_Force(true, true, "0"), "an explicit 0 leaves the workaround in force");
        expect(Android_Gpu_Workaround_In_Force(true, true, ""), "an empty override leaves the workaround in force");
        expect(!Android_Gpu_Workaround_In_Force(true, false, NULL), "an Adreno phone keeps every feature");
        expect(!Android_Gpu_Workaround_In_Force(false, true, NULL), "a desktop build never applies a phone's workaround");
        expect(!Android_Gpu_Workaround_In_Force(false, false, NULL), "no workaround on a desktop at all");

        // The host build is the desktop case, which is what makes the test above meaningful.
        expect(!Android_Gpu_Build_Is_Android(), "the host build is not the Android app");

        if (failures != 0) {
                std::fprintf(stderr, "FAIL %d of %d Android GPU policy checks failed\n", failures, checks);
                return 1;
        }
        std::printf("OK %d Android GPU policy checks passed\n", checks);
        return 0;
}
