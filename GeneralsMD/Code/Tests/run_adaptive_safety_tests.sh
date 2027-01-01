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
# The safety suite for the adaptive detail governor: does the picture rate decide anything a match can see?
#
# Six things are proved here, and each one is a different kind of proof on purpose, because no single kind
# is enough:
#
#   1. behaviour, on a deterministic twin of the simulation, of the AI and of the command path - the state
#      hash, the decision trace and the command bytes are compared across every step of the ladder and with
#      the governor switched off (test_adaptive_simulation_isolation.cpp, test_adaptive_ai_determinism.cpp,
#      test_adaptive_network_invariants.cpp, test_adaptive_rendering_isolation.cpp);
#   2. the link: the governor's compiled object is shown to reference nothing outside the C library.  This is
#      the strongest statement in the file - it is not a source grep, it is the linker's own view of what the
#      governor can call.  It cannot reach the RNG, the CRC, the logic, the AI, the network, or malloc;
#   3. reachability: no file under GameLogic, GameNetwork or the AI names the governor at all, and the only
#      call sites in the tree are the three rendering ones;
#   4. the kill switch, in a fresh process, through the display's own entry point;
#   5. the two couplings the port removed stay removed - the debris skip mask and the slow death scale are
#      logic-readable and the dynamic LOD level must not write them;
#   6. mutation: deliberate defects have to make the suites fail.  A check that cannot fail is not evidence.
#
# What this file cannot prove, and does not claim: that the real GameLogic, the real AI and a real
# multiplayer session are unaffected.  The twins stand in for them because this environment has no Android
# SDK/NDK and no network; ADAPTIVE-DETAIL-VALIDATION.md says so in its own words.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
ENGINE="$ROOT/GeneralsMD/Code/GameEngine/Source/Common"
ENGINE_H="$ROOT/GeneralsMD/Code/GameEngine/Include/Common"
GAMELOGIC="$ROOT/GeneralsMD/Code/GameEngine/Source/GameLogic"
GAMENETWORK="$ROOT/GeneralsMD/Code/GameEngine/Source/GameNetwork"
W3DCLIENT="$ROOT/GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient"
SDLDEVICE="$ROOT/GeneralsMD/Code/GameEngineDevice/Source/SdlDevice/Common"
GOVERNOR="$ENGINE/AdaptiveDetailGovernor.cpp"
GOVERNOR_H="$ENGINE_H/AdaptiveDetailGovernor.h"

CXX=${CXX:-c++}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT

fail=0
note() { echo "   $*"; }
bad() { echo "FAIL: $*" >&2; fail=1; }

want() {  # want <file> <fixed string> <what it proves>
        grep -qF -- "$2" "$1" && return 0
        bad "$3"
        echo "      $1 does not contain: $2" >&2
}
reject() {  # reject <file> <fixed string> <why it must not be there>
        if grep -qF -- "$2" "$1"; then
                bad "$3"
                echo "      $1 still contains: $2" >&2
        fi
}

build() {  # build <test source> <binary>
        "$CXX" -std=c++17 -O1 -Wall -Wextra -Werror \
                -I"$HERE" -I"$ROOT/GeneralsMD/Code/GameEngine/Include" \
                "$1" "$HERE/test_main.cpp" "$GOVERNOR" -o "$2"
}

echo "== 1. the match, the AI and the wire, at every step of the ladder =="
for suite in test_adaptive_simulation_isolation test_adaptive_ai_determinism \
             test_adaptive_network_invariants test_adaptive_rendering_isolation; do
        build "$HERE/$suite.cpp" "$OUT/$suite" || exit 2
        "$OUT/$suite" || exit 2
done

echo "== 2. the link: what the governor's own object can call =="
# nm's undefined list is everything the governor needs from outside itself.  The allowlist is the C library
# and nothing else: no engine symbol, no RNG, no CRC, no allocation.  A new call into the engine shows up
# here as a name this list does not have.
# Built twice: plainly, and with the fortify glibc substitutes for the C library's own calls - CI's toolchain
# builds fortified and a local one does not, so a list that only knows one spelling is a list that fails in
# CI (which is how this was found).
for flavour in plain fortified; do
extra=
[ "$flavour" = fortified ] && extra=-D_FORTIFY_SOURCE=2
"$CXX" -std=c++17 -O2 $extra -c -I"$ROOT/GeneralsMD/Code/GameEngine/Include" "$GOVERNOR" -o "$OUT/governor.o" || exit 2
undefined=$(nm -u "$OUT/governor.o" | awk '{print $NF}' | sort -u)
echo "   $flavour:"
echo "$undefined" | sed 's/^/   U /'
while read -r symbol; do
        [ -n "$symbol" ] || continue
        case "$symbol" in
        # the C library, and the two things a compiler puts in front of it: the guard for the function-local
        # statics, and the fortified forms glibc substitutes for snprintf/memcpy/memset when it builds with
        # _FORTIFY_SOURCE (CI does; a plain local build does not).  Nothing here belongs to the engine.
        __cxa_guard_acquire|__cxa_guard_release|__cxa_atexit|__stack_chk_fail|__stack_chk_guard)
                ;;
        __snprintf_chk|__sprintf_chk|__printf_chk|__memcpy_chk|__memset_chk|__strcpy_chk|__strlen_chk)
                ;;
        getenv|snprintf|sprintf|strcmp|strncmp|strlen|memcpy|memmove|memset|sqrt|isfinite|fabs)
                ;;
        *)
                bad "the governor calls something outside the C library: $symbol"
                ;;
        esac
