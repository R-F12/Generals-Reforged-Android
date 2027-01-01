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
# Host tests for the adaptive detail governor, and for the wiring that makes it the only thing that moves.
#
# What is checked, none of which needs a display or a device:
#
#   1. the ladder itself - Common/AdaptiveDetailGovernor.cpp, on a machine whose picture time answers the
#      detail it is drawn with: the step that meets the rate is found and held, the detail comes back when
#      the machine recovers, and one hitch changes nothing (Tests/test_adaptive_detail_governor.cpp);
#   2. that a load inside the band never moves anything - the anti-wobble rule the whole thing exists for;
#   3. that a step which bought nothing is given back and never taken again in the match, which is what
#      keeps the governor out of the logic's way;
#   4. that a step up which has to be undone doubles the wait before the next one;
#   5. that a picture with no rate to hold (-noFPSLimit on a display that will not say what it runs at)
#      leaves the player's own detail alone;
#   6. that a load screen, a map load, a pause and the shell map are suspended rather than judged, and that
#      a breakpoint or a hitch is not a sample at all;
#   7. that the area scale walks to its step rather than jumping, so a change is not a pop.
#
# Then the wiring, which a source check can see: the display feeds the governor the pacer's own three
# numbers and suspends the pictures nobody is watching; the scene reads the step when it chooses a model's
# level; the display reset starts a new match; the backend is named from the build; the dynamic (particle)
# level is NOT touched, and the reason is written down next to the code; and nothing in the logic or the
# client reads the governor - the detail a model draws is a draw-time choice, and a match's checksum must
# not depend on it.
#
# Finally the tests are mutated: each of seven deliberate defects has to make the suite fail, because a check
# that cannot fail is not evidence.  A text search is never the proof that the ladder is right - the tests
# above are - but a text search is exactly the right tool for "is the pipe still connected".
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
ENGINE="$ROOT/GeneralsMD/Code/GameEngine/Source/Common"
GAMECLIENT="$ROOT/GeneralsMD/Code/GameEngine/Source/GameClient"
GAMELOGIC="$ROOT/GeneralsMD/Code/GameEngine/Source/GameLogic"
GAMENETWORK="$ROOT/GeneralsMD/Code/GameEngine/Source/GameNetwork"
W3DCLIENT="$ROOT/GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient"
SDLDEVICE="$ROOT/GeneralsMD/Code/GameEngineDevice/Source/SdlDevice/Common"
GOVERNOR="$ENGINE/AdaptiveDetailGovernor.cpp"
GOVERNOR_H="$ROOT/GeneralsMD/Code/GameEngine/Include/Common/AdaptiveDetailGovernor.h"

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

build_tests() {  # build_tests <governor source> <binary>
        "$CXX" -std=c++17 -O1 -Wall -Wextra -Werror \
                -I"$ROOT/GeneralsMD/Code/Tests" -I"$ROOT/GeneralsMD/Code/GameEngine/Include" \
                "$HERE/test_adaptive_detail_governor.cpp" "$HERE/test_main.cpp" \
                "$1" -o "$2"
}

echo "== the ladder, on a machine that answers the detail it is drawn with =="
build_tests "$GOVERNOR" "$OUT/test_adaptive_detail_governor" || exit 2
"$OUT/test_adaptive_detail_governor" || exit 2

echo "== the governor is ordinary C++: no engine, no clock, no GPU =="
# The whole point of the split is that the decision - hold the rate, move the detail - is testable without
# a device.  An include of anything below would make that false, so the list is exhaustive on purpose.
while read -r include; do
        case "$include" in
        '#include "Common/AdaptiveDetailGovernor.h"'|'#include <cmath>'|'#include <stdio.h>'|'#include <stdlib.h>'|'#include <string.h>')
                ;;
        *)
                echo "FAIL: the governor includes something it must not: $include" >&2
                fail=1
                ;;
        esac
done < <(grep '^#include' "$GOVERNOR")
reject "$GOVERNOR" 'SDL_' "the governor reads no SDL, and therefore no display or timer"
reject "$GOVERNOR" 'TheGameLogic' "the governor reads no simulation"

echo "== the entry points the engine calls are the ones the header declares =="
# The class lives in zh_adaptive_detail; the entry points sit next to FramePacer_Engine at global scope.  A
# call site that writes zh_adaptive_detail::AdaptiveDetail_Engine compiles in nobody's editor and fails in
# the real build, so the spellings the engine uses are compiled here.
cat > "$OUT/probe.cpp" <<'PROBE'
#include "Common/AdaptiveDetailGovernor.h"
int main( void )
{
        (void)AdaptiveDetail_Engine().model_area_scale();
        (void)AdaptiveDetail_Engine().step();
        AdaptiveDetail_NoteCrowd( 12 );
        AdaptiveDetail_NotePicture( 1.0, 1.0, 16.0 );
        AdaptiveDetail_Suspend( "paused" );
        AdaptiveDetail_Reset( "display_reset" );
        AdaptiveDetail_SetLog( NULL );
        AdaptiveDetail_SetBackend( "gles" );
        return AdaptiveDetail_Enabled() ? 0 : 0;
}
PROBE
"$CXX" -std=c++17 -fsyntax-only -Wall -Wextra -Werror \
        -I"$ROOT/GeneralsMD/Code/GameEngine/Include" "$OUT/probe.cpp" || exit 2
