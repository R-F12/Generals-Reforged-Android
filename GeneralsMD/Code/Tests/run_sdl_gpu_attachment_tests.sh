#!/usr/bin/env bash
#       Copyright 2026 İlyas Akın
#       Additional terms under GNU GPL section 7 apply: see LICENSE.md.
#
#       This program is free software: you can redistribute it and/or modify
#       it under the terms of the GNU General Public License as published by
#       the Free Software Foundation, either version 3 of the License, or
#       (at your option) any later version.
#
#       This program is distributed in the hope that it will be useful,
#       but WITHOUT ANY WARRANTY; without even the implied warranty of
#       MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
#       GNU General Public License for more details.
#
#       You should have received a copy of the GNU General Public License
#       along with this program.  If not, see <http://www.gnu.org/licenses/>.
# The two decisions a phone cannot recompile its way out of: which depth attachment it makes, and
# whether a program it read back is the one it wrote.  Both are header-only, so the host compiler
# runs the real code here - no device, no GLSL compiler, no configure step.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
SRC="$ROOT/GeneralsMD/Code"
RENDER="$SRC/GameEngineDevice/Source/PosixDevice/Render"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

fail=0

# The depth attachment asks SDL what the device supports, so its header has to be vendored.  A source
# checkout does not carry it, so an unvendored tree skips this half instead of failing it.
SDL3_INCLUDE=${SDL3_INCLUDE:-$SRC/Libraries/Source/SDL3/include}
if [ -f "$SDL3_INCLUDE/SDL3/SDL_gpu.h" ]; then
        g++ -std=c++17 -Wall -Wextra -Werror \
                -I"$SRC/Libraries/Include" -I"$RENDER" -I"$SDL3_INCLUDE" \
                "$HERE/test_sdl_gpu_depth_format.cpp" -o "$TMP/depth_format" || exit 2
        "$TMP/depth_format" || fail=1
else
        echo "skip the depth attachment: SDL3 is not vendored at $SDL3_INCLUDE"
fi

g++ -std=c++17 -Wall -Wextra -Werror \
        -I"$SRC/Libraries/Include" -I"$RENDER" \
        "$HERE/test_sdl_pipeline_cache_file.cpp" -o "$TMP/pipeline_cache_file" || exit 2
"$TMP/pipeline_cache_file" || fail=1

g++ -std=c++17 -Wall -Wextra -Werror \
        -I"$SRC/Libraries/Include" -I"$SRC/Libraries/Source/WWVegas/WW3D2" \
        "$HERE/test_sdl3_shader_cache.cpp" -o "$TMP/shader_cache" || exit 2
"$TMP/shader_cache"
status=$?
# 77 is the cache saying this platform has no POSIX file to cache in, which is not a failure.
[ "$status" -eq 0 ] || [ "$status" -eq 77 ] || fail=1

[ "$fail" -eq 0 ] || exit 2
echo "OK the depth attachment, the warm-up's files and the program cache hold"
