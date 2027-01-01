# A building drawn black while it is damaged — investigation

Branch: `1A-Workspace`, HEAD `10e117ecde` at the start of the investigation (working tree clean).
Date: 2027-01-01.
Mode: **static source investigation plus the four session log bundles the report came with. No Android
device or emulator was available, so nothing here is a device observation of the fixed frame.**

Report being investigated: some buildings turn into fully or almost fully black meshes while they take
damage or just after an explosion, and their detail and textures come back a short while later.

## 1. Verdict

**No root cause is claimed.** What the investigation established is a short list of the *only* ways
this renderer can draw a model black, that two of the three are excluded by the code and by the logs,
and that the remaining candidates cannot be separated without a device log. The change therefore
carries three things: the two diagnostic lines that separate the candidates, and one conservative
guard that removes the one candidate that is a *known* defect in this project's own art - a LOD copy
that kept its shape and lost its sheets - without touching anything else.

Read this together with `GLES-TERRAIN-BLACK-SCREEN-ROOT-CAUSE.md`, which is the same kind of
document: source evidence, ranked failure modes, and a confirmation plan instead of a claim.

## 2. Baseline

| Item | Value |
| --- | --- |
| Branch | `1A-Workspace` |
| HEAD at the start | `10e117ecde` |
| Working tree | clean |
| `origin/main` | `72238cc92` |
| `1A-Workspace` against `main` | 181 files, +20,870 / −2,548 |

The render-side changes that landed on this branch and not on `main`, newest first:

* `Common/AdaptiveDetailGovernor.{h,cpp}` and `W3DScene::chooseLODByScreenSize` — a model's share of
  the screen is read up to 1.9× larger while the picture rate this run asked for is being missed, so
  the same distance answers with a coarser LOD level, walked up over a few pictures.
* `W3DWater.cpp` (2), `SortingRenderer::sortParticles` smoke quantisation, `glyphrasteriser.cpp`.

`AdaptiveDetailGovernor` is the only one of these that can change *which model* a building is drawn
with, and it is the newest code on the branch.

## 3. The session logs

Four bundles (`generals-logs(1|4|5|6)`), each with `crash.log`, `generals-stderr.log` and
`launcher.log`. Builds: `cb17051…` (1), `07d5c58…` (4, 5, 6).

What they establish:

1. **Every game session in the logs is GLES.** `state=GRAPHICS_BACKEND compiled=gles requested=gles
   selected=gles`. Vulkan appears only as a *probe* process (`:probe`, `SDL_GPU driver: vulkan`,
   `GRAPHICS_TEST` 2D cases all `drawn and read back`). There is no Vulkan game frame in the logs, so
   the logs can neither convict nor clear Vulkan.
2. **The classic shadow pass never ran in any of them.** `DoShadows` prints `[GX-SHADOW] …` on its
   first call, and no log contains that line; the session summary agrees (`shadow=0` draws in every
   bundle). Shadows were off, so shadow volumes, projected shadows, `SunShadow` and the shadow-caster
   state are not the cause in these sessions — whatever the device report turns out to be, it is not
   the shadow pass.
3. **One black-draw regression is in the logs, dated.** Build `07d5c58` fails its own GLES 2D probe at
   the first case:

   ```
   2d: solid rectangle: pixel(32,32) is 0xff000000, expected 0xff2050c0
   ```

   The same probe passed on build `cb17051` (`2d: solid rectangle: drawn and read back`). The case is
   an untextured, unlit, `XYZRHW|DIFFUSE|TEX1` quad whose colour is the vertex diffuse, so on that
   build a vertex-coloured untextured draw produced black. This is a real regression between the two
   builds and the only hard evidence of a black draw in the bundles. It is *not* yet connected to the
   building report: the case's background is also black, so the probe cannot tell "drawn black" from
   "not drawn", and no model draw uses that vertex format.

## 4. What can blacken a model on this renderer

Read from the code that runs, not from expectation:

* A fixed-function pixel program multiplies the stage's colour by the sampled texel when the shader
  says `MODULATE`, and the texel of a stage the draw left empty is **white**, not black:
  `GlesProgramText.cpp` writes `vec4 stageTex = vec4(1.0)` when `CombinerStage::TextureBound` is false,
  and `TextureBound` is `Textures[stage] != NULL` (`PosixDevice9Draw.cpp`). It is part of the program
  key (`GlesProgramKey.cpp`), so a program built for a bound stage can never be reused for an empty
  one. **A missing texture cannot blacken a model.**
* An *engine* pixel program samples every stage it names whether a texture was bound or not, which is
  why `GlesDevice9::Bind_Textures` substitutes an opaque white texture for it
  (`Gles_Sampled_Texture`). Fixed-function programs bind nothing for an empty stage because their text
  does not sample it.
* A texture that cannot be resolved **refuses the draw** (`Bind_Textures` returns false) rather than
  drawing it black, and a mip chain shorter than the sampler asks for is clamped
  (`Gles_Mip_Plan_Of`), which is exactly the case GLES would otherwise sample black.
* The constant memo that caches materials, lights and fog is keyed by a serial every constant-feeding
  setter bumps (`Touch_Constants`), so a draw cannot inherit the previous draw's lights.
* What is left, for a lit model, is the lit colour itself:
  `vDiffuse = clamp(emissive + ambient × (sceneAmbient + Σ ambientAccum) + diffuse × Σ diffuseAccum, 0, 1)`
  (`GlesProgramText.cpp`). **If that is zero the model is black whatever its texture**, and the two
  ways to reach it are a vertex material with no ambient and no diffuse, or a light environment with
  no ambient and no lights.

So the report is one of: a zero lit colour, a genuinely black texture, or a draw that is not happening
at all (which reads as "gone", not "black").

