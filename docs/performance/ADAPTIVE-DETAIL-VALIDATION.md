# Adaptive detail governor: validation

Four words are used strictly below, and they are not interchangeable:

| Status | Meaning |
|---|---|
| **Implemented** | the code is written and in this branch |
| **Build Verified** | a compiler has built it in the configuration named |
| **Host Tested** | a test ran it on this machine and asserted the behaviour |
| **Device Verified** | it ran on a phone and the numbers were measured there |

A successful build is not evidence of performance, and a host test with a scripted frame time is not evidence
of what a phone does. Nothing in this document claims Device Verified.

## 1. Status

| Item | Implemented | Build Verified | Host Tested | Device Verified |
|---|---|---|---|---|
| `Common/AdaptiveDetailGovernor.{h,cpp}` (ladder, bands, dwells, trial, suspension, diagnostics, switch) | yes | yes - `g++ -std=c++17 -Wall -Wextra -Werror`, and the same source inside the test binary | yes - 23 cases, 6326 checks | no |
| `FramePacer::last_pass_ms` reporting no measurement as 0 | yes | yes - header-only change compiled by the test binary | yes - the "did not measure a pass" case | no |
| `W3DDisplay::draw` feeding the pacer's three numbers, and suspending the other pictures | yes | **no** - needs the Android/engine build | no - source checks only | no |
| `W3DScene::chooseLODByScreenSize` reading `model_area_scale()` | yes | **no** - same | no - source checks only | no |
| `W3DDisplay::reset` starting a new match at the player's own detail | yes | **no** - same | no - source checks only | no |
| `SdlGameEngine` naming the backend in the log line | yes | **no** - same | no - source checks only | no |
| `GameEngine` installing the log sink | yes | **no** - same | no - source checks only | no |
| GLES arm64-v8a build | unchanged by design | **no** - no Android SDK/NDK in this environment | - | no |
| Vulkan arm64-v8a build | unchanged by design | **no** - same | - | no |
| 16 KB page alignment of APK and ELF | unchanged by design | **no** - same | - | no |
| GPU timing | **not implemented** (see the audit, section 7) | - | - | - |
| Particle LOD | **not implemented** (see the audit, 4.2) | - | - | - |

The engine-side files cannot be compiled in the environment this was written in: there is no Android SDK,
no NDK, no Gradle cache, and the engine's build needs generated headers. CI (`.github/workflows/
build-android.yml`) is what turns those rows into Build Verified, and it must be read as the authority on
them.

## 2. Host tests

`bash GeneralsMD/Code/Tests/run_adaptive_detail_governor_test.sh` - exits non-zero on any failure.

```
== the ladder, on a machine that answers the detail it is drawn with ==
23 tests, 6326 checks, 0 failed
== the governor is ordinary C++: no engine, no clock, no GPU ==
== the entry points the engine calls are the ones the header declares ==
== the display feeds it the pacer's own three numbers ==
== the pictures nobody is watching are suspended, not judged ==
== the particle level is the game's own and is not moved ==
== the scene reads the step when it chooses a model's level ==
== the governor judges what the pacer measured ==
== nothing the simulation reads comes from here ==
== the suite can fail: seven deliberate defects, each has to be caught ==
  ok   the band is crossed 10% early -> a load inside the band moves the detail
  ok   a step that bought nothing is kept -> a logic-bound load walks the ladder to the bottom
  ok   the way back needs no dwell -> the detail comes back the picture after it was taken
  ok   the way down needs no dwell -> one heavy picture takes the detail away
  ok   a stalled picture is read as the stall -> a breakpoint is answered with a step down
  ok   a missing budget is invented -> an uncapped run takes the detail away for no reason
  ok   the ladder's rungs all read the same -> a step stops asking for less detail
