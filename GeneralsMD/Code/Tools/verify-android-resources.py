#!/usr/bin/env python3
"""Checks the Android launcher resources that a compile cannot see.

Covers the transparent official icon, the adaptive layers, every translated resource set (same
names as English, same format placeholders, aapt2's escapes, and a set that is actually translated),
RTL support, the two cuts of the battle footage behind the launcher, the boot medallion the launcher
opens on, and the version/release wiring in the packaging script and the GitHub Actions workflow.
Standard library only, so it runs in the host test job.
"""
from __future__ import annotations

import re
import struct
import sys
import xml.etree.ElementTree as ET
import zlib
from collections import Counter
from collections.abc import Iterator
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RES = ROOT / "android" / "app" / "src" / "main" / "res"
RAW = RES / "raw"
STRINGS = RES / "values" / "strings.xml"
ARABIC = RES / "values-ar" / "strings.xml"
# Every language the launcher is translated into, in the engine's own order (GameLanguage.NAMES).
TRANSLATIONS = {
    "values-ar": "Arabic",
    "values-tr": "Turkish",
    "values-de": "German",
    "values-uk": "Ukrainian",
    "values-ru": "Russian",
    "values-fr": "French",
}
MANIFEST = ROOT / "android" / "app" / "src" / "main" / "AndroidManifest.xml"
GAME_LANGUAGE = (ROOT / "android" / "app" / "src" / "main" / "java" / "com" / "ports" /
                 "zerohourreforged" / "GameLanguage.java")
LANGUAGE_SECTION = (ROOT / "android" / "app" / "src" / "main" / "kotlin" / "com" / "ports" /
                    "zerohourreforged" / "ui" / "screens" / "launcher" / "LanguageSection.kt")
PACKAGES = ROOT / "GeneralsMD" / "Code" / "Tools" / "android-packages.sh"
APP_BUILD = ROOT / "android" / "app" / "build.gradle.kts"
WORKFLOW = ROOT / ".github" / "workflows" / "build-android.yml"
VALIDATOR = ROOT / "GeneralsMD" / "Code" / "Tools" / "validate-android-apk.sh"
CREDITS = (ROOT / "android" / "app" / "src" / "main" / "kotlin" / "com" / "ports" /
           "zerohourreforged" / "ui" / "components" / "CreditsFooter.kt")
HOME = (ROOT / "android" / "app" / "src" / "main" / "kotlin" / "com" / "ports" /
        "zerohourreforged" / "ui" / "screens" / "launcher" / "HomePage.kt")
BACKDROP = (ROOT / "android" / "app" / "src" / "main" / "kotlin" / "com" / "ports" /
            "zerohourreforged" / "ui" / "theme" / "BattleBackdrop.kt")
SPLASH_INTRO = (ROOT / "android" / "app" / "src" / "main" / "kotlin" / "com" / "ports" /
                "zerohourreforged" / "ui" / "screens" / "splash" / "SplashIntro.kt")
SPLASH_SCENE = ROOT / "android" / "branding" / "splash" / "intro.pipe"

failures: list[str] = []


def fail(message: str) -> None:
    failures.append(message)


def parse_strings(path: Path) -> dict[str, str]:
    try:
        root = ET.parse(path).getroot()
    except (OSError, ET.ParseError) as exc:
        fail(f"{path.relative_to(ROOT)} is not readable XML: {exc}")
        return {}
    return {node.get("name", ""): node.text or "" for node in root.findall("string")}


def placeholders(value: str) -> Counter[str]:
    return Counter(re.findall(r"%\d+\$[sd]|%%|%[sd]", value))


