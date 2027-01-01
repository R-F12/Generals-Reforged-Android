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
| `Common/AdaptiveDetailGovernor.{h,cpp}` (ladder, bands, dwells, trial, suspension, crowd, diagnostics, switch) | yes | yes - `g++ -std=c++17 -Wall -Wextra -Werror`, and the same source inside the test binary | yes - 31 cases, 6359 checks | no |
| the dwells counted in the time the pictures took, clamped to one slot (F1 in the safety audit) | yes | yes - same | yes - `governor_counts_a_dwell_in_the_time_the_pictures_took`, and the mutation that must fail | no |
| the log line naming `domain=rendering decision=... reason=...` and `elapsed_ms=` | yes | yes - same | yes - `the_log_line_names_the_domain_and_the_decision` | no |
| the safety suite: simulation, AI and network isolation | yes | yes - `g++ -std=c++17 -Wall -Wextra -Werror`, four binaries | yes - 24 cases, 2490 checks, and four mutations that must fail | no |
| the link proof: the governor's object references nothing outside the C library | yes | yes - `nm -u` on the object | yes - section 2 of `run_adaptive_safety_tests.sh` | no |
| `FramePacer::last_pass_ms` reporting no measurement as 0 | yes | yes - header-only change compiled by the test binary | yes - the "did not measure a pass" case | no |
| `W3DDisplay::draw` feeding the pacer's three numbers, and suspending the other pictures | yes | **yes** - CI run 53116697791, both legs | no - source checks only | no |
| `W3DScene::chooseLODByScreenSize` reading `model_area_scale()` | yes | **yes** - same run | no - source checks only | no |
| `RTS3DScene::visibleObjectCount` feeding the crowd to the governor, once a picture, before the picture's own numbers | yes | **yes** - CI run 53123940028, both legs (section 3) | yes - the crowd cases, and the source checks that it is the scene's own count and reaches the governor first | no |
| `W3DDisplay::reset` starting a new match at the player's own detail | yes | **yes** - same run | no - source checks only | no |
| `SdlGameEngine` naming the backend in the log line | yes | **yes** - same run | no - source checks only | no |
| `GameEngine` installing the log sink | yes | **yes** - same run | no - source checks only | no |
| GLES arm64-v8a build | unchanged by design | **yes** - CI run 53116697791 | - | no |
| Vulkan arm64-v8a build | unchanged by design | **yes** - same run | - | no |
| 16 KB page alignment of APK and ELF | unchanged by design | **yes** - the build's own packaging gate passed | - | no |
| GPU timing | **not implemented** (see the audit, section 7) | - | - | - |
| Particle LOD | **not implemented** (see the audit, 4.2) | - | - | - |

The engine-side files cannot be compiled in the environment this was written in: there is no Android SDK,
no NDK, no Gradle cache, and the engine's build needs generated headers. CI is therefore the authority, and
it ran: **run 53116697791** on `5bbefe7` (this branch with `1A-Workspace` at `af1a536` merged in) is green -
host tests, GLES arm64-v8a configure/build/ELF-verify/package, Vulkan arm64-v8a configure/build/ELF-verify/
package, and the build summary. The unified APK and the release publish are skipped by design on a branch
run of the debug path.

Two earlier runs of the same work are worth recording, because they are what an intermittent tree looks
like and neither failure was this change:

- run 53114053327 (commit `2527c33`, the base before the merge) failed GLES at *Verify GLES native ELF
  output*: `libsdl3shadercompile.a` was missing `SDL3_Translate_SPIRV_To_GLSL_ES`. Nothing in this change
  touches `sdl3shadercompile.cpp`, the shader compiler archive or the verify script, and the same step
  passed in the next run on the merged tree, so that was a stale build artifact, not a regression.
