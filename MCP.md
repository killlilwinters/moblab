# Connecting to Moblab

Run `python -X utf8 tools/moblab/moblab.py serve` with Python 3.13. The command starts or reuses the local Java service and prints its URL. Configure your MCP client for **Streamable HTTP** at `http://127.0.0.1:47321/mcp`. Use `MOBLAB_PORT` to choose a different port before startup. The service binds to IPv4 loopback only. It accepts POST requests with JSON bodies, responds with JSON, and returns 202 for notifications. Omit the Origin header or use the matching HTTP origin. GET does not open an event stream. There are no session IDs.

For a client that launches a standard input/output process, use the Python 3.13 executable and the arguments `-X utf8 <absolute-script-path> stdio`. That small bridge starts the same service on demand. A URL-only client needs a running server. The service exits after three idle hours. Closing a client does not stop it.

Run `serve --replace` after installing a new version or changing the environment. It compiles first, waits for the old service to finish its requests, and reuses the same port. CLI and stdio clients retry automatically. The bridge announces `notifications/tools/list_changed` on the next exchange with a different instance. Direct HTTP clients should retry HTTP 503 after the indicated delay and reconnect on a brief connection refusal. Desktop windows close at handoff. A pre-1.1 server needs one coordinated restart or an idle exit first.

## Wire format

Send `Content-Type: application/json` and `Accept: application/json, text/event-stream`. An example exchange follows. Replace `ROOT` throughout with an absolute local checkout path. The client can use the path of this repository for the demos.

```json
{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"preview","version":"1"}}}
```
```json
{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-11-25","capabilities":{"tools":{}},"serverInfo":{"name":"moblab","version":"1.1"}}}
```

Send `notifications/initialized`, then `tools/list` for the current schemas. Wrap the request examples below as the `params` of a `tools/call` request.

```json
{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"picture","arguments":{"root":"ROOT","mob":"sprig","view":"front"}}}
```
```json
{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"sprig\n640x640\nROOT/run/moblab/mob-….png"},{"type":"image","mimeType":"image/png","data":"…"}]}}
```

The examples abbreviate file names, base64 data, and long text. Image tools return the full-size file path and a PNG preview, which may be reduced for transport. The CLI prints the text part. Tool failures return `isError: true` and text with a reason. Malformed requests and unknown RPC methods use JSON-RPC errors. Each POST body is limited to 256 KiB.

## Shared arguments

Every tool requires the string `root`. All paths inside a scene must be relative to that checkout. Keep generated output under `run/moblab/`. The server uses model and texture modification times to invalidate cached data. For Git comparisons it reads the checkout's local objects with Git. A user-installed game jar is optional. Set `MOBLAB_VANILLA` before starting the service for game assets.

| Group | Optional parameters |
| --- | --- |
| Pose | `animation` string, `time` seconds, `walk` amount, `stride` phase, `lookYaw` and `lookPitch` degrees, `scale` multiplier, `baby` boolean, `variant` texture suffix, `item` ID, `hand` attachment bone, `raw` boolean to skip renderer adjustments, `replace` boolean for overriding keyed channels, `translucent` boolean to force or forbid blending (by default a texture with half-transparent texels is blended, any other is cut out) |
| Frostbound pose controls | `candy` flavor or `none`, `thread` length in blocks, `rear` amount, and booleans `busy`, `laden`, `chested`, `redNose`, `saddled`, `tamed`, `unarmored`, `phased` |
| Camera | `view` string (`front`, `side`, `back`, `top`, default `three_quarter`), `yaw` and `pitch` degrees, `size` pixels, `zoom` multiplier, `panX` and `panY` to move the view right and up by a fraction of the fitted span (for close-ups together with `zoom`), `background` hex RGB or `dark`, `light`, `transparent`, `light` numeric brightness 0–1.5, and booleans `dark`, `grid`, `player` |
| Sequence | `duration` seconds, `frames` count (1–36), `angles` comma-separated presets or yaw values, `columns` count |

Use `animation=rest` for the bind pose. Clip names may be full or shortened to their last component. A plus layers clips. An optional weight such as `idle+flutter@0.6` scales the second layer. The default adds position and rotation and multiplies scale. `replace=true` instead interpolates each keyed channel toward the later layer. A real `move.walk` takes precedence over the built-in walk. Pose defaults depend on the rig.

