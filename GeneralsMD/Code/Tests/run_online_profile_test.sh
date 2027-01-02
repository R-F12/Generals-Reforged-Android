#!/usr/bin/env bash
# The account the launcher shows is the engine's own record of the sign-in: the engine writes
# GeneralsOnline/LauncherOnline.ini at every sign-in result and at a sign-out, and the launcher reads
# it.  The two halves live in different languages, so a key renamed on one side alone is a card that
# silently empties; this guard reads both sources and pins the file, the states, the keys and the
# page that draws them.
#   bash GeneralsMD/Code/Tests/run_online_profile_test.sh
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)

python3 - "$ROOT" <<'PY' || exit 2
import os
import re
import sys

root = sys.argv[1]


def read(*parts):
    with open(os.path.join(root, *parts), encoding="utf-8") as handle:
        return handle.read()


def require(text, needle, what):
    if needle not in text:
        print("FAIL %s: missing %s" % (what, needle))
        sys.exit(2)


engine = read("GeneralsMD", "Code", "GameEngine", "Source", "GameNetwork", "Online", "OnlinePeer.cpp")
store = read("android", "app", "src", "main", "kotlin", "com", "ports", "zerohourreforged", "online",
             "OnlineSignInStore.kt")
controller = read("android", "app", "src", "main", "kotlin", "com", "ports", "zerohourreforged", "online",
                  "OnlineController.kt")
models = read("android", "app", "src", "main", "kotlin", "com", "ports", "zerohourreforged", "online",
              "OnlineModels.kt")
page = read("android", "app", "src", "main", "kotlin", "com", "ports", "zerohourreforged", "ui",
            "screens", "launcher", "OnlinePage.kt")
screen = read("android", "app", "src", "main", "kotlin", "com", "ports", "zerohourreforged", "ui",
              "screens", "launcher", "LauncherScreen.kt")
host = read("android", "app", "src", "main", "kotlin", "com", "ports", "zerohourreforged", "ui",
            "LauncherHost.kt")
strings = read("android", "app", "src", "main", "res", "values", "strings.xml")
strings_ar = read("android", "app", "src", "main", "res", "values-ar", "strings.xml")

# One file, one folder, named the same on both sides: the engine writes it under the user data
# directory, the launcher reads it out of GeneralsOnline beside the tokens.
require(engine, 'static const char *ONLINE_LAUNCHER_FILE = "GeneralsOnline\\\\LauncherOnline.ini";',
        "the engine's launcher file")
require(store, 'const val STATUS_FILE = "LauncherOnline.ini"', "the launcher's status file name")
require(store, "const val TOKEN_DIRECTORY = \"GeneralsOnline\"", "the launcher's session folder")

# The three states the engine writes and the launcher parses.
writer = engine[engine.index("void OnlineWriteLauncherStatus("):]
for state in ("signedin", "signedout", "failed"):
    require(writer, '"%s"' % state, "the writer's %s state" % state)
    require(store, '"%s" -> OnlineSignInState' % state, "the launcher's %s state" % state)

# Every sign-in result writes it: the success, the refusal, and the sign-out that erases the token.
require(engine, 'DEBUG_LOG(("[ONLINE] auth ok nick=%s id=%lld token=%d\\n"', "the auth.ok log line")
require(engine, 'OnlineWriteLauncherStatus( "signedin" );', "the sign-in writes the account")
require(engine, 'OnlineWriteLauncherStatus( "failed" );', "the refusal writes its code")
require(engine, 'OnlineWriteLauncherStatus( "signedout" );', "the sign-out takes the card away")
require(engine, "if (token.isEmpty())\n\t\tOnlineWriteLauncherStatus( \"signedout\" );",
        "a forgotten token is a sign-out")

# The keys the launcher reads must be keys the writer writes, or the card silently empties.
written = {k.lower() for k in re.findall(r'p\["([A-Za-z]+)"\] =', writer)}
read_keys = {k.lower() for k in re.findall(r'keys\["([A-Za-z]+)"\]', store)}
missing = sorted(k for k in read_keys if k not in written and k != "elo")
if missing:
    print("FAIL the launcher reads keys the engine never writes: %s" % ", ".join(missing))
    sys.exit(2)
unread = sorted(k for k in written if k not in read_keys and k not in ("vip", "platform"))
if unread:
    print("FAIL the engine writes keys the launcher never reads: %s" % ", ".join(unread))
    sys.exit(2)

# The card itself: the state, the nick, the standing, the record and the server, each optional
# because a server sends only what it keeps.
require(models, "internal data class OnlineProfile(", "the profile model")
require(models, "internal enum class OnlineSignInState { SIGNED_IN, SIGNED_OUT, FAILED }",
        "the three states")