- run 53116697791's first attempt failed Vulkan at *Package VULKAN APK* on a launcher unit test,
  `HttpTransportTest.aClosedPortIsAnIoFailureTheCallerCanReport` ("expected IOException, nothing was
  thrown") - a Kotlin test about a closed TCP port, 396 tests with one failure. It passed on the re-run.
  It is a flaky test in the launcher suite, unrelated to the engine.

## 1a. The safety suite, and what each kind of evidence is worth

`GeneralsMD/Code/Tests/run_adaptive_safety_tests.sh` is the answer to "does the picture rate decide anything a
match can see".  It runs six things, and they are deliberately different kinds of proof:

| Section | What it runs | Result here |
|---|---|---|
| 1 | the four isolation suites (simulation, AI, network, rendering) | 24 cases, 2490 checks, 0 failed |
| 2 | `nm -u` on the governor's compiled object | `getenv`, `snprintf`, `strcmp`, two `__cxa_guard_*` - no engine symbol |
| 3 | reachability: who in the tree names the governor | the four rendering files and the tests, nobody else |
| 4 | the kill switch, in a fresh process, through the display's entry point | `=0` holds the player's detail (step 0, scale 1.00); `=1` walks the ladder (step 2, scale 1.55) |
| 5 | the two logic-readable couplings stay decoupled | `applyDynamicLODLevel` writes neither `m_dynamicDebrisSkipMask` nor `m_slowDeathScale` |
| 6 | four deliberate defects must fail a suite | all four caught |

The acceptance table the brief asks for, with this document's own vocabulary and no more:

| | Status | What that means here |
|---|---|---|
| A. Code implemented | **yes** | the governor, the timer fix, the diagnostics, the kill switch, the four suites and the four documents |
| B. Build verified | **partly** | the governor and the four suites build and link with `g++ -std=c++17 -Wall -Wextra -Werror` here; the **engine-side** files (display, scene, engine, SDL device) need CI - the run is recorded in section 3 |
| C. Host tested (simulation isolation) | **yes, against twins** | the state hash, the object table and the random draw count are equal at every step; the twins are not the real `GameLogic`, and that is stated rather than glossed |
| D. AI verified | **yes, against a twin** | the decision trace, its ticks, its order and the update count are equal at every step; not the real `GameLogic/AI` |
| E. Synchronization verified | **partly** | two machines at different detail levels produce identical command bytes, CRC and replay state; **no live session and no real desync check** was run |
| F. Rendering verified | **build only** | GLES and Vulkan arm64-v8a build in CI; nothing about how they look or perform was measured |
| G. Device verified | **no** | no phone was connected; no claim is made |

## 2. Host tests

`bash GeneralsMD/Code/Tests/run_adaptive_detail_governor_test.sh` - exits non-zero on any failure.

```
== the ladder, on a machine that answers the detail it is drawn with ==
30 tests, 6353 checks, 0 failed
== the governor is ordinary C++: no engine, no clock, no GPU ==
== the entry points the engine calls are the ones the header declares ==
== the display feeds it the pacer's own three numbers ==
== the pictures nobody is watching are suspended, not judged ==
== the particle level is the game's own and is not moved ==
== the scene reads the step when it chooses a model's level ==
== the crowd reaches the ladder before the picture does ==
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

### 2.0 The crowd cases

Seven of the thirty tests are the crowd, and each is one of the ways a leading measure goes wrong:

| Test | What it holds |
|---|---|
| `governor_learns_the_crowd_the_picture_carries` | the capacity is learned from a picture with a quarter of the slot spare, and it follows the machine: sixty objects, then four hundred, with the detail never moving for either |
| `governor_steps_down_before_the_crowd_misses_the_slot` | a crowd past the capacity with 90% of the slot in the pass takes a step within a third of a second, and the slot is never missed once - while the frame-time rule alone is still waiting |
| `governor_keeps_a_crowd_step_off_trial` | the step is not put on trial and the rung is never refused: a trial would read the picture staying on time as a step that bought nothing |
| `governor_does_not_come_back_while_the_crowd_is_still_heavy` | forty seconds of a comfortable picture at the coarse step does not bring the detail back, because the finer step could not carry that crowd |
| `governor_comes_back_when_the_crowd_thins` | and when it thins, the normal wait applies and the detail returns |
| `governor_ignores_an_unknown_crowd` | `note_crowd(-1)` is the run this ladder was before the crowd existed: no capacity, no gate, the frame-time rules unchanged |
| `governor_learns_no_capacity_while_paused` | a suspended picture teaches no capacity, exactly as it earns no step |
| `governor_names_a_crowd_step_in_the_log` | the line says `decision=step_down reason=crowd_pressed crowd=N/M`, and a run with no scene has no `crowd=` field at all |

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

## 3. What CI proved, and what it still cannot

Proved by run 53123940028 (green, `3c6ae99` - the governor merged over the old ladder, crowd included,
on `1A-Workspace`), and before it by run 53123549528 (green, `0d89636`, the crowd on the branch) and
run 53116697791 (green, `5bbefe7`, the governor alone):

- the GLES and Vulkan arm64-v8a NDK builds compile the two edited engine files and the three edited
  engine-device files - the only place they are compiled at all;
- `android-verify-gles-elf.sh` passes for the GLES leg: no `libvulkan.so`, no DXVK/ANGLE/adrenotools
  dependency, no SDL_GPU shader path, `GlesDevice9` and `GlesContext` present, the shader compiler archive
  keeping both translation directions - the backend separation this change must not disturb;
- the packaging gates, including the 16 KB page alignment check, pass for both renderer APKs;
- the whole host suite list, this suite included - and on `3c6ae99` the workflow runs this suite and no
  longer runs the ladder it replaced, because that ladder, its test and its script are deleted from the tree.

Still not proved by any of that:

- anything about performance. A green build and a green unit test say the code compiles and the ladder's
  rules hold on a scripted clock; they say nothing about how a phone renders a battle.
- device behaviour of any kind. That is section 4, and it is empty on purpose.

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
