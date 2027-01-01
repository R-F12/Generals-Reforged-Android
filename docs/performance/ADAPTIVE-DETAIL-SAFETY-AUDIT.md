# Adaptive detail: the safety audit

What may the picture rate decide, and what may it never touch?  This document answers that with the code in
front of it: every path that could carry a rendering decision into the simulation, who writes the state on
that path, who reads it, and what was done about it.  It is written to be checked - each claim names a file
and a line, and each claim that could be measured was measured in this environment.

- Base: `1A-Workspace` at `b9fe8a057fa8af4e520761da752d49b3ec40536a`.
- Branch: `agent/safe-adaptive-rendering-governor`.
- The governor: `Common/AdaptiveDetailGovernor.{h,cpp}`; the display that feeds it
  `W3DDisplay.cpp`; the scene that reads it `W3DScene.cpp`.
- Read against the engine as it is in this tree, not against the original EA sources.

## 0. What was and was not possible here

| Kind of evidence | Available here? | Where it is |
|---|---|---|
| Reading every path by hand | yes | this file |
| The governor's compiled object's symbol list | yes | `nm -u` in `run_adaptive_safety_tests.sh`, section 2 |
| Deterministic twins of the match, the AI and the command path | yes | `Tests/test_adaptive_{simulation_isolation,ai_determinism,network_invariants,rendering_isolation}.cpp` |
| Compiling and linking the engine | **no** - no Android SDK/NDK in this sandbox | CI only, see `ADAPTIVE-DETAIL-VALIDATION.md` |
| Running the real GameLogic, the real AI | **no** | not done, not claimed |
| A real multiplayer session, a real replay file | **no** - no network, no second machine | not done, not claimed |
| A phone | **no** | not done, not claimed |

Everything below marked *measured* was run in this environment; everything marked *read* is a reading of the
source.  The distinction is kept because a reading can be wrong and a measurement cannot.

## 1. The dependency map

```
                       FramePacer  (monotonic clock, one instance)
                            |  last_pass_ms(), last_interval_ms(), budget_ms()
                            v
   RTS3DScene::visibleObjectCount()  --->  W3DDisplay::draw()  --->  AdaptiveDetail_NoteCrowd(int)
        (a count of drawn objects)          (once a picture)    --->  AdaptiveDetail_NotePicture(pass, interval, budget)
                                                                 --->  AdaptiveDetail_Suspend(reason)
                            |                                                |
                            |                                                v
                            |                              AdaptiveDetailGovernor  (step 0..3, area scale)
                            |                                                |
                            |                                     model_area_scale()  (a double, read only)
                            v                                                v
              RTS3DScene::Visibility_Check  --->  chooseLODByScreenSize()  --->  HLodClass::Set_LOD_Level()
                            |                                                |
                            v                                                v
                    model level drawn                                   the picture

   GameLogic ---- no edge ---> governor            governor ---- no edge ---> GameLogic
   AI         ---- no edge ---> governor            governor ---- no edge ---> AI
   GameNetwork--- no edge ---> governor            governor ---- no edge ---> GameNetwork
   Replay     ---- no edge ---> governor            governor ---- no edge ---> Replay
```

The map is a single chain from the pacer to `Set_LOD_Level`, and there is exactly one edge out of the
governor: `model_area_scale()`, a `double` read at draw time.  Everything else in this document is the
evidence for the four "no edge" lines.

### 1.1 The one output, and every place it is read

`AdaptiveDetail_Engine().model_area_scale()` has **one** caller in the whole tree:

- `W3DScene.cpp:753`, inside `chooseLODByScreenSize()`, multiplied into the model's screen area.

Nothing else reads it: not the logic, not the client's object update, not the particle system, not the
network.  `run_adaptive_safety_tests.sh` section 3 enforces that the set of files that name `AdaptiveDetail_`
is exactly the four rendering files plus the tests, so a new reader has to be added to that list on purpose.

### 1.2 The inputs, and every place they come from

| Input | Source | Who produces it |
|---|---|---|
| `pass_ms` | `FramePacer::last_pass_ms()` | the pacer, 0 when it measured no pass |
| `interval_ms` | `FramePacer::last_interval_ms()` | the pacer's monotonic clock (`FramePacer.h:50-56`, `:141`) |
| `budget_ms` | `FramePacer::budget_ms()` | the run's rate: the cap's grid, else the display period, else 0 |
| `drawn` (crowd) | `RTS3DScene::visibleObjectCount()` | a count of non-null entries in `m_visibleObjects` |
| the suspend reasons | `W3DDisplay::draw()` | "paused", "loading", "shell", "display_reset" |

