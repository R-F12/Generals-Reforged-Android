# Adaptive detail: determinism

A match has to be the same match whether the picture is drawn at the player's own detail or three steps
coarser.  This document says what that means precisely, how it is tested, and what is still not proved.

## 1. The statement

For the same match inputs and the same game settings, these are equal:

| Compared | Across |
|---|---|
| simulation state hash | governor disabled, and held at step 0, 1, 2, 3 |
| the object table (ids, positions, health) | same |
| the random draw count and the stream's own state | same |
| the tick counter | same |
| the AI decision trace (tick, player, kind, subject, object) | same |
| the number of AI updates and the tick each falls on | same |
| the order of decisions inside one tick | same |
| the pathfinding result for every decision | same |
| the command byte stream | same |
| the CRC over that stream | same |
| the state a replay of that stream reaches | same |

And the governor's own numbers (its step, its area scale) are **not** part of any of them.

## 2. What is real in those tests, and what is a stand-in

The governor is real: it is compiled from `GameEngine/Source/Common/AdaptiveDetailGovernor.cpp` and driven
through the same entry points the display calls (`note_crowd`, `note_picture`, `suspend`, `reset`).  The
steps the tests compare are reached by the ladder itself, never by writing the step.

The match, the AI and the transport are **twins**, because this environment cannot build the engine (no
Android SDK/NDK) and has no network:

| Twin | File | What it reproduces | What it is not |
|---|---|---|---|
| `Match` | `test_adaptive_simulation_isolation.cpp` | a fixed-step tick, an object table with ids/positions/health, a seeded stream, an FNV hash over all of it | not `GameLogic` |
| `Ai` | `test_adaptive_ai_determinism.cpp` | a decision timer counted in ticks, target selection, threat sums, breadth-first pathfinding over a grid with obstacles, a build queue, an ordered trace | not `GameLogic/AI` |
| `Machine` / `Command` | `test_adaptive_network_invariants.cpp` | a 16-byte command encoder, a CRC32 over the stream, a replay of the recorded commands, two machines at different detail levels | not `GameNetwork` |

The twins are written so that a coupling would show: every draw is counted and hashed, the tick is hashed,
the decision order is part of the trace, the command bytes are compared byte for byte, and the CRC is taken
over the bytes rather than over a summary.  A test that could not fail would be worse than no test, so each
suite carries a guard that the governor really did move (a step taken, an area scale above one) - otherwise a
run where the governor never worked would pass everything.

## 3. The tests

`GeneralsMD/Code/Tests/run_adaptive_safety_tests.sh`, section 1:

| Test | What it would catch |
|---|---|
| `simulation_hash_does_not_move_with_the_step` | the match changing with the detail - the whole claim |
| `simulation_hash_does_not_move_with_a_crowd` | a crowd-driven step changing the match while it runs |
| `simulation_hash_does_not_move_with_a_suspend` | a load/pause/reset changing the match |
| `the_governor_is_handed_a_count_and_nothing_else` | the governor reaching into the match (the test would not compile if it were handed an object) |
| `a_switched_off_governor_asks_for_nothing` | a kill switch that left the detail moved |
| `the_kill_switch_is_one_zero` | either switch name, one zero, both off |
| `ai_decisions_do_not_move_with_the_step` | a decision, its tick, or its order changing with the detail |
| `ai_decisions_do_not_move_when_the_governor_decides` | the same while the governor is free to move |
| `ai_updates_are_counted_in_ticks` | the AI being thinned out under load |
| `ai_decision_order_inside_a_tick_is_the_same` | two decisions swapping order |
| `two_detail_levels_send_the_same_commands` | the wire depending on the detail |
| `a_deciding_governor_does_not_change_the_wire` | the same with the governor deciding |
| `the_command_bytes_are_the_command_and_nothing_else` | a field being added to the command (16 bytes, pinned byte for byte) |
| `a_replay_reaches_the_same_state_at_any_detail` | a replay diverging |
| `the_governor_state_is_not_part_of_the_checksum` | the checksum moving when the governor works |
| `the_area_scale_only_ever_grows_with_the_step` | the ladder going backwards or out of range |
| `the_governor_never_takes_a_model_below_its_whole_model_floor` | a model drawn below the level that keeps it whole |
| `full_detail_at_distance_is_answered_before_the_governor` | the option being overridden |
| `a_level_without_the_required_bone_is_not_chosen` | a level chosen that cannot carry the bone |
| `an_unmeasured_run_asks_for_nothing` | a headless or paused run lowering the detail |
| `a_crowd_alone_decides_nothing` | the count deciding without a picture |
| `the_log_is_written_on_a_change_and_not_per_picture` | per-picture logging in the hot path |
| `the_log_line_names_the_domain_and_the_decision` | a line a report cannot use |
| `the_crowd_capacity_is_learned_from_comfortable_pictures` | the crowd rule firing on an unlearned machine |

## 4. The two proofs that are not behavioural

Behavioural tests can only show that the code as written does not couple.  Two more things are checked, and
they are the reason this document can say "cannot" rather than "does not":

**The link.**  `nm -u` on the compiled governor lists every symbol it needs from outside itself:

```
__cxa_guard_acquire  __cxa_guard_release  getenv  snprintf  strcmp
```

There is no engine symbol in that list.  The governor cannot call the RNG, the CRC, the logic, the AI, the
network, the LOD manager, or even `malloc`.  A future change that added one would show up here as a name the
allowlist does not have, and the suite would fail.

**Reachability.**  No file under `GameLogic`, `GameNetwork` or `GameLogic/AI` contains the string
`AdaptiveDetail` at all, and the only files in the tree that name it are the four rendering ones (the display,
the scene, the engine's log sink, the SDL device naming the backend) plus the tests.  A new caller has to be
added to that list on purpose, in the runner, with a reason.

## 5. The timers, and the clock they are counted on

The dwells are durations a player feels, so they are counted in the time the pictures took, not in the
intervals the run asked for.  The clock is the pacer's monotonic one (`FramePacer.h:50-56`), never the
simulation's; a picture that overran its slot counts one slot and no more, so a hitch cannot spend a dwell on
its own; a picture the pacer measured no interval for counts the budget.

That distinction is not cosmetic.  Before it, a run at 200 pictures a second reached the 3500 ms up-dwell in
1750 ms of real time - the detail came back twice as fast as the design says, and the faster the machine, the
more wrong it was.  `governor_counts_a_dwell_in_the_time_the_pictures_took` pins the corrected behaviour at
420 pictures of 8.33 ms, and the mutation in section 6 of the runner proves the test can fail.

## 6. What is not proved, and is not claimed

- **The real `GameLogic`, the real `GameLogic/AI`, the real `GameNetwork`.**  The twins are stand-ins.  The
  claim that the real code is unaffected rests on the read/write map in `ADAPTIVE-DETAIL-SAFETY-AUDIT.md` and
  on the two proofs in section 4 above, not on a run of the engine - which cannot be built here.
- **A live multiplayer session and a real desync check.**  Two machines with different detail levels are
  simulated; a real session was not run.
- **A real replay file.**  The replay is the recorded command stream of the twin.
- **A device.**  Nothing here measures a phone.
- **Performance.**  No GPU measurement of any kind was taken.

If any of these were claimed as verified, this document would be the place it would be wrong.