## 5. Ranked candidates

1. **Adaptive detail selects a coarser copy of the building.** `chooseLODByScreenSize` multiplies the
   screen area by `AdaptiveDetail_Engine().model_area_scale()` (1.00 → 1.90), so a hit that costs
   frames makes buildings step to a coarser level, and the governor steps back up after its dwell —
   "detail and textures come back a short while later" is exactly a LOD change. `CHANGELOG.md` already
   records that some Reforged coarser copies are broken ("the lightest copy of some of them had lost
   its walls … a lighter copy that has lost more than half of the model is never drawn now"), and the
   existing guard (`HLodClass::Whole_LOD_Floor`, measured by surface area) only rejects a copy that
   *lost geometry*, not one that kept its shape but lost its sheets or its material colour.
   **Falsified by:** no `[GX-LOD]` line for the building that went black while it happened.
2. **A draw with no light at all.** `[GX-BLACKDRAW]` below names it, with the model, the ambient, the
   light count and the shroud state.
3. **A black sheet.** The damaged look (`m_damagedLook`, `FractureRenderObjClass::applyMaterial`) wears
   the `_D` copy of a material's sheet, created at cut time and uploaded on first use. A `_D` sheet
   whose upload is black would blacken a building exactly when it starts taking damage — and the
   fracture's `takeLook` can also bring a texture from a *different* model state. **Falsified by:**
   the building's own undamaged frames being textured and its damaged frames textured after the model
   swap, i.e. `[GX-LOD]` and `[GX-BLACKDRAW]` both silent.
4. **A state leak across the damage path.** Read and not found: `FractureRenderObjClass::Render`,
   `renderCaster` and `drawGeometry` restore the draw effect (`RequestedDrawEffect` /
   `SetDrawEffect`) on every path, the material pass is installed and uninstalled around each
   additional pass, and `RTS3DScene::renderOneObject` clears `rinfo.light_environment`,
   `rinfo.drawEffect` and both override stacks after every object. The one early `return` that leaves
   before the tail (`draw->getDissolveForDraw() >= 0.5f`) has nothing pushed yet at that point.

## 6. What this change adds

### 6.1 The sheetless LOD floor (candidate 1)

`HLodClass::Whole_LOD_Floor` already rejects a coarser copy that lost more than half of its surface.
It does not reject a copy that kept its shape and lost its sheets, which is the other half of the same
known defect: a sheetless level draws as a flat silhouette of its vertex material, and a vertex
material with no colour draws black.

`sheetlessLODFloor` (new, in `W3DScene.cpp`) measures, once per model name like `wholeLODFloor`, the
coarsest level that wears a sheet. When a level coarser than it wears none, that level and everything
coarser is never chosen:

* a model whose coarsest level has a sheet — the normal case — keeps every level, so nothing changes;
* a model with no sheets at all (a house-colour mesh) keeps every level, so nothing changes;
* only a model whose coarser copies are sheetless is held at its last textured copy, which is the
  level the model would draw with at close range anyway.

It is logged once per model, so a session that hits it says so:

```
[GX-LOD] ABBtCmdHQ: level 4 and coarser wear no sheet; the coarsest drawn is 3 of 4
```

This cannot make a picture coarser or plainer than it is today; it can only keep a textured copy
where a sheetless one was chosen. It does not force a colour, does not reload a texture, and does not
disable the shadow volumes, the fracture or the damage effects.

### 6.2 Two diagnostic lines

Both read-only, both capped, both plain `fprintf(stderr, …)` like `[GX-TERRAIN]` and `[GX-SHADOW]` so
they are in a release log without a debug build or an INI switch:

* `[GX-LOD] <model> draws level <n> of <m> (was <k>), screen area <a> × scale <s>, whole-model floor <f>`
  — printed the first time each model changes level, in `W3DScene::chooseLODByScreenSize`. If a
  building's black frames line up with a level change, candidate 1 is the answer.
* `[GX-BLACKDRAW] <model>: no light at all (ambient … , n lights), shroud …` — printed the first time
  each model is drawn with a light environment that cannot light it, in
  `RTS3DScene::renderOneObject`. If it never prints, candidate 2 is dead.

Neither can change a picture: one reads the numbers the LOD decision already computed, the other sums
the ambient and the lights it is about to hand the model.

## 7. Device plan

The engine's existing A/B switches make the first three candidates separable in one session each:

| Run | Switch | What a change means |
| --- | --- | --- |
| Full Detail at Distance **on** | Options > Graphics | No LOD change at all. If the black goes away, candidate 1 is proven. |
| `GENERALS_DISABLE_CLASSIC_SHADOWS=1` | environment | Only useful if `[GX-SHADOW]` appears; not needed while shadows are off. |
| Shadows off / on | Options > Graphics | The logs above already show off; a report with shadows on tests the shadow path. |
| One damaged building at a time, camera still | — | Pairs `[GX-LOD]` / `[GX-BLACKDRAW]` lines with the frames the report describes. |

## 8. Not proven

* The root cause of the reported black buildings. Nothing in this repository's history, host suite or
  the four session logs selects between candidates 1–3, and the sheetless floor above is a guard
  against one *known* broken-copy shape, not a proven answer to the report. If the next device log
  shows no `[GX-LOD] … wear no sheet` line for the building that went black, that guard was not it.
* That the `07d5c58` 2D probe regression (`0xff000000` for a vertex-coloured untextured quad) is
  related to the building report. It is a real regression and worth its own fix, but no model draw in
  the engine uses `XYZRHW|DIFFUSE` vertices.
* That the frame is fixed on a device. The Android build and the host suite are green in the run named
  on the commit; that is a build check, not a device frame.
