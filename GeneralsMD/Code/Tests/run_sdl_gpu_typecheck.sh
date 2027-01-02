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
#
# Type-checks the renderer's SDL3 GPU translation units on the host, where there is no SDK, no NDK and
# no vendored SDL3: sdl3-stub/SDL3/SDL.h stands in for the library's header with its own field names, so
# a wrong type, a wrong member or a name out of scope in our code fails here in a second instead of in
# the APK build half an hour later.  It is a shape check, not the authority: the APK build compiles the
# same files against the real SDL3, and a stub that drifts from it shows up there.
#
# Exit status: 0 clean, 1 a unit did not type-check, 77 without a C++ compiler.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$(cd "$HERE/.." && pwd)"
RENDER="$SRC/GameEngineDevice/Source/PosixDevice/Render"
if ! command -v g++ >/dev/null 2>&1; then
        echo "skip: no g++"
        exit 77
fi
failed=0
for unit in SdlProgramCache.cpp SdlPipelineCache.cpp PosixDevice9.cpp; do
        if g++ -std=c++17 -fsyntax-only \
                -I"$HERE/sdl3-stub" -I"$SRC/Libraries/Include" \
                -I"$SRC/Libraries/Source/WWVegas/WW3D2" -I"$RENDER" \
                "$RENDER/$unit" 2>"$HERE/.typecheck.log"; then
                echo "ok: $unit"
        else
                echo "FAIL: $unit"
                sed -n '1,20p' "$HERE/.typecheck.log"
                failed=1
        fi
done
rm -f "$HERE/.typecheck.log"
if [ "$failed" -ne 0 ]; then
        exit 1
fi
echo "OK the renderer's SDL3 GPU units type-check against the stub"
