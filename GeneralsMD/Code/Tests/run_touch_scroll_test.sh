#!/usr/bin/env bash
# The phone's scroll bars.  Three things went wrong at once and none of them needs a device to see:
# the list box kept its desktop grabber (21 px square whatever the bar's width) inside a 3 dp bar,
# so a square hung out over the rows; the settings pages answered the wheel and a 4 px tap and
# nothing a finger can do, so a long page could not be scrolled at all; and the touch layer only
# knew list boxes, so no screen could ask a drag to scroll it.
#   bash GeneralsMD/Code/Tests/run_touch_scroll_test.sh
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
GAMEENGINE="$ROOT/GeneralsMD/Code/GameEngine"
DEVICE="$ROOT/GeneralsMD/Code/GameEngineDevice"

python3 - "$GAMEENGINE" "$DEVICE" <<'PY' || exit 2
import os
import re
import sys

engine, device = sys.argv[1], sys.argv[2]


def read(base, *parts):
    with open(os.path.join(base, *parts), encoding="utf-8") as handle:
        return handle.read()


def require(text, needle, what):
    if needle not in text:
        print("FAIL %s: missing %s" % (what, needle))
        sys.exit(2)


def forbid(text, needle, what):
    if needle in text:
        print("FAIL %s: found %s" % (what, needle))
        sys.exit(2)


# --- the status bit, and the name table that must agree with it ---------------
window = read(engine, "Include", "GameClient", "GameWindow.h")
statuses = [(name, int(value, 16)) for name, value in
            re.findall(r"WIN_STATUS_(\w+)\s*=\s*0x([0-9A-Fa-f]+)", window)]
# NONE is no status at all and has no name in WindowStatusNames
bits = {}
for index, (name, value) in enumerate([s for s in statuses if s[0] != "NONE"]):
    bits[name] = (index, value)
for wanted in ("TOUCH_SCROLL", "TOUCH_DRAG"):
    if wanted not in bits:
        print("FAIL a finger has no %s: the band a finger takes a control by, or a screen's scroll, is gone" % wanted)
        sys.exit(2)
    index, value = bits[wanted]
    if value != 1 << index:
        print("FAIL WIN_STATUS_%s is bit %d but its value is 0x%08x" % (wanted, index, value))
        sys.exit(2)
    if value in [v for n, (i, v) in bits.items() if n != wanted]:
        print("FAIL WIN_STATUS_%s reuses a bit another status holds" % wanted)
        sys.exit(2)

script = read(engine, "Source", "GameClient", "GUI", "GameWindowManagerScript.cpp")
table = re.search(r"const char \*WindowStatusNames\[\] = \{(.*?)NULL \};", script, re.S)
if table is None:
    print("FAIL WindowStatusNames is gone: the .wnd parser has no names")
    sys.exit(2)
names = re.findall(r'"(\w+)"', table.group(1))
# the older names are the enum's without its underscores (TABSTOP, NOINPUT): only the finger's own are
# checked by name, and the table must still be exactly as long as the enum
for wanted in ("TOUCH_SCROLL", "TOUCH_DRAG"):
    index, value = bits[wanted]
    if index >= len(names) or names[index] != wanted:
        print("FAIL WindowStatusNames[%d] is not %s: a saved layout writes the wrong status" % (index, wanted))
        sys.exit(2)
if len(names) != max(index for index, value in bits.values()) + 1:
    print("FAIL WindowStatusNames has %d names for %d statuses" % (len(names), len(bits)))
    sys.exit(2)

# --- a control under the finger keeps the drag ------------------------------
gesture = read(device, "Source", "SdlDevice", "GameClient", "SdlTouchGesture.cpp")
require(gesture, "GameWindow *dragControlAt( Real px, Real py, GameWindow *surface )",
        "a finger's drag cannot tell a control from the screen behind it")
require(gesture, "BitTest(w->winGetStatus(), WIN_STATUS_TOUCH_DRAG)",
        "a window that asked for the drag is not asked")
require(gesture, "TouchState::WIDGET_DRAG", "nothing drags a control with the finger")
require(gesture, "pushMouseButton(GameMessage::MSG_RAW_MOUSE_LEFT_BUTTON_DOWN, s_touch.downX, s_touch.downY);",
        "the control is not pressed where the finger touched it, so it never grabs the drag")
require(gesture, "scrollSurface", "nothing scrolls a screen with the finger any more")
forbid(gesture, "if (s_touch.scrollSurface != NULL && scrollSurfaceAt(s_touch.downX, s_touch.downY) == s_touch.scrollSurface)\n",
       "the page takes the drag before the control under the finger is asked")
