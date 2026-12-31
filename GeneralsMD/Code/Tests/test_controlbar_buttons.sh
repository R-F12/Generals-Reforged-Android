#!/usr/bin/env bash
# Every button on the control bar runs something: the desktop bar's slots, its queue cells and its
# side buttons, and the phone's keys, fans and HUD cells that stand in for the bar on Android.
#
# A button that is drawn, enabled and pressed but reaches no handler is the "empty reaction" this
# audit exists to prevent.  `processCommandUI` used to assert and drop a press whose command type had
# no case, a queue cell kept the command it last showed when a mod carried no cancel button, and the
# touch HUD's dim keys took a finger in silence.  The audit also prints the bar's buttons and the code
# that runs each, so the table can be read against the screen.
#
#   bash GeneralsMD/Code/Tests/test_controlbar_buttons.sh
#
# It needs no NDK, emulator or game assets: the windows, the command types and the touch controls are
# read from the source, so it runs in the host-tests job of build-android.yml.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)

python3 - "$ROOT" <<'PY'
import os
import re
import sys

root = sys.argv[1]
engine = os.path.join(root, "GeneralsMD", "Code", "GameEngine")
client = os.path.join(engine, "Source", "GameClient")
bar = os.path.join(client, "GUI", "ControlBar")

WND = os.path.join(root, "GeneralsMD", "Code", "Data", "Window", "ControlBar.wnd")
HEADER = os.path.join(engine, "Include", "GameClient", "ControlBar.h")
PROCESSING = os.path.join(bar, "ControlBarCommandProcessing.cpp")
COMMAND = os.path.join(bar, "ControlBarCommand.cpp")
CALLBACK = os.path.join(client, "GUI", "GUICallbacks", "ControlBarCallback.cpp")
TOUCH = os.path.join(client, "TouchControls.cpp")
INGAMEUI = os.path.join(client, "InGameUI.cpp")
PLACE = os.path.join(client, "MessageStream", "PlaceEventTranslator.cpp")

# where a window's name is looked up: the bar's own files and its parent's callback
BAR_SOURCES = [os.path.join(bar, name) for name in sorted(os.listdir(bar)) if name.endswith(".cpp")]
BAR_SOURCES += [CALLBACK, os.path.join(client, "GUI", "ControlBar.cpp")]

# windows whose buttons the bar keeps down on purpose, so no press can reach them
DOWN = {"ObserverPlayerListWindow": "the watcher's player column, which the bar hides (ControlBarObserver.cpp)"}

# the slot families whose press the bar hands to processCommandUI with the button's own data rather
# than naming them in a case: the command slots and the queue's cells
CHAIN = {
    "ButtonCommand": "processCommandUI (the slot's CommandButton, set by populateCommand)",
    "ButtonQueue": "processCommandUI (the cancel button its entry names, set by populateBuildQueue)",
}

failures = []


def fail(message):
    failures.append(message)
    print("FAIL " + message)


def read(path):
    with open(path, encoding="utf-8", errors="replace") as handle:
        return handle.read()


def body(text, signature):
    """The text from the '{' after `signature` to its matching '}'."""
    at = text.find(signature)
    if at < 0:
        return None
    start = text.find("{", at + len(signature))
    if start < 0:
        return None
    depth = 0
    for i in range(start, len(text)):
        if text[i] == "{":
            depth += 1
        elif text[i] == "}":
            depth -= 1
            if depth == 0:
                return text[start:i + 1]
    return None


def cases(text, *prefixes):
    return set(re.findall(r"case\s+((?:%s)\w+)\s*:" % "|".join(prefixes), text))


def enumerated(text, signature):
    """An enum's entry names in order: comments, preprocessor lines and any enum declared inside it
    (TouchControls' ARC_KEYS) are dropped first."""
    block = body(text, signature)
    if block is None:
        return []
    block = re.sub(r"/\*.*?\*/", " ", block, flags=re.S)
    block = re.sub(r"//[^\n]*", " ", block)
    block = re.sub(r"#[^\n]*", " ", block)
    inner = block[1:-1]
    while True:
        trimmed = re.sub(r"\{[^{}]*\}", " ", inner)
        if trimmed == inner:
            break
        inner = trimmed
    names = []
    for piece in inner.split(","):
        match = re.match(r"\s*([A-Z][A-Z0-9_]*)", piece)
        if match:
            names.append(match.group(1))
    return names