adaptive detail: ok
```

### 2.1 The cases, mapped to what the task asked to be tested

| Asked for | Case |
|---|---|
| natural load | `governor_holds_the_players_own_when_the_picture_is_on_time` (ten minutes at 60, nothing moves) |
| over budget | `governor_steps_down_when_the_pass_has_no_room_left` |
| gradual down | `governor_takes_one_step_at_a_time` (never two steps in one picture; it did walk at least three) |
| recovery of quality | `governor_comes_back_when_the_machine_recovers` |
| no oscillation | `governor_never_oscillates_inside_the_band` (20000 pictures at 3-4% over, nothing moves) |
| a single frame hitch | `governor_ignores_a_single_frame_hitch` (6x and 1000x) |
| map loading / load screen | `governor_ignores_the_load_screen_and_the_shell_map` |
| pause | `governor_does_not_earn_detail_during_a_pause` (thirty paused seconds earn nothing) |
| FPS limit off | `governor_leaves_the_picture_alone_without_a_rate_to_hold` |
| 30 / 60 / 90 / 120 Hz | `governor_holds_thirty_sixty_ninety_and_a_hundred_and_twenty` |
| a step that helped nothing, and the retreat | `governor_gives_the_detail_back_when_the_step_bought_nothing` |
| a failed recovery, and the doubling wait | `governor_backs_off_when_a_step_up_fails` (doubling, and the 60 s cap) |
| display reset | `governor_reset_forgets_the_match` |
| Full Detail at Distance | source check (the option is read before the area scale) - it is a camera rule, not the governor's |
| model LOD bounds | `governor_caps_at_its_coarsest_step` plus the source checks for `wholeLODFloor` and `Get_LOD_With_Required_Bone` |
| independence from GameLogic | source check - nothing under `GameLogic`, `GameClient` or `GameNetwork` mentions the component |
| simulation tick and CRC unchanged | source check - the same, plus no clock, no SDL and no random source inside the governor |
| a breakpoint | `governor_ignores_a_debugger_break` |
| invalid samples | `governor_rejects_invalid_samples` |
| the ramp | `governor_walks_the_area_scale_to_its_step` |
| the ladder's shape | `governor_area_scale_rises_with_every_step` |
| diagnostics | `governor_describes_itself` |
| the switch | `governor_switch_restores_the_players_choice` |
| determinism | `governor_is_deterministic` |
| a pass nobody measured | `governor_does_not_judge_a_pass_it_did_not_measure` |

### 2.2 The mutations

Each mutation is applied to a copy of the governor, compiled, and run against the same suite; the run must
fail, or the mutation is reported as not caught. A mutation that fails to compile is reported as proving
nothing, not as a pass. The seven: the band crossed 10% early, the trial accepting a step that bought
nothing, the up dwell removed, the down dwell removed, one picture read as its own stall, the budget
invented when there is none, and the ladder's rungs flattened to 1.0.

### 2.3 Every host suite CI runs, run here as well

All 17 suites the workflow's host job invokes were run on this machine: **16 pass**. The frame-pacer suite is
the one that matters most, because the pass semantics changed (`last_pass_ms` reports 0 when no pass was
measured), and its own tests still hold. The suites that read the edited device files by source also pass:
`run_gles_architecture_test.sh`, `run_gles_effect_fallbacks_test.sh`, `run_gles_surface_cache_test.sh`,
`run_gles_surface_test.sh`, `run_render_sizes_test.sh`, `run_frame_limit_test.sh`, `test_ci_invariants.sh`.

The one failure is `test_validate_android_apk.sh`, seven fixture cases, and it is **not** this work: the same
seven fail on the base commit in this environment (`git worktree` at `fbb2546`, untouched tree), because the
suite builds its fixture APKs with `zip`, which this sandbox does not have. It needs the CI runner, where the
tool exists. Recording it rather than skipping it is the point - a suite that cannot run here must not be
reported as passing.

Two of the suites needed tools this sandbox did not start with (`javac`, `glslangValidator`, `spirv-cross`);
they were installed here and pass. That is a fact about this machine, not about the runner.

## 3. What CI has to prove, and this environment could not

- `:app:compileDebugJavaWithJavac` and the NDK builds for **GLES arm64-v8a** and **Vulkan arm64-v8a**: the
  three edited engine-device files and the two edited engine files are only compiled there.
- The backend isolation checks and the runtime dependency checks: the governor has no backend dependency at
  all, and the renderer libraries must still not link each other's code.
- 16 KB page alignment of the APK and every ELF, with the project's own tools.
- The full host suite list, including this one.

A failure in any of those is a failure of this work. A green build is not a performance result.

## 4. The device comparison, to be filled in on a phone

Two runs of the same scenes, one with `ZH_ADAPTIVE_DETAIL=0` and one without. Nothing here has been filled
in, because no device was connected while this was written.

| Scene | Disabled | Enabled |
|---|---|---|
| Main menu (shell map) | | |
| A quiet map | | |
| Camera movement over a base | | |
| Many units on screen | | |
| A large battle | | |
| Explosions | | |
| Smoke and particles | | |
| Shadows on | | |
| Fog of war | | |
| Shroud | | |
| Selection rings | | |
| Attachments and bones (turret, barrel) | | |
| Map transition | | |
| Pause / resume | | |
| Display recreation (rotate, or return from the background) | | |

For each, the columns to record are the ones the task lists:

| Metric | Disabled | Enabled |
|---|---|---|
| Average FPS | | |
| P50 frame time | | |
| P95 frame time | | |
| P99 frame time | | |
| Missed budget (frames over the slot) | | |
| CPU pass | | |
| GPU time | **not available** - neither backend measures it | **not available** |
| LOD changes (count of `[ADAPTIVE-DETAIL]` lines) | | |
| Visual defects | | |

Reading the result: an improvement in the average FPS with a worse P95/P99 or worse pacing is a rejection,
not a result. The number that matters is whether the picture arrives on its slot, not how fast the fast frames
are.

### 4.1 Collecting the log on the phone

- `adb logcat | grep -E '\[ADAPTIVE-DETAIL\]|frame pacing'` while playing; the governor writes only on a
  change of step, and the pacer's own report names what a stutter came from.
- To compare, run once with `ZH_ADAPTIVE_DETAIL=0` in the environment the launcher starts the engine with.
- A match that never writes an `[ADAPTIVE-DETAIL]` line kept the player's own detail throughout, which is the
  correct outcome for a phone that is fast enough.

## 5. Limits of this validation, stated plainly

- No APK was built, no phone was used, and no frame was measured on real hardware.
- The host tests use a scripted frame time; they prove the rules and the wiring, not the numbers.
- The three engine-device edits are checked by reading and by source assertions, not by a compiler.
- GPU timing is absent, so a GPU-bound picture is diagnosed only as "over its slot with the pass short", and
  this work makes no stronger claim than that.
