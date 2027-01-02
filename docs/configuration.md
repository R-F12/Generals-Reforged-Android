# Configuration & Command Line

## Command line switches

| Switch | What it does |
|:--|:--|
| `-d3d9` | Draws through Direct3D 9 instead of Direct3D 11 |
| `-dx11post off` | Direct3D 11 picture without its finishing passes |
| `-win`, `-fullscreen`, `-borderless` | Window mode for this run |
| `-xres <w>` `-yres <h>` | Resolution for this run |
| `-cameraZoomOut <p>` | How far the player's own zoom reaches out, as a percentage of the game's own 2.9 x the map's camera height (25 to 400; 100 is the game's) |
| `-cameraZoomIn <p>` | How close it reaches in, as a percentage of the game's own 1.25 x `MinCameraHeight`; the engine divides by it, so 200 is twice as close (25 to 400; 100 is the game's) |
| `-msaa [N]` | Multisampling; bare is 4x, a number asks for N from 2 to 16 |
| `-language english\|turkish\|german\|ukrainian\|russian\|french\|arabic` | Language for this run, overriding Options |
| `-replay <name>` | Opens a replay from the replay folder, extension optional |
| `-loadsave <name>` | Opens a save game the same way |
| `-quickstart` | Skips the intro movie, the shell map and the menu animations |
| `-nologo`, `-novideo` | Skips the EA logo, or every movie |
| `-noaudio` | Starts with every sound off |
| `-root <folder>` | Points macOS/Linux at a specific Zero Hour install folder |

### Unattended computer matches (testing)

| Switch | What it does |
|:--|:--|
| `-autoskirmish <players>` | Starts a skirmish between computer players without the menus, 2 to 8 seats |
| `-aidiff easy\|medium\|hard` | Difficulty those players take |
| `-aipersona <slot> <name>` | Gives one seat a personality by name, written into the replay like a lobby pick |
| `-observer` | Watches the match instead of taking a seat |
| `-headless` | Plays with no window and no sound |

## Settings the options screen does not show

`ShowAllyCursors = no` in `Options.ini`, in your Zero Hour Data folder, stops sending your mouse
position to allies and stops drawing theirs.

`Hotkeys.ini`, beside it, takes a block that brings back the command bar's keys as the game shipped
them: attack move, stop, guard, rally point, evacuate, sell and combat drop on their own labels'
letters, and every button that lost its letter to one of them keeping it.

```ini
FixedOrderKeys
  Enabled = No
End
```

Another block keys the command bar by place. Every button takes the letter of the cell it sits in,
Q W E R T Y U over A S D F G H J down the columns (I O over K L on the nine-column bar), and the bar's
upgrades take X C V B N in order. The fixed keys are off on the bar while it is on.

```ini
CommandBarGrid
  Enabled = Yes
End
```

A button's own letter still beats its cell's. `CommandButtonHotKey Command_TransportExit@3` with
`Key = M` keys that button only while it stands in the third cell, so the passenger buttons of one
transport can each have their own key.

## The bar's letters on the Android app

The app has no keyboard, so the command bar answers letters and its on-screen buttons press them.
Two things are on by default there that a desktop build leaves off:

- **Grid Keys** (`GridKeys` in `Options.ini`, Options > Hotkeys): every button on the bar wears the
  letter of the cell it stands in - Q W E R T Y U I O over A S D F G H J K L, and X C V B N on the
  bar's upgrades - so a build, produce or power button is pressed by its own letter.  A button the
  player gives a letter to still keeps it.  A phone that has `GridKeys = No` in its `Options.ini`
  keeps that answer until the box is ticked on Options > Hotkeys.
