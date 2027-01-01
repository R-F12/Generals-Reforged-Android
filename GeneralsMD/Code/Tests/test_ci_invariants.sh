#!/usr/bin/env bash
# Static audit of the Android CI invariants that the task must not regress.
#
# This is not a substitute for a real build: it proves that the workflow still separates the
# renderers, compiles rather than restoring a binary, verifies the source commit, gates the
# release on validation and keeps the mandatory host checks.  It runs in the host-tests job so a
# later YAML edit cannot silently drop one of them.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
WORKFLOW="$ROOT/.github/workflows/build-android.yml"
WARM="$ROOT/.github/workflows/warm-build-cache.yml"
TEST_BUILD="$ROOT/.github/workflows/android-test-build.yml"
ACTION="$ROOT/.github/actions/prepare-android-build/action.yml"
SIGNING_ACTION="$ROOT/.github/actions/android-release-signing/action.yml"
GRADLE_BUILD="$ROOT/android/app/build.gradle.kts"
PACKAGES="$ROOT/GeneralsMD/Code/Tools/android-packages.sh"
VALIDATOR="$ROOT/GeneralsMD/Code/Tools/validate-android-apk.sh"
RELEASE_VERIFIER="$ROOT/GeneralsMD/Code/Tools/verify-release-artifacts.py"
CMAKE="$ROOT/GeneralsMD/Code/CMakeLists.txt"
MAIN="$ROOT/GeneralsMD/Code/Main/AndroidMain.cpp"

failures=0
fail() {
    echo "FAIL: $*" >&2
    failures=$((failures + 1))
}
need() {
    local file=$1 needle=$2 label=$3
    if grep -Fq -- "$needle" "$file"; then
        echo "  ok   ${label}"
    else
        fail "${label}"
    fi
}
forbid() {
    local file=$1 needle=$2 label=$3
    if grep -Fq -- "$needle" "$file"; then
        fail "${label}"
    else
        echo "  ok   ${label}"
    fi
}

for file in "$WORKFLOW" "$WARM" "$TEST_BUILD" "$ACTION" "$SIGNING_ACTION" "$GRADLE_BUILD" "$PACKAGES" "$VALIDATOR" "$RELEASE_VERIFIER" "$CMAKE" "$MAIN"; do
    [ -f "$file" ] || { echo "missing source: $file" >&2; exit 2; }
done

# The old emulator workflow pinned NDK r26d, used the retired build-android.sh path and never
# completed a run.  It must not come back: build-android.yml is the one production pipeline.
if [ -e "$ROOT/.github/workflows/android-ci.yml" ]; then
    fail "the dead android-ci.yml is still present"
else
    echo "  ok   the dead android-ci.yml is gone"
fi

echo "== Workflow structure"
python3 - "$WORKFLOW" <<'PY'
import re
import sys
import yaml

with open(sys.argv[1], encoding="utf-8") as handle:
    workflow = yaml.safe_load(handle)

problems = []

def check(condition, message):
    if not condition:
        problems.append(message)

# PyYAML resolves the YAML 1.1 boolean `on` to True, so the key is True, not "on".
triggers = workflow.get("on")
if triggers is None:
    triggers = workflow.get(True) or {}

def builds_every_branch(value):
    if not isinstance(value, dict):
        return True
    branches = value.get("branches")
    if branches is None:
        return True
    if isinstance(branches, str):
        branches = [branches]
    return "**" in branches

check(builds_every_branch(triggers.get("push")), "push is limited to a fixed branch list")
check(builds_every_branch(triggers.get("pull_request")),
      "pull_request is limited to a fixed branch list")

check(workflow.get("concurrency", {}).get("group") == "${{ github.workflow }}-${{ github.ref }}",
      "concurrency group is not workflow + ref")
check(workflow.get("permissions", {}).get("contents") == "read",
      "top-level permissions are not least-privilege contents: read")

jobs = workflow.get("jobs", {})
build = jobs.get("build", {})
release = jobs.get("release", {})
setup = jobs.get("setup", {})
summary = jobs.get("summary", {})

