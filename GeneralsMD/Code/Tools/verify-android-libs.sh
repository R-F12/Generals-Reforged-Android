#!/usr/bin/env bash
#       Copyright 2026 İlyas Akın
#       Additional terms under GNU GPL section 7 apply: see LICENSE.md.
#
#       This program is free software: you can redistribute it and/or modify
#       it under the terms of the GNU General Public License as published by
#       the Free Software Foundation, either version 3 of the License, or
#       (at your option) any later version.
#
#       This program is distributed in the hope that it will be useful,
#       but WITHOUT ANY WARRANTY; without even the implied warranty of
#       MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
#       GNU General Public License for more details.
#
#       You should have received a copy of the GNU General Public License
#       along with this program.  If not, see <http://www.gnu.org/licenses/>.

# Gate for the native libraries that go into the APK.
#
# It exists because -Wl,--no-undefined is not enough on Android: the NDK's libz.so is a
# link-time stub, and its symbol table contains zlib 1.1.4's private tables (_dist_code,
# _length_code) and helpers (_tr_*).  A link that misses trees.o therefore still succeeds,
# leaving a dynamic reference the platform libz does not guarantee; the app then fails at
# start-up with `dlopen failed: cannot locate symbol "_dist_code"`.  This checks the shipped
# objects instead of trusting the link.
#
# usage: verify-android-libs.sh <lib-dir> [backend]
#   backend is the renderer the libraries were built for: VULKAN (default), GLES or UNIFIED.
#   ANDROID_NDK_HOME names the NDK whose llvm-nm/llvm-readelf to use.

set -euo pipefail

say()  { echo "[verify-libs] $1"; }
fail() { echo "[verify-libs] ERROR: $1" >&2; exit 1; }

LIBS_DIR=${1:-}
BACKEND=${2:-VULKAN}
BACKEND=$(printf '%s' "$BACKEND" | tr '[:lower:]' '[:upper:]')
[[ -n "$LIBS_DIR" && -d "$LIBS_DIR" ]] || fail "usage: $0 <lib-dir> [backend]"
case "$BACKEND" in
  VULKAN|GLES|UNIFIED) ;;
  *) fail "backend must be VULKAN, GLES or UNIFIED, got '$BACKEND'" ;;
esac
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the NDK the build used}"

TOOL_BIN=$(find "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt" -maxdepth 2 -type d -name bin 2>/dev/null | head -1)
[[ -n "$TOOL_BIN" ]] || fail "no LLVM toolchain under $ANDROID_NDK_HOME"
NM="$TOOL_BIN/llvm-nm"
READELF="$TOOL_BIN/llvm-readelf"
[[ -x "$NM" && -x "$READELF" ]] || fail "llvm-nm/llvm-readelf not found in $TOOL_BIN"

# zlib 1.1.4's internals.  Z_PREFIX renames the public API but not these.
ZLIB_INTERNAL='^_dist_code$|^_length_code$|^_tr_(init|stored_block|flush_block|align|tally)$'

# The NDK's stable ABI.  Anything else a library needs must be packaged beside it.
PLATFORM_LIBS=' liblog.so libandroid.so libaaudio.so libOpenSLES.so libmediandk.so
 libnativewindow.so libjnigraphics.so libEGL.so libGLESv1_CM.so libGLESv2.so libGLESv3.so
 libvulkan.so
 libz.so libm.so libdl.so libc.so libstdc++.so libc++_shared.so '
PLATFORM_LIBS=" $(echo "$PLATFORM_LIBS" | tr '\n' ' ') "