## Tool calls

### list

Optional `mob` and `variant`. Without a mob, list names, bone counts, and animation lengths. Give one name for the bones. A star marks a looping clip.

```json
{"name":"list","arguments":{"root":"ROOT","mob":"sprig"}}
```
> sprig  11 bones  misc.idle 2.0s*  move.flutter 1.0s*  move.walk 0.6s*
> root, body, head, wing_r, antenna_r, leg_fr, leg_hr, wing_l, antenna_l, leg_fl, leg_hl

### picture

Required `mob`, plus Pose and Camera. Use a comma-separated string of creatures to line them up at a common scale. Size is 64–1280 px, default 640. The 1.8-block player reference works offline.

```json
{"name":"picture","arguments":{"root":"ROOT","mob":"sprig,puff","view":"front","grid":true,"size":640}}
```
> sprig,puff · 640x640 · ROOT/run/moblab/mob-….png + PNG

### pick

Required `mob`, integer `x`, integer `y`, plus Pose and Camera. Repeat the exact picture arguments. Coordinates start at the full-size PNG's top left and cube indices start at zero within each bone.

```json
{"name":"pick","arguments":{"root":"ROOT","mob":"sprig","x":320,"y":320}}
```
> head#0 east texel 64,7

### sheet

Required `mob`, plus Pose, Camera, Sequence, and optional `ref` for a local Git revision. The default is five angles or six moments of a named animation. Size is per cell, 64–640 px, default 288. The full sheet is limited to 36 cells and five million image pixels before labels.

```json
{"name":"sheet","arguments":{"root":"ROOT","mob":"sprig","animation":"flutter","angles":"front,side","frames":6,"columns":6}}
```
> sprig · 1728x624 · ROOT/run/moblab/mob-….png + PNG

### texture

Required `mob`, optional `variant`. Gray checkerboard marks unused space. Pink marks clear texels inside UV rectangles. The legend maps cube indices to bone names. Shared rectangles can have more than one owner.

```json
{"name":"texture","arguments":{"root":"ROOT","mob":"sprig"}}
```
> 128x128 | 14748 unused, 0 clear in UVs | gray = unused, pink = clear, numbers = cube index
> 1226x1032 · ROOT/run/moblab/mob-….png + PNG

### check

Required `mob`, plus Pose, integer `samples` per clip (2–48, default 10), `speed` in blocks/s for foot slip, and `details` boolean. Choose `animation` to focus motion sampling. Checks operate on the rig, without attached items. An exclamation point marks a likely problem, a question mark a review note. Distances use 16 model pixels per block. Texture character uses mean neighboring luma change and the fraction of edges differing by 64/255 or more. A local game jar adds ranges from 15 vanilla textures.

```json
{"name":"check","arguments":{"root":"ROOT","mob":"sprig","samples":12,"details":true}}
```
> sprig | 0 warning groups | luma change 7.0, hard edges 2.2% (no game jar)
> visible 0.74 x 0.94, registered 0.80 x 0.85 blocks

### scene

Required `scene` string (relative JSON file or serialized JSON), plus `time`, Camera and Sequence. Put actors and scale references in the scene. Set `frames=1` for one moment. Positions are in blocks with Y up and negative Z forward. Actors use foot centers. Block fills use minimum corners and positive sizes along X, Y and Z.

```json
{"name":"scene","arguments":{"root":"ROOT","scene":"examples/detour.json","frames":3,"columns":3,"size":400,"yaw":-14,"pitch":23}}
```
> scene · sprig arrived after 2.82 s · 1200x424 · ROOT/run/moblab/mob-….png + PNG

The [detour](examples/detour.json) and [sealed goal](examples/sealed.json) files show both outcomes. A minimal scene looks like this.

```json
{
  "duration": 5,
  "blocks": [{"block":"trunk","at":[-0.5,0,0],"size":[1,2,1]}],
  "actors": [{"mob":"sprig","at":[-2,0,0.5],"keys":[
    {"t":0,"walk_to":[2,0,0.5],"speed":1.2,"patience":4,"swims":false,
     "then":{"animation":"flutter"},"otherwise":{"animation":"idle"}}
  ]}],
  "particles": [{"at":[0,1,0],"velocity":[1,2,0],"gravity":4,"start":1,"end":2,"scale":0.1,"color":"ffd473"}]
}
```

