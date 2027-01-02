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
| 3. Assembly: first usable version | done |
| 4. In parallel: walk, exports, offline hikes, GPS and alerts | done |
| 5. Finish | large text, news, user guide, panel hidden in landscape: done. Left: TalkBack and battery on a real phone, steep bends of the walk |
| 6. Signed APK | done: v0.1.0 to v0.4.1 are on GitHub, v0.5.0 as a pre-release, which the app does not offer as an update |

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
| Build to try on a phone: optimised, replaces the debug app and keeps its data | `./gradlew :app:installTrial` |
| Signed APK: publish a release on GitHub (`.github/workflows/release.yml`) | see `CONTRIBUTING.md` |
| User guide | `docs/guide.md` (French) and `docs/en/guide.md`, to keep in step with each other and with the texts of the app |
| See the guide as a website (docsify, no build) | `python3 -m http.server 8000 --directory docs` |
| Pictures of the guide and of `README.md`, from an emulator | `docs/images/fr` and `en`, same names, 540 px wide, to take again when the screens change |
| Record the reference data again (Docker, network) | `./tools/golden/run.sh` |

`JAVA_HOME` and `ANDROID_HOME` must be set, see `CONTRIBUTING.md`.

## Raising the version

Full steps in `CONTRIBUTING.md`, "Raise the version". In short:

1. `app/build.gradle.kts`: `versionCode` + 1, and `versionName`.
2. `News.kt`: a new `Release` on top (next `id`, day it comes out) for what hikers will notice since the last tag
   (`git log <last tag>..HEAD`), with texts in French and English. Never change a published `id`.
3. `./gradlew check assembleRelease`, then one commit `build: version X.Y.Z`.
4. Stop there and ask: pushing and publishing the GitHub release `vX.Y.Z`, which builds the signed APK, need the user's go-ahead.

## Modules

`:app` -> `:render`, `:data` -> `:core`. `:render` and `:data` do not know each other.

- `:core`: pure Kotlin, multiplatform so that iOS can reuse it. No Android or `java.*` import in `commonMain`.
  `Types.kt` and `Sources.kt` are the shared contracts, `Config.kt` holds every threshold, `fixtureTrek()` is an
  invented trek for tests and previews. `Golden` (in `jvmTest`) reads the reference data.
- `:data`: network, GPX reading, storage. Implements `HeightSource` and `OsmSource`.
- `:render`: OpenGL ES 3 scenes. `Contracts.kt` is what `:app` sees; its `SceneSource` is implemented in `:app` over `:data`.
- `:app`: Compose, `exports/` (GPX, picture, PDF), `position/` (GPS, alert service), offline hikes, walk screen, `update/`.

Using them together (`Services.kt` in `:app` joins the modules, `state/Contracts.kt` says what the screens need,
`Slots` in `ui/Parts.kt` holds walk, exports, saved hikes and GPS):

- `runAnalysis(gpx, heights, osm)` then `scoreTrek(trek, settings)` is the whole computing. Progress comes from a background thread.
- Create **one** `Http` for the whole app: it holds the request limits and the disk cache.
- Height arrays from `NetworkHeights` are shared with its memory cache: never change them.
- To save a hike, build new loaders over `http.recording(recorder)`: those in use answer from memory, so the recorder would miss blocks.
- `OverviewView` loads when attached and frees everything when detached. `onSelect` only reports a tap: the app must then
  call `select()`, and after `setTrek`, which clears the selection. The same trek instance again only updates the scores.
- A hike opens with no section selected, unlike the web app. `unselect()` leaves the camera in place, `select(null)` shows the whole trail.
- The zoom, compass and 2D buttons do not end following, unlike the fingers: `led` must stay, so that nothing loads around the person.
- `OverviewView` recycles the bitmaps given by `SceneSource.map`: give a new one each time, never a cached one.
- Any view of the map may be asked for while no trail is loaded (a new hike opening, panels changing size): never
  work out a camera view then. This crashed once.
- Only `content://` files are accepted from other apps: a plain path could point at our own private files.
- `runAnalysis` carries on when terrain is missing and then finds **fewer** difficult sections. `WatchedHeights` tells,
  and the app then fails with a "try again" button, unlike the web app. A place IGN does not cover is no fault.
- Trees and rocks are scenery: they never touch detection, load after the terrain, and fail without a message.
- An exported GPX holds the points of the original file, unlike in the web app: a smoothed trail opened again gives 440 m instead of 601.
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

## Pitfalls by feature

Privacy:
- Nothing may load while the camera stands where GPS following put it (`led` in `OverviewView`): requests would tell where
  the person walks. Any new view that follows them needs the same rule.