def png_alpha(path: Path) -> tuple[int, int, int, list[list[int]]]:
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")
    pos = 8
    width = height = bit_depth = color_type = 0
    idat = bytearray()
    while pos < len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        kind = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            width, height, bit_depth, color_type = struct.unpack(">IIBB", chunk[:10])
        elif kind == b"IDAT":
            idat.extend(chunk)
        elif kind == b"IEND":
            break
    if bit_depth != 8 or color_type != 6:
        raise ValueError(f"expected 8-bit RGBA, got depth {bit_depth} colour type {color_type}")
    raw = zlib.decompress(bytes(idat))
    stride = width * 4
    rows: list[list[int]] = []
    previous = [0] * stride
    at = 0
    for _ in range(height):
        filter_type = raw[at]
        at += 1
        line = list(raw[at:at + stride])
        at += stride
        for i in range(stride):
            left = line[i - 4] if i >= 4 else 0
            up = previous[i]
            upper_left = previous[i - 4] if i >= 4 else 0
            if filter_type == 1:
                line[i] = (line[i] + left) & 0xFF
            elif filter_type == 2:
                line[i] = (line[i] + up) & 0xFF
            elif filter_type == 3:
                line[i] = (line[i] + ((left + up) // 2)) & 0xFF
            elif filter_type == 4:
                estimate = left + up - upper_left
                pa, pb, pc = abs(estimate - left), abs(estimate - up), abs(estimate - upper_left)
                predictor = left if pa <= pb and pa <= pc else (up if pb <= pc else upper_left)
                line[i] = (line[i] + predictor) & 0xFF
            elif filter_type != 0:
                raise ValueError(f"unknown PNG filter {filter_type}")
        rows.append(line)
        previous = line
    return width, height, color_type, rows


def check_icons() -> None:
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for density, expected in densities.items():
        for name in ("ic_launcher.png", "ic_launcher_round.png"):
            path = RES / f"mipmap-{density}" / name
            if not path.is_file():
                fail(f"missing launcher icon {path.relative_to(ROOT)}")
                continue
            try:
                width, height, _, rows = png_alpha(path)
            except (OSError, ValueError) as exc:
                fail(f"{path.relative_to(ROOT)}: {exc}")
                continue
            if (width, height) != (expected, expected):
                fail(f"{path.relative_to(ROOT)} is {width}x{height}, expected {expected}x{expected}")
            for x, y in ((0, 0), (width - 1, 0), (0, height - 1), (width - 1, height - 1)):
                if rows[y][x * 4 + 3] != 0:
                    fail(f"{path.relative_to(ROOT)} has an opaque background corner at {x},{y}")

    foreground = RES / "drawable-nodpi" / "ic_launcher_foreground.png"
    if not foreground.is_file():
        fail("missing adaptive foreground drawable-nodpi/ic_launcher_foreground.png")
    else:
        try:
            width, height, _, rows = png_alpha(foreground)
        except (OSError, ValueError) as exc:
            fail(f"{foreground.relative_to(ROOT)}: {exc}")
        else:
            if (width, height) != (432, 432):
                fail(f"adaptive foreground is {width}x{height}, expected 432x432")
            if rows[0][3] != 0 or rows[-1][-1] != 0:
                fail("adaptive foreground does not have a transparent background")

    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        path = RES / "mipmap-anydpi-v26" / name
        if not path.is_file():
            fail(f"missing adaptive icon {path.relative_to(ROOT)}")
            continue
        text = path.read_text(encoding="utf-8")
        if 'android:drawable="@color/ic_launcher_background"' not in text:
            fail(f"{path.relative_to(ROOT)} does not use ic_launcher_background")
        if 'android:drawable="@drawable/ic_launcher_foreground"' not in text:
            fail(f"{path.relative_to(ROOT)} does not use ic_launcher_foreground")

    colours = (RES / "values" / "colors.xml").read_text(encoding="utf-8")
    if not re.search(r'name="ic_launcher_background">#00000000<', colours):
        fail("ic_launcher_background is not transparent")


def check_string_escapes() -> None:
    """aapt2 only rejects a bad escape once Gradle has merged every resource, which is a full
    build cycle away from the typo.  The rule it applies is narrow: an apostrophe must be written
    \\' inside a string resource, and a backslash must begin one of aapt2's own escapes."""
    for path in [STRINGS] + [RES / name / "strings.xml" for name in TRANSLATIONS]:
        try:
            root = ET.parse(path).getroot()
        except (OSError, ET.ParseError) as exc:
            fail(f"{path.relative_to(ROOT)} is not readable XML: {exc}")
            continue
        for node in root.findall("string"):
            name = node.get("name", "")
            value = node.text or ""
            if re.search(r"(?<!\\)'", value):
                fail(f"{name} has an unescaped apostrophe; aapt2 wants \\'")
            for match in re.finditer(r"\\(.)", value, re.S):
                if match.group(1) not in "'\"\\ntu":
                    fail(f"{name} has the escape \\{match.group(1)}, which aapt2 does not know")


def check_localization() -> None:
    base = parse_strings(STRINGS)
    if not base:
        return
    # Technical tokens and brand names are intentionally identical in every language.
    brand = {"app_name", "setup_title", "compat_check_vulkan", "compat_label_vulkan",
             "compat_check_gles", "compat_label_gles", "compat_detail_android_ok",
             "compat_value_gles_version", "compat_value_vulkan_version", "compat_value_gb",
             "compat_label_gpu", "graphics_backend_vulkan",
             "graphics_backend_gles",
             # A number and its per-cent sign, nothing else: the row's words are its own strings.
             "graphics_camera_percent",
             # A person's name and handle: they read the same in every language, and only the
             # caption above each of them is translated.
             "credits_developer_name", "credits_engine_name",
             # Key caps, which are printed with the name the keyboard itself uses.
             "touch_modifier_ctrl", "touch_modifier_shift", "touch_modifier_alt"}
    for directory, language in TRANSLATIONS.items():
        translated = parse_strings(RES / directory / "strings.xml")
        if not translated:
            fail(f"{language} strings are missing from {directory}")
            continue
        missing = sorted(set(base) - set(translated))
        extra = sorted(set(translated) - set(base))
        if missing:
            fail(f"{language} strings missing: {', '.join(missing)}")
        if extra:
            fail(f"{language} strings not in the base resources: {', '.join(extra)}")
        # A copy of the English file passes every check above, so the set has to be translated:
        # the wordings a language shares with English are the technical ones only, and the
        # graphics sizes below them are a number and a name, which no language spells differently.
        untranslated = []
        for name in sorted(set(base) & set(translated)):
            value = translated[name]
            if not value.strip():
                fail(f"{language} string {name} is empty")
            if placeholders(base[name]) != placeholders(value):
                fail(f"{language} string {name} changes the format placeholders")
            if name not in brand and value == base[name]:
                untranslated.append(name)
        copied = [name for name in untranslated if not name.startswith("graphics_resolution_")
                  and name not in brand]
        if len(copied) > len(base) // 20:
            fail(f"{language} reads as English: {len(copied)} strings are not translated, "
                 f"starting with {', '.join(copied[:8])}")
    if not re.search(r"[\u0600-\u06FF]", parse_strings(ARABIC).get("language_arabic", "")):
        fail("Arabic language label is not Arabic")
    if "supportsRtl=\"true\"" not in MANIFEST.read_text(encoding="utf-8"):
        fail("AndroidManifest.xml does not enable supportsRtl")
    check_every_language_is_translated()


def java_string_array(text: str, name: str) -> list[str]:
    """The quoted items of `String[] name = { "a", "b" }` in a Java source file."""
    match = re.search(rf"{name}\s*=\s*\{{([^}}]*)}}", text)
    return re.findall(r'"([^"]*)"', match.group(1)) if match else []


def check_every_language_is_translated() -> None:
    """The picker offers every language {@code GameLanguage} names, so each of those tags needs a
    resource set: a language added to the engine without one leaves the launcher in English under a
    translated game, which is exactly the gap nothing else in the build can see.  Each name needs a
    translated label as well, and the list of label resources has to follow the engine's order."""
    try:
        text = GAME_LANGUAGE.read_text(encoding="utf-8")
    except OSError as exc:
        fail(f"{GAME_LANGUAGE.relative_to(ROOT)} is not readable: {exc}")
        return
    names = java_string_array(text, "NAMES")
    tags = java_string_array(text, "TAGS")
    if not names or len(names) != len(tags):
        fail("GameLanguage.java has no NAMES/TAGS pair of the same length")
        return
    for tag in tags:
        directory = "values" if tag == "en" else f"values-{tag}"
        if not (RES / directory / "strings.xml").is_file():
            fail(f"the picker offers {tag}, but res/{directory}/strings.xml does not exist")
    known = {f"values-{tag}" for tag in tags} | {"values"}
    for directory in sorted(p.parent.name for p in RES.glob("values-*/strings.xml")):
        if directory not in known:
            fail(f"res/{directory}/strings.xml is a language the picker never offers")
    base = parse_strings(STRINGS)
    for name in names:
        if f"language_{name}" not in base:
            fail(f"values/strings.xml has no label for {name}: language_{name}")
    match = re.search(r"LANGUAGE_LABELS\s*=\s*intArrayOf\(([^)]*)\)",
                      LANGUAGE_SECTION.read_text(encoding="utf-8"))
    shown = re.findall(r"R\.string\.(language_\w+)", match.group(1)) if match else []
    if shown != [f"language_{name}" for name in names]:
        fail(f"LanguageSection.kt labels {shown}, which is not GameLanguage's order "
             f"{[f'language_{name}' for name in names]}")


def check_credits_footer() -> None:
    """The footer's two links, which nothing else can check: a credits constant is edited once and
    tapped rarely, so a profile that stops matching its name is read by nobody until a player
    reports a dead link.  Both addresses must be https and must be the profiles the footer names,
    and the footer has to be drawn on the Home page rather than only defined."""
    try:
        footer = CREDITS.read_text(encoding="utf-8")
    except OSError as exc:
        fail(f"{CREDITS.relative_to(ROOT)} is not readable: {exc}")
        return
    for profile in ("https://github.com/RedaF12", "https://github.com/olcayseygan"):
        if f'"{profile}"' not in footer:
            fail(f"CreditsFooter.kt does not link {profile}")
    try:
        home = HOME.read_text(encoding="utf-8")
    except OSError as exc:
        fail(f"{HOME.relative_to(ROOT)} is not readable: {exc}")
        return
    if "CreditsFooter(" not in home:
        fail("HomePage.kt does not draw CreditsFooter, so the credits never reach the screen")
    base = parse_strings(STRINGS)
    for name in ("credits_developed_by", "credits_developer_name", "credits_engine_by",
                 "credits_engine_name", "credits_link_failed"):
        if name not in base:
            fail(f"the credits footer needs the string {name}")


def check_version_and_release_wiring() -> None:
    # The build file is a checked-in source file, not a template the packages script fills in: it
    # reads the version from the environment, and the script is what exports it.  The check follows
    # the value across that boundary rather than looking for a placeholder in either one alone.
    app_build = APP_BUILD.read_text(encoding="utf-8")
    for needle in ("ZH_VERSION_CODE", "ZH_VERSION_NAME", "versionCode", "versionName"):
        if needle not in app_build:
            fail(f"android/app/build.gradle.kts does not read {needle!r}")
    if "@ZH_VERSION" in app_build:
        fail("android/app/build.gradle.kts still holds a @ZH_VERSION placeholder")
    packages = PACKAGES.read_text(encoding="utf-8")
    for needle in ("ZH_VERSION_NAME", "ZH_VERSION_CODE", "export ZH_VERSION",
                   "values-ar", "mipmap-anydpi-v26", "drawable-nodpi"):
        if needle not in packages:
            fail(f"android-packages.sh does not contain {needle!r}")
    if "A gold chevron" in packages:
        fail("android-packages.sh still generates the placeholder chevron icon")

    workflow = WORKFLOW.read_text(encoding="utf-8")
    for needle in ("version_name:", "version_code:", "publish_release:",
                   "contents: write", "gh release create",
                   '--version-code "${ZH_VERSION_CODE}"', '--version-name "${ZH_VERSION_NAME}"'):
        if needle not in workflow:
            fail(f"build-android.yml does not contain {needle!r}")
    validator = VALIDATOR.read_text(encoding="utf-8")
    for needle in ("versionCode='${VERSION_CODE}'", "versionName='${VERSION_NAME}'"):
        if needle not in validator:
            fail(f"validate-android-apk.sh does not verify {needle!r}")


def ebml_id(data: bytes, pos: int, end: int) -> tuple[int, int]:
    """One EBML element id: its first byte keeps the length marker, up to four bytes long."""
    if pos >= end or data[pos] == 0:
        raise ValueError(f"no element id at byte {pos}")
    first = data[pos]
    length = 1
    marker = 0x80
    while not first & marker:
        length += 1
        marker >>= 1
    if pos + length > end:
        raise ValueError(f"truncated element id at byte {pos}")
    return int.from_bytes(data[pos:pos + length], "big"), pos + length


def ebml_size(data: bytes, pos: int, end: int) -> tuple[int, int, bool]:
    """One EBML size: a variable-length integer without its marker, and whether it is "unknown"
    (all value bits set), which is how a streamed Segment can declare itself."""
    if pos >= end or data[pos] == 0:
        raise ValueError(f"no element size at byte {pos}")
    first = data[pos]
    length = 1
    marker = 0x80
    while not first & marker:
        length += 1
        marker >>= 1
    if pos + length > end:
        raise ValueError(f"truncated element size at byte {pos}")
    value = first & (marker - 1)
    unknown = value == marker - 1
    for index in range(1, length):
        value = (value << 8) | data[pos + index]
        unknown = unknown and data[pos + index] == 0xFF
    return value, pos + length, unknown


def ebml_children(data: bytes, start: int, end: int) -> Iterator[tuple[int, int, int]]:
    """Walks one master element, yielding (id, payload start, payload end)."""
    pos = start
    while pos < end:
        element, pos = ebml_id(data, pos, end)
        size, pos, unknown = ebml_size(data, pos, end)
        payload_end = end if unknown else pos + size
        if payload_end > end:
            raise ValueError(f"element {element:#x} runs past its parent")
        yield element, pos, payload_end
        pos = payload_end


def webm_video(path: Path) -> tuple[str, int, int]:
    """The codec and pixel size of a WebM file, from its header alone.

    Only the path the backdrop depends on is walked - Segment > Tracks > TrackEntry > Video, with
    the TrackEntry's CodecID - because nothing here decodes frames: this runs on a host with no
    media stack, and MediaPlayer is what would otherwise be the first reader of the file."""
    data = path.read_bytes()
    segment = None
    for element, start, end in ebml_children(data, 0, len(data)):
        if element == 0x18538067:
            segment = (start, end)
            break
    if segment is None:
        raise ValueError("no Segment element")
    codec, width, height = "", 0, 0
    for element, start, end in ebml_children(data, *segment):
        if element != 0x1654AE6B:
            continue
        for entry, entry_start, entry_end in ebml_children(data, start, end):
            if entry != 0xAE:
                continue
            for field, field_start, field_end in ebml_children(data, entry_start, entry_end):
                if field == 0x86:
                    codec = data[field_start:field_end].decode("ascii", "replace")
                if field != 0xE0:
                    continue
                for video, video_start, video_end in ebml_children(data, field_start, field_end):
                    if video == 0xB0:
                        width = int.from_bytes(data[video_start:video_end], "big")
                    if video == 0xBA:
                        height = int.from_bytes(data[video_start:video_end], "big")
    if not width or not height:
        raise ValueError("no PixelWidth/PixelHeight in the video track")
    return codec, width, height


def check_battle_footage() -> None:
    """The launcher's backdrop ships one cut per window shape, and a compile cannot see either.

    A 16:9 clip shown in a phone's 9:20 window keeps the middle quarter of the frame and stretches
    it across the screen; that is what the upright cut exists to answer. The two files are read here
    rather than decoded, so the check runs wherever the resources are checked, and it reads the
    Kotlin too: a cut nothing selects is a file the APK pays for and nobody sees."""
    for name, upright in (("battle_portrait.webm", True), ("battle_landscape.webm", False)):
        path = RAW / name
        if not path.is_file():
            fail(f"{path.relative_to(ROOT)} is missing; the launcher's backdrop needs it")
            continue
        try:
            codec, width, height = webm_video(path)
        except (OSError, ValueError) as exc:
            fail(f"{path.relative_to(ROOT)} is not a readable WebM: {exc}")
            continue
        if codec != "V_VP9":
            fail(f"{path.relative_to(ROOT)} is {codec or 'not a video track'}, and the backdrop "
                 f"ships VP9")
        if upright and height <= width:
            fail(f"{path.relative_to(ROOT)} is {width}x{height}, and the upright cut is the tall "
                 f"one")
        if upright and abs(width / height - 9 / 20) > 0.01:
            fail(f"{path.relative_to(ROOT)} is {width}x{height}; a phone's window is 9:20")
        if not upright and width <= height:
            fail(f"{path.relative_to(ROOT)} is {width}x{height}, and the sideways cut is the wide "
                 f"one")
    backdrop = BACKDROP.read_text(encoding="utf-8")
    for needle in ("R.raw.battle_portrait", "R.raw.battle_landscape",
                   "Configuration.ORIENTATION_LANDSCAPE"):
        if needle not in backdrop:
            fail(f"BattleBackdrop.kt does not choose its cut with {needle!r}")


def check_boot_intro() -> None:
    """The medallion the launcher opens on, which a compile cannot see either.

    It is one animated WebP drawn over the first frame, so a file that is not a WebP, a still where
    the animation was meant to be, or a scene that no longer agrees with the shipped frames is the
    first thing a player sees and the last thing a build notices. The scene is read too: the frames
    it asks for and the frames in the file are the same number, so the asset cannot drift from the
    script that regenerates it."""
    path = RAW / "splash_intro.webp"
    if not path.is_file():
        fail(f"{path.relative_to(ROOT)} is missing; the launcher opens on it")
        return
    data = path.read_bytes()
    if data[:4] != b"RIFF" or data[8:12] != b"WEBP":
        fail(f"{path.relative_to(ROOT)} is not a WebP")
        return
    frames = data.count(b"ANMF")
    if b"ANIM" not in data or frames < 2:
        fail(f"{path.relative_to(ROOT)} holds no animation ({frames} frame(s))")
    if len(data) > 2 * 1024 * 1024:
        fail(f"{path.relative_to(ROOT)} is {len(data) // 1024} KB; the intro has to stay small "
             f"enough to ship in every APK")
    width = height = 0
    at = data.find(b"VP8X")
    if at < 0:
        fail(f"{path.relative_to(ROOT)} has no extended header, so its size cannot be read")
    else:
        payload = at + 8
        width = int.from_bytes(data[payload + 4:payload + 7], "little") + 1
        height = int.from_bytes(data[payload + 7:payload + 10], "little") + 1
        if abs(width - height) > 1:
            fail(f"{path.relative_to(ROOT)} is {width}x{height}; the medallion is square")
        if width < 480:
            fail(f"{path.relative_to(ROOT)} is {width}px wide; a 3x phone draws it at 600px")
    try:
        scene = SPLASH_SCENE.read_text(encoding="utf-8")
    except OSError as exc:
        fail(f"{SPLASH_SCENE.relative_to(ROOT)} is not readable: {exc}")
    else:
        match = re.search(r"render\(frames=(\d+)", scene)
        if match is None:
            fail(f"{SPLASH_SCENE.relative_to(ROOT)} does not say how many frames it renders")
        elif int(match.group(1)) != frames:
            fail(f"{path.relative_to(ROOT)} holds {frames} frames and "
                 f"{SPLASH_SCENE.relative_to(ROOT)} renders {match.group(1)}")
    try:
        kotlin = SPLASH_INTRO.read_text(encoding="utf-8")
    except OSError as exc:
        fail(f"{SPLASH_INTRO.relative_to(ROOT)} is not readable: {exc}")
        return
    for needle in ("R.raw.splash_intro", "R.string.splash_powered_by", "AnimatedImageDrawable"):
        if needle not in kotlin:
            fail(f"SplashIntro.kt does not reach the intro through {needle!r}")


def main() -> int:
    check_icons()
    check_string_escapes()
    check_localization()
    check_credits_footer()
    check_version_and_release_wiring()
    check_battle_footage()
    check_boot_intro()
    if failures:
        for failure in failures:
            print(f"FAIL: {failure}", file=sys.stderr)
        return 1
    print("Android resources OK: transparent official icon, string escapes, translation parity "
          "across six languages, RTL, credits links, version/release wiring, battle footage cuts, "
          "the boot medallion")
    return 0


if __name__ == "__main__":
    sys.exit(main())
