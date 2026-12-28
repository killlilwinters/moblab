# Working on Moblab

Use JDK 25 and Python 3.13. Run commands at the repository root. The commands below use `python` for the Python 3.13 executable. On Windows the Python launcher also accepts `py -3.13`.

- Build with `python -X utf8 build.py`. The launcher compiles the Java sources in `tools/moblab` into a content-addressed directory under `run/moblab`.
- Run all tests with `python -X utf8 test.py`. This builds as necessary and starts a single test JVM. HTTP assertions use an ephemeral loopback port in that JVM. The suite needs no game, packages, external network, or running service.
- Run `python -X utf8 tools/moblab/moblab.py help` to inspect the live API. A running process keeps its original classes. Use a free `MOBLAB_PORT` when testing a code change alongside another service. Never stop unrelated processes.
- To inspect a visual failure, open `run/moblab/<name>-diff.png`. Pink marks pixels with an absolute difference greater than 2 in any RGBA channel. Up to 50 such pixels per 224×224 image are tolerated. Review the cause before accepting a change. Run `python -X utf8 test.py --renew`, inspect all changed PNGs, then repeat the ordinary test command.
- To change the original example art, edit `examples/paint.py` and run it with Python 3.13. Commit the resulting models, textures, and animations. Keep test data self-contained.

## Media and movement

- The offline suite decodes GIF frames with the JDK and compares a composited frame. It checks the MP4 command and sound resolution with invented local files. It never executes FFmpeg. For an optional integration check, export a video on a private port, inspect the streams and duration with ffprobe, and measure decoded levels with FFmpeg.
- To test handoff, set an unused `MOBLAB_PORT` with its following port free. Run `serve`, begin a film, then run `serve --replace` from the same environment. Check the first film completes and a connected stdio bridge receives a tool-list notification on its next message. Leave any shared service alone.
- Keep the 320 MiB heap, streaming frame writes and one MP4 job at a time. Select encoders and external indexes only from the launch environment or ignored `moblab.local.json`. Never accept executable paths from MCP or scene data.
- Movement uses scene ticks from time zero. Test at multiple frame rates and out of order. Check swept width before introducing any path shortcut. When changing a pose, inspect the diff before renewing snapshots and explain the change in the commit.

## Code map

`Moblab.java` defines MCP schemas and dispatch. `Assets.java` owns checkout isolation and bounded caches. `Rig.java`, `Geometry.java`, and `Molang.java` turn assets into posed geometry. `Raster.java` owns projection and texel visibility. `Preview.java` controls framing and sheets. `Scene.java` expands timelines with `Routes.java`, `Motion.java` and `Gait.java`. `Player.java` paints the player figure and `PlayerPose.java` poses it. `HeldItem.java`, `SpecialItem.java` and `Spear.java` put items into its hands. `Check.java` and `Atlas.java` diagnose assets. `Film.java` coordinates the PNG, GIF and video writers. `Sounds.java` schedules cues and resolves events. `Viewer.java` schedules renders off the Swing event thread.

Keep the shared protocol backward compatible. Add a test for a behavior change and update MCP.md when schemas change. Use American English. Keep personal paths, accounts, private assets, game jars, extracted game resources, and build products out of version control. The standalone sources are authoritative. A mod may vendor an unchanged release of `tools/moblab` and provide its own configuration and integration tests.
