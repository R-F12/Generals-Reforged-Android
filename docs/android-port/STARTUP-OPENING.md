# The start-up opening: the launcher's splash, over the game's black window

The game's activity used to cover its black window with a skeleton of the load screen - the board in
outline, a card per seat, a tip, a load bar, each block a grey placeholder with a shimmer across it.
It is now the same opening the launcher itself plays: the ruler grid, the radar turning behind the
winged shield, ZERO HOUR and REFORGED, the sweep, the credit line and the version. The application
opens one way, and starting a game is that same greeting rather than a picture invented for the wait.

## What stayed, and what went

| Before | Now |
| --- | --- |
| `StartupSkeletonView` - placeholder geometry, one shimmer `ValueAnimator` | `StartupSplashView` - the opening's picture, one clock, 30 frames a second |
| attached by `NativeActivity.attachStartupSkeleton()`, dismissed by `dismissStartupSkeleton()` | `attachStartupSplash()` / `dismissStartupSplash()` |
| window painted the skeleton's graphite (`0xFF101215`) | window painted the opening's ground (`0xFF06080E`, `StartupSplashView.BACKGROUND`) |

The hand-off rule is untouched, and so is `StartupHandoff`: the cover goes away when the engine
reports `LOADING_SCREEN` (its load bar is on the display), immediately on `FAILED` or `EXITED`, and
after `RUNNING_GRACE_MS` (4 s) for a session that never shows a load screen at all. The crossfade is
the same 220 ms.

## Two files, one picture

The picture exists twice, on purpose:

| File | Host |
| --- | --- |
| `ui/screens/splash/SplashIntro.kt` | the launcher, a Compose screen |
| `StartupSplashView.java` | the game, SDL's surface, a plain `View` |

The game's activity is not a Compose host, and putting a Compose runtime in the window the engine is
about to take would cost exactly the start-up the cover exists to hide. So the second copy draws the
same picture with `android.graphics`, and both carry the original's numbers:

| Number | Value |
| --- | --- |
| the unit | the screen is `460.8` units tall, narrowed only when the window is too narrow for the radar, the sweep or a line of the wordmark |
| emblem | `150` units tall, cropped from a `432`px master at `(95, 100)-(337, 332)`, sitting at `0.40 * height` less `0.72` of its own height |
| radar | radius `115`, three rings, beam turning once in `4000` ms, five blips |
| wordmark | `ZERO HOUR` at `34` units bold, `REFORGED` at `15` bold in the active green, `70` units under the emblem |
| sweep | `220` wide, crossing in `1600` ms, `52` units under the wordmark |
| credit and version | `16` units centred, `13` units in the corner at inset `36` |
| palette | ground `06080E`, frame `2F37A8`, lit edge `00E3FF`, active `BAFF0C`, muted `A4AABE`, soft `D6DAE4` |

**Change one and change the other.** They are checked against each other by reading, not by a test:
the launcher's copy is Compose and the game's is a `View`, and neither can render the other's code.

## Where the game's copy differs from the launcher's

- **It is held, not timed.** The launcher's opening is a greeting over a screen that is already
  composed, so it leaves after 1.5 s. This one covers a game that is not ready, so it stays until
  the hand-off says otherwise.
- **Thirty frames a second** (`FRAME_MILLIS = 33`). The engine is initialising on the same device -
  on a first run it is copying and unpacking its data - and a greeting must not take the frames it
  needs. The radar turns once in four seconds, so thirty frames of it look like sixty.
- **A tap does nothing.** The view consumes touches so one cannot reach SDL's surface before the
  engine is listening; there is no "leave early" because there is nowhere to leave to.
- **One frame when animations are off.** `ValueAnimator.areAnimatorsEnabled()` is false under the
  accessibility setting and in the state a battery saver puts the phone in, and the picture is
  nothing but movement.

## Verification

- `StartupSplashView.java` compiles against the platform `android.jar` (API 36) with a stand-in `R`;
  `NativeActivity`, `StartupHandoff`, `GameRunJournal` and `TamperWarning` compile with it.
- `GeneralsMD/Code/Tests/run_android_storage_tests.sh`: 463 host checks pass, and the resource
  checker (which covers the launcher's opening, the translations and the escapes) passes.
- The geometry was rendered on the host from the same numbers, landscape and portrait, and compared
  with the launcher's own picture: the emblem sits on the radar, the wordmark and the sweep fall
  where the original puts them, and a portrait phone narrows the unit so the wordmark still fits.