check("setup" in build.get("needs", []), "build does not depend on setup")
check("setup" in release.get("needs", []) and "build" in release.get("needs", []),
      "release does not depend on setup and build")
check("publish_release == 'true'" in str(release.get("if", "")),
      "release is not gated on an explicit publish_release input")
check(release.get("permissions", {}).get("contents") == "write",
      "release does not request contents: write")
check("write" not in str(build.get("permissions", {})), "build job has write permissions")

build_env = build.get("env", {})
check("build-android-gles" in str(build_env.get("GLES_BUILD_DIR", "")), "GLES build directory is not separate")
check("build-android" in str(build_env.get("VULKAN_BUILD_DIR", "")), "Vulkan build directory is not named")
check("needs.setup.outputs.source_commit" in str(build_env.get("ZH_SOURCE_COMMIT", "")),
      "build does not take the source commit from setup")

# An input interpolated into a shell script is an injection vector; inputs must arrive through env.
for job_name, job in jobs.items():
    for step in job.get("steps", []):
        run = step.get("run", "")
        if isinstance(run, str) and "${{ github.event.inputs" in run:
            problems.append(f"{job_name}: a run block interpolates github.event.inputs directly")

release_run = " ".join(step.get("run", "") for step in release.get("steps", []) if isinstance(step.get("run", ""), str))
check("verify-release-artifacts.py" in release_run, "release does not verify the validation report")
check("--target \"${SOURCE_COMMIT}\"" in release_run, "release does not target the validated commit")
check('--backend "${APK_BACKEND}"' in release_run,
      "release does not verify the report against the APK's own backend")
check("unexpected APK artifact" in release_run, "release does not refuse an APK this run did not build")

# Two build paths, debug and release, chosen by the dispatch input and settled once in setup.
# A push or pull request names no input, so it must land on the debug path, which needs no secret.
build_type_input = ((triggers.get("workflow_dispatch") or {}).get("inputs") or {}).get("build_type") or {}
check(build_type_input.get("default") == "debug",
      "the build type does not default to debug, so a plain run would need the release key")
check(set(build_type_input.get("options") or []) == {"debug", "release"},
      "the build type input does not offer exactly debug and release")
setup_outputs = setup.get("outputs", {})
for published in ("build_type", "variant", "apk_suffix"):
    check(published in setup_outputs, f"setup does not publish {published}")
check("build_type" in str(release.get("if", "")),
      "the release job does not require the release build path")
check("'release'" in str(release.get("if", "")),
      "the release job does not name the release build path")

build_env = build.get("env", {})
check("needs.setup.outputs.variant" in str(build_env.get("ZH_ANDROID_VARIANT", "")),
      "build does not take the Gradle variant from setup")
check("needs.setup.outputs.build_type" in str(build_env.get("ZH_BUILD_TYPE", "")),
      "build does not take the build path from setup")

build_steps = build.get("steps", [])
variant_runs = [step.get("run", "") for step in build_steps if isinstance(step.get("run", ""), str)]
check(any('--variant "${ZH_ANDROID_VARIANT}"' in run for run in variant_runs),
      "build does not hand the Gradle variant to the packaging script")

# The signing key is prepared only on the release path; the debug path must never ask for a secret,
# or a fork's pull request - which has none - could not build at all.
signing_steps = [step for step in build_steps
                 if "android-release-signing" in str(step.get("uses", ""))]
check(len(signing_steps) == 1, "build does not prepare the release signing key exactly once")
check(bool(signing_steps) and "build_type == 'release'" in str(signing_steps[0].get("if", "")),
      "the signing key is prepared without the release-path condition")
check(bool(signing_steps) and "ANDROID_KEYSTORE_BASE64" in str(signing_steps[0].get("with", {})),
      "the signing step does not read the keystore secret")

check(any("APK_BACKEND" in str(step.get("env", {})) for step in summary.get("steps", [])),
      "summary does not report which APK this run produced")

