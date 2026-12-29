#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Additional terms under GNU GPL section 7 apply: see LICENSE.md.
#
# Verify the signature of the APK that will actually ship, with apksigner from the same build-tools
# the APK was built with.  Gradle signs; this proves the bytes on disk carry the schemes a phone
# reads, and that the certificate is the release key and not the debug one.
#
# Usage:
#   verify-apk-signature.sh --apk artifacts/ZeroHourReforged.apk \
#     [--build-tools-version 34.0.0] [--apksigner PATH] [--keytool PATH] \
#     [--min-sdk 29] [--require-release-key] [--expect-sha256 HEX] \
#     [--debug-keystore PATH] [--report artifacts/signature_report.txt]
#
# Checks, all mandatory:
#   1. apksigner verifies the APK at the API level Android 10 runs (--min-sdk, default 29) and at
#      the lowest one it can be installed on, 18, so the JAR signature is exercised too;
#   2. the v2 scheme is present - the one Android 7 and up reads - and the v3 scheme, which Android
#      9 and up reads and which carries the rotation data.  A v2-only APK is refused: Android 10
#      would install it, but a later key rotation could not be recorded;
#   3. with --require-release-key, the signer's SHA-256 certificate digest is not the debug
#      keystore's.  android/app/debug.keystore is in the repository, so an APK signed with it can be
#      rebuilt and installed over a player's copy by anyone - it must never be a release;
#   4. with --expect-sha256, the signer's digest is exactly that certificate.  The workflow pins it
#      from a secret, so a keystore that is not the project's own key cannot ship unnoticed.
#
# --report writes the same lines to a file for the build's artifacts; the workflow prints them in
# the run summary.
#
# Exit status: 0 when every check passes, 1 when one fails, 2 on invalid usage, 77 when apksigner
# cannot be found and --allow-missing-tools says that is a skip (a machine without the SDK).

set -euo pipefail

TOOLS_DIR=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$TOOLS_DIR/../../.." && pwd)

APK=""
BUILD_TOOLS_VERSION="34.0.0"
APKSIGNER=""
KEYTOOL=""
MIN_SDK="29"
REQUIRE_RELEASE_KEY=0
EXPECT_SHA256=""
DEBUG_KEYSTORE="$ROOT/android/app/debug.keystore"
REPORT=""
ALLOW_MISSING_TOOLS=0

die()  { echo "[apk-signature] ERROR: $1" >&2; exit 2; }
fail() { echo "[apk-signature] FAILED: $1" >&2; REPORT_LINES+=("FAIL $1"); flush_report; exit 1; }
say()  { echo "[apk-signature] $1"; REPORT_LINES+=("$1"); }

REPORT_LINES=()
flush_report() {
    [ -n "$REPORT" ] || return 0
    mkdir -p "$(dirname "$REPORT")"
    printf '%s\n' "${REPORT_LINES[@]}" > "$REPORT"
}

need_arg() { [ $# -ge 2 ] || die "$1 needs a value"; }

while [ $# -gt 0 ]; do
    case "$1" in
        --apk) need_arg "$@"; APK=$2; shift 2 ;;
        --build-tools-version) need_arg "$@"; BUILD_TOOLS_VERSION=$2; shift 2 ;;
        --apksigner) need_arg "$@"; APKSIGNER=$2; shift 2 ;;
        --keytool) need_arg "$@"; KEYTOOL=$2; shift 2 ;;
        --min-sdk) need_arg "$@"; MIN_SDK=$2; shift 2 ;;
        --require-release-key) REQUIRE_RELEASE_KEY=1; shift ;;
        --expect-sha256) need_arg "$@"; EXPECT_SHA256=$2; shift 2 ;;
        --debug-keystore) need_arg "$@"; DEBUG_KEYSTORE=$2; shift 2 ;;
        --report) need_arg "$@"; REPORT=$2; shift 2 ;;
        --allow-missing-tools) ALLOW_MISSING_TOOLS=1; shift ;;
        -h|--help) sed -n '2,32p' "$0"; exit 0 ;;
        *) die "unknown argument: $1" ;;
    esac
done

[ -n "$APK" ] || die "--apk <path> required"
[ -f "$APK" ] || die "APK not found: $APK"
[[ "$MIN_SDK" =~ ^[0-9]+$ ]] || die "--min-sdk must be a number"

# --- Tool discovery -------------------------------------------------------------------------
if [ -z "$APKSIGNER" ]; then
    for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
        [ -n "$sdk" ] || continue
        candidate="$sdk/build-tools/${BUILD_TOOLS_VERSION}/apksigner"
        [ -x "$candidate" ] && { APKSIGNER=$candidate; break; }
    done
fi
if [ -z "$APKSIGNER" ]; then
    APKSIGNER=$(command -v apksigner || true)
