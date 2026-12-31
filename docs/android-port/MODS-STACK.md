# The mod stack: merging several mods, and why an online game carries none

The reference port (`shietgrupe-cpu13/CnCGeneralsZH-Reforged`, tag `v6.0.1-mobileclassic-r13`,
commit `eef3d26`) lets a player stack mods in a load order and never lets one into an online game.
This page records what of that was taken, what was already here, and where each rule lives.

## What the engine already did, and still does

Both trees are v6.0.1 and the engine-side mod code is the same code: `-mod <path>` is repeatable
(`CommandLine.cpp`, `parseMod`/`addMod`), the layers are ordered (`ArchiveFileSystem::loadMods`,
"a later -mod wins over an earlier one, and all of them over the retail archives"), maps stay out of
the merged view, and `-modpatch`/`-modfactions` join a patch to the full mod before it. Nothing of
that needed porting: it is the merge, and it was already in this repository.

What the reference had on top is the *management*: an ordered list of ticked mods in the launcher,
which is what turns "the engine can merge" into "the player merges".

## The stack, in the launcher

| Where | Rule |
| --- | --- |
| `Mods.stack(String)` / `Mods.saved(List)` | the stack is one name a line; blanks, repeats and names the engine would refuse are dropped on read |
| `Mods.toggle(stack, name, on)` | ticking appends, so the newly ticked mod is the one loaded last and wins; unticking removes it wherever it sat |
| `Mods.move(stack, name, delta)` | one place per arrow; a move past either end, or of a name not in the stack, answers the stack unchanged |
| `Mods.present(root, stack)` | a mod the player deleted between two starts leaves the stack instead of being handed to a start that would refuse it |
| `Mods.enginePathsOfStack(root, stack)` | the `-mod` pairs, in stack order |
| `ModsStore` | one preference key (`stack`) holds the whole list, so a tick written from one row cannot reorder another |

`ModsStore` migrates the old shape: before the stack, each tick was its own boolean
(`enabled:<name>`). On the first read with no `stack` key those booleans become the stack in the
order the list drew them, the key is written, and the old keys are removed, so there is only ever one
answer. `GeneralsMD/Code/Tests/android-storage/StorageTests.java` covers the rules
(`modStack()`), and the store's own migration/order/clear behaviour was driven on the host against a
fake `SharedPreferences`.

## The page

`ModsSection.kt` keeps this application's shape rather than the reference's Java panels: a
`SectionContainer` card, one `ModRow` per entry, the ticked mods first and numbered (`#1`, `#2`, ...),
each with the two arrows that move it (`Icons.Filled.KeyboardArrowUp/Down`, dead at the ends of the
stack), the whole row still a toggle, a **Turn all off** button when anything is ticked, and one line
stating both rules (the lower mod wins a shared file; online games never load a mod). The strings are
in all seven locales.

## No mods in an online game

Three layers, because a rule that only exists in the UI is a rule a hand-written command line skips:

1. **The launcher does not pass them.** `LaunchArguments.forEngine` drops the whole stack when the
   command line already names the online service (`-online`, `-onlinelogin`, `-onlineuser`,
   `-onlinepass`; `LaunchArguments.isOnlineStart`). Every online start in this application goes
   through that path (`OnlineService.switches` → the `args` extra → `NativeActivity.getArguments`).
2. **The engine drops them anyway.** `CommandLine.cpp`'s `dropModsForOnline()`, called from
   `parseCommandLine` after the whole line is read and before `loadMods()`, clears `m_mods`,
   `m_modNames`, `m_modIsPatch`, `m_modPatches`, `m_modName`, the mod set string and `m_modFactions`
   when any online-service switch is present, and logs `MODS: N given, none loaded`. So the order of
   `-mod` and `-online` on the line makes no difference, and nothing of a mod is read, hashed into
   the version line or compared at a join.
3. **The player is told.** The Online page draws an `INFO` card (`online_mods_not_loaded`) while any
   mod is ticked, and `NativeActivity` logs how many were left out, so a support log explains itself.

LAN and `-netgame` are deliberately untouched: two machines running the same mod stack is how mods
have always been played together. The line drawn here is the *online service*, whose session is
signed against the stock game's data.

## Verification

- `bash GeneralsMD/Code/Tests/run_android_storage_tests.sh` — 463 checks, including the 15 new stack
  and online-rule checks, and the resource check that every locale carries every string with no raw
  apostrophe or stray escape.
- `ModsStore` compiled against minimal `android.*` stubs and driven with a fake `SharedPreferences`
  (migration, append, move, untick, deleted mod, clear): 15/15.
- Not verifiable here: the Compose sources and the engine build. This sandbox has no Android SDK/NDK
  and no Gradle cache, so `ModsSection.kt` and the four call sites were reviewed by hand and
  balance-checked only; `CommandLine.cpp` was checked against the fields it clears and the call site,
  not compiled. Both need one owner build before release.
