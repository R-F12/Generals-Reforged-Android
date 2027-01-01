# Adaptive detail governor: design

> Frame rate is the contract. Rendering complexity is the variable.

This is the design of `Common/AdaptiveDetailGovernor.{h,cpp}` and of the three lines of engine wiring that
feed it. It is what the audit (`ADAPTIVE-DETAIL-AUDIT.md`) concluded could be done safely, and it says why
each number is the number it is. What has actually been proven is in `ADAPTIVE-DETAIL-VALIDATION.md` - the
two documents are meant to be read together, because a design that reads well and has never been measured is
not evidence of anything.

## 1. Where it sits

```
        FramePacer (Common/FramePacer.cpp)
          holds the interval this run asked for, and measures the picture
                        |
                        | per picture: pass_ms, interval_ms, budget_ms
                        v
        AdaptiveDetailGovernor (Common/AdaptiveDetailGovernor.cpp)
          decides a step 0..3 and an area scale for models. Knows nothing else.
                        |
        +---------------+---------------------------+
        |                                           |
        v                                           v
  W3DScene::chooseLODByScreenSize          the log (one line, on a change of step)
  reads a model's share of the screen
  as `area * model_area_scale`
```

The governor's whole input is three doubles and the answer is one integer plus a smoothed area scale. It has
no clock, no display handle, no GPU handle and no engine header: its include list is its own header plus
`<cmath>`, `<stdio.h>`, `<stdlib.h>` and `<string.h>`, and the host script fails the build if anything else
appears. That is what makes the entire decision testable on a laptop, and it is the property that lets the
opinionated rules below be argued about with numbers instead of screenshots.

## 2. The ladder

| Step | Model area multiplier | Meaning |
|---|---|---|
| 0 | 1.00x | the player's own detail |
| 1 | 1.25x | a model is read as covering a quarter more screen |
| 2 | 1.55x | ... half again |
| 3 | 1.90x | ... nearly twice |

The four values are the reference project's starting ladder, kept because they are a starting point for
tests, **not** because they were measured on a device. Nothing in this work claims they are the right rungs
for Adreno or Mali; that is exactly what the device table in the validation document is for. The area scale
walks to its rung at 0.02 per picture instead of jumping, so a change is a handful of pictures of models
getting coarser rather than one picture of every model switching level at once. A step 3 change therefore
settles in about 45 pictures, a step 1 change in about 12.

An area multiplier of 1.9 makes `chooseLODByScreenSize` pick, for a given distance, the level it would have
picked for a model twice as close - but never below `wholeLODFloor` (the model stays whole) and never below
what an active attachment requires (`Get_LOD_With_Required_Bone`). **No mesh data is written, no level of
detail is generated, and the selection rule itself is untouched.**

## 3. The tests a picture is put to

Both measures are smoothed with a quarter of each new picture (about four pictures to follow a change). The
bands:

| Test | Value | Why this value |
|---|---|---|
| picture over its slot | interval > 1.05 x budget | 5% is where a player starts to feel a slip rather than a slower picture |
| pass has no room | pass > 0.95 x budget | a pass with 5% left has no room for the next tick's work; answering before the miss is what separates this from a frame counter |
| picture on its slot | interval <= 1.02 x budget | - |
| pass has room to spare | pass < 0.75 x budget | a quarter of the slot spare, so giving detail back cannot immediately take it away again |
| dead band | 1.02-1.05 of the interval, 75%-95% of the pass | a load sitting on the boundary changes nothing: a rate that does not wobble is the whole point |
| down dwell | 350 ms | a structure collapsing, a texture arriving, a scripted camera cut: one or two heavy pictures. A battle that has become too heavy is hundreds |
| up dwell | 3500 ms per step | the way back takes seconds of proven headroom, so the detail does not come back just in time to be taken away |
| minimum spacing | 500 ms | no two changes closer together, whatever the numbers say |
| trial length | 1500 ms | long enough for the smoothed pass to follow the step, short enough that a useless step is not carried for a second |
| trial gain | 5% of the frame time | a step that does not take at least this much away bought nothing |
| probe that failed | wait doubles, 3.5 s, 7, 14, 28, 60 s cap | a machine that can only just not afford the detail should be asked once a minute, not every four seconds |
| one picture's ceiling | 10 x budget | bounds a hitch's effect on the mean to a quarter of ten slots, which the over test forgets in about four pictures - far inside the 350 ms dwell - while still telling an 8x overload from a 6x one in the trial |
| ramp | 0.02 of area per picture | a change is a set of small steps, not a pop |