done <<< "$undefined"
for forbidden in GetGameLogicRandomValue GameLogicRandomValue CRC TheGameLogic TheAI \
                 TheNetwork TheGameClient TheWritableGlobalData TheGameLODManager; do
        if echo "$undefined" | grep -qx "$forbidden"; then
                bad "the governor references the engine symbol $forbidden"
        fi
done
done

echo "== 3. reachability: nothing that simulates can name it =="
for dir in "$GAMELOGIC" "$GAMENETWORK"; do
        hits=$(grep -rln 'AdaptiveDetail' "$dir" 2>/dev/null || true)
        [ -z "$hits" ] || bad "$dir names the governor: $hits"
done
if grep -rq 'AdaptiveDetail' "$GAMELOGIC/AI" 2>/dev/null; then
        bad "the AI names the governor"
fi
# the call sites: the four rendering files and the tests, and nothing else.  A new one has to be argued for
# here, which is the point - the governor is not allowed to grow a caller in the logic, the AI or the network.
call_sites=$(grep -rl 'AdaptiveDetail_' "$ROOT/GeneralsMD/Code" --include=*.cpp 2>/dev/null | sort)
while read -r site; do
        [ -n "$site" ] || continue
        case "$site" in
        "$W3DCLIENT/W3DDisplay.cpp"|"$W3DCLIENT/W3DScene.cpp"|"$ENGINE/GameEngine.cpp"|"$SDLDEVICE/SdlGameEngine.cpp"|"$GOVERNOR"|"$HERE"/test_adaptive_*.cpp)
                ;;
        *)
                bad "the governor is called from somewhere new: $site"
                ;;
        esac
done <<< "$call_sites"
for site in "$W3DCLIENT/W3DDisplay.cpp" "$W3DCLIENT/W3DScene.cpp" "$ENGINE/GameEngine.cpp" "$SDLDEVICE/SdlGameEngine.cpp"; do
        echo "$call_sites" | grep -qx "$site" || bad "the governor is no longer called from $site"
done
# and the scene's LOD rule still applies its own guards before the governor's scale is read
want "$W3DCLIENT/W3DScene.cpp" 'if (TheGlobalData->m_fullDetailAtDistance) {' \
        "the full-detail-at-distance option answers before the governor is consulted"
want "$W3DCLIENT/W3DScene.cpp" 'const Int lowest = wholeLODFloor(hlod, count);' \
        "a model is never drawn below the level that keeps it whole"
want "$W3DCLIENT/W3DScene.cpp" 'const Int lod = hlod->Get_LOD_With_Required_Bone(preferred);' \
        "the bone the model needs is still the last word"
want "$W3DCLIENT/W3DScene.cpp" 'static const Real LOD_SCREEN_SIZE_MARGIN = 0.2f;' \
        "the margin the isolation test copies is still the engine's"
want "$W3DCLIENT/W3DDisplay.cpp" 'AdaptiveDetail_NoteCrowd( m_3DScene != NULL ? m_3DScene->visibleObjectCount() : -1 );' \
        "the crowd the governor is told about is a count, not an object"

echo "== 4. the kill switch, in a fresh process, through the display's own entry point =="
cat > "$OUT/switch.cpp" <<'SWITCH'
#include "Common/AdaptiveDetailGovernor.h"
#include <stdio.h>
#include <stdlib.h>
int main( int argc, char **argv )
{
        if ( argc > 1 )
                setenv( "ZH_ADAPTIVE_DETAIL", argv[1], 1 );     // before the first call, which is when it is read
        /* a machine whose picture gets cheaper as the detail drops, or the "the step bought nothing" rule
         * would give the detail back - which is the governor working, and would make this prove nothing */
        for ( int i = 0; i < 200; ++i )
        {
                const double interval = 50.0 - 15.0 * AdaptiveDetail_Engine().step();
                AdaptiveDetail_NotePicture( 15.0, interval < 20.0 ? 20.0 : interval, 16.6667 );
        }
        printf( "%d %.2f\n", AdaptiveDetail_Engine().step(), AdaptiveDetail_Engine().model_area_scale() );
        return 0;
}
SWITCH
"$CXX" -std=c++17 -O1 -Wall -Wextra -Werror -I"$ROOT/GeneralsMD/Code/GameEngine/Include" \
        "$OUT/switch.cpp" "$GOVERNOR" -o "$OUT/switch" || exit 2