def definitions(text):
    """(name, body) for every function a file defines, found by the column-0 head this codebase puts
    a definition on and running to the next definition."""
    found = []
    at = 0
    for line in text.splitlines(True):
        if line[:1] not in (" ", "\t", "#", "/", "}", "") and "(" in line and not line.rstrip().endswith(";"):
            head = line.split("(")[0].split()
            name = head[-1].lstrip("*&") if head else ""
            if re.match(r"^[A-Za-z_~][\w:~]*$", name) and name not in ("if", "for", "while", "switch", "return"):
                found.append((name, at))
        at += len(line)
    bodies = []
    for index, (name, at) in enumerate(found):
        stop = found[index + 1][1] if index + 1 < len(found) else len(text)
        bodies.append((name, text[at:stop]))
    return bodies


# ------------------------------------------------------------------------------------------------
# 1. The bar's command types: every one of them has something a press runs.
# ------------------------------------------------------------------------------------------------
header = read(HEADER)
processing = read(PROCESSING)
types = enumerated(header, "enum GUICommandType : Int")
if not types:
    fail("the GUICommandType enum could not be read from ControlBar.h")

ui = body(processing, "CBCommandStatus ControlBar::processCommandUI(")
if ui is None:
    fail("ControlBar::processCommandUI could not be found")
    ui = ""

# the modes that only arm the next click are listed in one place and armed by a branch of their own
arms_call = "armsTheNextClick( commandButton->getCommandType() )"
armed_at = processing.find("static Bool armsTheNextClick")
armed = cases(processing[armed_at:], "GUI_COMMAND_", "GUICOMMANDMODE_") if armed_at >= 0 else set()
if not armed:
    fail("the command types that only arm the next click are not listed in one place")
elif arms_call not in ui:
    fail("no branch of processCommandUI arms the command types that only arm the next click")
    armed = set()
for name in sorted(armed - set(types)):
    fail("%s is armed but is not a GUICommandType" % name)
handled = cases(ui, "GUI_COMMAND_", "GUICOMMANDMODE_") | armed
# the attack move button arms the toggle message instead of a GUI command; an empty slot must be cased
# too, so that a press on it does not reach the assert
handled |= {"GUI_COMMAND_ATTACK_MOVE"}
for name in types:
    if name != "GUI_COMMAND_NUM_COMMANDS" and name not in handled:
        fail("%s reaches processCommandUI's default and runs nothing" % name)

guard = re.search(r"if\(\s*!commandButton\s*\)\s*\{([^}]*)\}", ui)
if guard is None:
    fail("the guard against a press on a button with no data could not be found")
elif "DEBUG_CRASH" in guard.group(1):
    fail("a press on a button with no data still asserts instead of logging")

# ------------------------------------------------------------------------------------------------
# 2. The queue cells: a cell without a cancel button is emptied rather than left holding a command.
# ------------------------------------------------------------------------------------------------
command = read(COMMAND)
if "GadgetButtonSetData( control, NULL );" not in command:
    fail("populateBuildQueue leaves a queue cell's command in place when the mod has no cancel button")
if "setControlCommand( control, cancel );" not in command:
    fail("populateBuildQueue does not hand the cell the cancel button its entry names")

# ------------------------------------------------------------------------------------------------
# 3. The phone's keys: everything controlAt can hand a press is acted on.
# ------------------------------------------------------------------------------------------------
touch = read(TOUCH)
controls = enumerated(touch, "enum Control")
if not controls:
    fail("the Control enum could not be read from TouchControls.cpp")

hit = body(touch, "Control controlAt( Int x, Int y )")
if hit is None:
    fail("controlAt could not be found")
    hit = ""
pressable = set(re.findall(r"return\s+(CONTROL_\w+)\s*;", hit))
pressable |= set(re.findall(r"\?\s*(CONTROL_\w+)\s*:", hit))
if "return (Control)i;" in hit:
    # the arc's keys are pressed by walking the enum up to the stick
    pressable |= set(controls[:controls.index("CONTROL_STICK")])

acted = (cases(body(touch, "Bool TouchControls_pointerDown(") or "", "CONTROL_")
         | cases(body(touch, "void giveOrder( const Order &order )") or "", "CONTROL_")
         | cases(body(touch, "Bool fanKey( Control control )") or "", "CONTROL_"))
# MOVE has no case: it falls past the switch to the generic order at the crosshair
acted |= {"CONTROL_MOVE", "CONTROL_NONE"}
for name in sorted(pressable):
    if name not in acted:
        fail("the touch HUD's %s takes a press and runs nothing" % name)

# a fan's items: every job doItem can be handed has a case, and the two that open a category and turn
# a page are run by the taps that pick them rather than by doItem
jobs = enumerated(touch, "enum Job")
done = cases(body(touch, "void doItem( const Item &item, Bool rested )") or "", "JOB_")
navigation = {"JOB_OPEN", "JOB_MORE"}
for name in jobs:
    if name not in done and name not in navigation:
        fail("%s has no case in doItem and does nothing" % name)