All of these are named constants at the top of the `.cpp` with the reasoning next to them. The host tests
drive each rule with a scripted frame time, and seven of them are mutated to prove the tests can fail.

### 3.1 The trial: the rule that keeps this out of the logic's way

A step down starts a trial. When it expires, the gain is `(work_before - work_after) / work_before` where
"work" is the larger of the smoothed pass and the smoothed interval. If the gain is under 5%, the step is
undone, the ceiling drops to the step it came from, and `rejected_steps` records it for the rest of the
match. A load that lives in the simulation cannot be helped by coarser models, and a detail level that
costs the picture and buys nothing is worse than a slow picture.

Two details that matter and were found by the tests:

- The trial compares an **unclamped** mean. The clamped mean exists to bound a hitch; using it for the trial
  as well would read a picture at twelve slots and one at eleven as the same picture and refuse a step that
  did take 8% off the frame time.
- A step down that undoes a step up is **not** put on trial. The failed probe already told the governor what
  it needed to know (it doubles that wait), and putting it on trial would conclude "this step bought nothing"
  about the *lower* step and give up on detail that was working.

### 3.2 The crowd: the leading measure

The frame time is a lagging measure. It says what the load did, and by the time it says so the picture has
already missed its slot and the player has already felt it. What a picture is *about* to carry is on the
screen: the objects the visibility check left visible, which is the crowd a big battle puts on the map.
`RTS3DScene::visibleObjectCount()` is that number - the `m_visibleObjects` list the visibility check built,
nulls excluded - and the display hands it over once a picture, before the picture's own numbers.

The ladder uses it for three things and no more:

| Rule | Value | Why |
|---|---|---|
| a crowd worth learning from | >= 8 objects | an empty map proves nothing about a full one, and a capacity learned from six units would make every later picture look crowded |
| the crowd is the same crowd | within 10%, for 1500 ms | a crowd arriving takes a few pictures to cost anything; a capacity learned during that moment is a capacity learned from a picture that was about to stop being comfortable |
| the capacity | the crowd carried with a quarter of the slot spare, per step | a coarser step carries more objects - that is the whole point of taking it - so one number for all steps would be wrong at every step but one |
| crowd pressure | crowd > 1.15 x capacity **and** pass > 0.85 x budget | the prediction is only acted on when the picture is already spending most of its slot; a crowd the picture is comfortable with costs nothing and must take nothing away |
| the crowd's own dwell | 120 ms | two pictures of a crowd that this machine has already been shown not to carry, instead of the 350 ms of misses the frame time would wait for |

Three consequences that are the reason for the shape, not accidents of it:

- **A crowd step is a prediction, not a repair.** It is taken before the picture missed anything, so it is
  not put on trial: the trial asks whether the frame time got cheaper *because* of the step, and for a step
  taken ahead of the miss its own success - a picture that stayed on time - reads as a step that bought
  nothing. It is also not a retraction, so it does not double the wait before a step up.
- **The way up asks the finer step's capacity**, not the current one's. The picture is comfortable at the
  coarse step *because* the step was taken; asking this step's capacity would always answer "fine" and the
  detail would bounce straight back into the load it was taken out of. `crowded_at(m_step - 1)` is the
  question, and while it is true the up dwell is reset rather than earned - the wait starts when the crowd
  thins, not from the quiet pictures that were only quiet because the coarser step was being drawn.
- **A step this machine has never been comfortable at answers "not crowded".** An unlearned step must never
  block the way back up; the frame time decides that one, exactly as it did before there was a crowd.

A run whose scene says nothing about the crowd - a device with no scene, a host test - behaves exactly as
the governor did before the crowd existed: `note_crowd(-1)` turns all of it off, and the log line then has
no `crowd=` field at all.

## 4. The rates, and the case with no rate at all

The budget is whatever `FramePacer::budget_ms()` says: the cap's grid when a cap is on, the display's own
period when nothing capped it, and 0 when neither exists. 30, 60, 90 and 120 are all exercised in the tests
with the same rules and the same dwells - the numbers are all relative to the budget, so a 120 Hz run is not
"twice as patient" in milliseconds, it is the same dwell in wall-clock time, which is what a player feels.

When the budget is 0 - `-noFPSLimit` on a display that will not say what it runs at, `-turbo`, `-headless` -
there is no slot to miss, so **no budget is invented**. The step stays where the player put it, the timers
rest, and a trial is cancelled rather than judged on no evidence. A default budget here would be exactly the
"lower the picture for no reason" failure this design is written against.