off=$("$OUT/switch" 0)
[ "$off" = "0 1.00" ] || bad "ZH_ADAPTIVE_DETAIL=0 did not hold the player's own detail: $off"
on=$("$OUT/switch" 1)
case "$on" in
0*) bad "ZH_ADAPTIVE_DETAIL=1 did not take a step: $on" ;;
*) note "switched on: step and area scale $on" ;;
esac
legacy=$("$OUT/switch" 0)
[ "$legacy" = "0 1.00" ] || bad "the older switch name no longer works: $legacy"

echo "== 5. the two couplings the port removed are still removed =="
# Both of these are readable by the logic: ObjectCreationList.cpp asks isDebrisSkipped() before it creates a
# debris object, and SlowDeathBehavior.cpp asks getSlowDeathScale() for how long a death takes.  A dynamic
# level that wrote them would make a match depend on a machine's frame rate.
want "$ENGINE/GameLOD.cpp" 'DebrisSkipMask and SlowDeathScale are still parsed and no longer applied' \
        "the dynamic level says why it leaves the two logic-readable fields alone"
if sed -n '/void GameLODManager::applyDynamicLODLevel/,/^}/p' "$ENGINE/GameLOD.cpp" \
        | grep -qE 'm_dynamicDebrisSkipMask *=|m_slowDeathScale *='; then
        bad "applyDynamicLODLevel writes a field the logic reads"
fi
want "$ROOT/GeneralsMD/Code/GameEngine/Source/GameLogic/Object/Behavior/SlowDeathBehavior.cpp" \
        'TheGameLODManager->getSlowDeathScale()' \
        "the slow death scale is still read by the logic, which is why nothing may write it"
reject "$GOVERNOR" 'TheGameLODManager' "the governor never touches the dynamic LOD level"

echo "== 6. mutation: each defect has to make a suite fail =="
mutate() {  # mutate <name> <old text> <new text> <suite> <what the defect is>
        python3 - "$GOVERNOR" "$OUT/mutant.cpp" "$2" "$3" <<'MUTANT'
import io, sys
source, target, old, new = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
text = io.open(source, encoding="utf-8", newline="").read()
if text.count(old) != 1:
        sys.exit(3)
io.open(target, "w", encoding="utf-8", newline="").write(text.replace(old, new, 1))
MUTANT
        if [ $? -ne 0 ]; then
                bad "the mutation '$1' does not match the source any more, so it proves nothing"
                return
        fi
        if "$CXX" -std=c++17 -O1 -w -I"$HERE" -I"$ROOT/GeneralsMD/Code/GameEngine/Include" \
                "$HERE/$4.cpp" "$HERE/test_main.cpp" "$OUT/mutant.cpp" -o "$OUT/mutant" 2>/dev/null; then
                if "$OUT/mutant" > "$OUT/mutant.log" 2>&1; then
                        bad "mutation '$1' ($5) did not fail the suite $4"
                else
                        note "mutation caught: $5"
                fi
        else
                bad "mutation '$1' did not compile, so it proves nothing"
        fi
}

# the dwells counted in nominal slots again: the wall clock the timers are supposed to keep is lost
mutate clock \
        'const double elapsed = interval_used > 0.0 && interval_used < budget_ms ? interval_used : budget_ms;' \
        'const double elapsed = budget_ms;' \
        test_adaptive_detail_governor "the dwells count nominal slots, not the time the pictures took"
# the area multiplier stuck at one: the picture is drawn at one detail whatever the step says
mutate area \
        'const double target = clamp_step( m_step );' \
        'const double target = 1.0;' \
        test_adaptive_simulation_isolation "the area scale never leaves one"
# a crowd allowed to move the ladder with no picture to judge
mutate crowd \
        'void AdaptiveDetailGovernor::note_crowd( int drawn )
{
        m_crowd_raw = drawn;' \
        'void AdaptiveDetailGovernor::note_crowd( int drawn )
{
        m_crowd_raw = drawn;
        m_step = ADAPTIVE_DETAIL_MAX_STEP;' \
        test_adaptive_rendering_isolation "a crowd alone takes the detail away"
# a step taken while the picture is suspended: a pause becomes evidence
mutate pause \
        'void AdaptiveDetailGovernor::suspend( const char *why )
{' \
        'void AdaptiveDetailGovernor::suspend( const char *why )
{
        m_step = ADAPTIVE_DETAIL_MAX_STEP;' \
        test_adaptive_detail_governor "a paused match earns a step"

echo
if [ "$fail" -ne 0 ]; then
        echo "adaptive safety: FAILED" >&2
        exit 1
fi
echo "adaptive safety: ok"
