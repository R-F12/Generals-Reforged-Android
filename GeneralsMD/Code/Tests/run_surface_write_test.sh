#!/usr/bin/env bash
# Host tests for the bytes a D3D9 colour takes in a locked surface row, and for the radar's 24-bit
# terrain reaching the GLES uploader as the colour it was written.
#
# W3DRadar's terrain is the only D3DFMT_R8G8B8 surface the engine makes, and the writer of a locked
# surface had cases for one, two and four bytes a texel only: on a phone the terrain stayed cleared and
# the radar drew black.  The rule lives in Platform/SurfaceWrite.h so every width is read here instead
# of looked at on a device, SurfaceClass::Draw_Pixel is compiled from WW3D2 and called for real, and
# the expansion is pinned against the same colour.  No GL, no SDL, no Android.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
RENDER="$ROOT/GeneralsMD/Code/GameEngineDevice/Source/PosixDevice/Render"
INCLUDE="$ROOT/GeneralsMD/Code/Libraries/Include"
WW="$ROOT/GeneralsMD/Code/Libraries/Source/WWVegas"
SURFACECLASS="$WW/WW3D2/surfaceclass.cpp"

OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT

CXX=${CXX:-c++}
RENDER_INCLUDES=(-I"$RENDER" -I"$INCLUDE")
WW_INCLUDES=(-I"$INCLUDE" -I"$INCLUDE/Platform/PosixD3D9" -I"$WW/WW3D2" -I"$WW/WWLib" -I"$WW/WWMath"
    -I"$WW/WWDebug" -I"$WW/WWSaveLoad" -I"$WW/Wwutil" -I"$WW/wwshade" -I"$WW/WWAudio")
# WW3D2 is written for a device and warns under a host compiler, so its two objects are built quiet and
# without -Werror; the renderer half is not.  Function sections plus the dead-strip flag are what let
# Draw_Pixel link without the rest of its translation unit's dependencies.
if [ "$(uname -s)" = "Darwin" ]; then
    DEAD_STRIP=(-Wl,-dead_strip)
else
    DEAD_STRIP=(-Wl,--gc-sections)
fi

"$CXX" -std=c++17 -O0 -w -ffunction-sections -fdata-sections "${WW_INCLUDES[@]}" \
    -c "$SURFACECLASS" -o "$OUT/surfaceclass.o" || {
    echo "FAIL surfaceclass.cpp does not compile for the host" >&2
    exit 2
}
"$CXX" -std=c++17 -O0 -w -ffunction-sections -fdata-sections "${WW_INCLUDES[@]}" \
    -c "$HERE/surface_class_writer_check.cpp" -o "$OUT/surface_class_writer_check.o" || {
    echo "FAIL the surface writer's check does not compile for the host" >&2
    exit 2
}

"$CXX" -std=c++17 -O1 -Wall -Wextra -Werror "${RENDER_INCLUDES[@]}" \
    -ffunction-sections -fdata-sections \
    -DZH_SURFACECLASS_SOURCE="\"$SURFACECLASS\"" \
    -DZH_GLES_TEXTURE_SOURCE="\"$RENDER/GlesTexture.cpp\"" \
    -c "$HERE/surface_write_test.cpp" -o "$OUT/surface_write_test.o" || exit 2
for source in GlesTexture PosixImage PosixPixelCodec; do
    "$CXX" -std=c++17 -O1 -Wall -Wextra -Werror "${RENDER_INCLUDES[@]}" \
        -c "$RENDER/$source.cpp" -o "$OUT/$source.o" || exit 2
done

"$CXX" -ffunction-sections -fdata-sections "$OUT"/*.o "${DEAD_STRIP[@]}" \
    -o "$OUT/surface_write_test" || exit 2
"$OUT/surface_write_test" || exit 2