taps = (cases(body(touch, "Bool tapOpenFan( Int x, Int y )") or "", "JOB_")
        | cases(body(touch, "void litItem( const FanView &view )") or "", "JOB_"))
for name in navigation & set(jobs):
    if name not in taps:
        fail("%s opens a category or turns a page and no tap runs it" % name)

# ------------------------------------------------------------------------------------------------
# 4. The bar's windows: every button a player can press is addressed by the bar's code.
# ------------------------------------------------------------------------------------------------
windows = []
stack = []
for line in read(WND).splitlines():
    stripped = line.strip()
    if stripped == "WINDOW":
        indent = len(line) - len(line.lstrip())
        while stack and stack[-1][0] >= indent:
            stack.pop()
        window = {"name": None, "status": None, "style": None, "parent": stack[-1][1]["name"] if stack else None}
        stack.append((indent, window))
        windows.append(window)
        continue
    match = re.match(r"^(NAME|STATUS|STYLE)\s*=\s*(.*);$", stripped)
    if match and stack and stack[-1][1][match.group(1).lower()] is None:
        stack[-1][1][match.group(1).lower()] = match.group(2)

sources = {path: read(path) for path in BAR_SOURCES if os.path.exists(path)}
functions = {path: definitions(text) for path, text in sources.items()}


def pressed_by(name):
    """The bar's functions that name this button, the press chain's own first: the parent's system
    callback, then the command and queue code, then whatever fetched the window."""
    stem = re.sub(r"\d+$", "", name)
    if stem in CHAIN and ui:
        return [CHAIN[stem]]
    needles = [name] + ([stem + "%02d"] if stem else [])
    hits = []
    for path, defined in functions.items():
        for function, code in defined:
            if any(needle in code for needle in needles):
                hits.append((function, os.path.basename(path)))

    def rank(hit):
        function = hit[0]
        for order, test in enumerate((lambda f: f == "ControlBarSystem",
                                      lambda f: f.startswith("process"),
                                      lambda f: f.startswith(("populate", "update", "reset")),
                                      lambda f: "::" in f)):
            if test(function):
                return order
        return 4

    labels = []
    for function, source in sorted(hits, key=rank):
        label = "%s (%s)" % (function, source)
        if label not in labels:
            labels.append(label)
    return labels[:2]


buttons = []
for window in windows:
    if "PUSHBUTTON" not in (window["style"] or ""):
        continue
    if "HIDDEN" in (window["status"] or ""):
        continue                                    # a slot the bar shows when its set fills it
    name = (window["name"] or "").strip('"').split(":")[-1]
    parent = (window["parent"] or "").strip('"').split(":")[-1]
    if parent in DOWN:
        continue
    where = pressed_by(name)
    if not where:
        fail("%s is a visible button no control bar source addresses" % name)
    buttons.append((name, " and ".join(where)))

# ------------------------------------------------------------------------------------------------
# 5. The phone's HUD cells, which stand in for the bar on Android, are hit-tested before the map.
# ------------------------------------------------------------------------------------------------
place = read(PLACE)
for needle, label in (
        ("handleHudCellClick( &msg->getArgument(0)->pixel, TRUE )",
         "a right press reaches the HUD's cells before it becomes an order"),
        ("handleHudCellClick( &msg->getArgument(0)->pixel, TheKeyboard->isCtrl() )",
         "a left press reaches the HUD's cells before it becomes an order")):
    if needle not in place:
        fail(label)

cell = body(read(INGAMEUI), "Bool InGameUI::handleHudCellClick( const ICoord2D *mouse, Bool cancel )") or ""
for needle, label in (("m_productionListCells", "the production list's cells"),
                      ("m_superweaponCells", "the superweapon timers' cells")):
    if needle not in cell:
        fail("%s are not hit-tested by handleHudCellClick" % label)

# ------------------------------------------------------------------------------------------------
# The report
# ------------------------------------------------------------------------------------------------
print("%-26s %s" % ("ControlBar.wnd button", "pressed by"))
for name, where in buttons:
    print("  %-26s %s" % (name, where))
print("")
print("%d buttons, %d command types, %d touch keys and %d fan jobs checked"
      % (len(buttons), len([t for t in types if t != "GUI_COMMAND_NUM_COMMANDS"]), len(pressable), len(jobs)))
if failures:
    print("%d control bar button checks failed" % len(failures))
    sys.exit(1)
print("every control bar button runs something, on the desktop and on a phone")
PY