All five are numbers or names.  None of them is a pointer, a handle, or a reference into the simulation:
there is no way to write through them, and the governor stores only the numbers (`m_pass_ms`,
`m_interval_ms`, `m_budget_ms`, `m_crowd_raw`).

## 2. The state that could carry a rendering decision into the simulation

This is the part that matters.  Each row is a piece of engine state that (a) the governor could plausibly
touch, and (b) something outside the renderer reads.

### 2.1 `SlowDeathScale` - the time a death takes

| | |
|---|---|
| Declared | `Include/Common/GameLOD.h:182` (`getSlowDeathScale`), `:210` (`m_slowDeathScale`) |
| Written by | the constructor and `init()` only: `GameLOD.cpp:152`, `:235` - both to `1.0f` |
| Read by | **GameLogic**: `GameLogic/Object/Behavior/SlowDeathBehavior.cpp:831` and `:1021` - `Real timeScale = TheGameLODManager->getSlowDeathScale();` |
| Affects the simulation? | **yes** - it scales how long a death animation takes, and the death is a logic event |
| Affects AI / network / replay? | yes, through the simulation |
| Does the governor touch it? | **no** - `nm -u` shows the governor cannot call `TheGameLODManager` at all |
| Separable? | already separated: `applyDynamicLODLevel` no longer writes it (`GameLOD.cpp:731-737`) |

The dynamic level used to write it from `DynamicGameLODInfo`, and `GameLOD.ini` is outside the multiplayer
checksum, so two machines could disagree about how long a death takes.  The port removed that write; the
field is still parsed so an existing ini keeps loading, and it stays at `1.0f` at every level.
`run_adaptive_safety_tests.sh` section 5 fails if the write comes back.

### 2.2 `DebrisSkipMask` - whether a debris object is created

| | |
|---|---|
| Declared | `GameLOD.h:238` (`isDebrisSkipped`), `:209` (`m_dynamicDebrisSkipMask`) |
| Written by | `init()` only, to 0 (`GameLOD.cpp:151`, `:231`) |
| Read by | **GameLogic**: `GameLogic/Object/ObjectCreationList.cpp:1431` - `if (TheGameLODManager->isDebrisSkipped())` |
| Affects the simulation? | **yes** - it decides whether an object is created, and object creation is logic |
| Does the governor touch it? | no |
| Separable? | already separated, the same way and for the same reason as `SlowDeathScale` |

Note what `isDebrisSkipped()` is: `(++m_numDebrisGenerations & m_dynamicDebrisSkipMask) != m_dynamicDebrisSkipMask`
(`GameLOD.h:238`) - a **stateful counter advanced on every call**.  If a rendering decision changed the mask,
the counter would still be advanced by the logic's own calls, so the pattern of skipped debris would depend on
the mask and the mask would depend on the frame rate.  That is exactly the coupling the port removed.

### 2.3 The particle mask and priorities - the one thing the dynamic level still changes

| | |
|---|---|
| Written by | `applyDynamicLODLevel` (`GameLOD.cpp:731-741`): `m_dynamicParticleSkipMask`, `m_minDynamicParticlePriority`, `m_minDynamicParticleSkipPriority` |
| Read by | **GameClient only**: `GameClient/System/ParticleSys.cpp:2320-2324`, from `ParticleSystemManager::update()` (`ParticleSys.cpp:4548`), called from `GameClient.cpp:1420` |
| Affects the simulation? | no - particles are created, updated and drawn in the client, and no logic file reads them |
| Does the governor touch it? | **no**, and that is deliberate: the log line says `particles=held` |

The engine's own dynamic level still moves this mask from the measured FPS (`W3DDisplay` calls
`setDynamicLODLevel` from its own average).  That is pre-existing EA behaviour, it is client-side, and the
governor neither reads nor writes it.  The governor was written to stay out of it because the particle
level is one knob that also carries a stateful skip mask - see §5.

### 2.4 The dynamic LOD level itself

| | |
|---|---|
| Set by | `TheGameLODManager->setDynamicLODLevel(...)`, from the display's own average FPS (pre-existing) |
| Affects the simulation? | only through §2.1 and §2.2, which are pinned |
| Does the governor touch it? | **no** - `run_adaptive_safety_tests.sh` rejects `TheGameLODManager` in the governor source |

This is the one place where a rendering decision *could* still reach the logic indirectly - and it is closed
by pinning the two fields the logic reads, which is what §2.1 and §2.2 record.

### 2.5 Model LOD - the governor's only lever