fi
if [ -z "$APKSIGNER" ] || [ ! -x "$APKSIGNER" ]; then
    if (( ALLOW_MISSING_TOOLS )); then
        echo "[apk-signature] SKIP: apksigner not found (no Android SDK on this machine)" >&2
        exit 77
    fi
    die "apksigner not found; pass --apksigner or set ANDROID_HOME with build-tools ${BUILD_TOOLS_VERSION}"
fi

if [ -z "$KEYTOOL" ]; then
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/keytool" ]; then
        KEYTOOL="$JAVA_HOME/bin/keytool"
    else
        KEYTOOL=$(command -v keytool || true)
    fi
fi

# apksigner is a wrapper around a jar and needs a JDK; a JRE-only machine fails here with a message
# about java, not about the APK.
if ! "$APKSIGNER" --version >/dev/null 2>&1; then
    die "apksigner at $APKSIGNER does not run (a JDK is required): $("$APKSIGNER" --version 2>&1 | head -1)"
fi

say "APK: $(basename "$APK") ($(wc -c < "$APK" | tr -d ' ') bytes)"
say "apksigner: $("$APKSIGNER" --version 2>/dev/null | head -1) at $APKSIGNER"

# --- 1. Verify at every API level a phone may run the app on -----------------------------------
# apksigner judges an APK against the schemes the level it is told reads: Android 6 reads the JAR
# signature alone, Android 7 reads v2, Android 10 reads v3.  One run per level therefore proves each
# scheme is present and intact, which is what "supports Android 10+" means for a signature.
LEVELS=$(printf '%s\n' 18 24 "$MIN_SDK" | sort -un | tr '\n' ' ')
VERBOSE=""
for level in $LEVELS; do
    OUT=$("$APKSIGNER" verify --verbose --print-certs --min-sdk-version "$level" "$APK" 2>&1) \
        || fail "apksigner verify failed at minSdk ${level}: $(printf '%s' "$OUT" | tail -3 | tr '\n' ' ')"
    say "verified for minSdk ${level}"
    [ -n "$VERBOSE" ] || VERBOSE=$OUT
done
say "levels checked: ${LEVELS}(Android 6, Android 7, and the app's own minimum)"

# --- 2. The schemes a phone actually reads --------------------------------------------------
# Read from the lowest level's report, which lists every scheme the file carries; a higher level's
# report marks the schemes it does not use as "false" even when they are there.
scheme() { printf '%s\n' "$VERBOSE" | sed -n "s/^Verified using $1 scheme.*: \(.*\)$/\1/p" | head -1; }
V1=$(scheme "v1"); V2=$(scheme "v2"); V3=$(scheme "v3")
say "schemes: v1=${V1:-absent} v2=${V2:-absent} v3=${V3:-absent}"
[ "${V2:-false}" = "true" ] || fail "the APK carries no v2 signature; Android 7 and up would refuse it"
[ "${V3:-false}" = "true" ] || fail "the APK carries no v3 signature; Android 9 and up expects it"

# --- 3/4. Whose certificate is it ------------------------------------------------------------
SIGNER_SHA256=$(printf '%s\n' "$VERBOSE" \
    | sed -n 's/^Signer #1 certificate SHA-256 digest: *//p' | head -1 | tr -d ' :' | tr 'A-Z' 'a-z')
[ -n "$SIGNER_SHA256" ] || fail "apksigner printed no signer certificate"
SIGNER_DN=$(printf '%s\n' "$VERBOSE" \
    | sed -n 's/^Signer #1 certificate DN: *//p' | head -1)
say "signer: ${SIGNER_DN:-unknown}"
say "signer certificate SHA-256: $SIGNER_SHA256"

# The debug key is in the repository, so its digest is computed from the file rather than written
# down here: a debug.keystore that is regenerated must still be recognised.
if [ -f "$DEBUG_KEYSTORE" ] && [ -n "$KEYTOOL" ]; then
    DEBUG_SHA256=$("$KEYTOOL" -list -v -keystore "$DEBUG_KEYSTORE" \
        -storepass android -alias androiddebugkey 2>/dev/null \
        | sed -n 's/.*SHA256: *//p' | head -1 | tr -d ' :' | tr 'A-Z' 'a-z')
    if [ -n "$DEBUG_SHA256" ] && [ "$SIGNER_SHA256" = "$DEBUG_SHA256" ]; then
        if (( REQUIRE_RELEASE_KEY )); then
            fail "the APK is signed with android/app/debug.keystore, the key every checkout has; a release must use the project's own key"
        fi
        say "WARNING: signed with the debug key from the repository, not a release key"
    fi
fi

if [ -n "$EXPECT_SHA256" ]; then
    EXPECTED=$(printf '%s' "$EXPECT_SHA256" | tr -d ' :' | tr 'A-Z' 'a-z')
    if [ "$SIGNER_SHA256" != "$EXPECTED" ]; then
        fail "the signer certificate is $SIGNER_SHA256, not the pinned $EXPECTED"
    fi
    say "the signer is the pinned certificate"
fi

say "OK the APK is signed for Android 10+ (v2 and v3) by $SIGNER_SHA256"
flush_report