# One job, one app.  A matrix - the whole pipeline once per renderer - rebuilt the checkout, the
# SDK/NDK, the vendored sources, the Kotlin validation and the packaging for each renderer; the
# renderers are two native builds inside one job now, and the APK carries both engines.
check("unified" not in jobs, "the separate unified packaging job is back: one job packages the app")
check("strategy" not in build, "build runs as a matrix again; it must be one job")
check(set(jobs) == {"setup", "host-tests", "build", "release", "summary"},
      f"unexpected jobs: {sorted(jobs)}")
for engine_output in ("build_vulkan", "build_gles", "apk_backend", "apk_file"):
    check(engine_output in setup_outputs, f"setup does not publish {engine_output}")
for engine_env in ("BUILD_VULKAN", "BUILD_GLES", "APK_BACKEND"):
    check(engine_env in build_env, f"build does not read {engine_env}")

build_runs = " ".join(step.get("run", "") for step in build_steps
                      if isinstance(step.get("run", ""), str))
check("build_engine VULKAN" in build_runs and "build_engine GLES" in build_runs,
      "build does not compile both engines in the one job")
# The two engines are independent CMake trees, so they compile at the same time and the step joins
# them: one lane per renderer, each started in the background and waited for.  A step that compiled
# them one after the other would leave the machine idle for every phase that does not saturate it.
check("build_engine VULKAN \"${VULKAN_BUILD_DIR}\" &" in build_runs
      and "build_engine GLES \"${GLES_BUILD_DIR}\" &" in build_runs,
      "the two engines are compiled one after the other instead of at the same time")
check("wait \"${PIDS[$index]}\"" in build_runs,
      "the build step does not wait for the lanes it started")
# The compiler budget is divided between the lanes, not handed to each: two builds must not put
# twice the jobs on one machine.
check("--parallel \"${ZH_BUILD_JOBS_PER_ENGINE}\"" in build_runs,
      "each lane gets the whole job budget instead of its share")
check("zh_split_build_jobs" in build_runs, "the build does not split the budget between the lanes")
check("getconf _NPROCESSORS_ONLN" in build_runs, "the runner's CPU count is not read")
check("--extra-engine-library" in build_runs and "--extra-engine-renderer GLES" in build_runs,
      "the APK is not packaged with the second engine")
check('--backend "${APK_BACKEND}"' in build_runs,
      "the APK is not validated against the package it actually is")
check("--gles-build-dir" in build_runs,
      "the unified package's GLES engine is not tied to this run's build tree")
check(build_runs.count("compileReleaseKotlin") == 1,
      "the Kotlin validation runs more than once per run")
check(build_runs.count(":app:dependencies") == 1,
      "the offline dependency resolution runs more than once per run")
check(build_runs.count("--target generals zh_overlay") == 1,
      "the native build command is written out more than once")

# The verifier is a repository file, not an artifact.  The release job must check it out, and the
# checkout must precede the step that runs it (and the artifact downloads, which checkout would
# otherwise clean away).
release_steps = release.get("steps", [])
checkout_steps = [i for i, step in enumerate(release_steps)
                  if str(step.get("uses", "")).startswith("actions/checkout@")]
verify_steps = [i for i, step in enumerate(release_steps)
                if "verify-release-artifacts.py" in str(step.get("run", ""))]
check(bool(checkout_steps), "release does not check out the verifier script")
check(bool(checkout_steps) and bool(verify_steps) and min(checkout_steps) < min(verify_steps),
      "release runs the verifier before checking it out")

step_names = [step.get("name", "") for step in build.get("steps", [])]
for required in ("Validate the APK", "Verify offline dependency resolution and Kotlin compilation"):
    check(any(required in name for name in step_names), f"build job is missing the step: {required}")

retention = {}
for step in build.get("steps", []):
    with_block = step.get("with", {}) or {}
    name = with_block.get("name", "")
    if name:
        retention[name] = with_block.get("retention-days")
