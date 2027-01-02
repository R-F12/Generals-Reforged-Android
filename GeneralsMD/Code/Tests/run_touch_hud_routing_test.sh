#!/usr/bin/env bash
# The twin-thumb keys on a phone.  SdlTouchGesture is the only consumer of a finger event on Android:
# SdlInput hands every finger to it and returns, so the SdlInput touch path never ran and the HUD saw
# no finger at all.  A thumb on ÜRET, İNŞA or HAVA SALDIRISI was read as a battlefield tap at that
# corner, while the stick and the order keys looked like they worked because a tap there happens to
# move or deselect.  These guards pin the routing that fixes it; the gesture itself needs a device.
#   bash GeneralsMD/Code/Tests/run_touch_hud_routing_test.sh
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
GAMEENGINE="$ROOT/GeneralsMD/Code/GameEngine"
DEVICE="$ROOT/GeneralsMD/Code/GameEngineDevice"

python3 - "$GAMEENGINE" "$DEVICE" <<'PY' || exit 2
import os
import sys

engine, device = sys.argv[1], sys.argv[2]


def read(base, *parts):
    with open(os.path.join(base, *parts), encoding="utf-8") as handle:
        return handle.read()


def require(text, needle, what):
    if needle not in text:
        print("FAIL %s: missing %s" % (what, needle))
        sys.exit(2)


gesture = read(device, "Source", "SdlDevice", "GameClient", "SdlTouchGesture.cpp")
touch = read(engine, "Source", "GameClient", "TouchControls.cpp")
header = read(engine, "Include", "GameClient", "TouchControls.h")
sdl_input = read(device, "Source", "SdlDevice", "GameClient", "SdlInput.cpp")

require(gesture, '#include "GameClient/TouchControls.h"',
        "the gesture layer must know the controls it routes to")

# A press is offered to the controls before the gesture decides it is a window, a pan or a tap.
require(gesture, "case SDL_EVENT_FINGER_DOWN:\n\t\t{\n\t\t\tif (touchControlDown( event, px, py ))",
        "a finger down asks the controls before the gesture classifies it")

require(gesture, "TouchControls_pointerMove( (Int64)event.tfinger.fingerID",
        "a control finger's motion reaches its key")
require(gesture, "TouchControls_pointerUp( id, (Int)px, (Int)py )",
        "a control finger's lift reaches its key")
require(gesture, "TouchControls_pointerCancel( id )",
        "a canceled touch drops the grab without acting")
require(gesture, "isControlFinger( event.tfinger.fingerID )",
        "control fingers stay out of the pan/pinch state machine")
require(gesture, "void reset( void )",
        "a remembered finger can be dropped when the activity restarts")
require(gesture, "s_controlFingerCount = 0;",
        "reset forgets every control finger")
require(sdl_input, "\tSdlTouch::reset();",
              "resuming the activity forgets the last session's fingers")

require(header, "Bool TouchControls_takesPress( Int x, Int y );",
        "the gesture can ask, without side effects, whether a point is a key")
require(header, "void TouchControls_pointerCancel( Int64 id );",
        "a canceled finger has a path that acts on nothing")

require(touch, "Bool TouchControls_takesPress( Int x, Int y )",
        "the query is implemented")
require(touch, "if (theFan.sticky)\n\t\treturn TRUE;",
        "an open fan owns the whole screen")
require(touch, "if (control == CONTROL_NONE)\n\t\treturn FALSE;",
        "a press that misses every key stays the map's")
require(touch, "void TouchControls_pointerCancel( Int64 id )",
        "the cancel path is implemented")

# An open fan is modal: a press outside it closes it and is not also a map click.
require(touch, "tapOpenFan( x, y );\n\t\taddGrab( id, CONTROL_PLATE, x, y );\n\t\treturn TRUE;",
        "a sticky fan spends the press instead of passing it to the map")

print("OK touch HUD routing source guards passed")
PY

# The Direct Strike HUD and its end screen are drawn in code, at the render's sync point, so they are
# no GameWindow and getWindowUnderCursor() cannot answer for them: a thumb on the bar, on the upgrade
# and ability panels, on the strip map or on a card was read as a battlefield tap, which is why no
# card, upgrade, ability or end screen key could ever be pressed on a phone.  These guards pin the
# path that fixes it: the press is offered to them as a real mouse press, after the twin-thumb keys
# and before the window manager, and is let go where the finger lifts.
#
#   bash GeneralsMD/Code/Tests/run_touch_hud_routing_test.sh
python3 - "$GAMEENGINE" "$DEVICE" <<'PY' || exit 2
import os
import sys

