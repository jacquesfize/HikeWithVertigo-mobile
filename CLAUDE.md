# HikeWithVertigo for Android

Native Kotlin port of the web app in `web/` (git submodule, **read only**: change it in its own repository).
For the detection method, map service pitfalls and design, read `web/CLAUDE.md` first: it is not repeated here.

## Status

| Step | State |
|---|---|
| 0. Git, submodule | done |
| 0. Gradle project, empty app | done |
| 1. Reference data | done |
| 1. Shared contracts in Kotlin | done |
| 2. In parallel: `:core`, `:data`, `:render`, `:app` | done |
| 3. Assembly: first usable version | done, to be tried on a phone before step 4 |
| 4. In parallel: walk, exports, offline hikes, GPS and alerts | to do |
| 5. Finish. 6. Signed APK | to do |

Update this table and the rest of this file with each step.

## Commands

| Task | Command |
|---|---|
| Fetch the submodule (new clone or worktree) | `git submodule update --init` |
| Types and tests | `./gradlew check assembleDebug` |
| Tests of `:core` only, a few seconds | `./gradlew :core:jvmTest` |
| Try the real services, seldom (they are free and shared) | `./gradlew :data:testDebugUnitTest -Dlive=true --tests '*LiveTest'` |
| 3D map on an emulator, about 1 min | `./gradlew :render:assembleDebugAndroidTest`, then `adb -s <emulator> install -r -t <apk>` and `am instrument -w io.github.jacquesfize.hikewithvertigo.render.test/androidx.test.runner.AndroidJUnitRunner` (`connectedAndroidTest` would use every device) |
| One test class | `./gradlew :core:jvmTest --tests '*ContractsTest'` |
| Install on the phone or emulator | `./gradlew :app:installDebug` |
| Record the reference data again (Docker, network) | `./tools/golden/run.sh` |

`JAVA_HOME` and `ANDROID_HOME` must be set, see `README.md`.

## Modules

`:app` -> `:render`, `:data` -> `:core`. `:render` and `:data` do not know each other.

- `:core`: pure Kotlin, multiplatform so that iOS can reuse it. No Android or `java.*` import in `commonMain`.
  `Types.kt` and `Sources.kt` are the shared contracts, `Config.kt` holds every threshold, `fixtureTrek()` is an
  invented trek for tests and previews. `Golden` (in `jvmTest`) reads the reference data.
- `:data`: network, GPX reading, storage. Implements `HeightSource` and `OsmSource`.
- `:render`: OpenGL ES 3 scenes. `Contracts.kt` is what `:app` sees; its `SceneSource` is implemented in `:app` over `:data`.
- `:app`: Compose, exports, GPS.

Using them together (`Services.kt` in `:app` joins the modules, `state/Contracts.kt` says what the screens need,
`Slots` in `ui/Parts.kt` keeps places for walk, exports, saved hikes and GPS):

- `runAnalysis(gpx, heights, osm)` then `scoreTrek(trek, settings)` is the whole computing. Progress comes from a background thread.
- Create **one** `Http` for the whole app: it holds the request limits and the disk cache.
- Height arrays from `NetworkHeights` are shared with its memory cache: never change them.
- To save a hike, build new loaders over `http.recording(recorder)`: those in use answer from memory, so the recorder would miss blocks.
- `OverviewView` loads when attached and frees everything when detached. `onSelect` only reports a tap: the app must then
  call `select()`, and after `setTrek`, which clears the selection. The same trek instance again only updates the scores.
- `OverviewView` recycles the bitmaps given by `SceneSource.map`: give a new one each time, never a cached one.
- Any view of the map may be asked for while no trail is loaded (a new hike opening, panels changing size): never
  work out a camera view then. This crashed once.
- Only `content://` files are accepted from other apps: a plain path could point at our own private files.
- Never compare coordinates by equality with recorded ones: `tan` and `ln` differ in the last digit from JavaScript.

Versions are in `gradle/libs.versions.toml`. `compileSdk` is 37.2 because Compose refuses 37.0; the target stays 37.
Kotlin comes with AGP in Android modules: do not add the `kotlin-android` plugin.

## Decisions to respect

- Android 8 (API 26) minimum, target API 37. Application id: `io.github.jacquesfize.hikewithvertigo`.
- **F-Droid must stay possible**: no Google Play services, Firebase, tracking or closed-source library. Location uses `LocationManager`.
- Detection gives the same result as the web app. All thresholds stay in one file, as in `web/src/core/config.ts`.
- Never say a hike is safe, in the alerts either: having no alert guarantees nothing.
- French (default) and English for every text.
- Several hikes can be saved offline, on request only. OpenStreetMap tiles are never saved.
- Alerts run in a foreground service started by the user. No permanent background location permission.
- Requests must not reveal the route: only whole terrain blocks, standard tiles and 2 km squares.
- Requests name the app (`HikeWithVertigo-Android/<version>`), with no personal contact and no `Referer`.

## Reference data

`testdata/dent-de-crolles/` holds what the web app computes, recorded by running its own code:

- `gpx`, `osm`, `grids` (sizes) and `grids.f32` (little-endian floats, one grid after the other): the inputs;
- `analysis`, `scored` (three presets, with the detail of each point), `equipment`: the expected results;
- `terrain`: each terrain algorithm on small invented grids.

NaN and Infinity are written as strings. `analysis.samples[].ele` is the final height, not the GPX one.
This trail has no equipment, so equipment needs its own tests, ported from the web app.
Expected with default settings: **601 m exposed, 19 %**. Record again only when the submodule moves, and
explain any difference: the services update their data too.

## Conventions

- Code, comments and this file in English, in plain words. Comments explain why, not what.
- One commit per finished step, on `main`. **Never push**, and add no remote, until asked.
- Parallel work: one agent per module, each in its own worktree. Only the main session edits this file and the Gradle setup.
