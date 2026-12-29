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
# The online service on the wire, with this build's own client: OnlineConnection.cpp and the TLS
# under it against the server the site names, not against a server inside the test.  Every other
# online test here speaks to a fake; this one is the only check that the real service still answers
# the lines this build sends, so a contract that moved is found before a phone finds it.
#
# A manual check, and no workflow runs it: it needs the network, it dials somebody else's service,
# and a release that lands while the service is down must not turn the build red.  It is not a load
# test - one connection at a time, a handful of lines, and nothing that creates an account.
#
#   bash GeneralsMD/Code/Tests/run_online_live_check.sh [--login] [--fallback]
#
# What is checked:
#   1. the site the app names answers, and the server it lists is one the launcher's rules take (a
#      plain host and a usable port);
#   2. the version this build writes is a release the service's signed list names - the string a
#      player's login is judged by;
#   3. hello -> welcome over TLS with the pinned roots, and the welcome carries what the client
#      reads: the match relay's port, the Quick Match maps, the counts, the server's name;
#   4. ping -> pong, the round trip the lobby shows;
#   5. a port that refuses, then the service's own port: the fallback OnlineConnection documents.
#      --fallback adds the same through TCP 443, the port the service says the game falls back to.
#   6. --login (off by default, because it is a failed sign-in and the service counts those): an
#      empty file list and a wrong password must come back as one of the service's codes, not as a
#      dropped connection.
#   7. --files (off by default, for the same reason): the tree's own INI list, hashed as the app
#      ships it, must not be refused file by file.  The service refuses a file its release ships
#      whose bytes differ and names it, so a stale copy of one of the fork's INIs - data the APK
#      carries - ends every sign-in there.  Translations are not in the list: the game sends the
#      .ini rules and nothing else.
#
# Skips (77) rather than failing when this machine cannot run it: no compiler, no curl, no python3,
# the site does not answer, or nothing it lists is online.  mbedTLS is the pin in Tools/vendor.sh,
# taken from the tree when it is vendored there and downloaded and hash-checked when it is not; the
# objects are built once and kept, so a second run is a compile and a few packets.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
CXX=${CXX:-c++}
CC=${CC:-cc}
AR=${AR:-ar}
MBED_PIN=3.6.7
MBED_SHA=a7e8bcbec0e6f761b4af24f25677626b35f762f68eef79c08677a363212d11f6
MBED_URL=https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-$MBED_PIN/mbedtls-$MBED_PIN.tar.bz2

OUT=$(mktemp -d "${TMPDIR:-/tmp}/zhr-online-live.XXXXXX") || { echo "FAIL: no work folder under ${TMPDIR:-/tmp}" >&2; exit 2; }
trap 'rm -rf "$OUT"' EXIT

skip() {
	echo "skip: $*"
	exit 77
}
fail() {
	echo "FAIL: $*" >&2
	exit 1
}

usage() {
	cat <<'USAGE'
usage: run_online_live_check.sh [--login] [--fallback] [--files]
  --login     also send an empty file list and a wrong password, and require one of the
              service's own refusal codes (a failed sign-in, so it is off by default)
  --fallback  also check TCP 443 on the same host, the port the service names as the fallback
  --files     also send this tree's INI list and require the service not to refuse a file
              (a failed sign-in too, so it is off by default)
USAGE
}
PROGRAM_ARGS=
for argument in "$@"; do
	case $argument in
		--login|--fallback) PROGRAM_ARGS="$PROGRAM_ARGS $argument" ;;
		--files) PROGRAM_ARGS="$PROGRAM_ARGS --files $ROOT/GeneralsMD/Code/Data" ;;
		-h|--help) usage; exit 0 ;;
		*) usage >&2; fail "unknown option \"$argument\"" ;;
	esac
done

for tool in "$CXX" "$CC" "$AR" curl python3; do
	command -v "$tool" >/dev/null 2>&1 || skip "no $tool"
done

# The site and the version, read from the app and the build rather than written here again.
SITE=$(sed -n 's/^[[:space:]]*const val SITE = "\(https:\/\/[^"]*\)".*/\1/p' \
	"$ROOT/android/app/src/main/kotlin/com/ports/zerohourreforged/online/OnlineService.kt" 2>/dev/null | head -n 1)
[ -n "$SITE" ] || SITE=https://zerohour.gg
VERSION=$(sed -n 's/.*#define VERSION_STRING \\"\(v[0-9][0-9.]*\)\\".*/\1/p' \
	"$ROOT/GeneralsMD/Code/CMakeLists.txt" 2>/dev/null | head -n 1)
[ -n "$VERSION" ] || fail "CMakeLists.txt names no VERSION_STRING"

# 1. The list, read the way the launcher reads it: only a row the app's rules take is a candidate.
LIST=$(curl -fsS --max-time 15 --retry 1 "$SITE/api/online/servers" 2>/dev/null) \
	|| skip "the site did not answer ($SITE/api/online/servers)"
