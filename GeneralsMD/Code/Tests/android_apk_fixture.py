#!/usr/bin/env python3
"""Build a synthetic APK and build tree for the validate-android-apk.sh negative tests.

The host CI has no Android SDK or NDK, so the fixture is a ZIP with the same entries the real
packager produces, plus plain-text "ELF" files.  The test supplies stub aapt/readelf/nm tools that
read those markers; the validator's own decision logic is what is under test.  Every mutation is
opt-in through an environment variable so a baseline fixture passes all checks.

Usage: android_apk_fixture.py <out-dir> <VULKAN|GLES|UNIFIED> <40-char-commit>

UNIFIED builds the fixture for one APK carrying both engines: the Vulkan package exactly as
VULKAN builds it, plus libgenerals_gles.so from a second build tree (<out-dir>/build-gles), which
is the path --gles-build-dir is given.
"""

import hashlib
import os
import sys
import zipfile

BUILD_ID = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
JNI_SYMBOL = "Java_com_ports_zerohourreforged_NativeVulkanProbe_nativeEnumerate"


def flag(name):
    return os.environ.get(name) == "1"


def fake_lib(name, needed, symbols, renderer, commit, with_section=True,
             load_aligns="0x4000,0x4000"):
    lines = [
        "FAKE-ELF",
        "NAME=" + name,
        "LOADALIGN=" + load_aligns,
        "MACHINE=AArch64",
        "CLASS=ELF64",
        "TYPE=DYN",
        "BUILDID=" + BUILD_ID,
        "NEEDED=" + ",".join(needed),
        "SYMBOLS=" + ",".join(symbols),
        "ZH_COMMIT=" + commit,
        "ZH_RENDERER=" + renderer,
    ]
    if with_section:
        lines.append("SECTION=.zh_build")
    return ("\n".join(lines) + "\n").encode()