| | |
|---|---|
| Set by | `HLodClass::Set_LOD_Level`, called from three places only: `W3DScene.cpp:668` (the scene's own distance rule), `:745` (the full-detail option), `:763` (the governor's rule); and from `W3DModelPreview.cpp` for the shell's rotating model |
| Read by | the renderer, when it draws that model |
| Affects the simulation? | **no** - the LOD is a draw-time choice; the object's logic state, bones and attachments are untouched |
| Does it change the model's data? | no - no level is written, only selected |

The three guards around the governor's read are what keep it inside the model's own rules, in this order
(`W3DScene.cpp:735-765`): the full-detail-at-distance option, then `wholeLODFloor` (the level that keeps the
model whole), then the governor's area scale, then `Get_LOD_With_Required_Bone`.  The governor's scale can
only make the model read as *larger*, so it can only move the choice coarser, and never past the floor.

### 2.6 Everything else that was checked and found to have no path

| State | Who reads it | Could a rendering decision reach it? |
|---|---|---|
| `m_visibleObjects` (the crowd) | the scene's own draw walk | **read only**: `visibleObjectCount()` counts non-null entries and returns an `Int`; it writes nothing |
| animation state | the renderer | no - no logic file reads an animation (`grep` over `GameLogic` for `getCurrentAnim`/`Get_Animation` is empty) |
| model attachments and bones | the renderer, and the logic for weapon fire points | the governor changes no attachment, no bone and no model; it only picks a level the model already has |
| the simulation tick | `GameLogic::update()` | no - the governor has no tick, no clock and no callback into the logic |
| `GameLogicRandomValue` | the logic, the AI | **no** - the governor's object does not reference it (`nm -u`), and the governor draws no random numbers at all |
| network state, packet order, command serialisation | `GameNetwork` | no - `GameNetwork` does not name the governor, and the governor is not part of any command |
| replay recording and playback | `GameClient`/`GameLogic` replay | no - a replay is the command stream and the tick, neither of which the governor touches |
| CRC and checksums | `Common/crc.cpp` | no - the governor never computes or contributes to a checksum |
| object lifecycle (creation, death) | the logic | no - §2.1 and §2.2 are the only two paths that reached it, and both are pinned |

## 3. The isolation boundary, rule by rule

The boundary is one sentence: **the simulation produces the numbers the renderer decides with, and the
renderer's decision is a draw-time multiplier and nothing else.**  What makes it hold is not `const` - it is
that the governor is handed values, keeps values, and hands back a value.

| Rule | How it is enforced | Evidence |
|---|---|---|
| cannot write GameLogic state | the governor's object references no engine symbol | `nm -u`: `getenv`, `snprintf`, `strcmp`, `__cxa_guard_*` only |
| cannot write AI state | the AI names the governor nowhere | `run_adaptive_safety_tests.sh` §3 |
| cannot write object state | it holds no pointer to an object; its inputs are `double` and `int` | the header's interface, §1.2 |
| cannot change the tick | it has no tick and no callback | the header has no tick entry point |
| cannot change network state | `GameNetwork` names it nowhere; nothing of it is serialised | §3 of the runner, `test_adaptive_network_invariants.cpp` |
| cannot change replay data | the replay is the command stream; the governor is not in it | `test_adaptive_network_invariants.cpp` |
| cannot change random seeds | it draws no random numbers and references no RNG | `nm -u` |
| cannot touch physics or collision | no physics symbol in the object; the scale is read after collision | `nm -u`, and `W3DScene.cpp:753` is in the draw walk |
| cannot change timers | the only clock it reads is the pacer's monotonic one | `FramePacer.h:50-56` |
| cannot create or delete units | it has no path to object creation | `nm -u`; `ObjectCreationList.cpp` does not name it |

`const` is not used as an argument anywhere above.  The reasons are the ones the brief lists: a `const`
pointer can alias a mutable object, a `const` reference can be cast away, and a `const` member function can
still write a `mutable` or a global.  What is used instead is the linker's own list of what the object can
call, which cannot be argued with.

### 3.1 Shared mutable state, statics, globals, thread ownership

The governor has exactly four pieces of process-wide state, all of them in the renderer's domain:

| Name | What it is | Who writes it |
|---|---|---|
| `s_governor` (function-local static) | the one governor instance | the display's own calls, on the render thread |
| `s_log` | the log sink, `NULL` unless the engine installs one | `AdaptiveDetail_SetLog`, once, at start-up |
| `s_backend` | the renderer's name, for the log line | `AdaptiveDetail_SetBackend`, once, at start-up |
| `s_enabled` | the kill switch, read once from the environment | nobody, after the first call |