TARGET=$(printf '%s' "$LIST" | python3 -c '
import json, re, sys
plain = re.compile(r"^[A-Za-z0-9.-]+$")
try:
    rows = json.load(sys.stdin)
except ValueError:
    sys.exit(0)
for row in rows if isinstance(rows, list) else []:
    host, port = row.get("host"), row.get("port")
    if row.get("online") is True and isinstance(host, str) and plain.match(host) \
            and isinstance(port, int) and 0 < port < 65536:
        print(host, port)
        break
')
[ -n "$TARGET" ] || skip "nothing the site lists is online"
read -r HOST PORT <<< "$TARGET"
echo "server $HOST:$PORT, version $VERSION"

# 2. The version is a release, and the list of them is the one the service signs.
VERSIONS=$(curl -fsS --max-time 15 "$SITE/gzhr/_versions.json" 2>/dev/null) || VERSIONS=
status=0
if [ -n "$VERSIONS" ]; then
	if printf '%s' "$VERSIONS" | python3 -c '
import json, sys
try:
    listed = json.load(sys.stdin)
except ValueError:
    sys.exit(2)
sys.exit(0 if any(g.get("version") == sys.argv[1] for g in listed.get("game", [])) else 1)
' "$VERSION"; then
		echo "ok: $VERSION is a release the service lists"
	else
		case $? in
			1) echo "FAIL: $VERSION is not on the service's release list" >&2; status=1 ;;
			*) echo "note: the release list is not the shape expected; the version was not checked" ;;
		esac
	fi
else
	echo "note: the release list did not answer; the version was not checked"
fi

# 3-6. The client itself.  mbedTLS is the pin Tools/vendor.sh installs: the tree's copy when it is
# vendored there, else the release tarball, hash-checked.  The objects and the headers stay in the
# cache, so a second run downloads nothing and compiles only the check.
CACHE=${ZH_ONLINE_LIVE_CACHE:-${TMPDIR:-/tmp}/zhr-online-live-libs-$MBED_PIN}
LIB="$CACHE/libmbedtls.a"
MBED_INC="$CACHE/include"
if [ -f "$LIB" ] && [ -f "$MBED_INC/mbedtls/build_info.h" ]; then
	echo "note: mbedTLS $MBED_PIN from the cache ($CACHE)"
else
	VENDORED="$ROOT/GeneralsMD/Code/Libraries/Source/mbedtls"
	if [ -f "$VENDORED/include/mbedtls/build_info.h" ] \
		&& grep -q "MBEDTLS_VERSION_STRING         \"$MBED_PIN\"" "$VENDORED/include/mbedtls/build_info.h"; then
		MBED=$VENDORED
	else
		curl -fsSL --max-time 180 -o "$OUT/mbedtls.tar.bz2" "$MBED_URL" \
			|| skip "mbedTLS $MBED_PIN did not download and the tree has no vendored copy"
		got=$(python3 -c 'import hashlib, sys; print(hashlib.sha256(open(sys.argv[1], "rb").read()).hexdigest())' \
			"$OUT/mbedtls.tar.bz2")
		[ "$got" = "$MBED_SHA" ] || fail "mbedTLS $MBED_PIN has hash $got, and the release publishes $MBED_SHA"
		python3 -c 'import sys, tarfile
t = tarfile.open(sys.argv[1])
try:
    t.extractall(sys.argv[2], filter="data")        # 3.12 and later warn without it
except TypeError:
    t.extractall(sys.argv[2])' "$OUT/mbedtls.tar.bz2" "$OUT" || fail "the mbedTLS tarball does not extract"
		MBED="$OUT/mbedtls-$MBED_PIN"
	fi
	OBJECTS=$CACHE
	if mkdir -p "$CACHE" 2>/dev/null; then
		echo "note: building mbedTLS $MBED_PIN once, into $CACHE"
	else
		CACHE=$OUT; LIB=$OUT/libmbedtls.a; MBED_INC="$MBED/include"; OBJECTS=$OUT
	fi
	for source in "$MBED"/library/*.c; do
		object="$OBJECTS/$(basename "$source" .c).o"
		[ -f "$object" ] && continue
		"$CC" -O2 -I "$MBED/include" -I "$MBED/library" -c "$source" -o "$object" \
			|| fail "mbedTLS does not compile: $(basename "$source")"
	done
	"$AR" rcs "$LIB" "$OBJECTS"/*.o || fail "mbedTLS does not archive"
	if [ "$MBED_INC" != "$MBED/include" ]; then
		rm -rf "$MBED_INC"
		cp -R "$MBED/include" "$MBED_INC" || fail "the mbedTLS headers do not copy"
	fi
fi

"$CXX" -O1 -std=c++17 -o "$OUT/online_live_check" \
	"$HERE/online_live_check.cpp" \
	"$ROOT/GeneralsMD/Code/GameEngine/Source/GameNetwork/Online/OnlineConnection.cpp" \
	"$ROOT/GeneralsMD/Code/Libraries/Source/WWVegas/WWLib/sha256.cpp" \
	-I "$ROOT/GeneralsMD/Code/GameEngine/Include" -I "$MBED_INC" \
	-I "$ROOT/GeneralsMD/Code/Libraries/Source/WWVegas/WWLib" \
	"$LIB" -lpthread || fail "the live check does not build"

# shellcheck disable=SC2086
"$OUT/online_live_check" "$HOST" "$PORT" "$VERSION" $PROGRAM_ARGS || status=1

[ "$status" = 0 ] || exit 1
echo "OK the live check passed ($HOST:$PORT, $VERSION)"