menu = read(engine, "Source", "GameClient", "GUI", "GUICallbacks", "Menus", "OptionsMenu.cpp")
require(menu, "item.window->winSetStatus( WIN_STATUS_TOUCH_DRAG );",
        "the phone's volume faders cannot be dragged: the page scrolls instead")

# --- a list box draws the phone's bar, not the desktop's grabber -------------
listbox = read(engine, "Source", "GameClient", "GUI", "Gadget", "GadgetListBox.cpp")
require(listbox, "GadgetVerticalSliderPhoneBarDraw", "a list's bar is the phone's own figure")
require(listbox, "winGetChild()->winHide( TRUE )",
        "the 21 px desktop grabber is hidden inside the 3 dp bar")
require(listbox, "winSetSize( thin, max( 1, bottom - 4 ) )",
        "the bar is thin, so the rows keep its width")
require(listbox, "const Int thin = min( max( 2, TouchUI_bar() ), max( 2, width / 3 ) );",
        "and the bar's window is the bar's own width, a finger's thick (TOUCH_BAR_DP)")
require(listbox, "if( sData )",
        "a slider that gave up its data is not dereferenced by the finger's scroll")

bar = read(engine, "Source", "GameClient", "GUI", "Gadget", "GadgetVerticalSlider.cpp")
require(bar, "UIStyle::fingerBar( strip, data->displayPos, data->displayHeight, data->totalHeight, NULL )",
        "a list's bar is the finger's figure every phone list draws")
require(bar, "data->totalHeight <= data->displayHeight",
        "a list whose every row fits has no bar")

# --- the finger's bar: the figure and the arithmetic under it ----------------
finger = read(engine, "Include", "GameClient", "FingerBar.h")
require(finger, "span * max( 0, shown ) / all",
        "the thumb is as long as the rows that show")
require(finger, "optionsBarThumbTop( first, max( 0, all - shown ), span, thumb )",
        "the thumb sits where the rows stand, and reaches the track's foot on the last page")
require(finger, "max( 1, least )",
        "the thumb is never a hairline: a fingertip has to be able to hold it")
style = read(engine, "Source", "GameClient", "GUI", "UIStyle.cpp")
require(style, "fingerBarBand( track, TouchUI_bar(), within )",
        "the 3 px strip a page lays out is drawn and caught as a band a finger's thick")
require(style, "fingerBarThumbBox( band, first, shown, all, TouchUI_target() )",
        "the thumb is drawn by the figure a press takes hold of, not by a second one")
require(style, "pill( grip, EDGE_LIT )",
        "the thumb is a rounded bar, as a finger's screen draws one")
require(style, "pill( band, withAlpha( FRAME, 90 ) )",
        "and it stands on its rail, so the rest of the list is still told")
home = read(engine, "Source", "GameClient", "GUI", "OnlineHome.cpp")
require(home, "bar = UIStyle::fingerBar( track, first, shown, all, &within )",
        "the skirmish page's lists -- its maps and its seats -- draw the finger's bar")
require(home, "homeTrack( bar, shown, all, pane, toLine, first )",
        "and the band it was drawn in, not the strip, is what a press on it reaches, with the row its thumb stands at")
require(home, "grabTrack( pane, x, y )",
        "a press on the bar takes the thumb where it was taken, so the list does not jump under the finger")
require(home, "optionsBarScrollAt( at, top, span, thumb, max( 0, track.all - track.shown ), s_slidGrab )",
        "and the drag moves the list by the thumb's own travel, the arithmetic the options screen's bar uses")
require(home, "if (shown >= all)",
        "a list whose every row fits has no bar at all")
require(home, "( TouchUI_target() - ( after - before ) ) / 2",
        "a press within a fingertip of the bar is the bar's")
require(home, "pane->winSetStatus( pane->winGetStatus() | WIN_STATUS_TOUCH_SCROLL )",
        "a page the wheel steps asks for the finger's drag instead")
require(home, "case GWM_TOUCH_SCROLL:",
        "and scrolls by the drag it is handed, a list row per row of screen")
require(home, "Real &carry = s_dragCarry[ pane ]",
        "the pixels a row does not take are kept, so a slow drag still moves the list")
parts = read(engine, "Include", "GameClient", "SinglePlayerParts.h")
require(parts, "UIStyle::fingerBar( strip, data->displayPos, data->displayHeight, data->totalHeight, &r )",
        "the replay and save lists draw the same bar, inside their own box")