- **Thread ownership**: all four are touched from the render thread only.  The engine calls
  `AdaptiveDetail_SetLog`/`SetBackend` during start-up, before the first picture, and the display calls the
  rest from `draw()`.  There is no lock and none is needed; the safety suite does not add one either.
- **Callback side effects**: the only callback is the log sink, called on a change of step, with a string the
  governor owns.  It cannot re-enter the governor: nothing in it calls back.
- **Indirect writes**: the governor writes only its own members.  There is no pointer member, so there is
  nothing it could write through.

## 4. What the tests prove, and the shape of the proof

`GeneralsMD/Code/Tests/run_adaptive_safety_tests.sh` runs six things.  Each answers a different question,
because no one of them is enough:

1. **Behaviour** (`test_adaptive_simulation_isolation.cpp`, `test_adaptive_ai_determinism.cpp`,
   `test_adaptive_network_invariants.cpp`, `test_adaptive_rendering_isolation.cpp`): the same deterministic
   match, the same AI trace and the same command bytes at every step of the ladder and with the governor
   switched off.  The twins are stand-ins for the real logic, the real AI and the real network; what they
   reproduce is the *shape* that a coupling would show up in (ordered ticks, a seeded stream, a state hash, a
   command byte stream, a CRC).
2. **The link** (`nm -u`): the governor's compiled object references nothing outside the C library.  This is
   not a source grep; it is what the linker will actually resolve.
3. **Reachability**: no file under `GameLogic`, `GameNetwork` or `GameLogic/AI` names the governor, and the
   only call sites in the tree are the four rendering ones.
4. **The kill switch**, in a fresh process, through the display's own entry point: `ZH_ADAPTIVE_DETAIL=0`
   holds the player's detail exactly, `=1` walks the ladder.
5. **The two removed couplings** stay removed: `applyDynamicLODLevel` writes neither `m_dynamicDebrisSkipMask`
   nor `m_slowDeathScale`, and the governor never names `TheGameLODManager`.
6. **Mutation**: four deliberate defects - the area scale stuck at one, the dwells counted in nominal slots,
   a crowd that moves the ladder on its own, a step taken while the picture is suspended - each have to make
   a suite fail.  A check that cannot fail is not evidence.

## 5. The findings that changed the code

**F1 - the dwells were counted in nominal slots, not in time.**  Every internal timer (the 350 ms down dwell,
the 3500 ms up dwell, the trial window, the minimum change interval, the crowd's dwell) advanced by
`budget_ms`, the interval the run *asked* for, whatever the pictures actually took.  On a run at 200 pictures
a second the detail came back after 1.75 s instead of 3.5 s; the timers were not the durations the design
says they are.  Fixed in `AdaptiveDetailGovernor.cpp`: a picture now counts the time it took, clamped to one
slot, so a hitch cannot spend a dwell on its own.  `governor_counts_a_dwell_in_the_time_the_pictures_took`
pins it (420 pictures of 8.33 ms, not 210), and mutation 2 in the safety suite proves the test can fail.

**F2 - `SlowDeathScale` and `DebrisSkipMask` are logic-readable.**  Both were already decoupled by an earlier
port, and this audit records *why* they must stay that way: `SlowDeathBehavior.cpp:831,1021` and
`ObjectCreationList.cpp:1431` are logic reads, and `GameLOD.ini` is outside the multiplayer checksum.  The
safety suite now fails if `applyDynamicLODLevel` writes either of them again.

**F3 - the particle level is one knob that carries a stateful skip mask.**  `isParticleSkipped()` advances
`m_numParticleGenerations` on every call (`GameLOD.h:233`), so a mask change does not just hide some
particles, it changes which ones are hidden from that moment on.  That is why the governor does not touch the
particle level at all and says `particles=held` in its log line.

**F4 - the log line did not say what was decided.**  A report of a match could say `trigger=crowd_pressed`
but not whether that was a step down, a step up, or a rejection.  The line now carries
`domain=rendering decision=<step_down|step_up|rejected|reset|held> reason=<trigger>`, and the tests check
both fields.

## 6. What this audit does not cover

- **The real GameLogic.**  The twins are deterministic stand-ins, not the game.  The claim that the real
  logic is unaffected rests on the symbol proof and the read/write map above, not on a run of the real
  engine - this environment cannot build it.
- **The real AI.**  Same: the AI twin reproduces the scheduling shape, not `GameLogic/AI`.
- **A real multiplayer session, and a real replay file.**  Not run; no network, no second machine.
- **The device.**  Nothing here says anything about how a phone renders.
- **Performance.**  No measurement of any kind was taken on a GPU.

These are listed again, as limits rather than as results, in `ADAPTIVE-DETAIL-VALIDATION.md`.
