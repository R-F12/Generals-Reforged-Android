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
# The fog of war's fade on the renderers without Direct3D 11's GPU pass: the easing's arithmetic on
# a host, then the wiring - the shroud eases only where that GPU pass is absent, and the eased words
# are what reaches the destination texture the terrain stage samples.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
SRC="$ROOT/GeneralsMD/Code"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

g++ -std=c++17 -Wall -Wextra -Werror \
        -I"$SRC/Libraries/Include" \
        "$HERE/test_shroud_soften.cpp" -o "$TMP/test_shroud_soften" || exit 2
"$TMP/test_shroud_soften" || exit 2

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

shroud = read("GameEngineDevice", "Source", "W3DDevice", "GameClient", "W3DShroud.cpp")
header = read("GameEngineDevice", "Include", "W3DDevice", "GameClient", "W3DShroud.h")
policy = read("Libraries", "Include", "Platform", "ShroudSoften.h")

require(policy, "DECAY_SECONDS", "the easing keeps the reference's decay")
require(policy, "SWING_SECONDS", "the easing keeps the reference's swing")
require(policy, "SETTLE_SECONDS", "the easing keeps the reference's settle")
require(shroud, '#include "Platform/ShroudSoften.h"', "the shroud includes the easing")
require(header, '#include "Platform/ShroudSoften.h"', "the shroud's own header can name the grid")
require(shroud, "ShroudSoften::Channels_Of", "the shroud asks the easing for its packing")
require(shroud, "ShroudSoften::Ease", "the shroud runs the easing")
require(header, "ShroudSoften::Grid m_softGrid", "the shroud keeps the eased grid with the map")
require(header, "Real m_softSettle", "the shroud keeps the settle's clock")
require(shroud, "Direct3D11_Is_Active", "the easing stands in only where Direct3D 11's GPU pass is absent")
require(shroud, "m_classicGraphics", "Classic draws EA's cells as they are")
require(shroud, "m_softSettle = ShroudSoften::SETTLE_SECONDS", "a written cell restarts the settle")
require(shroud, "m_softSettle -= seconds", "the settle's clock runs on the wall time it is given")
require(shroud, "releaseShroudSoften();", "the eased words go with the map")
forbid(shroud, "ShroudSoften::Ease(wanted, m_softGrid, channels, seconds, true);",
       "nothing jumps to the written value once a map is loaded")

# The eased words are what the destination texture holds, so the copy of the cells is skipped.
require(shroud, "if (!softenShroud(cellsWritten, destinationCleared))",
        "the eased picture replaces the copy of the cells")
require(shroud, "AddDirtyRect(NULL)",
        "the destination texture is marked dirty after the write, or the upload never sees it")
require(shroud, "surface->Lock(&pitch)", "the picture is written through a lock, which is what marks it")

print("OK shroud-soften source guards passed")
PY