for name, days in retention.items():
    if "-arm64-v8a" in name or "validation-report" in name or "unstripped" in name:
        check(days == 7, f"{name} retention is {days}, expected 7")
    elif "logs" in name:
        check(days == 5, f"{name} retention is {days}, expected 5")

host_steps = [step.get("name", "") for step in jobs.get("host-tests", {}).get("steps", [])]
for required in ("GLES host suite", "Android storage", "Vulkan probe", "render size host tests",
                 "adaptive parallelism tests", "APK validator tests", "control bar's buttons",
                 "CI invariants"):
    check(any(required in name for name in host_steps), f"host-tests is missing: {required}")

check("always()" in str(summary.get("if", "")), "summary is not an always() job")

# A job that reads an output its dependency does not publish, or a step id no step defines,
# resolves to an empty string in the run and fails somewhere unrelated - or worse, packages
# nothing and still passes its own checks.
for job_name, job in jobs.items():
    text = yaml.dump(job)
    for reference in sorted(set(re.findall(r"needs\.setup\.outputs\.([a-z_]+)", text))):
        check(reference in setup_outputs,
              f"{job_name} reads setup output {reference}, which setup does not publish")
    defined_ids = {step.get("id") for step in job.get("steps", []) if step.get("id")}
    for reference in sorted(set(re.findall(r"steps\.([a-z_-]+)\.outputs", text))):
        check(reference in defined_ids,
              f"{job_name} reads steps.{reference}.outputs, which no step in it defines")

if problems:
    for problem in problems:
        print("FAIL:", problem, file=sys.stderr)
    raise SystemExit(1)
print("  ok   workflow structure, permissions, release gate and host checks")
PY
if [ "$?" -ne 0 ]; then
    failures=$((failures + 1))
fi

echo "== Workflow security"
python3 - "$ROOT/.github/workflows" <<'PY'
import glob
import os
import sys

import yaml

problems = []
for name in ("build-android.yml", "warm-build-cache.yml", "android-test-build.yml"):
    path = os.path.join(sys.argv[1], name)
    with open(path, encoding="utf-8") as handle:
        workflow = yaml.safe_load(handle)
    name = os.path.basename(path)
    triggers = workflow.get("on")
    if triggers is None:
        triggers = workflow.get(True) or {}
    if "pull_request_target" in triggers:
        problems.append(f"{name}: uses pull_request_target")
    for job_name, job in (workflow.get("jobs") or {}).items():
        for step in job.get("steps") or []:
            if str(step.get("uses", "")).startswith("actions/checkout@"):
                with_block = step.get("with") or {}
                if with_block.get("persist-credentials") is not False:
                    problems.append(f"{name}:{job_name}: checkout persists credentials")
                # A pinned ref would build a branch other than the one that triggered the run.
                if with_block.get("ref"):
                    problems.append(f"{name}:{job_name}: checkout pins a ref")
            run = step.get("run", "")
            if not isinstance(run, str):
                continue
            for marker in ("${{ github.event.inputs", "${{ github.head_ref", "${{ github.event.pull_request"):
                if marker in run:
                    problems.append(f"{name}:{job_name}: run block interpolates {marker}")
if problems:
    for problem in problems:
        print("FAIL:", problem, file=sys.stderr)
    raise SystemExit(1)
print("  ok   no input interpolation, no pull_request_target, no pinned checkout ref, credentials not persisted")
PY
if [ "$?" -ne 0 ]; then
    failures=$((failures + 1))
fi

echo "== Cache correctness"
# The vendor cache must hold only the sources vendor.sh downloads.  The whole Libraries/Source
# tree includes WWVegas and the rest of the engine, and restoring it would put older engine
# sources over the commit being built.  The version prefixes are bumped whenever the cached set
# changes, so an older whole-tree cache cannot be restored under the new key.
forbid "$ACTION" 'path: GeneralsMD/Code/Libraries/Source' "the vendor cache no longer stores the whole engine tree"
forbid "$ACTION" 'GeneralsMD/Code/Libraries/Source/WWVegas' "the vendor cache no longer stores the engine source tree"
need "$ACTION" 'GeneralsMD/Code/Libraries/Source/SDL3' "the vendor cache still stores the downloaded SDL3 source"
need "$ACTION" 'android-vendor-v2-' "the vendor cache key is bumped for the narrowed set"
need "$ACTION" 'rel-cxx17-v4-' "the compiler cache key is bumped for the narrowed set"
need "$ACTION" 'git checkout -- GeneralsMD/Code/Libraries/Source' "the vendor cache restores tracked files"
forbid "$ACTION" 'git checkout -- GeneralsMD/Code/Libraries/Source/WWVegas' "the vendor cache no longer restores only WWVegas"