def main():
    outdir, backend, commit = sys.argv[1], sys.argv[2].upper(), sys.argv[3]
    build_dir = os.path.join(outdir, "build")
    gles_build_dir = os.path.join(outdir, "build-gles")
    apk_dir = os.path.join(outdir, "apk")
    os.makedirs(build_dir, exist_ok=True)
    os.makedirs(apk_dir, exist_ok=True)

    # The unified fixture is the Vulkan one plus a second engine: the primary keeps every rule a
    # Vulkan package has, so the backend the platform sees is vulkan.
    unified = backend == "UNIFIED"
    primary = "VULKAN" if unified else backend

    native_commit = "f" * 40 if flag("MUT_WRONG_NATIVE_COMMIT") else commit
    section = not flag("MUT_MISSING_SECTION")

    needed = ["libc.so", "libm.so", "libGLESv3.so", "libEGL.so"]
    if primary == "VULKAN":
        needed.append("libvulkan.so")
    if flag("MUT_GLES_VULKAN_DEP"):
        needed.append("libvulkan.so")
    if flag("MUT_GLES_DXVK_DEP"):
        needed.append("libdxvk_d3d9.so")

    # Android 15's 16 KB pages: a LOAD segment under 0x4000 is the "PAD segment not aligned"
    # install failure, so the fixture can hand the validator one.
    main_aligns = "0x4000,0x1000" if flag("MUT_SMALL_PAGE_ALIGN") else "0x4000,0x4000"
    main_lib = fake_lib("libgenerals.so", needed, ["SDL_main"], primary, native_commit, section,
                        main_aligns)
    cxx_lib = fake_lib("libc++_shared.so", ["libc.so", "libm.so", "libdl.so"], [], primary, native_commit, section)
    probe_symbols = [] if flag("MUT_MISSING_JNI") else [JNI_SYMBOL]
    gpu_lib = fake_lib("libgpuinfo.so", ["libvulkan.so", "libc.so"], probe_symbols, primary, native_commit, section)

    gles_lib = None
    if unified:
        gles_commit = "e" * 40 if flag("MUT_WRONG_GLES_COMMIT") else commit
        gles_renderer = "VULKAN" if flag("MUT_GLES_ENGINE_WRONG_RENDERER") else "GLES"
        gles_lib = fake_lib("libgenerals_gles.so", ["libc.so", "libm.so", "libGLESv3.so", "libEGL.so"],
                            ["SDL_main"], gles_renderer, gles_commit, section)
        os.makedirs(gles_build_dir, exist_ok=True)
        stale = b"stale\n" if flag("MUT_STALE_GLES_ENGINE") else gles_lib
        with open(os.path.join(gles_build_dir, "libgenerals_gles.so"), "wb") as handle:
            handle.write(stale)

    with open(os.path.join(build_dir, "libgenerals.so"), "wb") as handle:
        handle.write(main_lib)

    main_sha = hashlib.sha256(main_lib).hexdigest()
    identity_backend = "gles" if flag("MUT_WRONG_IDENTITY_BACKEND") else primary.lower()
    identity = (
        "backend=" + identity_backend + "\n"
        "native=zh-renderer=" + identity_backend + "\n"
        "cmake=" + primary + "\n"
        "library=libgenerals.so\n"
        "commit=" + commit + "\n"
        "elf_build_id=" + BUILD_ID + "\n"
        "build_sha256=" + main_sha + "\n"
        "packaged_sha256=" + main_sha + "\n"
    )

    version_code = "2" if flag("MUT_WRONG_VERSION") else "1"
    launchable = "" if flag("MUT_MISSING_LAUNCHABLE") else (
        "launchable-activity: name='com.ports.zerohourreforged.SetupActivity'  label='' icon=''\n"
    )
    min_sdk = "31" if flag("MUT_WRONG_MIN_SDK") else "29"
    target_sdk = "31" if flag("MUT_WRONG_TARGET_SDK") else "34"
    badging = (
        "package: name='com.ports.zerohourreforged' versionCode='" + version_code + "' versionName='1.0'\n"
        "sdkVersion:'" + min_sdk + "'\n"
        "targetSdkVersion:'" + target_sdk + "'\n"
        + launchable +
        "uses-feature: name='android.hardware.vulkan.version'\n"
    )

    components = ["SetupActivity", "NativeActivity", "CompatibilityActivity"]
    if flag("MUT_MISSING_COMPONENT"):
        components.remove("CompatibilityActivity")
    xmltree = "E: manifest (line=1)\n"
    for component in components:
        xmltree += (
            "  E: activity (line=2)\n"
            "    A: android:name(0x01010003)=\"com.ports.zerohourreforged." + component + "\"\n"
        )
    xmltree += "  E: process (line=3)\n    A: android:name(0x01010003)=\":game\"\n"

    permissions = "uses-permission: name='android.permission.MANAGE_EXTERNAL_STORAGE'\n"
    if not flag("MUT_MISSING_LEGACY_STORAGE"):
        cap = "" if flag("MUT_UNCAPPED_LEGACY_STORAGE") else " maxSdkVersion='29'"
        permissions += (
            "uses-permission: name='android.permission.READ_EXTERNAL_STORAGE'" + cap + "\n"
            "uses-permission: name='android.permission.WRITE_EXTERNAL_STORAGE'" + cap + "\n"
        )

    apk = os.path.join(apk_dir, "ZeroHourReforged.apk")
    with zipfile.ZipFile(apk, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("AndroidManifest.xml", b"manifest")
        archive.writestr("classes.dex", b"dex")
        if not flag("MUT_MISSING_IDENTITY"):
            archive.writestr("assets/renderer-identity.txt", identity)
        archive.writestr("lib/arm64-v8a/libc++_shared.so", cxx_lib)
        if not flag("MUT_MISSING_MAIN"):
            archive.writestr("lib/arm64-v8a/libgenerals.so", main_lib)
        if primary == "VULKAN" and not flag("MUT_MISSING_PROBE"):
            archive.writestr("lib/arm64-v8a/libgpuinfo.so", gpu_lib)
        if gles_lib is not None and not flag("MUT_MISSING_GLES_ENGINE"):
            archive.writestr("lib/arm64-v8a/libgenerals_gles.so", gles_lib)
        if flag("MUT_WRONG_ABI"):
            archive.writestr("lib/x86_64/libgenerals.so", main_lib)

    with open(apk + ".badging", "w", encoding="utf-8") as handle:
        handle.write(badging)
    with open(apk + ".xmltree", "w", encoding="utf-8") as handle:
        handle.write(xmltree)
    with open(apk + ".permissions", "w", encoding="utf-8") as handle:
        handle.write(permissions)


if __name__ == "__main__":
    main()