engine, device = sys.argv[1], sys.argv[2]


def read(base, *parts):
    with open(os.path.join(base, *parts), encoding="utf-8") as handle:
        return handle.read()


def require(text, needle, what):
    if needle not in text:
        print("FAIL %s: missing %s" % (what, needle))
        sys.exit(2)


gesture = read(device, "Source", "SdlDevice", "GameClient", "SdlTouchGesture.cpp")
hud_source = read(engine, "Source", "GameClient", "DirectStrikeHud.cpp")
hud_header = read(engine, "Include", "GameClient", "DirectStrikeHud.h")

require(gesture, '#include "GameClient/DirectStrikeHud.h"',
        "the gesture layer must know the HUD it routes to")
require(gesture, '#include "GameClient/DirectStrikeEndScreen.h"',
        "the gesture layer must know the end screen it routes to")

require(gesture, "\tcase TouchState::HUD_PRESS",
        "a finger on the code-drawn HUD is a phase of its own")
require(gesture, 'case TouchState::HUD_PRESS:   return "HUD_PRESS";',
        "the phase shows up in the [gxtouch] log by name")

# Order inside the finger-down handler, the same precedence a mouse has: the twin-thumb keys first
# (they are drawn on top of the bar), then a real UI window, then the code-drawn HUD (which is drawn
# on top of the world), and the battlefield tap last.
down = gesture.index("case SDL_EVENT_FINGER_DOWN:")
controls = gesture.index("if (touchControlDown( event, px, py ))", down)
windows = gesture.index("TheWindowManager->getWindowUnderCursor((Int)px, (Int)py)", down)
code_hud = gesture.index("codeUiTakesPress( px, py )", down)
if not controls < windows < code_hud:
    print("FAIL the code-drawn HUD is not offered the press after the twin-thumb keys and the windows")
    sys.exit(2)

require(gesture, "s_touch.phase = TouchState::HUD_PRESS;",
        "the press becomes the HUD's own phase")
require(gesture, "pushMouseButton(GameMessage::MSG_RAW_MOUSE_LEFT_BUTTON_DOWN, px, py);",
        "the HUD's press is the raw mouse down PlaceEventTranslator hands it")

require(gesture, "return DirectStrikeEndScreen_isShowing() || DirectStrikeHud_takesPress( &at );",
        "the query covers the end screen, which takes every press while the match is decided")

require(hud_header, "Bool DirectStrikeHud_takesPress( const ICoord2D *mouse );",
        "the gesture can ask, without side effects, whether a point is the HUD's")
require(hud_source, "Bool DirectStrikeHud_takesPress( const ICoord2D *mouse )",
        "the query is implemented")
require(hud_source, "if( s_armed != NULL || s_moving != INVALID_ID || s_revealArmed || s_passengerOf != INVALID_ID )",
        "a card or a unit in hand owns the whole screen: the next press puts it down")
require(hud_source, "\treturn overHud( mouse );\n}",
        "otherwise only the HUD's own boxes are the HUD's")

# The pointer IS the HUD's aim: the ghost of an armed card, its tooltips and a card dragged onto the
# plot all read TheMouse's position, which a finger never sets by itself.
require(gesture, "mouse->setTouchCursorPos((Int)x, (Int)y);",
        "the HUD's pointer follows the finger")
require(gesture, "else if (s_touch.phase == TouchState::HUD_PRESS && event.tfinger.fingerID == s_touch.finger1)",
        "the finger's motion reaches the HUD")
require(gesture, "followHudPointer(px, py);",
        "the HUD sees the finger move")

# A card dragged from the hand onto the plot is bought where it is DROPPED, a unit dragged to another
# slot moves there: the release is the lift point, not the anchor.  A canceled finger never lifts, so
# it goes back to the box it pressed, which reads as a click and takes nothing.
require(gesture, "const Bool canceled = event.type == SDL_EVENT_FINGER_CANCELED;",
        "a canceled HUD press is told apart from a lift")
require(gesture, "pushMouseButton(GameMessage::MSG_RAW_MOUSE_LEFT_BUTTON_UP, upX, upY);",
        "the HUD's release is where the finger lifted")
require(gesture, "const float upX = canceled ? s_touch.downX : px;",
        "a canceled press is let go back on its own box")

print("OK touch routing guards for the Direct Strike HUD passed")
PY