# Every cache here is restored by the action and saved by the caller.  A save performed by
# actions/cache itself runs only when the whole job succeeds, so a build that fails at the link
# would keep nothing - which is what left this pipeline compiling from scratch on every run.
forbid "$ACTION" 'uses: actions/cache@v4' "the action never saves a cache itself"
need "$ACTION" 'uses: actions/cache/restore@v4' "the action restores the caches"
need "$WORKFLOW" 'uses: actions/cache/save@v4' "the production build saves the caches itself"
need "$WORKFLOW" "always() && steps.cache-save.outputs.ccache == 'true'" "the compiler cache is saved on every exit path"
need "$WORKFLOW" 'steps.android-caches.outputs.ccache-key' "the compiler cache is saved under the key the restore published"
# The SDK tree is only saved once the installer finished it: a half-installed toolchain would be
# restored by the next run and handed to the compiler.
need "$ACTION" '.zh-cache-complete' "the SDK cache carries a completion marker"
need "$ACTION" 'rm -rf "${SDK_ROOT}"' "an incomplete SDK cache is thrown away instead of used"
need "$ACTION" 'Check the restored vendored dependencies' "an incomplete vendor cache is detected"

echo "== Cache separation"
python3 - "$ROOT/.github" <<'PY'
import glob
import os
import sys

import yaml

ROOT = sys.argv[1]
VENDOR = "GeneralsMD/Code/Libraries/Source/"
# Restore and save are separate actions now, and both name the path they move.
CACHE_ACTIONS = ("actions/cache@", "actions/cache/restore@", "actions/cache/save@")
ALLOWED_VENDOR = (
    VENDOR + "SDL3",
    VENDOR + "miniaudio",
    VENDOR + "glslang",
    VENDOR + "SPIRV-Cross",
    VENDOR + "SDL_shadercross",
    VENDOR + "freetype",
    VENDOR + "mbedtls",
    VENDOR + "GameSpy",
    VENDOR + "Compression/ZLib",
    VENDOR + "Compression/LZHCompress/CompLibHeader",
    VENDOR + "Compression/LZHCompress/CompLibSource",
)
FORBIDDEN = (
    "build-android",
    "build-macos",
    "artifacts",
    "libgenerals",
    "android/app/build",
    "jniLibs",
    "Run/",
    "WWVegas",
)

problems = []

def steps(document):
    for job in (document.get("jobs") or {}).values():
        yield from (job.get("steps") or [])
    yield from ((document.get("runs") or {}).get("steps") or [])

def uses(document, prefix):
    return any(str(step.get("uses", "")).startswith(prefix) for step in steps(document))

def cached_paths(document):
    for step in steps(document):
        if not str(step.get("uses", "")).startswith(CACHE_ACTIONS):
            continue
        path = (step.get("with") or {}).get("path")
        if isinstance(path, str):
            for line in path.splitlines():
                line = line.strip()
                if line:
                    yield line

