# Adaptive detail: what the branch actually has, and what may move

Phase one of the adaptive-detail work is an audit of the tree, not of a design. Everything below was read
out of `1A-Workspace`, not carried over from another branch or from the reference project. Every claim that
is a measurement says where it was measured; every claim that is a reading of the code names the file and
the function.

- Base branch: `1A-Workspace`
- Reference the philosophy comes from: `R-F12/Generals-Reforged-Android@38e7a4c` ("Detail: the picture
  rate is held and the detail moves to meet it"), which is already merged into the base branch. Its
  `Common/DetailScale.{h,cpp}` blob is the same file this work started from; it was replaced by
  `Common/AdaptiveDetailGovernor.{h,cpp}` when this landed, and no copy of it is left in the tree.
- Nothing in this document is a device measurement. No APK was built in the environment this was written
  in (no Android SDK/NDK); see `ADAPTIVE-DETAIL-VALIDATION.md` for what that means for the claims.

---

## 1. The mechanisms the branch already has

| Mechanism | Where | What it answers |
|---|---|---|
| Frame pacer | `Common/FramePacer.{h,cpp}` | When the next picture may start, and what the last one cost |
| Frame limit / budget | `FramePacer::set_rate`, `budget_ms()` | The interval this run asked for, in milliseconds |
| Display refresh | `FramePacer_SetDisplayRefresh`, fed from `SdlGameEngine.cpp` | The display's own period, used when nothing capped the run |
| Average FPS | `W3DDisplay::updateAverageFPS` (`W3DDisplay.cpp:1534`) | A smoothed picture rate, and nothing else |
| Static game LOD | `GameLODManager::findStaticLODLevel` | Texture reduction and the shipped detail defaults |
| Dynamic game LOD | `GameLODManager::findDynamicLODLevel` (`GameLOD.cpp:706`), applied by `applyDynamicLODLevel` | The particle level, chosen from the picture rate |
| Model LOD | `chooseLODByScreenSize` (`W3DScene.cpp:723`) | Which level a model draws at, from its share of the screen |
| Whole-model floor | `wholeLODFloor` (`W3DScene.cpp:614`) | The coarsest level that keeps a model whole (turret, barrel, wheels) |
| Attachment requirement | `RenderObjClass::Get_LOD_With_Required_Bone` | The finest level an active attachment or bone needs |
| Full Detail at Distance | `TheGlobalData->m_fullDetailAtDistance` (`W3DScene.cpp:732`) | The player's "never coarsen with distance" option |
| Particle priority gate | `ParticleSys.cpp:2322` | Whether a particle is born at all |
| Particle skip mask | `GameLODManager::isParticleSkipped` (`GameLOD.h:233`) | Every Nth particle is skipped, from a running counter |

## 2. Measurement inventory: what can be known, from what

`FramePacer::note_present` and `note_pass` already record, per picture:

- **pass time** (`last_pass_ms`) - CPU time from picture start to present, with the time the present
  blocked subtracted out (`FramePacer.cpp:342`). This is a CPU-side rendering cost, not a GPU one.
- **present-to-present interval** (`last_interval_ms`) - the picture the player actually saw, whether or
  not a cap was pacing it.
- **blocked time** (`note_present( blocked_ms )`) - how long the present itself blocked, which is what a
  swapchain with no free image, or a vsync wait, looks like from here.
- **budget** (`budget_ms`) - the cap's grid, or the display's period, or 0 when neither exists.
- **history** (`FramePaceStats`) - the interval history and the wait, for the pacing report.

What does **not** exist anywhere in this tree, and was verified by searching both renderers:

- **GPU timing.** No `GL_EXT_disjoint_timer_query`, no `glBeginQuery(GL_TIME_ELAPSED)`, no
  `vkCmdWriteTimestamp`, no `timestampValidBits` handling in either backend. A GPU-bound picture is
  therefore visible only through the present interval, and no code here may claim to have diagnosed one.
- **A per-stage CPU breakdown** (simulation, culling, draw submission, present). The pass time is one
  number, and the logic tick is not inside it.
- **Memory pressure.** Nothing samples available memory or allocation rate on the frame path.
- **Frame-time histogram** beyond the pacer's own history buffer.

## 3. What the numbers can and cannot attribute

| Question | Answerable? | From what | Confidence |
|---|---|---|---|
| Is the picture rate being missed? | yes | `last_interval_ms` vs `budget_ms` | high |
| Is the CPU pass the limiter? | yes, when a cap is pacing the run | `last_pass_ms` vs `budget_ms` | high |
| Is the present (vsync / swapchain) the limiter? | partly | `blocked_ms` and the gap between pass and interval | medium |
| Is the GPU the limiter? | no | - | none; only "the interval is over budget and the pass is not" |
| Is the simulation the limiter? | inferred, not measured | a detail step that buys nothing implies the load is not in rendering | medium |
| Is the display at a different rate than the cap? | yes | `set_display_refresh` and the interval it settles on | high |

Consequence for the design: the governor judges **the picture**, not a subsystem. It never says "the GPU is
slow"; it says "the picture is over its slot and a coarser model did not help", and the second half of that
sentence is what keeps it out of the simulation's way.

## 4. Every consumer that had to be traced

### 4.1 Model LOD (`W3DScene.cpp:723`)

```
chooseLODByScreenSize(robj, camera)
  if (TheGlobalData->m_fullDetailAtDistance) { ... }        // the player's option, answered first
  count  = hlod->Get_Num_LODs()
  lowest = wholeLODFloor(hlod, count)                       // keeps the model whole
  area   = hlod->Get_Screen_Size(camera) * model_area_scale // <- the governor's only input here
  drawn  = index for area (the camera's own rule, unchanged)
  lod    = hlod->Get_LOD_With_Required_Bone(max(drawn, lowest))
```

Read by: the render object's draw path only. **Not** read by: `GameLogic`, picking, pathfinding, bone
lookups that the logic performs, CRC, replay, or the network. Verified by searching `GameLogic`,
`GameClient` and `GameNetwork` for the component's name (the host script does this on every run).

### 4.2 Dynamic (particle) level (`GameLOD.cpp:706`, `applyDynamicLODLevel`, `ParticleSys.cpp:2322`)

One index sets **two** very different things:

1. `m_minDynamicParticlePriority` - a hard threshold. Anything below it is never born. The priorities it
   cuts through (`DUST_TRAIL`, `AREA_EFFECT`, `EXPLOSION` classes) are assigned at creation by the code that
   spawns the effect, which lives on the logic side of an explosion, a death or a weapon impact.
2. `m_minDynamicParticleSkipPriority` together with `isParticleSkipped()`, which is
   `(++m_numParticleGenerations & mask) != mask`: a **stateful counter**. Whether a given particle is born
   depends on how many creations happened before it, so it depends on timing and on how many effects the
   simulation asked for.

The per-level values live in `GameLOD.ini`, which ships with the game, is outside this source tree, and is
outside the multiplayer checksum - editing it would split a match and is forbidden by this task anyway.

**Verdict: not provably independent of the game.** The decorative class (a dust trail) cannot be lowered
without lowering the class a player reads a battle by (an explosion), because the knob is one threshold over
a shared priority scale, and the skip mask makes the rest depend on ordering. So the particle level is
**left alone** by this work, and the log line says `particles=held`.

### 4.3 `DebrisSkipMask` and `SlowDeathScale`

Both are still parsed (`GameLOD.cpp:132-133`) and **no longer applied**: `applyDynamicLODLevel` writes
neither, because the logic reads both - `DebrisSkipMask` decides whether a debris object is created, and
`SlowDeathScale` (`SlowDeathBehavior.cpp:831`, `1021`) decides how long a death takes. That was already true
of the base branch; this work does not touch it, and it must not: any knob that changes how long a death
takes or whether an object exists is simulation, not rendering.

### 4.4 Fog of War, Shroud, selection rings, shadows

None of them read the model's LOD decision. The fog and shroud are built from visibility and the logic's own
per-cell data; rings and shadows are separate draws at their own level. The governor's only lever is the
area a model is read as covering, so it cannot change what is visible, only which level a visible model is
drawn with.

### 4.5 Attachments, bones, player graphics settings

`Get_LOD_With_Required_Bone` still runs after the governor's input, so an active attachment can still force
a finer level than the area asked for; `wholeLODFloor` still runs before it, so a model is never drawn
disassembled. The player's own graphics options set the *static* LOD and the model detail slider; the
governor only ever moves the dynamic area scale, and step 0 is exactly "what the player chose".

## 5. Files this work may edit, and files it may not

Edited:

- `GeneralsMD/Code/GameEngine/Include/Common/AdaptiveDetailGovernor.h` (new)
- `GeneralsMD/Code/GameEngine/Source/Common/AdaptiveDetailGovernor.cpp` (new)
- `GeneralsMD/Code/GameEngine/Include/Common/FramePacer.h` (one accessor's meaning: a pass nobody measured
  reads as 0)
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/W3DDisplay.cpp` (feed, suspend, reset)
- `GeneralsMD/Code/GameEngineDevice/Source/W3DDevice/GameClient/W3DScene.cpp` (area scale)
- `GeneralsMD/Code/GameEngineDevice/Source/SdlDevice/Common/SdlGameEngine.cpp` (backend name for the log)
- `GeneralsMD/Code/GameEngine/Source/Common/GameEngine.cpp` (log sink)
- `GeneralsMD/Code/Tests/test_adaptive_detail_governor.cpp`, `Tests/run_adaptive_detail_governor_test.sh`
- `GeneralsMD/Code/CMakeLists.txt`, `.github/workflows/build-android.yml`, `CHANGELOG.md`,
  `docs/PICTURE-LIMIT-AND-PACING.md`, this directory

Not touched, by rule:

- Anything under `GameLogic/`, `GameNetwork/`, or the replay and CRC paths.
- `GlesProgramText.cpp`, `engineshader.cpp`.
- Backend selection, EGL configuration, Vulkan device or swapchain configuration, FBO architecture, texture
  formats, shader translation, FVF, vertex layouts, draw states, rendering synchronisation, resolution
  management, backend fallback.
- Any asset, map or game data file, including `GameLOD.ini`.
- `ParticleSys.cpp` and the particle priority path.

## 6. Risks, and how each is kept small

| Risk | Why it matters | Mitigation in this work |
|---|---|---|
| A step is taken for a load that is not rendering | the picture gets worse and stays worse | the trial measures the picture before and after, and refuses the step if it bought less than 5% |
| The detail breathes | a rate that wobbles is what the player sees | a dead band between the down test and the up test, a 350 ms dwell down, 3500 ms per step up, doubling after a failed probe |
| A hitch or a breakpoint is read as a load | a single stall takes the picture away | one picture is read as at most ten slots; the shell map, loads and pauses are suspended outright |
| A knowledge of the pacer's stale value | a step taken from a number nobody measured | `last_pass_ms` returns 0 when the pacer did not measure a pass, and the pass rules are then not applied |
| The model is drawn broken | the whole-model floor and attachments exist for it | the governor only scales the area read, before those rules, never after |
| A step changes what the simulation does | a desync, a CRC mismatch, a replay divergence | nothing outside the render path reads the component; the host script fails if anything in `GameLogic`, `GameClient` or `GameNetwork` mentions it |

## 7. Work excluded here, and why

- **GPU timing (task phase six).** Neither backend has a timer query, and adding one is a change to the
  renderers - the swapchain, the frame graph and the sync - which this task forbids. An asynchronous query
  would also have to be proven not to stall, and there is no device here to prove it on. Recorded as
  absent rather than approximated: the governor keeps using the pacer's own numbers and never claims a GPU
  diagnosis.
- **Particle LOD (task phase five).** Conditional on proving independence; see 4.2. Left original.
- **A second LOD selection rule.** The existing `chooseLODByScreenSize` already answers "which level for
  this share of the screen" and has three safety rules baked in. A second rule would be a second answer.
- **Anything that changes resolution, FBOs or shaders.** They change the picture globally and reallocate
  targets; the LOD path does not, which is why it was chosen.
- **Moving the static LOD or the player's graphics settings.** Those are the player's, and a reset must put
  them back where the player put them.
