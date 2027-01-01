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
# Host tests for the detail scale, and for the wiring that makes it the only thing that moves the detail.
#
# What is checked, none of which needs a display or a device:
#
#   1. the ladder itself - Common/DetailScale.cpp, on a machine whose picture time answers the detail it is
#      drawn with: the step that meets the rate is found and held, the detail comes back when the machine
#      recovers, and one hitch changes nothing;
#   2. that a load inside the band never moves anything - the anti-wobble rule the whole thing exists for;
#   3. that a step which bought nothing is given back and never taken again in the match, which is what
#      keeps the governor out of the logic's way;
#   4. that a step up which has to be undone doubles the wait before the next one;
#   5. that a picture with no rate to hold (-noFPSLimit on a display that will not say what it runs at)
#      leaves the player's own detail alone;
#   6. that the area scale walks to its step rather than jumping, so a change is not a pop.
#   7. that the crowd is what the picture is about to carry: it is learned as the machine's capacity at the
#      step it is drawn with, it is answered before the first missed slot, it never takes detail away on its
#      own, and it is what the detail comes back to when the battle thins out.
#
# Then the wiring, which a source check can see: the display feeds the governor the pacer's own three
# numbers and caps the dynamic (particle) levels with the step; the scene reads the step when it chooses a
# model's level; the display reset starts a new match; and nothing in the logic or the client reads it -
# the detail a model draws is a draw-time choice, and a match's checksum must not depend on it.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
ENGINE="$ROOT/GeneralsMD/Code/GameEngine/Source/Common"
GAMECLIENT="$ROOT/GeneralsMD/Code/GameEngine/Source/GameClient"
GAMELOGIC="$ROOT/GeneralsMD/Code/GameEngine/Source/GameLogic"
W3DCLIENT="$ROOT/GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient"

CXX=${CXX:-c++}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT

fail=0
want() {  # want <file> <fixed string> <what it proves>
        if grep -qF -- "$2" "$1"; then
                return 0
        fi
        echo "FAIL: $3" >&2
        echo "      $1 does not contain: $2" >&2
        fail=1
}
reject() {  # reject <file> <fixed string> <why it must not be there>
        if ! grep -qF -- "$2" "$1"; then
                return 0
        fi
        echo "FAIL: $3" >&2
        echo "      $1 still contains: $2" >&2
        fail=1
}

echo "== the ladder, on a machine that answers the detail it is drawn with =="
"$CXX" -std=c++17 -O1 -Wall -Wextra -Werror \
        -I"$ROOT/GeneralsMD/Code/Tests" -I"$ROOT/GeneralsMD/Code/GameEngine/Include" \
        "$HERE/test_detail_scale.cpp" "$HERE/test_main.cpp" \
        "$ROOT/GeneralsMD/Code/GameEngine/Source/Common/DetailScale.cpp" \
        -o "$OUT/test_detail_scale" || exit 2
"$OUT/test_detail_scale" || exit 2

echo "== the entry points the engine calls are the ones the header declares =="
# The class lives in zh_detail; the five entry points sit next to FramePacer_Engine at global scope.  A call
# site that writes zh_detail::DetailScale_Engine compiles in nobody's editor and fails in the real build -
# which is what CI run 53103618573 found in W3DScene.cpp - so the spellings the engine uses are compiled here.
cat > "$OUT/probe.cpp" <<'PROBE'
#include "Common/DetailScale.h"
int main( void )
{
        (void)DetailScale_Engine().model_area_scale();
        (void)DetailScale_Engine().particle_steps();
        DetailScale_NoteCrowd( 12 );
        DetailScale_NotePicture( 1.0, 1.0, 16.0 );
        DetailScale_Reset( "probe" );
        DetailScale_SetLog( NULL );
        return DetailScale_Enabled() ? 0 : 0;
}
PROBE
"$CXX" -std=c++17 -fsyntax-only -Wall -Wextra -Werror \
        -I"$ROOT/GeneralsMD/Code/GameEngine/Include" "$OUT/probe.cpp" || exit 2
for f in "$W3DCLIENT/W3DDisplay.cpp" "$W3DCLIENT/W3DScene.cpp" "$ENGINE/GameEngine.cpp"; do
        reject "$f" 'zh_detail::DetailScale_' \
                "the entry points are declared at global scope, next to FramePacer_Engine"
done

echo "== the display feeds it the pacer's own three numbers =="
want "$W3DCLIENT/W3DDisplay.cpp" 'DetailScale_NotePicture( pacer.last_pass_ms(), pacer.last_interval_ms(), pacer.budget_ms() );' \
        "the pass, the interval and the budget come from the one pacer, not from a second clock"
want "$W3DCLIENT/W3DDisplay.cpp" 'const zh_frame_pace::FramePacer &pacer = FramePacer_Engine();' \
        "and the pacer read is the engine's one instance"
want "$W3DCLIENT/W3DDisplay.cpp" 'TheGameLogic->isInGame() && !TheGameLogic->isInShellGame() && !TheGameLogic->isLoadingMap()' \
        "a shell map and a map load are not pictures whose rate is being watched"
