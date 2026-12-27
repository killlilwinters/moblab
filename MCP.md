# Connecting to Moblab

Run `python -X utf8 tools/moblab/moblab.py serve` with Python 3.13. The command starts or reuses the local Java service and prints its URL. Configure your MCP client for **Streamable HTTP** at `http://127.0.0.1:47321/mcp`. Use `MOBLAB_PORT` to choose a different port before startup. The service binds to IPv4 loopback only. It accepts POST requests with JSON bodies, responds with JSON, and returns 202 for notifications. Omit the Origin header or use the matching HTTP origin. GET does not open an event stream. There are no session IDs.

For a client that launches a standard input/output process, use the Python 3.13 executable and the arguments `-X utf8 <absolute-script-path> stdio`. That small bridge starts the same service on demand. A URL-only client needs a running server. The service exits after three idle hours. Closing a client does not stop it.

## Wire format

Send `Content-Type: application/json` and `Accept: application/json, text/event-stream`. An example exchange follows. Replace `ROOT` throughout with an absolute local checkout path. The client can use the path of this repository for the demos.

```json
{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"preview","version":"1"}}}
```
```json
{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-11-25","capabilities":{"tools":{}},"serverInfo":{"name":"moblab","version":"1.0"}}}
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
| Camera | `view` string (`front`, `side`, `back`, `top`, default `three_quarter`), `yaw` and `pitch` degrees, `size` pixels, `zoom` multiplier, `background` hex RGB or `dark`, `light`, `transparent`, `light` numeric brightness 0–1.5, and booleans `dark`, `grid`, `player` |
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

Required `mob`, plus Pose and Camera. Use a comma-separated string of creatures to line them up at a common scale. Size is 64–1280 px, default 640. The player is a 1.8-block reference and needs local game assets.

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

- Actors can use `mob`, `item`, or `player: true`. Use `name` to distinguish repeated mobs. Set `start`, `end`, `offset`, `hidden`, pose options, position `at`, and rotations `yaw`, `pitch`, `roll`. `keys` use absolute seconds `t`. Position and numeric controls interpolate. A changed animation starts at the key.
- `walk_to` searches a block grid with one-block steps, a flat floor at zero, default speed 1.2 blocks/s, and patience 10 s. Walks delay later keys until they finish. `then` starts only on arrival. `otherwise` defaults to idle. Water requires `swims: true`. Override collision `width` and `height` on an actor if its registered size is unavailable. Block collision defaults to a solid unit cube. Override `solid` or `height` for decorative models. Swept collisions with solids include actor, block and time, even between sampled frames.
- Up to 12 actors and 64 particles are supported. The search is bounded to 4096 cells. Paths avoid solid blocks, without coordinating actors with each other. Use explicit keys to stage interactions.

### film

Supply either `mob` or `scene`. Accepts Pose, Camera, Sequence, and `fps` (1–30, default 12). The PNG sheet uses `frames`. APNG length follows duration and fps, limited to 180 frames and 30 million pixels total. The animation stays on disk.

```json
{"name":"film","arguments":{"root":"ROOT","mob":"sprig","animation":"flutter","fps":12,"size":256,"frames":4,"columns":4}}
```
> sprig · ROOT/run/moblab/mob-….apng · 1024x280 · ROOT/run/moblab/mob-….png + PNG

### window

Optional `mob` and `animation`. Opens or replaces the shared desktop viewer on the host. Use it only when someone wants the window.

```json
{"name":"window","arguments":{"root":"ROOT","mob":"puff","animation":"listen"}}
```
> Opening puff | drag to turn, wheel to zoom
