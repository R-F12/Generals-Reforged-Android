#!/usr/bin/env bash
#	Copyright 2026 İlyas Akın
#	Additional terms under GNU GPL section 7 apply: see LICENSE.md.
#
#	This program is free software: you can redistribute it and/or modify
#	it under the terms of the GNU General Public License as published by
#	the Free Software Foundation, either version 3 of the License, or
#	(at your option) any later version.
#
#	This program is distributed in the hope that it will be useful,
#	but WITHOUT ANY WARRANTY; without even the implied warranty of
#	MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
#	GNU General Public License for more details.
#
#	You should have received a copy of the GNU General Public License
#	along with this program.  If not, see <http://www.gnu.org/licenses/>.
# Regression checks for the Android GPU policy: the driver-name rule, every override, and that the
# renderer asks it where the three Mali faults are (the sun's shadow depth, the scene depth snapshot
# and a linear filter over a 32-bit float texture), plus the terrain relight's last row.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
SRC="$ROOT/GeneralsMD/Code"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

g++ -std=c++17 -Wall -Wextra -Werror \
        -I"$SRC/Libraries/Include" \
        "$HERE/test_android_gpu_policy.cpp" -o "$TMP/test_android_gpu_policy" || exit 2
"$TMP/test_android_gpu_policy" || exit 2

python3 - "$SRC" <<'PY' || exit 2
import os
import sys

src = sys.argv[1]

def read(*parts):
    with open(os.path.join(src, *parts), encoding="utf-8") as handle:
        return handle.read()

def require(text, needle, what):
    if needle not in text:
        print("FAIL %s: missing %s" % (what, needle))
        sys.exit(2)

def forbid(text, needle, what):
    if needle in text:
        print("FAIL %s: still contains %s" % (what, needle))
        sys.exit(2)

render = ("GameEngineDevice", "Source", "PosixDevice", "Render")

frame = read(*render, "SdlGpuFrame.cpp")
require(frame, "SDL_GetGPUDeviceProperties", "the frame asks the driver for its device name")
require(frame, "Android_Gpu_Name_Is_Mali", "the device name decides the Mali workarounds")
require(frame, "bool SdlGpuFrame::Android_Workaround_In_Force",
        "the frame answers the policy for its own device")
require(frame, "frame->DepthSampleable = depth.Sampleable && sceneDepthWanted;",
        "the scene depth snapshot is refused on a driver that faults on one")
require(frame, "\t}, sceneDepthWanted);",
        "the depth format is chosen with the policy's answer, not for a sampler it will not bind")
require(frame, "!frame->Android_Workaround_In_Force(Android_Gpu_Override_Name(ANDROID_GPU_SCENE_DEPTH));",
        "the policy is asked before the attachment is chosen")
require(frame, "if (!DepthSampleable) return false;",
        "the depth resolve is not built on a device whose depth cannot be sampled")
require(frame, "ANDROID_GPU_FLOAT_FILTER", "a float texture is filtered by the policy")
require(frame, "nearestOnly", "the clean water's RGBA32F sampler follows the policy")

sun = read(*render, "SdlGpuFrameSunShadow.cpp")
require(sun, "ANDROID_GPU_SUN_SHADOW_DEPTH", "the sun's shadow depth target asks the policy")
require(sun, "a Mali driver faults on the sampled sun depth target",
        "the refusal names the fault it answers")
require(sun, "if (!DepthSampleable) return false;",
        "a depth read is refused where the depth cannot be sampled")

depth_format = read(*render, "SdlGpuDepthFormat.h")
require(depth_format, "bool scene_depth_wanted = true",
        "the depth format selection takes the policy's answer")
require(depth_format, "scene_depth = scene_depth_wanted",
        "a refused sampler is never asked for, so a plain attachment is preferred")

smoke = read(*render, "SdlGpuFrameSmoke.cpp")
require(smoke, "ANDROID_GPU_FLOAT_FILTER", "the sun's smoke map filters by the policy")

particles = read(*render, "SdlGpuParticles.cpp")
require(particles, "ANDROID_GPU_FLOAT_FILTER", "the GPU particles' ground filters by the policy")

# The terrain's spread relight: updateBlock's row end is exclusive, the slice's count is inclusive.
terrain = read("GameEngineDevice", "Source", "W3DDevice", "GameClient", "HeightMap.cpp")
require(terrain, "updateBlock(0, y0, m_x-1, min(y1 + 1, m_y - 1), m_map, pLightsIterator);",
        "the spread relight fills the last row it counts")
forbid(terrain, "updateBlock(0, y0, m_x-1, y1, m_map, pLightsIterator);",
        "the spread relight no longer drops the row before y1")

print("OK Android GPU policy source guards passed")
PY
