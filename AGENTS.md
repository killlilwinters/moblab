# Working on Moblab

Use JDK 25 and Python 3.13. Run commands at the repository root. The commands below use `python` for the Python 3.13 executable. On Windows the Python launcher also accepts `py -3.13`.

- Build with `python -X utf8 build.py`. The launcher compiles the Java sources in `tools/moblab` into a content-addressed directory under `run/moblab`.
- Run all tests with `python -X utf8 test.py`. This builds as necessary and starts a single test JVM. HTTP assertions use an ephemeral loopback port in that JVM. The suite needs no game, packages, external network, or running service.
- Run `python -X utf8 tools/moblab/moblab.py help` to inspect the live API. A running process keeps its original classes. Use a free `MOBLAB_PORT` when testing a code change alongside another service. Never stop unrelated processes.
- To inspect a visual failure, open `run/moblab/<name>-diff.png`. Pink marks pixels with an absolute difference greater than 2 in any RGBA channel. Up to 50 such pixels per 224×224 image are tolerated. Review the cause before accepting a change. Run `python -X utf8 test.py --renew`, inspect all changed PNGs, then repeat the ordinary test command.
- To change the original example art, edit `examples/paint.py` and run it with Python 3.13. Commit the resulting models, textures, and animations. Keep test data self-contained.

## Code map

`Moblab.java` defines MCP schemas and dispatch. `Assets.java` owns checkout isolation and bounded caches. `Rig.java`, `Geometry.java`, and `Molang.java` turn assets into posed geometry. `Raster.java` owns projection and texel visibility. `Preview.java` controls framing and sheets. `Scene.java` expands timelines with `Routes.java`. `Check.java` and `Atlas.java` diagnose assets. `Png.java` streams films. `Viewer.java` schedules renders off the Swing event thread.

Keep the shared protocol backward compatible. Add a test for a behavior change and update MCP.md when schemas change. Use American English. Keep personal paths, accounts, private assets, game jars, extracted game resources, and build products out of version control. The standalone sources are authoritative. A mod may vendor an unchanged release of `tools/moblab` and provide its own configuration and integration tests.