for path in sorted(glob.glob(os.path.join(ROOT, "workflows", "*.yml"))
                   + glob.glob(os.path.join(ROOT, "actions", "*", "action.yml"))):
    with open(path, encoding="utf-8") as handle:
        document = yaml.safe_load(handle) or {}
    name = os.path.relpath(path, ROOT)
    # A workflow that restores the shared caches must also store them: with the action's save gone,
    # a caller that only restores never fills a cache and the next run pays for everything again.
    if uses(document, "./.github/actions/prepare-android-build") and not uses(document, "actions/cache/save@"):
        problems.append(f"{name}: restores the build caches but never saves them")
    for cached in cached_paths(document):
        for forbidden in FORBIDDEN:
            if forbidden in cached:
                problems.append(f"{name}: caches build output or engine source ({cached})")
        if cached == VENDOR.rstrip("/"):
            problems.append(f"{name}: caches the whole engine source tree ({cached})")
        if cached.startswith(VENDOR):
            allowed = any(cached == allowed_path or cached.startswith(allowed_path + "/")
                          for allowed_path in ALLOWED_VENDOR)
            ffmpeg_archive = cached.startswith(VENDOR + "FFmpeg/") and (
                "*.tar.xz" in cached or cached.endswith(".tar.xz"))
            if not allowed and not ffmpeg_archive:
                problems.append(f"{name}: caches a non-dependency engine path ({cached})")

if problems:
    for problem in problems:
        print("FAIL:", problem, file=sys.stderr)
    raise SystemExit(1)
print("  ok   caches hold tools and downloaded dependencies, not engine build outputs")
PY
if [ "$?" -ne 0 ]; then
    failures=$((failures + 1))
fi

echo "== Clean build trees"
# Every workflow that compiles something must start from a clean output directory.  A restored
# cache must never stand in for the commit being built, and a reused runner must not ship an
# object, class or APK left by an earlier run.
need "$WORKFLOW" 'Start from a clean native build tree' "the production build clears its native tree"
need "$WORKFLOW" 'rm -rf "${VULKAN_BUILD_DIR}" "${GLES_BUILD_DIR}" android/app/build artifacts logs' "the production build clears both native trees and its outputs"
need "$WARM" 'Start from a clean native build tree' "the warm build clears its native tree"
need "$WARM" 'rm -rf app/build' "the warm build clears the Gradle build directory"
need "$TEST_BUILD" 'Start from a clean launcher build tree' "the test build clears its launcher tree"

echo "== Native build identity and renderer isolation"
need "$PACKAGES" 'verify_native_identity' "packaging verifies the native identity section"
need "$PACKAGES" '.zh_build' "packaging reads the .zh_build section"
forbid "$PACKAGES" 'grep -aq "$SOURCE_COMMIT"' "packaging no longer greps for the bare commit"
need "$CMAKE" 'ZH_BUILD_RENDERER=' "CMake embeds the renderer in the native build"
need "$CMAKE" 'ZH_BUILD_COMMIT=' "CMake embeds the source commit in the native build"
need "$MAIN" 'section(".zh_build")' "the native metadata lives in an explicit section"
need "$VALIDATOR" 'verify_native_metadata' "the APK validator verifies the metadata section"
need "$VALIDATOR" 'ELF Build ID' "the validator records ELF Build IDs"
need "$VALIDATOR" 'SHA-256' "the validator records SHA-256 hashes"

echo "== Build commands"
need "$WORKFLOW" 'ZH_BUILD_JOBS' "the native build uses the adaptive job count"
forbid "$WORKFLOW" '--parallel 4' "the fixed --parallel 4 is gone"
need "$WORKFLOW" 'ZH_BUILD_VERBOSE' "verbose diagnostics are configurable"
need "$WORKFLOW" '--offline' "offline dependency validation remains"
need "$WORKFLOW" 'compileReleaseKotlin' "Kotlin compilation validation remains"
need "$PACKAGES" 'testReleaseUnitTest' "Gradle unit tests remain"
need "$VALIDATOR" 'verify-android-themes.py' "theme validation remains"
need "$VALIDATOR" 'verify-android-libs.sh' "native-library validation remains"
need "$WORKFLOW" 'android-verify-gles-elf.sh' "GLES ELF isolation remains"
need "$VALIDATOR" 'NativeVulkanProbe' "Vulkan probe validation remains"
need "$VALIDATOR" 'libgenerals_gles.so' "the APK validator checks a unified package's second engine"
need "$WORKFLOW" 'validate-android-apk.sh' "the workflow calls the extracted APK validator"
need "$RELEASE_VERIFIER" 'physical_device_tested' "the release gate refuses a device-testing claim"