- Actors can use `mob`, `item`, or `player: true`. Use `name` to distinguish repeated mobs. Set `start`, `end`, `offset`, `hidden`, pose options, position `at`, and rotations `yaw`, `pitch`, `roll`. `keys` use absolute seconds `t`. Position and numeric controls interpolate. A clip change starts its [transition](#clip-timing) at the key.
- `walk_to` searches a block grid with one-block steps, a flat floor at zero, default speed 1.2 blocks/s, and patience 10 s. Walks delay later keys until they finish. `then` starts only on arrival. `otherwise` defaults to idle. Water requires `swims: true`. Override collision `width` and `height` on an actor if its registered size is unavailable. Block collision defaults to a solid unit cube. Override `solid` or `height` for decorative models. Swept collisions with solids include actor, block and time, even between sampled frames.
- Up to 12 actors and 64 particles are supported. The search is bounded to 4096 cells. Paths avoid solid blocks, without coordinating actors with each other. Use explicit keys to stage interactions.

Set `framing=actors` to fit all visible actors across the sampled times, ignoring blocks, particles and actors at scale 0.001 or smaller. The default `all` includes the scenery. The film camera samples every output frame. The storyboard camera samples its own tiles.

Routes take clear diagonal shortcuts using the actor's entire collision box. They ease at departure and arrival, steer into corners and turn toward the final yaw. Use `"snap":true` on a yaw key to turn instantly. The animation on a `walk_to` key stays underneath the gait, defaulting to `misc.idle` or rest.

Both `walk_to` and ordinary position keys drive stride. At 20 Hz, horizontal distance times four sets a target capped at one. Speed moves 40% toward that target each tick and accumulates into walk position. Babies use triple position. Set `walk` explicitly to override speed, or `"gait":false` to disable procedural motion. For rolling parts, add `"while_moving":"move.roll","distance_per_loop":1.57` to an actor or key. Distance is measured in blocks from that key, and the clip holds its phase at rest. By default one loop covers the actor's speed times the clip length. Use `"while_moving":null` to clear the layer.

#### Actors and effects

[Counterattack](examples/counter.json) shows a player walking up, getting knocked down, recovering and striking back. Try `film scene=examples/counter.json format=gif framing=actors yaw=-16 pitch=12`.

- `"player":true` uses an original painted figure with the proportions, stride and poses of a real player. Key `lookYaw` and `lookPitch` in degrees, items, uses and poses as described under [Players](#players). Set `skin` to a jacket color like `"teal"` or `"a34e46"`, or an object with optional `face`, `hair`, `jacket`, `scarf`, `trousers` and `boots` colors.
- Key `"hurt":true` for ten ticks of red tint. `"dies":true` tips the actor over and removes it after 20 ticks. A key with `"throw":{"velocity":[-0.3,0.36,0],"gravity":0.08,"drag":0.91}` launches it in world blocks per tick. Gravity and horizontal drag are optional. Vertical drag is 0.98. Actors land on solid block tops or the zero plane and slide with friction 0.546. The next explicit `at` eases into control. This is floor physics only. Walls still produce overlap reports.
- To carry an item, put `"held_by":{"actor":0,"bone":"hand_r","offset":[0,0,-0.1]}` on its key. The next key without `held_by` releases it at the anchor or the new `at`. Actor indices start at zero. Offsets use local blocks. Omit `bone` for the actor origin. Mob anchors use bone pivots. Player anchors include `root`, `body`, `head`, and `arm_r`, `hand_r`, `leg_r` with matching left-side names.
- Add a top-level `strips` array for ropes, rays or rails. Each endpoint is a block position or an anchor like the one above. Width and downward sag use blocks. Colors are RRGGBB or RRGGBBAA. Use a texture ID such as `minecraft:block/oak_planks` or `lanterns:entity/sprig`. Set `flat` for a horizontal strip. The default faces the camera. Use `start`, `end` and timed keys for endpoints, width, color and sag.

```json
{"strips":[{"from":{"actor":0,"bone":"hand_r"},"to":[2,1,0],"width":0.05,"color":"c59b68ff","sag":0.3,
  "keys":[{"t":1,"to":[3,1,0],"sag":0.1},{"t":2,"width":0,"color":"c59b6800"}]}]}
```

#### Players

This scene moves from an ordinary grip into a crouching block and then raises both arms.

```json
{
  "duration": 3,
  "actors": [{
    "player": true, "at": [0, 0, 0],
    "item": "iron_sword", "offhand": "shield",
    "keys": [
      {"t": 0.5, "crouch": true, "use": "block"},
      {"t": 1.2, "crouch": false, "use": "none", "item": null, "offhand": null},
      {"t": 2, "arms": {"right": -90, "left": [-120, 10, -15]}},
      {"t": 2.5, "arms": {"right": -90, "left": [-120, 10, -15]}},
      {"t": 3, "arms": null}
    ]
  }]
}
```

- Put an item ID in `item` for the right hand or `offhand` for the left. Bare IDs mean Minecraft and need your game jar, except for a plain stand-in shield. Use a namespace for the project's own items, such as `lanterns:lamp`. Clear a hand with `null` or `"none"`. Item definitions pick the model, its parents supply missing display settings, and shields, banners, tridents and other special items use separate meshes.
- Set `use` to `block`, `bow`, `charge` (crossbow), `charged` (arrow), `rocket`, `trident`, `spear`, `spyglass`, `horn`, `brush`, `eat`, `drink`, `cast` (fishing rod) or `none`. The matching hand is found automatically. Set `useHand` to `left` or `right` for an ambiguous pair. A new use key starts the clock. Set `useTicks` to freeze one stage, then clear it with `null`. A bow's look changes at ticks 13 and 18, and an ordinary crossbow charges in 25 ticks. Eating and drinking keep the regular third-person grip.
- `arms` overrides the final arm angles, including during a swing. Each side accepts a pitch or `[pitch, yaw, roll]` in degrees. Zero hangs down, -90 reaches forward and -180 reaches overhead. Positive roll lifts the right arm outward, negative roll lifts the left. Omitted arms keep their previous settings, and a null side returns to its automatic pose. Keys ease over the interval from the previous scene key. Repeat a value to hold it.
- `"swing":true` starts one six-tick strike, optionally with `"swingHand":"left"`. Other poses are `sit` (or `ride`), `swim`, `fallFlying` and `lie` (face up, with the actor origin at the feet). Supply the height of the mount or bed in `at`.
- `crouch` switches at the key. The legs move back four model pixels and the figure sinks by two, so a solid floor covers part of each boot. For a sneak, walk at about 1.3 blocks/s.
- To wear a skin from the game jar or the project, use its texture ID, as in `"skin":{"texture":"minecraft:entity/player/slim/alex"}`. A 64x64 skin includes its outer layers, a 64x32 skin mirrors the right limbs. A `/slim/` directory selects three-pixel arms. Set `slim` in the object to override that.

#### Clip timing

Set `"blend_mode":"geckolib"` (default) or `"blend_mode":"crossfade"` and `"blend":4` in `moblab.json`. Blend lengths are ticks, 20 per second. Actors and individual animation keys may override `blend`. Zero cuts immediately. The first pose, single pictures and mob-only films skip scene transitions.

GeckoLib holds the incoming clip at time zero during the transition. A 0.3 s clip marker after a change at 1.0 s fires at 1.5 s with a four-tick blend. Crossfade starts the new clock immediately, so the marker fires at 1.3 s. The complete outgoing pose including gait is sampled just before the change. Smoothstep mixes it into the running pose along the shorter rotation arc. Parts grow at their new pose and shrink at their old pose. Scene and film answers give the actor index, clip change, transition length and playback start. Explicit scene sound times stay absolute.

#### Gaits

The built-in fallback recognizes four legs named `leg_fr`, `leg_fl`, `leg_hr`, `leg_hl`. To replace guessed motion, set `"gaits":"gaits.json"` in `moblab.json` and put a file like this at that checkout-relative path.

```json
{"sprig":{"speed":2.2,"clips":["misc.idle"],"bones":{
  "leg_fr":{"rotation":["math.cos(query.walk_pos*38.17)*80*query.walk_speed",0,0],"position":[0,0,0],"scale":1},
  "leg_fl":{"rotation":["-math.cos(query.walk_pos*38.17)*80*query.walk_speed",0,0]}
}}}
```

Each rig's optional `speed` is the route default in blocks per second. Actor and key speeds take precedence. Omit `clips` to apply a gait to every clip. The built-in walk also enables it. Empty `bones` disables the guess. Rotation in degrees and position in model units add to the animation channels with the same axis signs. Scale multiplies. Expressions support `query.walk_pos`, `query.walk_speed` (0–1), `query.anim_time` (clip seconds), `query.life_time` (scene seconds), `query.head_yaw` and `query.head_pitch` (degrees).

### film

Supply either `mob` or `scene`. Accepts Pose, Camera, Sequence, `framing`, `fps` (1–30), `format` and `sounds`. The PNG sheet uses `frames`, default six. The animation stays on disk. All formats report an absolute path, duration, dimensions, byte count and sound status.

| format | Defaults | Limits |
| --- | --- | --- |
| `apng` (default) | 288 px, 12 fps, silent | 180 frames, 30 million pixels |
| `gif` | 480 px, 16 fps, silent, loops forever | 600 frames, 96 million pixels |
| `mp4` | 480 px, 16 fps, H.264 yuv420p with faststart, stereo AAC | Same as GIF, even size |

Explicit `size` (64–640) also sets the sheet tile size. The sheet defaults to 288 px per tile even for GIF and MP4.

```json
{"name":"film","arguments":{"root":"ROOT","mob":"sprig","animation":"flutter","fps":12,"size":256,"frames":4,"columns":4}}
```
> sprig · ROOT/run/moblab/mob-….apng · 1.000 s | 256x256 | … bytes | silent · 1024x280 · ROOT/run/moblab/mob-….png + PNG

```json
{"name":"film","arguments":{"root":"ROOT","mob":"sprig","animation":"flutter","format":"gif","size":320,"yaw":-28,"pitch":18}}
```
> sprig · ROOT/run/moblab/mob-….gif · 1.000 s | 320x320 | 135643 bytes | silent · contact sheet + PNG

```json
{"name":"film","arguments":{"root":"ROOT","scene":"examples/detour.json","format":"mp4","framing":"actors","sounds":[{"t":1.2,"sound":"minecraft:block.wood.step","volume":0.8,"pitch":1.1}]}}
```
> film · ROOT/run/moblab/mob-….mp4 · 5.000 s | 480x480 | … bytes | 1 cue: minecraft:block.wood.step · contact sheet + PNG

#### Sound and local settings

Only MP4 needs FFmpeg with libx264 and AAC. Before starting the server, set `MOBLAB_FFMPEG` to the executable or put it on `PATH`. For a specific local game version set `MOBLAB_ASSET_INDEX` to the JSON file under the game's `assets/indexes`. Otherwise the launcher looks for the highest numeric index in the NeoForm and standard game asset stores. The index and adjacent hashed objects are read locally. Account and profile files are never needed.

The ignored `moblab.local.json` at the launch checkout root accepts `ffmpeg` and `assetIndex` paths. Environment variables take precedence, and FFmpeg on `PATH` takes precedence over the local setting. An MCP request cannot select a program to execute.

Add `sounds` to a scene JSON file or a film call, including a single mob. Both lists combine with clip `sound_effects` keyframes such as `{"0.25":{"effect":"example:tap"}}`. Cue `t` is absolute timeline time in seconds. A time offset skips earlier cues. Each cue has `sound` and optional `pitch` and `volume`, both defaulting to one. Up to 64 cues can start in a film.

Use namespaced events from `assets/<namespace>/sounds.json`. The resolver follows nested event references, selects weighted variants with a fixed seed, and combines pitch and volume. Final pitch is limited to 0.5–2 and changes playback speed. The mix uses a peak limiter. Missing names produce warnings. A film with no resolved cues has a silent AAC track. Sounds triggered only by game code need explicit cues.

### window

Optional `mob` and `animation`. Opens or replaces the shared desktop viewer on the host. Use it only when someone wants the window.

```json
{"name":"window","arguments":{"root":"ROOT","mob":"puff","animation":"listen"}}
```
> Opening puff | drag to turn, wheel to zoom
