#!/usr/bin/env python3
"""Check that a built APK carries the protection the build claims, and say what it does not.

Two questions, both answered from the shipped bytes rather than from the configuration:

  release  Is the launcher's own code actually renamed, are the names that something resolves as a
           string still there, and do the native libraries export nothing but the JNI surface?
  debug    Is the opposite still true - are the names intact, so a development build can be read?

The mapping file is what makes a renamed stack trace readable again, so it is read here too: a
class that must be renamed and is not (or the other way round) fails the run.  Nothing in this
script knows how to rename anything; it only measures the result.

Usage:
    verify-android-protection.py --apk app-release.apk --mapping mapping.txt --report report.json
    verify-android-protection.py --apk app-debug.apk --variant debug
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import struct
import sys
import zipfile
from pathlib import Path

PACKAGE = "com.ports.zerohourreforged"

# Logic that must not be readable in the DEX: nothing outside the launcher calls these by name, so
# a class that survives unrenamed means a keep rule has grown too wide.  A class that the optimiser
# removed altogether is fine - there is nothing left to read.
MUST_BE_RENAMED = [
    "AppStorage",
    "BigArchive",
    "EngineLibraries",
    "GameFolderValidator",
    "GameRunJournal",
    "GraphicsSettings",
    "LaunchArguments",
    "OptionsIni",
    "ToolboxOverlayView",
]

# Names that are resolved as strings at run time, and by whom.  These must survive a release build
# unchanged; a rename here is a crash at start-up, not a smaller APK.
MUST_KEEP = {
    f"{PACKAGE}.GeneralsSdlActivity": "Java_com_ports_zerohourreforged_GeneralsSdlActivity_* in libgenerals.so",
    f"{PACKAGE}.NativeActivity": "the manifest, and the engine's GetMethodID(\"setMatchKeepAlive\")",
    f"{PACKAGE}.NativeVulkanProbe": "Java_com_ports_zerohourreforged_NativeVulkanProbe_* in libgpuinfo.so",
    f"{PACKAGE}.NativeApplication": "the manifest's android:name",
    f"{PACKAGE}.SetupActivity": "the manifest, and the launcher's own startActivity()",
    f"{PACKAGE}.OnlineSignInActivity": "the manifest, and the OAuth loopback return intent",
    f"{PACKAGE}.GameFolderPickerActivity": "the manifest, and startActivityForResult()",
    f"{PACKAGE}.CompatibilityActivity": "the manifest",
    f"{PACKAGE}.TamperActivity": "the manifest, and the refusal it draws instead of the launcher",
    f"{PACKAGE}.LogViewerActivity": "the manifest",
    f"{PACKAGE}.TouchControlsActivity": "the manifest",
    f"{PACKAGE}.GraphicsProbeActivity": "the manifest (process \":probe\")",
    f"{PACKAGE}.MatchKeepAliveService": "the manifest's android:name",
    "org.libsdl.app.SDLActivity": "SDL3's own FindClass()/GetMethodID() calls",
}

# Members the native side resolves by name: the JNI entry points the Java code calls, and the
# methods the engine looks up on the running activity (Main/AndroidMain.cpp, SdlGameEngine.cpp).
MUST_KEEP_MEMBERS = {
    f"{PACKAGE}.GeneralsSdlActivity": [
        "nativeSurfaceGoing",
        "nativeSurfaceBack",
        "getAppStoragePath",
        "getUserDataPath",
        "getLaunchElapsedNanos",
        "reportRunStage",
        "reportStartupFailure",
    ],
    f"{PACKAGE}.NativeActivity": [
        "setMatchKeepAlive",
        "reportRunStage",
        "reportStartupFailure",
    ],
    f"{PACKAGE}.NativeVulkanProbe": ["nativeEnumerate"],
}

# What a library of ours may export: the JNI entry points and SDL_main, nothing else.
ALLOWED_EXPORT = re.compile(r"^(Java_.*|JNI_OnLoad|JNI_OnUnload|SDL_main)$")
OUR_LIBRARY = re.compile(r"^lib(generals.*|gpuinfo)\.so$")

CLASS_LINE = re.compile(r"^(\S+) -> (\S+):$")


class Report:
    def __init__(self) -> None:
        self.failures: list[str] = []
        self.facts: dict[str, object] = {}

    def fail(self, message: str) -> None:
        self.failures.append(message)

    def require(self, condition: bool, message: str) -> bool:
        if not condition:
            self.fail(message)
        return condition


def read_mapping(path: Path) -> dict[str, str]:
    """Class renames from an R8/ProGuard mapping file (original name -> new name)."""
    classes: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        match = CLASS_LINE.match(line)
        if match:
            classes[match.group(1)] = match.group(2)
    return classes


def dex_types_and_methods(data: bytes) -> tuple[set[str], dict[str, set[str]]]:
    """Type descriptors and, per class descriptor, the names of its declared methods."""
    strings: list[str] = []
    size, offset = struct.unpack_from("<II", data, 0x38)
    for index in range(size):
        at = struct.unpack_from("<I", data, offset + 4 * index)[0]
        length = 0
        shift = 0
        while True:
            byte = data[at]
            at += 1
            length |= (byte & 0x7F) << shift
            shift += 7
            if not byte & 0x80:
                break
        # MUTF-8 differs from UTF-8 only outside ASCII, and every name measured here is ASCII.
        strings.append(data[at:at + length].decode("utf-8", "replace"))
    count, offset = struct.unpack_from("<II", data, 0x40)
    types = [strings[struct.unpack_from("<I", data, offset + 4 * index)[0]] for index in range(count)]
    methods: dict[str, set[str]] = {}
    count, offset = struct.unpack_from("<II", data, 0x58)
    for index in range(count):
        class_index, _proto, name_index = struct.unpack_from("<HHI", data, offset + 8 * index)
        methods.setdefault(types[class_index], set()).add(strings[name_index])
    return set(types), methods


def elf_view(data: bytes) -> tuple[list[str], list[str]]:
    """Section names and exported (defined, default-visibility, global/weak) dynamic symbols."""
    if data[:4] != b"\x7fELF":
        raise ValueError("not an ELF file")
    is64 = data[4] == 2
    end = "<" if data[5] == 1 else ">"
    if is64:
        shoff, = struct.unpack_from(end + "Q", data, 0x28)
        shentsize, shnum, shstrndx = struct.unpack_from(end + "HHH", data, 0x3A)
    else:
        shoff, = struct.unpack_from(end + "I", data, 0x20)
        shentsize, shnum, shstrndx = struct.unpack_from(end + "HHH", data, 0x2E)

    def section(index: int) -> dict[str, int]:
        base = shoff + index * shentsize
        if is64:
            fields = struct.unpack_from(end + "IIQQQQIIQQ", data, base)
        else:
            fields = struct.unpack_from(end + "IIIIIIIIII", data, base)
        name, kind, _flags, _addr, offset, size, link, _info, _align, entsize = fields
        return {"name": name, "type": kind, "offset": offset, "size": size,
                "link": link, "entsize": entsize}

    sections = [section(i) for i in range(shnum)]

    def string_at(offset: int) -> str:
        return data[offset:data.index(b"\0", offset)].decode("ascii", "replace")

    names_at = sections[shstrndx]["offset"]
    for entry in sections:
        entry["section"] = string_at(names_at + entry["name"])

    exports: list[str] = []
    for entry in sections:
        if entry["type"] != 11:  # SHT_DYNSYM
            continue
        strtab = sections[entry["link"]]["offset"]
        width = 24 if is64 else 16
        for at in range(entry["offset"], entry["offset"] + entry["size"], width):
            if is64:
                name, info, other, shndx = struct.unpack_from(end + "IBBH", data, at)
            else:
                name, _value, _size, info, other, shndx = struct.unpack_from(end + "IIIBBH", data, at)
            if shndx == 0 or (info >> 4) not in (1, 2) or (other & 3) != 0:
                continue
            exports.append(string_at(strtab + name))
    return [entry["section"] for entry in sections], exports


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def descriptor(name: str) -> str:
    return "L" + name.replace(".", "/") + ";"


def check_release(apk_path: Path, mapping_path: Path, report: Report) -> None:
    if not report.require(mapping_path.is_file(), f"no mapping file at {mapping_path}"):
        return
    classes = read_mapping(mapping_path)
    own = {name: new for name, new in classes.items() if name.startswith(PACKAGE + ".")}
    renamed = {name: new for name, new in own.items() if name != new}
    report.facts["classes_total"] = len(own)
    report.facts["classes_renamed"] = len(renamed)

    # The rule set must not have grown into a blanket keep: nearly every class of the launcher's own
    # code has to be renamed, and the classes that hold its logic have to be renamed for real.
    if report.require(len(own) > 0, "the mapping names none of the launcher's classes"):
        ratio = len(renamed) / len(own)
        report.facts["renamed_ratio"] = round(ratio, 3)
        report.require(ratio >= 0.75,
                       f"only {ratio:.0%} of {PACKAGE}.* was renamed; a keep rule is too wide")
    for simple in MUST_BE_RENAMED:
        name = f"{PACKAGE}.{simple}"
        if name in own:  # absent means the optimiser removed it, which is also unreadable
            report.require(own[name] != name, f"{name} was not renamed")
    for name, why in MUST_KEEP.items():
        if report.require(name in classes, f"{name} is missing from the mapping"):
            report.require(classes[name] == name,
                           f"{name} was renamed, but {why} resolves it by name")

    with zipfile.ZipFile(apk_path) as apk:
        dexes = {n: apk.read(n) for n in apk.namelist() if re.match(r"^classes\d*\.dex$", n)}
        report.require(bool(dexes), "the APK holds no classes.dex")
        report.facts["dex"] = {name: {"bytes": len(blob), "sha256": sha256(blob)}
                               for name, blob in dexes.items()}
        types: set[str] = set()
        methods: dict[str, set[str]] = {}
        for blob in dexes.values():
            blob_types, blob_methods = dex_types_and_methods(blob)
            types |= blob_types
            for cls, names in blob_methods.items():
                methods.setdefault(cls, set()).update(names)

        # The mapping says a class was renamed; the DEX says whether its old name is still a type
        # in the shipped bytecode, which is what a reader of the APK would search for.
        for name, new in renamed.items():
            report.require(descriptor(name) not in types,
                           f"{name} was renamed to {new} but is still a type in the DEX")
        for name, why in MUST_KEEP.items():
            report.require(descriptor(name) in types,
                           f"{name} keeps its name for {why}, but is not a type in the DEX")
        for name, members in MUST_KEEP_MEMBERS.items():
            present = methods.get(descriptor(name), set())
            for member in members:
                report.require(member in present,
                               f"{name}.{member} is missing from the DEX; the native side "
                               f"resolves it by name")

        libraries = [n for n in apk.namelist() if re.match(r"^lib/[^/]+/.*\.so$", n)]
        report.require(bool(libraries), "the APK ships no native library")
        report.facts["libraries"] = {}
        for name in sorted(libraries):
            data = apk.read(name)
            try:
                sections, exports = elf_view(data)
            except (ValueError, struct.error) as error:
                report.fail(f"{name} is not a readable ELF: {error}")
                continue
            report.facts["libraries"][name] = {
                "bytes": len(data), "sha256": sha256(data), "exports": sorted(exports)}
            for unwanted in (".symtab", ".debug_info", ".debug_line", ".debug_str"):
                report.require(unwanted not in sections, f"{name} still carries {unwanted}")
            if OUR_LIBRARY.match(Path(name).name):
                # A C++ name in .dynsym names the code inside; nothing outside these libraries
                # resolves one, so any of them is a visibility accident.  A third-party library in
                # the same APK - the NDK's libc++_shared.so - exports the C++ ABI on purpose.
                cxx = [symbol for symbol in exports if symbol.startswith("_Z")]
                report.require(not cxx, f"{name} exports {len(cxx)} C++ symbols, e.g. {cxx[:3]}")
                extra = [symbol for symbol in exports if not ALLOWED_EXPORT.match(symbol)]
                report.require(not extra,
                               f"{name} exports symbols outside the JNI surface: {extra[:5]}")
            if Path(name).name.startswith("libgenerals"):
                report.require("SDL_main" in exports, f"{name} does not export SDL_main")
                report.require(any(symbol.startswith(f"Java_{PACKAGE.replace('.', '_')}_")
                                   for symbol in exports),
                               f"{name} exports no JNI entry point for {PACKAGE}")


def check_debug(apk_path: Path, report: Report) -> None:
    with zipfile.ZipFile(apk_path) as apk:
        dexes = [apk.read(n) for n in apk.namelist() if re.match(r"^classes\d*\.dex$", n)]
    report.require(bool(dexes), "the APK holds no classes.dex")
    types: set[str] = set()
    for blob in dexes:
        types |= dex_types_and_methods(blob)[0]
    names = [f"{PACKAGE}.{simple}" for simple in MUST_BE_RENAMED] + list(MUST_KEEP)
    for name in names:
        report.require(descriptor(name) in types,
                       f"{name} is not a type in the debug DEX; a debug build must stay unminified")


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--mapping", type=Path)
    parser.add_argument("--variant", choices=("release", "debug"), default="release")
    parser.add_argument("--report", type=Path, help="write the measurements here as JSON")
    args = parser.parse_args(argv)

    report = Report()
    if not report.require(args.apk.is_file(), f"no APK at {args.apk}"):
        return 1
    report.facts["apk"] = {"bytes": args.apk.stat().st_size, "sha256": sha256(args.apk.read_bytes())}
    if args.variant == "release":
        if not report.require(args.mapping is not None, "--mapping is required for a release APK"):
            return 1
        check_release(args.apk, args.mapping, report)
    else:
        check_debug(args.apk, report)

    print(f"{args.apk.name}: {report.facts['apk']['bytes']} bytes, "
          f"sha256 {report.facts['apk']['sha256'][:16]}")
    for key in ("classes_total", "classes_renamed", "renamed_ratio"):
        if key in report.facts:
            print(f"  {key}: {report.facts[key]}")
    for name, facts in report.facts.get("dex", {}).items():
        print(f"  {name}: {facts['bytes']} bytes")
    for name, facts in report.facts.get("libraries", {}).items():
        print(f"  {name}: {facts['bytes']} bytes, {len(facts['exports'])} exported symbols")

    if args.report:
        args.report.write_text(json.dumps({"ok": not report.failures, **report.facts,
                                           "failures": report.failures}, indent=2) + "\n",
                               encoding="utf-8")
    if report.failures:
        print("\nFAILED:", file=sys.stderr)
        for failure in report.failures:
            print(f"  - {failure}", file=sys.stderr)
        return 1
    print("  protection checks passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
