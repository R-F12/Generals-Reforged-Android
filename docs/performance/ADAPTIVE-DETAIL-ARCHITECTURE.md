# Adaptive detail: the architecture

One page, for the reader who wants to know where the boundary is and what holds it up.  The evidence is in
`ADAPTIVE-DETAIL-SAFETY-AUDIT.md`; the tests are in `ADAPTIVE-DETAIL-DETERMINISM.md`; the limits are in
`ADAPTIVE-DETAIL-VALIDATION.md`.

## The rule

> Rendering quality may change.  Simulation results must not.

The governor is not part of the simulation and not part of the renderer's device code.  It is a small object
that is handed numbers once a picture and asked one question: *how much larger should a model be read as?*
Everything it does follows from that shape.

## The domains

```
+-----------------------------+          +------------------------------------------+
|  SIMULATION DOMAIN          |          |  RENDERING DOMAIN                        |
|                             |          |                                          |
|  GameLogic  GameLogic/AI    |  values  |  FramePacer (monotonic clock)            |
|  GameNetwork  Replay        | -------> |      |                                   |
|  Object lifecycle           |  only    |      v                                   |
|  Physics  Timers  RNG       |          |  W3DDisplay::draw()                      |
|                             |          |      |  NoteCrowd(int)                  |
|  never reads the governor   |          |      |  NotePicture(pass, interval, budget)  |
|                             |          |      v                                   |
|                             |          |  AdaptiveDetailGovernor                  |
|                             |          |      |  step 0..3, area 1.00..1.90      |
|                             |          |      v  model_area_scale()  (a double)   |
|                             |          |  RTS3DScene::Visibility_Check            |
|                             |          |      |  chooseLODByScreenSize()         |
|                             |          |      v                                   |
|                             |          |  HLodClass::Set_LOD_Level()  -> picture |
+-----------------------------+          +------------------------------------------+
```

The arrow is one-way and there is exactly one of it out of the governor: a `double`, read once per model per
visibility check, multiplied into the model's screen area.  There is no callback, no pointer, no handle, and
no event.

## What the governor is allowed to touch

| Allowed | Not allowed |
|---|---|
| its own members | any engine global |
| the log sink, on a change of step | the display, the device, the backend's state |
| nothing else | the logic, the AI, the network, the replay, the RNG, the CRC, object creation, timers |

`nm -u` on the compiled governor is the whole of the first column: `getenv`, `snprintf`, `strcmp`, and two
`__cxa_guard_*` calls for the function-local statics.  It cannot allocate, cannot compute a random number,
cannot reach the game.

## The four pieces of process-wide state

| Name | Written | Read |
|---|---|---|
| `s_governor` | the display's own calls, on the render thread | the scene, for the area scale |
| `s_log` | `AdaptiveDetail_SetLog`, once at start-up | the governor, on a change of step |
| `s_backend` | `AdaptiveDetail_SetBackend`, once at start-up | the governor, when it writes a line |
| `s_enabled` | nobody after the first call | the entry points |

All four are the renderer's.  There is no lock, no atomic and no thread hand-off, because everything is
touched from the render thread.  The one callback (the log sink) is called with a string the governor owns
and cannot re-enter the governor.

## The ladder, and what bounds it

Four steps, `model_area_scale()` = 1.00, 1.25, 1.55, 1.90, walked by 0.05 a picture so a change is a ramp and
not a pop.  A step is taken only when the picture has been missing its slot for 350 ms (or the crowd is past
what the machine carries at that step with the pass 85% spent), and given back only after 3500 ms of comfort,
doubling each time a step up has to be undone.

The ladder never leaves the engine's own rules.  In `W3DScene.cpp:735-765`, in this order:

1. **Full Detail at Distance** answers the finest level and returns - the governor is not consulted;
2. **`wholeLODFloor`** is the coarsest level that still draws the whole model - the governor can never ask
   for anything below it, so a roof cannot end up floating over the ground;
3. the **area scale** is multiplied into the screen area, which can only make the model read as larger, which
   can only move the choice coarser;
4. **`Get_LOD_With_Required_Bone`** is the last word, so a level without the bone the model needs is not
   chosen.

The player's own graphics settings are the starting point and the fallback: step 0 is the player's detail,
and a governor that is switched off, unmeasured, or reset asks for exactly that.

## The diagnostics

One line, written when the step changes and at no other time:

```
[ADAPTIVE-DETAIL] domain=rendering decision=step_down reason=frame_over_budget backend=vulkan step=1/3
model_scale=1.25 particles=held load=0.98 budget_ms=16.67 interval_ms=19.70 elapsed_ms=16.67 pass_ms=12.30
crowd=412/300 trial=running gain=0.00 rejected_steps=none recovery=waiting up_dwell_ms=3500
```

It is built in a stack buffer (`snprintf` into `char[512]`), so the hot path allocates nothing; the sink is
`DEBUG_LOG`, which the engine already has; and a match with a steady load writes nothing at all - 600 pictures
with no decision, zero lines, asserted in `the_log_is_written_on_a_change_and_not_per_picture`.

## The kill switch

`ZH_ADAPTIVE_DETAIL=0`, or the older `ZH_DETAIL_SCALE=0`.  Read once, at the first call, so a whole run agrees
with itself.  With it off:

- the entry points return before touching the governor;
- the area scale stays 1.00, so every model is drawn at the size the player's settings give it;
- nothing else changes: no device, no backend, no file, no rebuild.

There is no "low quality fallback": an off switch that quietly lowered the detail would be a worse setting
than the one the player chose.

## What a fail-safe looks like here

| Situation | What happens |
|---|---|
| the pacer measured no budget (no rate to hold) | no picture is judged; the detail stays |
| a sample is NaN, negative, or zero | the sample is dropped whole, the step does not move |
| the display is paused, loading, or on the shell map | `Suspend` - no dwell is spent in either direction |
| a picture overran its slot | it counts one slot of dwell, no more, so a hitch cannot spend one |
| the crowd is not reported (a scene-less run) | the crowd rules stay out entirely |
| the scene says a crowd this machine cannot carry | the step goes down before the miss, not after |
| a step bought less than 5% | the step is given back and never taken again in that match |