- **The three command tabs** (Buildings, Ground and Aircraft, the row on the command grid's top
  left): 28 pixels at 1080 is too small for a fingertip, so each holds a letter of its own - **M**
  Buildings, **Q** Ground, **W** Aircraft.  The letter stands on the tab, and pressing it opens or
  closes that tab exactly as a tap does; the tab's card names that letter too.  Q and W are the
  grid's own first two letters, so those two cells give their letters up to the tabs; a letter the
  player gives a button on Options > Hotkeys still keeps it, and the tab then wears none.  Ctrl+Q,
  Ctrl+W and Ctrl+E (the command map's own chords) still do the same.

## Graphics levels on the Android app

Launcher > Graphics holds one box: the game's own graphics level, which is the picture as a whole -
the rows the engine reads, the art, the light and the water path.  It is the engine's: the launcher
writes `Options.ini` and the game's own options screen reads and writes the same lines, so a level
picked on the phone is the level the game shows, and a level changed in the game is the level the
launcher shows.

- **Very low** to **High** are the Classic game: EA's 2003 art, its light and its water.  Each of
  them writes `ClassicGraphics = yes`, `LightingStyle = 0` and `ReforgedWater = 0` beside its own rows,
  so moving down from Ultra brings the Classic picture back instead of Reforged art over shadows that
  were turned off.
- **Ultra** is the Reforged picture, and the only level that is: the upscaled art
  (`ClassicGraphics = no`), the Reforged light (`LightingStyle = 1`), the Reforged water
  (`ReforgedWater = 1`) and the splash and rings where a blast meets water
  (`WaterSplashes = yes`), beside 8x multisampling and every look the fork keeps above `High`, which
  the engine takes from the quality table's top step.  The game's own detail box unticks its Classic
  box at that step for the same reason, so the step means one picture on both screens.

The four levels the quality table has columns for are `StaticGameLOD = Low`, `Medium`, `High` and
`Ultra`, and each row is that step's column.  **Very low** is below the table's cheapest step, which
the engine has no preset for, so it is written as `StaticGameLOD = Custom` with its own rows - every
shadow off, no ground light map, no soft water edge, no extra animations, and `TextureReduction = 2`,
one level below `Low`'s - and a `Custom` picture whose rows are exactly those reads back as Very low.
`Custom` is also what the game's own detail box writes once a setting is changed there, and the
launcher shows it as Custom: the launcher does not offer the rows themselves, because the level is
the picture, and a row that could be moved on the phone would only make a Custom that is not a level.

| Level | `StaticGameLOD` | `GraphicsQuality` | Art, light, water |
| --- | --- | --- | --- |
| Very low | `Custom` | `0` | Classic |
| Low | `Low` | `0` | Classic |
| Medium | `Medium` | `4` | Classic |
| High | `High` | `7` | Classic |
| Ultra | `Ultra` | `10` | Reforged |

The rows each level writes:

| Row | `Options.ini` key | Very low | Low | Medium | High | Ultra |
| --- | --- | --- | --- | --- | --- | --- |
| Sun shadows | `UseShadowVolumes` | off | off | off | on | on |
| Flat shadows | `UseShadowDecals` | off | off | on | on | on |
| Texture detail | `TextureReduction` | `2` | `1` | `0` | `0` | `0` |
| Ground lighting | `UseLightMap` | off | off | on | on | on |
| Soft water edge | `ShowSoftWaterEdge` | off | off | on | on | on |
| Infantry shadows | `UseShadowVolumesForSkins` | off | off | off | on | on |
| Extra animations | `ExtraAnimations` | off | off | on | on | on |

The launcher writes only rows a phone honours.  The settings this build clamps to its own ceiling -
the particle cap (`MaxParticleCount`), anisotropic filtering, the shadow map's resolution
(`ShadowQuality`), multisampling and bloom - are left to the game's options screen, where the clamp is
visible; a level nothing would apply is worse than no level.  `Ultra` is the one level that draws
them: the phone's page greys those rows, so nothing on it can set them, and at the slider's top step
the engine takes the quality table's own column for them instead of holding them off
(`phoneKeepsTheReforgedPicture`, `OptionsCatalog.cpp`).  Every step below `Ultra` keeps them off, and
so does a Classic run, whose art is not the picture they make up.  Every value is read at the next
start, like the render size, so a running match keeps the picture it began with.

`GeneralsMD/Code/Tests/run_android_storage_tests.sh` reads `TheGraphicsQualityTable` out of
`OptionsCatalog.cpp` and fails when a level's column here drifts from the engine's, so the two cannot
disagree about what a level costs.

## The frame cap on the Android app

Launcher > Graphics > **Frame rate** is one bar over the engine's own `FrameRateLimit` row, and the
game's options screen shows the same row: the level is what `Options.ini` stores, so both screens read
one number and either can change what the other reads.

| Level | `Options.ini` | Pictures a second | On a phone's box |
| --- | --- | --- | --- |
| 0 | `FrameRateLimit = 0` | Off (uncapped in a match) | no row |
| 1 | `1` | 240 | no row |
| 5 | `5` | 180 | no row |
| 6 | `6` | 165 | no row |
| 2 | `2` | 144 | row 1 |
| 3 | `3` | 120 | row 2 |
| 8 | `8` | 90 | row 3 |
| 4 | `4` | 60 | row 4 |
| 7 | `7` | 30 | row 5 |

A level never moves: 180 and 165 joined as levels 5 and 6, and 90 as level 8, so a file written by an
earlier build still means what it said.  A phone's box lists the five rates a phone's panel draws;
every other level reads as 60 there - Off, 240, 180 and 165 from a desktop's file - and 30 reads as 60
on a desktop, whose box has no row for it.  One list answers both clamps
(`phoneFrameRateLevelListed`, `OptionsCatalog.cpp`), so a rate the box cannot show is a rate the
engine cannot hold.

`GeneralsMD/Code/Tests/run_android_storage_tests.sh` reads both of the engine's tables out of
`OptionsCatalog.cpp` and fails when the bar's rates or its positions drift from them.

The cap counts pictures presented and never logic: the match runs on its own clock and the cap never
goes under it (`Picture_Rate_For`, `Common/PictureRate.h`).  It does not read the panel's refresh rate
either, so 144 on a 60 Hz screen shows the same 60 that 60 would; the rows above 60 are for the panels
that can show them.

---

## Game files on the Android app

Picking a game folder syncs the installation against a list of files and their sha256 values.  A
listed file whose bytes differ is replaced, and the copy that was there is written to
`Documents/Generals/Reforged/Archived/gamefiles-<stamp>/` at its own relative path first.  Nothing is
deleted and nothing is refused: an edited or older file is archived, never objected to, and a file
the sync cannot bring in leaves the installation exactly as it was and is named in the launcher's
status card.  The sync runs on its own thread after the folder is picked, so it never delays a
launch, and `logcat -s GeneralsAndroid` shows it as `GAME_FILES:`.

The bytes are only written once their own sha256 matches the list's, so a proxy page, a partial
download or the wrong release costs a line in the log and nothing else.  A path that is absolute,
climbs out of the folder, or is not ASCII is refused: a list can never write outside the
installation the player picked.  Only listed files are touched, which is why the sync repairs the
installation's loose `Data/`, `Art/` and `Window/` files and leaves everything else alone.

Which list a build trusts:

- **The list the APK carries** (every build): `assets/overlay-manifest.txt`, written by
  `android-packages.sh` from the staged overlay, whose bytes come out of the same APK.  A repair
  therefore needs no network at all.
- **A published list** (a build that sets `ZH_GAME_FILES_URL`): the same JSON over HTTPS, with the
  bytes at the addresses it names.  `url` may be a full `https://` address or a path relative to the
  list's own folder, and may be left out entirely:

```json
{
  "version": "6.0.1",
  "files": [
    { "path": "Data/INI/CommandSetReforged.ini", "sha256": "<64 hex digits>",
      "url": "https://example.invalid/gamefiles/Data/INI/CommandSetReforged.ini" },
    { "path": "Data/INI/Armor.ini", "sha256": "<64 hex digits>" }
  ]
}
```

`ZH_GAME_FILES_URL` is read by `android/app/build.gradle.kts` into `BuildConfig.GAME_FILES_URL`, the
same way `ZH_UPDATE_URL` reaches the update check, so a distributor points a build at their own list
without changing code.  An https address is required; a build that sets nothing uses the APK's list.

`GeneralsMD/Code/Tests/run_android_storage_tests.sh` drives the rules on the build host (both list
formats, the path refusals, the archive, a payload that is not the one listed, and a source that is
down), so none of this needs a device to check.

## macOS and Linux install discovery

Saves and replays go to `~/Library/Application Support/Command and Conquer Generals Zero Hour Data`
on macOS and `~/.local/share/Command and Conquer Generals Zero Hour Data` on Linux. The game looks
for your Zero Hour folder in this order (first match wins, `PosixInstallRoot.cpp`, `PosixChooseInstallRoot`):

1. `-root <folder>` on the command line
2. `InstallPath` in `Registry.ini` in the data folder above, while it still holds the game
3. The known places below, for the staged build (`build-linux/ZeroHourReforged/bin/generals`) and the packages. A bare `build-linux/generals` uses its own folder instead
4. A folder chooser, asked until the choice holds Zero Hour. The answer goes into `Registry.ini`

| Where | Linux | macOS |
|:--|:--|:--|
| `~/Games/<name>` | yes | yes |
| `<library>/steamapps/common/<name>` for every Steam library (`~/.local/share/Steam`, `~/.steam/steam`, `~/.steam/root`, Flatpak Steam, and each library in `libraryfolders.vdf`, including SD cards) | yes | |
| `<library>/steamapps/common/<name>` for macOS Steam (`~/Library/Application Support/Steam` and `libraryfolders.vdf`, including external drives) | | yes |
| `/Applications/<name>` | | yes |
| CrossOver and Whisky bottles (`drive_c/GOG Games/<name>`, `drive_c/Program Files*/.../<name>`) | | yes |

`<name>` is any of `Command & Conquer Generals Zero Hour`, `Command and Conquer Generals Zero Hour`,
`Command & Conquer Generals - Zero Hour`, `Command & Conquer(tm) Generals Zero Hour` or `Zero Hour`,
spelled exactly. A folder counts when it holds `INIZH.big` and the original Generals' `Textures.big`
is in it, in `ZH_Generals/` or `Z_Generals/`, in `../Command & Conquer Generals`,
`../Command & Conquer(tm) Generals` or `../Z_Generals` beside it, or in the folder
`Generals\InstallPath` in `Registry.ini` names. File names match in any case. When only Generals is
missing, the chooser asks for its folder too. The Android launcher needs no chooser: it records the
folder holding the archives itself, whatever the folder is called.

### Extracting from discs or an `.iso`

`./extract-game.sh [--disc <iso|folder>] <iso|folder> [target]` lays the games out from a disc, an
`.iso` or a copy of a Windows install without installing or Wine: Zero Hour into `target`, Generals
into `target/ZH_Generals`. The default target is `~/Games/Command & Conquer Generals Zero Hour`, after
asking. Run it once per game with the same target. A game on two discs takes the second with `--disc`,
or the script asks for it:

```
./extract-game.sh --disc Generals-CD2.iso Generals-CD1.iso "$HOME/Games/Command & Conquer Generals Zero Hour"
```

An `.iso` needs `7z` or `bsdtar`. The boxed discs are Windows Installer media and need `msiinfo`
(msitools) and `cabextract`; InstallShield media such as The First Decade need `unshield`. Discs carry
1.00 and the engine is 1.04's, so files from a 1.04 install (Steam, the EA app) are safer.