status=0
shopt -s nullglob
libs=("$LIBS_DIR"/*.so)
shopt -u nullglob
(( ${#libs[@]} > 0 )) || fail "no .so files in $LIBS_DIR"
[[ -f "$LIBS_DIR/libgenerals.so" ]] || { say "ERROR: libgenerals.so missing from $LIBS_DIR"; status=1; }

for so in "${libs[@]}"; do
  name=$(basename "$so")

  # 1. AArch64 only: an x86 or ARM32 object in an arm64-v8a APK is a build-tree mistake.
  hdr=$("$READELF" -h "$so")
  grep -q 'Class:[[:space:]]*ELF64' <<<"$hdr" || { say "ERROR: $name is not ELF64"; status=1; }
  grep -q 'Machine:[[:space:]]*AArch64' <<<"$hdr" || { say "ERROR: $name is not AArch64"; status=1; }
  grep -q 'Type:[[:space:]]*DYN' <<<"$hdr" || { say "ERROR: $name is not a shared object"; status=1; }

  # 2. The NDK's stub (or a stale shared zlib) must never ship: zlib is inside libgenerals.so.
  case "$name" in
    libz.so|liblzhl.so)
      say "ERROR: $name is packaged; zlib and LZH-Light are compiled into libgenerals.so"
      status=1 ;;
  esac

  undef=$("$NM" -D --undefined-only "$so" | awk 'NF{print $NF}' | sed 's/@.*//' | sort -u)
  def=$("$NM" -D --defined-only "$so" | awk 'NF{print $NF}' | sed 's/@.*//' | sort -u)

  # 3. No zlib internal may be left to the platform.
  bad=$(grep -E "$ZLIB_INTERNAL" <<<"$undef" || true)
  if [[ -n "$bad" ]]; then
    say "ERROR: $name leaves zlib internals undefined: $(echo $bad)"
    status=1
  fi

  # 4. No vendored (Z_PREFIX) symbol may be undefined either.
  bad=$(grep -E '^z_' <<<"$undef" || true)
  if [[ -n "$bad" ]]; then
    say "ERROR: $name leaves vendored zlib symbols undefined: $(echo $bad)"
    status=1
  fi

  # 5. And they must not be exported: that would interpose on the platform's own zlib.
  bad=$(grep -E "$ZLIB_INTERNAL" <<<"$def" || true)
  if [[ -n "$bad" ]]; then
    say "ERROR: $name exports zlib internals: $(echo $bad)"
    status=1
  fi

  # 6. Every DT_NEEDED must be packaged or part of the platform ABI.
  needed=$("$READELF" -d "$so" | sed -n 's/.*Shared library: \[\(.*\)\]/\1/p')
  for dep in $needed; do
    [[ -e "$LIBS_DIR/$dep" ]] && continue
    [[ "$PLATFORM_LIBS" == *" $dep "* ]] && continue
    say "ERROR: $name needs $dep, which is neither packaged nor a platform library"
    status=1
  done

  undef_count=$(grep -c . <<<"$undef" || true)
  needed_count=$(grep -c . <<<"$needed" || true)
  say "ok: $name ($needed_count dependencies, $undef_count undefined symbols)"

  # 7. The exported surface.  A C++ symbol in .dynsym names the code inside the library - class,
  # method, template arguments - and is what a reader of the APK sees first.  Nothing outside these
  # libraries resolves a C++ name from them (the launcher calls them through JNI, SDL calls SDL_main
  # through dlsym), so every one of them is an accident of visibility, not an interface.
  #
  # 8. And our own libraries export exactly the names Tools/android-jni-exports.map allows.  This is
  # the check that the version script was actually applied: it fails when the map is missing, when a
  # symbol is added to it by accident, or when a future link drops it.  A third-party library in the
  # same directory - the NDK's libc++_shared.so, whose C++ ABI symbols are the interface - is
  # reported and not limited: it is not ours to change.
  case "$name" in
    libgenerals*.so|libgpuinfo.so)
      cxx_exports=$(grep -E '^_Z' <<<"$def" || true)
      if [[ -n "$cxx_exports" ]]; then
        say "ERROR: $name exports $(grep -c . <<<"$cxx_exports") C++ symbols, e.g.:"
        grep . <<<"$cxx_exports" | head -20 | sed 's/^/    /'
        status=1
      fi
      unexpected=$(grep -Ev '^(Java_.*|JNI_OnLoad|JNI_OnUnload|SDL_main)$' <<<"$def" || true)
      if [[ -n "$unexpected" ]]; then
        say "ERROR: $name exports symbols outside Tools/android-jni-exports.map:"
        grep . <<<"$unexpected" | head -20 | sed 's/^/    /'
        say "  add the symbol to the map if something resolves it by name, or link without it"
        status=1
      fi
      if [[ "$name" == libgenerals*.so ]]; then
        grep -Fxq 'SDL_main' <<<"$def" \
          || { say "ERROR: $name does not export SDL_main; SDLActivity dlsym()s it to start the game"; status=1; }
        # The fork's surface hooks (nativeSurfaceGoing/Back) live in SdlGpuFrame.cpp, which only the
        # SDL_GPU/Vulkan engine compiles.  A GLES engine has none by design and GeneralsSdlActivity
        # ignores their absence, so this hook is required only of a Vulkan engine.  A unified package
        # carries the GLES engine as libgenerals_gles.so beside the Vulkan libgenerals.so.
        if [[ "$BACKEND" == "GLES" || "$name" == *_gles.so ]]; then
          say "  $name: no JNI surface hook expected (GLES engine)"
        else
          grep -q '^Java_com_ports_zerohourreforged_' <<<"$def" \
            || { say "ERROR: $name exports no JNI entry point; the launcher could not call into it"; status=1; }
        fi
      fi
      ;;
    *)
      say "  exported symbols: $(grep -c . <<<"$def" || true) (third-party library, not limited)"
      ;;
  esac

  # 9. Hardening the NDK is expected to give every library.  Reported rather than required, because
  # what the toolchain enables by default is a property of the NDK, not of this repository: a change
  # in it should show up here, in the report the workflow keeps, instead of being discovered later.
  relro=$(grep -c 'GNU_RELRO' <<<"$("$READELF" -l "$so" 2>/dev/null)" || true)
  bind_now=$(grep -cE 'BIND_NOW|FLAGS_1.*NOW' <<<"$("$READELF" -d "$so" 2>/dev/null)" || true)
  ssp=$(grep -c '^__stack_chk_fail' <<<"$undef" || true)
  fortify=$(grep -cE '^__(memcpy|memmove|memset|strcpy|strncpy|strcat|sprintf|snprintf|vsnprintf|read|write)_chk$' <<<"$undef" || true)
  build_id=$(sed -n 's/.*Build ID: //p' <<<"$("$READELF" -n "$so" 2>/dev/null)" | head -1)
  say "  hardening: relro=$([[ $relro -gt 0 ]] && echo yes || echo no) bind_now=$([[ $bind_now -gt 0 ]] && echo yes || echo no) stack_guard=$([[ $ssp -gt 0 ]] && echo yes || echo no) fortify=$([[ $fortify -gt 0 ]] && echo yes || echo no) build_id=${build_id:-none}"
done

(( status == 0 )) || fail "native library verification failed"
say "all native libraries verified"
