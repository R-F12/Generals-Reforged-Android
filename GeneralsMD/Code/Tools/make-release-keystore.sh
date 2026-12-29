#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Additional terms under GNU GPL section 7 apply: see LICENSE.md.
#
# Make the release key this project signs its APKs with, and print exactly what to paste into the
# repository's secrets.  Run it once, on your own machine, and keep the directory it writes: the key
# cannot be re-created, and an APK signed with a different key cannot be installed over one signed
# with this one.
#
# Usage:
#   make-release-keystore.sh [--out DIR] [--alias NAME] [--dname "CN=..., O=..., C=XX"] [--years 30]
#                            [--password PASSWORD]
#   make-release-keystore.sh --keystore existing.jks [--storepass PASSWORD]
#
#   --out       where the key and the secrets file are written (default: ./release-signing)
#   --alias     the key's alias inside the store (default: zerohour)
#   --years     how long the key stays valid (default: 30; Play refuses a key that expires before
#               2033, and an APK's signature stops verifying when its certificate expires)
#   --password  the store and key password; a random one is generated when omitted
#
# --keystore prints the base64 and the fingerprint of a key you already have, for a project whose
# key predates this script.
#
# Nothing here touches the repository: the output directory is gitignored, and the script refuses to
# write inside it.

set -euo pipefail

TOOLS_DIR=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$TOOLS_DIR/../../.." && pwd)

OUT="$PWD/release-signing"
ALIAS="zerohour"
DNAME="CN=Zero Hour Reforged, O=Zero Hour Reforged, C=ZZ"
YEARS="30"
PASSWORD=""
EXISTING=""
STOREPASS=""

die()  { echo "[release-key] ERROR: $1" >&2; exit 2; }
say()  { echo "[release-key] $1"; }

need_arg() { [ $# -ge 2 ] || die "$1 needs a value"; }

while [ $# -gt 0 ]; do
    case "$1" in
        --out) need_arg "$@"; OUT=$2; shift 2 ;;
        --alias) need_arg "$@"; ALIAS=$2; shift 2 ;;
        --dname) need_arg "$@"; DNAME=$2; shift 2 ;;
        --years) need_arg "$@"; YEARS=$2; shift 2 ;;
        --password) need_arg "$@"; PASSWORD=$2; shift 2 ;;
        --keystore) need_arg "$@"; EXISTING=$2; shift 2 ;;
        --storepass) need_arg "$@"; STOREPASS=$2; shift 2 ;;
        -h|--help) sed -n '2,30p' "$0"; exit 0 ;;
        *) die "unknown argument: $1" ;;
    esac
done

KEYTOOL=$(command -v keytool || true)
[ -n "$KEYTOOL" ] || die "keytool not found; install a JDK (17 or newer) and put its bin on PATH"

base64_of() {
    if base64 --help 2>&1 | grep -q -- '--decode'; then
        base64 -w0 "$1"
    else
        base64 < "$1" | tr -d '\n'          # BSD base64 has no -w
    fi
}

fingerprint_of() {
    "$KEYTOOL" -list -v -keystore "$1" -storepass "$2" -alias "$3" 2>/dev/null \
        | sed -n 's/.*SHA256: *//p' | head -1 | tr -d ' ' | tr 'A-Z' 'a-z'
}

# --- An existing key: just say what to paste -------------------------------------------------
if [ -n "$EXISTING" ]; then
    [ -f "$EXISTING" ] || die "keystore not found: $EXISTING"
    [ -n "$STOREPASS" ] || die "--storepass is required with --keystore"
    FINGERPRINT=$(fingerprint_of "$EXISTING" "$STOREPASS" "$ALIAS")
    [ -n "$FINGERPRINT" ] || die "cannot read alias '$ALIAS' in $EXISTING with that password"
    echo
    say "ANDROID_KEYSTORE_BASE64 (one line, no wrapping):"
    base64_of "$EXISTING"
    echo
    say "ANDROID_CERT_SHA256 (optional pin): $FINGERPRINT"
    exit 0
fi

# --- A new key -------------------------------------------------------------------------------
case "$OUT" in
    "$ROOT"/*|"$ROOT") die "refusing to write the key inside the repository ($OUT); choose another --out" ;;
esac
[[ "$YEARS" =~ ^[0-9]+$ ]] && [ "$YEARS" -ge 25 ] || die "--years must be 25 or more; a signature stops verifying when its certificate expires"

DAYS=$(( YEARS * 365 ))
KEYSTORE="$OUT/release.jks"
SECRETS="$OUT/secrets.txt"

mkdir -p "$OUT"
chmod 700 "$OUT"
[ ! -e "$KEYSTORE" ] || die "$KEYSTORE already exists; move it aside instead of overwriting the key that signed your releases"

if [ -z "$PASSWORD" ]; then
    PASSWORD=$(head -c 48 /dev/urandom | base64 | tr -d '=+/\n' | cut -c1-32)
fi

say "generating a $(( YEARS ))-year RSA 4096 key, alias '$ALIAS', in $KEYSTORE"
"$KEYTOOL" -genkeypair \
    -keystore "$KEYSTORE" -storetype PKCS12 \
    -alias "$ALIAS" -keyalg RSA -keysize 4096 -sigalg SHA256withRSA \
    -validity "$DAYS" -dname "$DNAME" \
    -storepass "$PASSWORD" -keypass "$PASSWORD" > /dev/null
chmod 600 "$KEYSTORE"

FINGERPRINT=$(fingerprint_of "$KEYSTORE" "$PASSWORD" "$ALIAS")
[ -n "$FINGERPRINT" ] || die "the key was written but its certificate cannot be read back"

BASE64=$(base64_of "$KEYSTORE")

umask 077
{
    echo "Zero Hour Reforged release key - keep this file, and keep it out of the repository."
    echo
    echo "keystore: $KEYSTORE"
    echo "alias:    $ALIAS"
    echo "password: $PASSWORD"
    echo "validity: $YEARS years"
    echo "certificate SHA-256: $FINGERPRINT"
    echo
    echo "Repository secrets (Settings > Secrets and variables > Actions > New repository secret):"
    echo "  ANDROID_KEYSTORE_BASE64      <- the single line printed at the end of this run"
    echo "  ANDROID_KEYSTORE_PASSWORD    <- $PASSWORD"
    echo "  ANDROID_KEY_ALIAS            <- $ALIAS"
    echo "  ANDROID_KEY_PASSWORD         <- $PASSWORD   (or empty: the store's password is used)"
    echo "  ANDROID_CERT_SHA256          <- $FINGERPRINT   (optional: pins the signer)"
    echo
    echo "Back this file up somewhere safe.  Losing it means every future APK needs a new package"
    echo "name, because Android will not install a differently signed update over an installed one."
} > "$SECRETS"
chmod 600 "$SECRETS"

say "certificate SHA-256: $FINGERPRINT"
say "the key, its password and the exact secret values are in $SECRETS"
echo
say "ANDROID_KEYSTORE_BASE64 (paste this one line into the secret):"
echo
printf '%s\n' "$BASE64"
echo
say "then: ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS=$ALIAS, ANDROID_KEY_PASSWORD (optional), ANDROID_CERT_SHA256=$FINGERPRINT"