# --- a screen taller than its body follows the finger ------------------------
options = read(engine, "Source", "GameClient", "GUI", "GUICallbacks", "Menus", "OptionsMenu.cpp")
require(options, "optionsPage[ page ]->winSetStatus( WIN_STATUS_TOUCH_SCROLL )",
        "an options page asks for the finger's drag")
require(options, "if( msg == GWM_TOUCH_SCROLL )",
        "an options page scrolls by the drag it is handed")
require(options, "min( p.flow.maxScroll, p.scroll + board )",
        "the drag cannot scroll a page past its last row")
require(options, "TouchUI_dp( 28 )",
        "the page's thumb is a finger long, and its track a finger wide")
# the track is 28 dp and a thumb's contact wider: the press has to reach past the strip, or the bar
# cannot be caught and a long page cannot be dragged to its foot
require(options, "optionsBarReach( x, track.lo.x, track.hi.x, reach )",
        "the bar is caught by a press within a fingertip of its track, not only on it")
require(options, "lookBoardLength( TouchUI_target() )",
        "and that fingertip is the spec's 48 dp target")
require(options, "- ( track.hi.x - track.lo.x )",
        "the strip it draws narrower than a finger is narrowed by its own width, not widened")

# --- the band over the list: the keys a thumb has to find -------------------
# the search entry, the keys that walk its matches and ADVANCED are 40 px, 17 dp on a phone, and the
# search is how a player finds one of 146 settings at all
require(options, "LOOK_BAND_BOTTOM = LOOK_BODY_TOP + lookBoardLength( TouchUI_target() )",
        "the band over the list stands a fingertip tall on a phone")
require(options, "LOOK_ROWS_TOP = LOOK_BAND_BOTTOM + bandAir",
        "and the list starts under it, not on top of it")
require(options, "LOOK_RAIL_TOP = LOOK_ROWS_TOP",
        "the rail's tree too, so no tab is drawn behind the search")
require(options, "\"TextEntryOptionsSearch\", \"ButtonSearchPrevious\"",
        "the band's own windows are moved into it, not left at the design's 40 px")
require(options, "LOOK_ROWS_TOP - lookBoardRect( s_lookNewsCard[ 0 ] ).lo.y",
        "New's cards follow the list down, measured from where the layout authored them")

# --- the map picker's grid scrolls itself, not its hidden rows --------------
picker = read(engine, "Source", "GameClient", "GUI", "MapPicker.cpp")
require(picker, "WIN_STATUS_TOUCH_SCROLL",
        "the map picker asks the touch layer to scroll its grid")
require(picker, "case GWM_TOUCH_SCROLL:",
        "the map picker scrolls by the finger's pixels")
require(picker, "grooveHitLeft",
        "the picker's track has a finger's hit area")
require(picker, "grooveThumb( top, g->first, shape.rows, allRows, &t0, &t1 )",
        "the picker's thumb is drawn and taken by one figure, never a hairline on a phone")
require(picker, "optionsBarScrollAt( y, track.lo.y, span, thumb, allRows - shape.rows, g->grab )",
        "and dragged by the thumb's own travel, not the whole track's")

manager = read(engine, "Source", "GameClient", "GUI", "GameWindowManager.cpp")
require(manager, "BitTest( list->winGetStatus(), WIN_STATUS_TOUCH_SCROLL )",
        "a self-scrolling list gets the drag, not GadgetListBoxScrollPixels")
require(manager, "winSendInputMsg( list, GWM_TOUCH_SCROLL",
        "the map grid is handed the finger's pixels")

# --- the touch layer hands the drag to the surface --------------------------
touch = read(device, "Source", "SdlDevice", "GameClient", "SdlTouchGesture.cpp")
require(touch, "BitTest(w->winGetStatus(), WIN_STATUS_TOUCH_SCROLL)",
        "a drag finds a screen that asked to be scrolled")
require(touch, "winSendInputMsg(surface, GWM_TOUCH_SCROLL",
        "the drag is handed over as GWM_TOUCH_SCROLL, the pixels it moved")
require(touch, "s_touch.scrollLastY - py",
        "a screen that scrolls itself is told each step the finger took")
require(touch, "if (s_touch.scrollRows)",
        "only a list box is told its drag began and ended")
forbid(touch, "listBoxAt(",
        "the layer no longer knows list boxes alone")

print("OK touch scroll source guards passed")
PY