for f in "$W3DCLIENT/W3DDisplay.cpp" "$W3DCLIENT/W3DScene.cpp" "$ENGINE/GameEngine.cpp"; do
        reject "$f" 'zh_adaptive_detail::AdaptiveDetail_' \
                "the entry points are declared at global scope, next to FramePacer_Engine"
done

echo "== the display feeds it the pacer's own three numbers =="
want "$W3DCLIENT/W3DDisplay.cpp" 'AdaptiveDetail_NotePicture( pacer.last_pass_ms(), pacer.last_interval_ms(), pacer.budget_ms() );' \
        "the pass, the interval and the budget come from the one pacer, not from a second clock"
want "$W3DCLIENT/W3DDisplay.cpp" 'const zh_frame_pace::FramePacer &pacer = FramePacer_Engine();' \
        "and the pacer read is the engine's one instance"
want "$ROOT/GeneralsMD/Code/GameEngine/Include/Common/FramePacer.h" 'return m_active ? (double)m_last_pass_ns / 1.0e6 : 0.0;' \
        "a pass the pacer never measured reads as no measurement, not as the last capped picture's"

echo "== the pictures nobody is watching are suspended, not judged =="
want "$W3DCLIENT/W3DDisplay.cpp" 'if (!TheGameLogic->isInGame() || TheGameLogic->isInShellGame())' \
        "the shell map and anything outside a match is suspended"
want "$W3DCLIENT/W3DDisplay.cpp" 'AdaptiveDetail_Suspend( "loading" );' \
        "a map load and a load screen are suspended"
want "$W3DCLIENT/W3DDisplay.cpp" 'AdaptiveDetail_Suspend( "paused" );' \
        "and a paused match cannot earn the detail back over the seconds it sat still"
want "$W3DCLIENT/W3DDisplay.cpp" 'AdaptiveDetail_Reset( "display_reset" );' \
        "a match that starts over starts at the player's own detail"

echo "== the crowd reaches the ladder before the picture does =="
want "$W3DCLIENT/W3DDisplay.cpp" 'AdaptiveDetail_NoteCrowd( m_3DScene != NULL ? m_3DScene->visibleObjectCount() : -1 );' \
        "the objects the last visibility check left on screen are the crowd, and no scene is 'unknown'"
crowd=$(grep -n 'AdaptiveDetail_NoteCrowd' "$W3DCLIENT/W3DDisplay.cpp" | head -1 | cut -d: -f1)
picture=$(grep -n 'AdaptiveDetail_NotePicture( pacer.last_pass_ms()' "$W3DCLIENT/W3DDisplay.cpp" | head -1 | cut -d: -f1)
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
want "$ENGINE/AdaptiveDetailGovernor.cpp" 'if ( crowded_at( m_step - 1 ) )' \
        "the way up asks the finer step's capacity, which is the crowd the machine would carry one step finer"
want "$ENGINE/AdaptiveDetailGovernor.cpp" 'm_over_ms < kOverDwellMs );' \
        "a step the crowd asked for is known to be a prediction, so it is not put on trial"
want "$ENGINE/AdaptiveDetailGovernor.cpp" '"crowd_pressed"' \
        "and the log line names it as the crowd's, not as a missed slot"
want "$SDLDEVICE/SdlGameEngine.cpp" 'AdaptiveDetail_SetBackend( Graphics_Backend_Compiled_Name() );' \
        "the log line names the renderer this APK carries"

echo "== the particle level is the game's own and is not moved =="
# Phase five of the task is conditional on proving the particle path independent of the game, and it is
# not: one level index sets the birth threshold for priorities a player reads a battle by, and the skip
# mask behind it counts creation attempts.  So the dynamic level is left exactly as the frame rate's own
# rule set it, and the reason is written next to the code that used to cap it.
reject "$W3DCLIENT/W3DDisplay.cpp" 'particle_steps' \
        "the governor must not cap the dynamic (particle) level"
want "$W3DCLIENT/W3DDisplay.cpp" 'DynamicGameLODLevel lod=TheGameLODManager->findDynamicLODLevel(m_averageFPS);' \
        "the frame rate's own rule still sets the dynamic level, uncapped"
want "$W3DCLIENT/W3DDisplay.cpp" 'TheGameLODManager->setDynamicLODLevel(lod);' \
        "and that is the level the game draws with"
want "$GOVERNOR" 'particles=held' \
        "the log line says the particle level was not moved"