require(models, "val profile: OnlineProfile? = null", "the page's state carries the profile")
require(page, "private fun AccountCard(profile: OnlineProfile)", "the page's account card")
for string in ("online_account_nick", "online_account_standing", "online_account_rating",
               "online_account_record_value", "online_account_server", "online_account_failed",
               "online_account_failed_reason"):
    require(page, "R.string.%s" % string, "the page's %s" % string)
    require(strings, 'name="%s"' % string, "the English %s" % string)
    require(strings_ar, 'name="%s"' % string, "the Arabic %s" % string)

# Sign out: the page asks, the host hands the request to the controller, and the controller only
# removes the session the game wrote.  The password is never part of it.
require(store, "fun signOut(login: String?): Boolean", "the store's sign-out")
require(store, "OnlineSignOut.signOut(loginFile, tokenFile, statusFile, login)",
        "the sign-out's file removal")
require(controller, "fun signOut()", "the controller's sign-out")
require(controller, "signIn.signOut(login)", "the controller asks the store")
require(host, "onOnlineSignOut = ::signOutOnline", "the host's sign-out")
require(screen, "onSignOut = onOnlineSignOut", "the screen passes the sign-out down")
require(page, "R.string.online_account_sign_out", "the page's sign-out button")
require(page, "ConfirmDialog(", "the sign-out confirmation")
for string in ("online_account_sign_out", "online_sign_out_confirm_title",
               "online_sign_out_confirm_body", "online_sign_out_confirm",
               "online_sign_out_cancel", "online_sign_out_failed"):
    require(strings, 'name="%s"' % string, "the English %s" % string)
    require(strings_ar, 'name="%s"' % string, "the Arabic %s" % string)

# The launcher's record of a sign-in is a card, not a credential: the engine's writer must not put a
# password in it, and the app must not carry the service's partner key or its server-key endpoints.
if "password" in writer.lower() or "pass_" in written:
    print("FAIL the launcher's status file must not carry a password")
    sys.exit(2)

# What the phone needs, as the service describes it: INTERNET, the match's foreground service, the
# same host on 443 when 8095 is blocked, TLS 1.2 with certificate checking left on.
manifest = read("android", "app", "src", "main", "AndroidManifest.xml")
require(manifest, 'android.permission.INTERNET', "the app's INTERNET permission")
require(manifest, "MatchKeepAliveService", "the match's foreground service")
connection = read("GeneralsMD", "Code", "GameEngine", "Source", "GameNetwork", "Online", "OnlineConnection.cpp")
connection_header = read("GeneralsMD", "Code", "GameEngine", "Include", "GameNetwork", "Online",
                         "OnlineConnection.h")
# the TLS layer moved out of the connection in upstream 6.1.1: the handshake and its policy live here
tls = read("GeneralsMD", "Code", "GameEngine", "Source", "GameNetwork", "Online", "OnlineTls.cpp")
require(connection_header, "FALLBACK_PORT = 443", "the TCP 443 fallback")
require(tls, "MBEDTLS_SSL_VERIFY_REQUIRED", "certificate checking is left on")
require(tls, "MBEDTLS_SSL_VERSION_TLS1_2", "the TLS 1.2 ceiling")

main_dir = os.path.join(root, "android", "app", "src", "main")
build_files = [
    os.path.join(root, "android", "app", "build.gradle.kts"),
    os.path.join(root, "android", "build.gradle.kts"),
    os.path.join(root, "android", "settings.gradle.kts"),
    os.path.join(root, "android", "gradle.properties"),
    os.path.join(main_dir, "AndroidManifest.xml"),
]
for path in build_files:
    if not os.path.isfile(path):
        continue
    with open(path, encoding="utf-8", errors="replace") as handle:
        text = handle.read()
    if "zhrp_" in text or "/api/partner" in text:
        print("FAIL the partner key must never reach the app's build: %s" % os.path.relpath(path, root))
        sys.exit(2)

for base, _dirs, files in os.walk(main_dir):
    for name in files:
        path = os.path.join(base, name)
        relative = os.path.relpath(path, root)
        if name.lower().endswith((".big", ".w3d", ".bik")):
            print("FAIL EA-derived art must not ship in the app: %s" % relative)
            sys.exit(2)
        if not name.endswith((".java", ".kt", ".xml")):
            continue
        with open(path, encoding="utf-8", errors="replace") as handle:
            text = handle.read()
        if "zhrp_" in text:
            print("FAIL the partner key must never be in the app: %s" % relative)
            sys.exit(2)
        if "/api/partner" in text:
            print("FAIL the partner API is the developer's, not the app's: %s" % relative)
            sys.exit(2)
        for endpoint in re.findall(r"/api/online/[A-Za-z0-9_./-]*", text):
            if endpoint.rstrip("/") != "/api/online/servers":
                print("FAIL the app reads a server-key endpoint (%s): %s" % (endpoint, relative))
                sys.exit(2)

print("OK the account stays the game's, and the service's private information stays out of the app")
PY