want "$W3DCLIENT/W3DDisplay.cpp" 'DetailScale_Reset( "the display was reset" );' \
        "a match that starts over starts at the player's own detail"

echo "== the crowd reaches the ladder before the picture does =="
want "$W3DCLIENT/W3DDisplay.cpp" 'DetailScale_NoteCrowd( m_3DScene != NULL ? m_3DScene->visibleObjectCount() : -1 );' \
        "the objects the last visibility check left on screen are the crowd, and no scene is 'unknown'"
crowd=$(grep -n 'DetailScale_NoteCrowd' "$W3DCLIENT/W3DDisplay.cpp" | head -1 | cut -d: -f1)
picture=$(grep -n 'DetailScale_NotePicture( pacer.last_pass_ms()' "$W3DCLIENT/W3DDisplay.cpp" | head -1 | cut -d: -f1)
if [ -n "$crowd" ] && [ -n "$picture" ] && [ "$crowd" -lt "$picture" ]; then
        :
else
        echo "FAIL: the crowd is what the picture is about to carry, so it is noted before the picture" >&2
        fail=1
fi
want "$W3DCLIENT/W3DScene.cpp" 'Int RTS3DScene::visibleObjectCount(void) const' \
        "the crowd is the scene's own count, not a second walk of the object list"
want "$W3DCLIENT/W3DScene.cpp" 'if (m_visibleObjects[i] != NULL)' \
        "an object removed mid-draw leaves a null behind, and a null is not a crowd"
want "$ENGINE/DetailScale.cpp" 'if ( crowded_at( m_step - 1 ) )' \
        "the way up asks the finer step's capacity, which is the crowd the machine would carry one step finer"
want "$ENGINE/DetailScale.cpp" 'step_down( m_over_ms < kOverDwellMs );' \
        "a step the crowd asked for is known to be a prediction, so it is not put on trial"

echo "== the step caps the particle levels, and only ever lowers them =="
want "$W3DCLIENT/W3DDisplay.cpp" 'const Int forbidden = DetailScale_Engine().particle_steps();' \
        "the step reaches the dynamic LOD"
want "$W3DCLIENT/W3DDisplay.cpp" 'const Int allowed = (Int)DYNAMIC_GAME_LOD_VERY_HIGH - forbidden;' \
        "it counts down from the finest level, so it can only take detail away"
want "$W3DCLIENT/W3DDisplay.cpp" 'TheGameLODManager->findDynamicLODLevel(m_averageFPS)' \
        "the frame rate's own rule still sets the level the step caps"

echo "== the scene reads the step when it chooses a model's level =="
want "$W3DCLIENT/W3DScene.cpp" 'DetailScale_Engine().model_area_scale()' \
        "a model's share of the screen carries the step"
want "$W3DCLIENT/W3DScene.cpp" 'if (TheGlobalData->m_fullDetailAtDistance) {' \
        "the Full Detail at Distance option is still answered first"
opt=$(grep -n 'm_fullDetailAtDistance' "$W3DCLIENT/W3DScene.cpp" | head -1 | cut -d: -f1)
area=$(grep -n 'model_area_scale' "$W3DCLIENT/W3DScene.cpp" | head -1 | cut -d: -f1)
if [ -n "$opt" ] && [ -n "$area" ] && [ "$opt" -lt "$area" ]; then
        :
else
        echo "FAIL: the option that holds the full level at every distance must be read before the step" >&2
        fail=1
fi

echo "== the governor judges what the pacer measured =="
want "$ENGINE/FramePacer.cpp" 'm_last_interval_ns = now - m_last_present_ns;' \
        "the picture the player saw is recorded even with the cap off"
want "$ENGINE/FramePacer.cpp" 'm_last_pass_ns = cpu_ns;' \
        "and the pass is recorded before the clamp that smooths it for the grid"
want "$ENGINE/FramePacer.cpp" 'return ns > 0 ? (double)ns / 1.0e6 : 0.0;' \
        "the budget is the grid, or the display's own period, or nothing"
want "$ENGINE/GameEngine.cpp" 'DetailScale_SetLog( logDetailScaleLine );' \
        "a change of step reaches the log"

echo "== nothing the simulation reads comes from here =="
if grep -rIl "DetailScale" "$GAMELOGIC" "$GAMECLIENT" > "$OUT/logic_readers" 2>/dev/null && [ -s "$OUT/logic_readers" ]; then
        echo "FAIL: the detail scale is read from the logic or the client, where it can change a match:" >&2
        cat "$OUT/logic_readers" >&2
        fail=1
fi
want "$W3DCLIENT/W3DScene.cpp" 'const Int lowest = wholeLODFloor(hlod, count);' \
        "no step may draw a level coarser than the one that keeps the model whole"
want "$W3DCLIENT/W3DScene.cpp" 'const Int lod = hlod->Get_LOD_With_Required_Bone(preferred);' \
        "and an active attachment can still require a finer level"

if [ "$fail" -ne 0 ]; then
        echo "detail scale: FAILED" >&2
        exit 1
fi
echo "detail scale: ok"