- `Overview.capture()` leaves the position out: pictures are made to be shared.
- Exported files go through a `FileProvider` limited to `cache/exports/` and `cache/updates/` (the APK of an update), and do not stay there.

Offline hikes (`SavedHikes`, `HikeSaver` in `:data`):
- Every area a view may load belongs in `core/Areas.kt` (`allAreas`), or saving misses it. Only `stretchArea`, for walking
  far past a section, is not saved: the walk then stops with a message.
- Ask for `surroundingsArea` around the peak of the section, or it will not match what is saved.
- Raise `FORMAT` in `SavedHikes.kt` when opening a hike needs other blocks or tiles.
- "Complete" is worked out from the files present, never from the end of a download.

GPS and alerts:
- Stop GPS with `LocationManagerCompat.removeUpdates`: before Android 12 the plain one leaves it on.
- Replay with `adb emu geo fix <lon> <lat>`, about 6 m every 2 s and without jumping back: jumps confuse the direction.

Trees and rocks (`Cover.kt` in `:core`, `CoverTiles.kt` in `:data`, `PlantModels.kt` in `:render`):
- What grows comes from CoSIA **2021-2023**, how high from the LiDAR HD canopy. CoSIA 2024-2026 was nearly empty in the
  Mercantour in December 2026.
- CoSIA colours vary a little and blend at the edges: take the nearest one, within a tolerance.
- The canopy gives false heights at cliffs (-71 to 116 m) and is missing in places: a tree needs a wooded class as well.
- Places come from a lattice of the world and a hash of the position: trees must not move when another block loads.
- They follow the privacy rule: nothing loads while following or `led`, even when they are switched on at that moment.
- On the map they are drawn last and only where the stencil is 0, so that they never cover the trail. In the walk they
  hide what is behind them.
- `FORMAT` was not raised for them: hikes saved before open offline without trees, rather than look incomplete.
- The walk also shows trees alone in `woodsArea`, far past its block: they come second, only with 128 MB of heap, stand
  on the coarse landscape, and are never saved offline (too many blocks).

Ground of the walk (`sharpen` in `WalkView`, `Grain.kt`):
- A sharp map of 400 m follows the walker, over the picture of the block. Its centres are a few fixed samples
  (`closeMapCentre`), so that `HikeSaver` asks for the same tiles. It fails without a message, and older saved hikes do without it.
- Up close the IGN plan is asked for at zoom 18 instead of 17: sharper writing, but no hillshading, so the shader takes the
  light and shade of the map below. Never zoom 19: it is a map of land parcels, where paths nearly vanish.
- The grain on photos is invented. Keep it a colour only: moving the ground would falsify the drop and bury the trail.
- Shaders can be checked without a phone: WebGL 2 in Chromium compiles the same language.

3D and memory:
- Test memory on the API 26 emulator: an app gets 48 MB of heap there. Two 3D views are alive during a walk.
- Compose may hold a removed view for long: free everything when detached.
- Terrain is drawn by parts (`MeshPart`), only those the camera sees: at eye level this is what keeps the walk smooth.
- Equipment models of the overview grow with the distance (`StandingModel`). Their depth is wiped once drawn, so that the trail passes over them.
- A 3D view over another needs `setZOrderMediaOverlay`.

Updates (`update/` in `:app`):
- Release build only: debug and trial have another id and key. To try it, build a signed release with a lower `versionName`.
- It reads the last GitHub release: tag `vX.Y.Z`, an `.apk` asset and the SHA-256 GitHub gives for it. Keep these in `release.yml`.
- Never while a hike is under way: installing ends the app and its alerts.
- For F-Droid, a flavour must leave out `Updates` and `REQUEST_INSTALL_PACKAGES`.

Screens:
- Screen readers never get the `semantics` put on an `AndroidView`: set the description and the actions on the view itself.
- Never trust the speed of a drag on something that moves with the finger, like the sheet: see `Pull` in `Sheet.kt`.
- The panel beside the map can be hidden, not the sheet of a phone held upright. Progress and errors are told in the panel: they bring it back.
- Browsers lend a file for a moment only: `AndroidDocuments` keeps a private copy of the last one, for when Android closes the app.
- A hike sent by another app may arrive in any state: `open()` leaves full screen so that its details are seen.

The menu opens the guide on GitHub (`menu_guide_address`, one per language): installed apps keep that address, so do not
move or rename `docs/guide.md` and `docs/en/guide.md`.

Texts: a new French strings file needs `tools:locale="fr"`. In a PDF, no `tnum` nor joined letters: they cannot be copied.

## Known limits, for step 5

- In steep bends of the walk, pieces of the coloured trail go under the rock: its straight pieces cut through the relief.
- Memory is tight on small phones: 44 of 48 MB during a walk on API 26, of which trees take less than 1. Running out of it during the analysis gives an error.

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
