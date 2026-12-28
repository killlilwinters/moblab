# Moblab

Preview, animate, and check GeckoLib creatures without launching Minecraft. One Java process serves a desktop viewer, a command line, and any number of local MCP clients. Every request identifies a checkout, so teammates or agents can work on separate copies without swapping asset folders.

![Eight creatures of the Frostbound mod, drawn by Moblab](docs/frostbound.png)

*Creatures of The Frostbound Journey, drawn by Moblab.*

Moblab was developed by **GPT-6.3 Astra** to help make **The Frostbound Journey** (Frostbound), a winter total-conversion mod for Minecraft, and is still used for it: while several agents build new creatures side by side, one Moblab process shows each of them their own work. It has been tested with 36 Frostbound creature and effect rigs, [compared with captures from the game](#comparison-with-minecraft). The repository itself comes with two small models of its own, Sprig and Puff, so the examples and tests run offline without a game installation.

![Sprig, a bell beetle, from four angles](docs/views.png)

## Quick start

Install JDK 25 and Python 3.13. Set `JAVA_HOME` or put the JDK on your path. From the repository root on Windows, run the following in PowerShell.

```powershell
.\moblab.cmd window mob=sprig
.\moblab.cmd sheet mob=puff animation=listen frames=6
.\moblab.cmd film scene=examples/detour.json yaw=-14 pitch=23
.\moblab.cmd check mob=sprig
```

On other platforms use `python3.13 -X utf8 tools/moblab/moblab.py` in place of `.\moblab.cmd`. The first call compiles and starts the server. Run `python3.13 -X utf8 build.py` to compile separately. Only the JDK and Python standard library are needed. Generated files live under `run/moblab/` in the requested checkout.

In the window, drag to rotate and scroll to zoom. Pick a clip, pause, scrub, or toggle Night to inspect emissive paint. Save a model, texture, or animation and the viewer reloads it.

## See the motion

![Sprig opening and closing its wings in a loop](docs/sprig.gif)

```powershell
.\moblab.cmd film mob=sprig animation=flutter format=gif size=320 yaw=-28 pitch=18
.\moblab.cmd film scene=examples/detour.json format=mp4 framing=actors yaw=-14 pitch=23
```

To show motion in chat, attach the returned GIF or MP4. Each export also includes a PNG contact sheet. GIFs use a single palette, loop forever, and need only Java. MP4 uses your own FFmpeg with H.264 and AAC. Both default to 480 px and 16 fps. Leaving out `format` keeps the original APNG defaults.

For video sound, add a `sounds` array to the scene or film request. Moblab also reads animation `sound_effects`. It resolves event names through local sound catalogs and warns about missing events. The example creatures have no recorded sounds. See [film](MCP.md#film) for setup and a timed cue.

![Six moments of the beetle opening and closing its wings](docs/flutter.png)

`sheet` keeps the camera scale fixed across time. Use `animation=idle+flutter@0.6` to layer motion, or compare a working tree to a local commit with `ref=HEAD`. Repeat a picture request with `pick` and pixel coordinates to find the visible bone, cube, face, and texture coordinates.

![Sprig walks around a tree to meet Puff](docs/detour.png)

[Detour](examples/detour.json) sends a beetle around a tree and starts an animation after it arrives. [Sealed goal](examples/sealed.json) shows the failure action. The router accounts for the actor's width and height, one-block steps, water, and patience. It also checks straight paths between frames for block collisions.

Actors walk according to the distance they travel, even when pulled along a timeline. A [gait file](MCP.md#gaits) can describe a mod's own moving bones. Use `while_moving` for wheels that should stop when the actor does.

In Frostbound a Cane Crane walks around a trunk to the frozen syrup, stands on one leg until its foot freezes on, tugs, comes off, sits down, and looks around to see whether anybody noticed.

![A Frostbound crane walks around a trunk and plays its scene](docs/crane.png)

## Use your assets

Supply `root` as an absolute checkout path. Without configuration, Moblab looks for a single namespace under `src/main/resources/assets` with these files.

```text
<namespace>/geckolib/models/entity/<mob>.geo.json
<namespace>/geckolib/animations/entity/<mob>.animation.json
<namespace>/textures/entity/<mob>.png
<namespace>/textures/entity/<mob>_glowmask.png
```

The animation and glow mask are optional. For a different layout, put [moblab.json](moblab.json) at the checkout root. `assets` is a relative directory, `namespace` selects the mod, `hitboxes` maps each rig to width and height in blocks, and `materials` supplies original flat block colors. `registries` may list relative Java source files containing literal entity registrations with `.sized(width, height)`.

The [counterattack scene](examples/counter.json) uses Moblab's own player, creature and block colors and works offline. For game items, vanilla block models and texture comparisons, set `MOBLAB_VANILLA` to your installed game jar **before starting the server**. You can also set `vanillaJar` relative to the launch checkout in its config. Moblab does not download or distribute Minecraft assets.

Use `serve` to start the shared HTTP endpoint, or `stdio` for an on-demand bridge. See [MCP.md](MCP.md) for all nine tools and [AGENTS.md](AGENTS.md) for build and test instructions.

After updating the code or local media settings, run `.\moblab.cmd serve --replace`. The old service finishes its active calls and the new one takes the same port. Reopen any desktop window. Versions before 1.1 need one manual restart or an idle exit before they can be replaced this way.

## Comparison with Minecraft

![Frostbound goblin foreman in the game and in Moblab](docs/comparison.png)

The left crop is an in-game capture of Frostbound's goblin foreman. The right is a software render with the same camera, an estimated idle time, and the entity's 1.5× scale. Both backgrounds were replaced for comparison. The full validation used six angles per rig. Some captures contained dropped items, snow, particles, or another entity, and several subjects were missing or obscured. Those shots cannot establish a clean match.

## Scope and limits

- The renderer supports cuboids, bone and cube pivots, mirrored box UVs, per-face UVs, skin variants, light and masks, and selected renderer behaviors. It reads assets without executing mod code.
- Linear, sine, quadratic, and step interpolation and a limited set of time-based Molang expressions work. Custom Java animation controllers, complex expressions, item transformations, translucent sorting, and special effects can differ in game.
- The scene engine assumes a flat ground plane and axis-aligned collision boxes. It does not simulate AI, fluids, terrain generation, or entity-to-entity collisions.
- The checks are heuristics. Shared UVs and stationary poses may be intentional. Verify critical interactions and final visuals in game.
- The server binds only to loopback, accepts local clients without credentials, caps the Java heap at 320 MiB, and schedules at most three render workers. It exits after three idle hours. Only use it on a trusted computer with trusted checkouts.