echo "== The two build paths sign differently"
# debug: the checked-in key, no secret.  release: the repository's key, checked before it is used,
# and never replaced by the debug key.  These are greps because each is one line in one file; the
# structural checks above prove the workflow wires them in.
need "$WORKFLOW" 'uses: ./.github/actions/android-release-signing' "the workflow uses the release signing action"
need "$WORKFLOW" 'secrets.ANDROID_KEYSTORE_BASE64' "the workflow reads the keystore secret"
need "$WORKFLOW" 'secrets.ANDROID_KEYSTORE_PASSWORD' "the workflow reads the store password secret"
need "$WORKFLOW" 'secrets.ANDROID_KEY_ALIAS' "the workflow reads the key alias secret"
need "$WORKFLOW" 'secrets.ANDROID_KEY_PASSWORD' "the workflow reads the key password secret"
need "$SIGNING_ACTION" 'base64 --decode' "the signing action decodes the keystore secret"
need "$SIGNING_ACTION" 'keytool -list -v -keystore' "the signing action opens the key before Gradle uses it"
need "$SIGNING_ACTION" 'RUNNER_TEMP' "the decoded keystore lives outside the workspace"
need "$SIGNING_ACTION" 'ZH_REQUIRE_RELEASE_SIGNING=true' "the release path refuses the debug-key fallback"
need "$PACKAGES" 'assembleDebug' "the debug path builds the Gradle debug variant"
need "$PACKAGES" 'assembleRelease' "the release path builds the Gradle release variant"
need "$PACKAGES" 'apksigner' "packaging checks the APK's signer certificate"
need "$PACKAGES" 'ZH_REQUIRE_RELEASE_SIGNING' "packaging refuses a release without its key"
need "$GRADLE_BUILD" 'ZH_RELEASE_STORE_FILE' "Gradle reads the release keystore from the environment"
need "$GRADLE_BUILD" 'ZH_REQUIRE_RELEASE_SIGNING' "Gradle refuses an incomplete signing key"
need "$GRADLE_BUILD" 'signingConfigs.findByName("release")' "the release variant prefers the release key"