`FramePacer::last_pass_ms()` returns 0 when the pacer did not measure a pass (an uncapped run keeps no
picture start), so the pass rules are then not applied at all - the interval alone decides. A stale value
from the last capped picture is not this run's answer.

## 5. Pictures that must not judge anything

| Picture | What happens | Why |
|---|---|---|
| the shell map, anything outside a match | `AdaptiveDetail_Suspend("shell")` | not a picture whose rate is being watched |
| a map load, a loading screen | `AdaptiveDetail_Suspend("loading")` | the load is disk and decompression, not rendering |
| a paused match | `AdaptiveDetail_Suspend("paused")` | thirty paused seconds would otherwise earn three steps back over a picture that never changed |
| a breakpoint, a hitch | bounded to ten slots | a discontinuity is not a load, and a stall must not move the mean for long |
| a NaN, an infinity, a negative time | dropped, no filter updated | a clock that lied must move nothing in either direction |
| a display made again, a new match | `AdaptiveDetail_Reset("display_reset")` | the player's own detail, and the steps the last match refused, are forgotten |

Suspension clears both dwells and leaves the step alone; it does not touch the smoothing, the trial or the
clock. The paused case is the one that was most worth having: a pause renders the same picture over and over
with the whole slot spare, which is precisely the evidence the up-dwell would otherwise use.

## 6. The particle level: held

Task phase five is conditional on proving the particle path independent of game logic. It is not (see
`ADAPTIVE-DETAIL-AUDIT.md` 4.2): one level index drives both a priority threshold that separates the effects
a player reads a battle by from the dust that decorates it, and a stateful skip mask that counts creation
attempts, with the per-level numbers in a shipped data file outside the checksum. Two things follow:

- the dynamic level is left exactly as `findDynamicLODLevel(m_averageFPS)` set it, and the code that used to
  cap it is gone with a comment saying why;
- the governor's log line says `particles=held`, so no report of a match can claim the particle level moved.

The measured trial above would also be unable to attribute a gain to particles alone.

## 7. Diagnostics

Only a change of step writes a line, through the engine's `DEBUG_LOG` (`AdaptiveDetail_SetLog`):

```
[ADAPTIVE-DETAIL] backend=gles step=2/3 model_scale=1.55 particles=held load=1.18 budget_ms=16.67
interval_ms=19.70 pass_ms=12.30 elapsed_ms=16.67
reason=frame_over_budget decision=step_down trial=running gain=0.00 rejected_steps=none
recovery=waiting up_dwell_ms=3500
```

| Field | Meaning |
|---|---|
| `backend` | the renderer this build contains, set from `Graphics_Backend_Compiled_Name()` - a build fact, not a runtime guess |
| `step` | 0-3, and the ladder's top |
| `model_scale` | the area scale being applied right now (ramping) |
| `particles=held` | the particle level was not moved |
| `load` | the picture's cost as a multiple of its slot |
| `budget_ms`, `interval_ms`, `pass_ms` | the three numbers the decision came from |
| `reason` (was `trigger`) | `start`, `frame_over_budget`, `pass_has_no_room`, `recovered`, `step_up_did_not_hold`, `step_bought_nothing`, `held_no_budget`, `invalid_sample`, `paused`, `loading`, `shell`, `display_reset` |
| `trial` | `none`, `running`, `kept`, `retracted`, `probe` |
| `gain` | what the last finished trial measured |
| `rejected_steps` | `none`, or the step numbers this match refused |
| `recovery` | `idle`, `waiting`, `probe`, `backed_off` |
| `up_dwell_ms` | the wait the next step up needs now |

The line is not written per picture. `ZH_ADAPTIVE_DETAIL=0` (or the older `ZH_DETAIL_SCALE=0`) turns the
governor off entirely: `AdaptiveDetail_NotePicture` returns before doing anything, so the step stays 0 and
the area scale stays 1.0 - the player's own detail, exactly, with no case in the render path depending on the
switch.

## 8. What was deliberately not built

- A second LOD selection rule, or a "detail system" of its own: `chooseLODByScreenSize` already answers the
  question and carries the whole-model floor, the attachment requirement and the player's option.
- Any change to shaders, FBOs, resolution, texture formats, the swapchain or backend selection.
- GPU timer queries. Neither backend has one, and adding one is a renderer change this task forbids; an
  asynchronous query also has to be proven not to stall, which needs a device. The design records the
  absence rather than approximating a GPU number.
- Particle LOD (section 6).
- Any change to `DebrisSkipMask`, `SlowDeathScale`, the simulation tick, the CRC, the replay or the network.