echo "== the scene reads the step when it chooses a model's level =="
want "$W3DCLIENT/W3DScene.cpp" 'AdaptiveDetail_Engine().model_area_scale()' \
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
want "$W3DCLIENT/W3DScene.cpp" 'const Int lowest = wholeLODFloor(hlod, count);' \
        "no step may draw a level coarser than the one that keeps the model whole"
want "$W3DCLIENT/W3DScene.cpp" 'const Int lod = hlod->Get_LOD_With_Required_Bone(preferred);' \
        "and an active attachment can still require a finer level"
# the camera's own rule is the only selection rule: a second one would be a second answer to the same question
reject "$W3DCLIENT/W3DScene.cpp" 'AdaptiveDetail_Engine().step()' \
        "the scene must use the area scale, not re-implement the ladder"

echo "== the governor judges what the pacer measured =="
want "$ENGINE/FramePacer.cpp" 'm_last_interval_ns = now - m_last_present_ns;' \
        "the picture the player saw is recorded even with the cap off"
want "$ENGINE/FramePacer.cpp" 'm_last_pass_ns = cpu_ns;' \
        "and the pass is recorded before the clamp that smooths it for the grid"
want "$ENGINE/FramePacer.cpp" 'return ns > 0 ? (double)ns / 1.0e6 : 0.0;' \
        "the budget is the grid, or the display's own period, or nothing"
want "$ENGINE/GameEngine.cpp" 'AdaptiveDetail_SetLog( logAdaptiveDetailLine );' \
        "a change of step reaches the log"
want "$ROOT/.github/workflows/build-android.yml" 'run_adaptive_detail_governor_test.sh' \
        "and CI runs this file"

echo "== nothing the simulation reads comes from here =="
if grep -rIl "AdaptiveDetail" "$GAMELOGIC" "$GAMECLIENT" "$GAMENETWORK" > "$OUT/logic_readers" 2>/dev/null && [ -s "$OUT/logic_readers" ]; then
        echo "FAIL: the governor is read from the logic, the client or the network, where it can change a match:" >&2
        cat "$OUT/logic_readers" >&2
        fail=1
fi
for f in GlesProgramText.cpp engineshader.cpp; do
        hit=$(find "$ROOT/GeneralsMD/Code" -name "$f" | head -1)
        if [ -n "$hit" ]; then
                reject "$hit" 'AdaptiveDetail' \
                        "$f is a shader path this task must leave alone"
        fi
done

echo "== the suite can fail: seven deliberate defects, each has to be caught =="
mutation() {  # mutation <name> <sed expression> <what the suite must catch>
        sed "$2" "$GOVERNOR" > "$OUT/mutated.cpp"
        if cmp -s "$GOVERNOR" "$OUT/mutated.cpp"; then
                echo "FAIL: mutation '$1' changed nothing - the pattern no longer matches" >&2
                fail=1
                return 0
        fi
        if ! build_tests "$OUT/mutated.cpp" "$OUT/mutated.bin" > "$OUT/mutated.log" 2>&1; then
                echo "FAIL: mutation '$1' does not compile, so it proves nothing:" >&2
                sed -n '1,5p' "$OUT/mutated.log" >&2
                fail=1
                return 0
        fi
        if "$OUT/mutated.bin" > "$OUT/mutated.run" 2>&1; then
                echo "FAIL: mutation '$1' was not caught by any test ($3)" >&2
                fail=1
                return 0
        fi
        echo "  ok   $1 -> $3"
}

mutation "the band is crossed 10% early" 's/const double kOverInterval = 1.05;/const double kOverInterval = 0.90;/' \
        "a load inside the band moves the detail"
mutation "a step that bought nothing is kept" 's/const double kGain = 0.05;/const double kGain = 0.0;/' \
        "a logic-bound load walks the ladder to the bottom"
mutation "the way back needs no dwell" 's/const double kUnderDwellMs = 3500.0;/const double kUnderDwellMs = 0.0;/' \
        "the detail comes back the picture after it was taken"
mutation "the way down needs no dwell" 's/const double kOverDwellMs = 350.0;/const double kOverDwellMs = 0.0;/' \
        "one heavy picture takes the detail away"
mutation "a stalled picture is read as the stall" 's/const double kSampleCeiling = 10.0;/const double kSampleCeiling = 100000.0;/' \
        "a breakpoint is answered with a step down"
mutation "a missing budget is invented" 's/if ( !std::isfinite( budget_ms ) || budget_ms <= 0.0 )/if ( !std::isfinite( budget_ms ) )/' \
        "an uncapped run takes the detail away for no reason"
mutation "the ladder's rungs all read the same" 's/{ 1.00, 1.25, 1.55, 1.90 }/{ 1.00, 1.00, 1.00, 1.00 }/' \
        "a step stops asking for less detail"

if [ "$fail" -ne 0 ]; then
        echo "adaptive detail: FAILED" >&2
        exit 1
fi
echo "adaptive detail: ok"