echo "== Language masters reach the APK"
# A language the game offers is a Data/<Language>/Generals.str, and the only way it gets into the
# APK is stage-overlay.sh's copy line: assets/Assets/Data/<Language>/Generals.str, which AndroidMain
# extracts to <internal>/Assets.  A master added without its copy line would be a language the
# options list offers and the game answers in English.
STAGE="$ROOT/GeneralsMD/Code/Tools/stage-overlay.sh"
for master in "$ROOT"/GeneralsMD/Code/Data/*/Generals.str; do
    language=$(basename "$(dirname "$master")")
    if grep -Eq -- "^[[:space:]]+copy $language Data/$language\$" "$STAGE"; then
        echo "  ok   Data/$language/Generals.str is staged into assets/Assets"
    else
        fail "Data/$language/Generals.str is not staged by stage-overlay.sh: the APK would not carry it"
    fi
done

echo "== The stack walk needs no API 33"
# bionic only declares execinfo's backtrace() from API 33, and the APK installs on Android 10 (API
# 29): a direct call is a machine build that does not compile, which is exactly what run 52544260075
# shipped.  Every walk goes through Common/Backtrace.h's zh_backtrace(), which uses the NDK's
# unwinder below 33.
BACKTRACE_H="$ROOT/GeneralsMD/Code/GameEngine/Include/Common/Backtrace.h"
if [ -f "$BACKTRACE_H" ]; then
    echo "  ok   Common/Backtrace.h exists"
else
    fail "Common/Backtrace.h is missing"
fi
need "$BACKTRACE_H" "__ANDROID_API__ < 33" "the walk knows bionic has execinfo only from API 33"
need "$BACKTRACE_H" "_Unwind_Backtrace" "the walk below API 33 uses the NDK's unwinder"
DIRECT=$(grep -rIn --include=*.c --include=*.cpp --include=*.h --include=*.hpp "backtrace(" \
    "$ROOT/GeneralsMD/Code/GameEngine" "$ROOT/GeneralsMD/Code/GameEngineDevice" \
    "$ROOT/GeneralsMD/Code/Main" 2>/dev/null \
    | grep -v "zh_backtrace(" | grep -v "Common/Backtrace.h" || true)
if [ -z "$DIRECT" ]; then
    echo "  ok   no source calls backtrace() directly"
else
    echo "$DIRECT" >&2
    fail "a source calls backtrace() directly: bionic has it from API 33 only"
fi

echo "== Protection runs with the build"
# R8, the resource shrinker, the NDK strip and the verifier are four separate steps, and dropping
# any one of them ships a release that reads like its own source: unrenamed classes, unused
# resources, and an ELF with the engine's symbol names.  Each is asserted here because none of
# them is exercised by the debug path CI builds by default.
PROGUARD_RULES="$ROOT/android/app/proguard-rules.pro"
if [ -f "$PROGUARD_RULES" ]; then
    echo "  ok   android/app/proguard-rules.pro exists"
else
    fail "android/app/proguard-rules.pro is missing: R8 would rename the JNI contract"
fi
need "$GRADLE_BUILD" 'isMinifyEnabled = true' "the release variant is minified"
need "$GRADLE_BUILD" 'isShrinkResources = true' "the release variant shrinks resources"
need "$GRADLE_BUILD" 'proguard-android-optimize.txt' "the release variant runs R8's optimiser"
need "$GRADLE_BUILD" 'proguard-rules.pro' "the release variant reads the keep rules"
need "$GRADLE_BUILD" 'isMinifyEnabled = false' "the debug variant stays unminified"
# The names the native side and the manifest resolve as strings: one keep per contract, no package
# keep for the launcher itself, which is what makes the obfuscation worth anything.
need "$PROGUARD_RULES" '-keep class com.ports.zerohourreforged.GeneralsSdlActivity' \
    "the JNI contract class is kept"
need "$PROGUARD_RULES" '-keep class com.ports.zerohourreforged.NativeActivity' \
    "the game activity the engine resolves is kept"
# A blanket keep would leave every launcher class named and every unused one in the DEX, which is
# the opposite of what this configuration is for.  Matched as a rule line, not as text: the file
# explains in a comment why it is absent.
BLANKET=$(grep -E '^[[:space:]]*-keep[a-z,]*[[:space:]]+class[[:space:]]+com\.ports\.zerohourreforged\.\*\*' \
    "$PROGUARD_RULES" || true)
if [ -z "$BLANKET" ]; then
    echo "  ok   the launcher is not kept whole"
else
    echo "$BLANKET" >&2
    fail "a blanket keep of com.ports.zerohourreforged keeps every launcher class by name"
fi
# The native side: strip the staged copies, prove the sections are gone, then check the shipped
# bytes.  The unstripped library is archived separately, so nothing is lost by refusing.
need "$PACKAGES" 'llvm-strip' "packaging strips the staged libraries"
need "$PACKAGES" '--strip-unneeded' "the strip keeps what the loader needs and nothing else"
need "$PACKAGES" '.debug_info' "packaging refuses a library that still carries debug info"
need "$PACKAGES" '.symtab' "packaging refuses a library that still carries its symbol table"
need "$PACKAGES" 'verify-android-libs.sh' "packaging verifies the shipped native libraries"
need "$PACKAGES" 'verify-android-protection.py' "packaging verifies R8's result on the real APK"
need "$PACKAGES" '--mapping' "the verifier reads the release mapping"
need "$PACKAGES" 'mapping.txt' "the mapping is the release build's own"
need "$PACKAGES" 'no R8 mapping in' "a release without a mapping is refused"

echo
if [ "$failures" -ne 0 ]; then
    echo "CI invariant audit FAILED (${failures})" >&2
    exit 1
fi
echo "CI invariant audit OK"
