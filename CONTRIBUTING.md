# Contributing

Bug reports and ideas are welcome in the [issues](https://github.com/jacquesfize/HikeWithVertigo-mobile/issues).
A GPX file shows where you walk: remove what you do not want to make public before attaching one.

## Get the code

The web app is a git submodule in `web/`, used as the reference for the detection. It is read only here:
change it in [its own repository](https://github.com/jacquesfize/HikeWithVertigo).

```sh
git clone --recurse-submodules https://github.com/jacquesfize/HikeWithVertigo-mobile.git
```

In a copy cloned without it, run `git submodule update --init`.

## Tools needed

Android Studio 2026.2 or later, with SDK Platform 37, Build-Tools, Platform-Tools, Emulator and
Command-line Tools (Settings > Android SDK). Then, in `~/.zshrc`:

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export PATH="$PATH:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin"
```

Docker is needed only to record the reference data again.

## Build and test

| Task | Command |
|---|---|
| Types and all tests | `./gradlew check assembleDebug` |
| Tests of the detection only, a few seconds | `./gradlew :core:jvmTest` |
| Install the debug app | `./gradlew :app:installDebug` |
| Install an optimised build, as fast as the final app | `./gradlew :app:installTrial` |

## User guide

The guide is in [French](docs/guide.md) and in [English](docs/en/guide.md): change both together, with the words
of the app. `docs/` is also a website, made by [docsify](https://docsify.js.org/) without any build. To see it on
http://localhost:8000:

```sh
python3 -m http.server 8000 --directory docs
```

Its files are copied in `docs/vendor/docsify/` (version 5.1.0), so that readers load nothing from another site.

## Modules

| Module | Role |
|---|---|
| `core` | Detection, in pure Kotlin. Every threshold is in `Config.kt` |
| `data` | Network, GPX reading, offline hikes |
| `render` | 3D scenes, OpenGL ES 3 |
| `app` | Screens, exports, GPS and alerts |

`CLAUDE.md` holds the design decisions and the known pitfalls: read it before a larger change. In short:

- the detection gives the same result as the web app;
- the app never says that a hike is safe;
- no Google Play services, tracking or closed-source library, so that F-Droid stays possible;
- requests must not reveal the route;
- every text exists in French and in English.

By contributing, you agree that your work is published under the [MIT licence](LICENSE).

## Publishing a release

Publishing a release on GitHub starts `.github/workflows/release.yml`: it runs the tests, builds the signed
APK and attaches it to the release with its SHA-256.

Once, create the key **outside the repository** and keep a copy of it and of its password in a safe place:
without them, no update can be installed over the app any more.

```sh
keytool -genkeypair -v -storetype PKCS12 -keystore ~/hikewithvertigo.keystore -alias hikewithvertigo -keyalg RSA -keysize 4096 -validity 10000
base64 -i ~/hikewithvertigo.keystore | pbcopy
```

`keytool` asks for a name and a town: they can be read in every APK, so a pseudonym will do.
Then add these secrets on GitHub, in Settings > Secrets and variables > Actions:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | what `base64` copied |
| `SIGNING_STORE_PASSWORD` | password of the key file |
| `SIGNING_KEY_ALIAS` | `hikewithvertigo` |
| `SIGNING_KEY_PASSWORD` | the same password (PKCS12 has only one) |

### Raise the version

1. In `app/build.gradle.kts`, add 1 to `versionCode` and set `versionName`, such as `0.3.0`. Android refuses an
   update whose `versionCode` is not higher.
2. If something changes for hikers, add a `Release` at the top of the list in `News.kt`: the next `id`, the day it
   comes out, and its texts in French and in English (`news_…` in `strings.xml`). The app shows it once after the update.
   Never change the `id` of a published one.
3. If screens changed, update both guides and their pictures.
4. Run `./gradlew check assembleRelease`.
5. Commit as `build: version 0.3.0` and push `main`.
6. Publish a release on GitHub from `main`, with `v` and the version name as the tag, such as `v0.3.0`. Any other tag is refused.
   Or: `gh release create v0.3.0 --target main --title v0.3.0 --generate-notes`.
7. Wait for the workflow, about 5 minutes, then check that the release holds the `.apk` and its `.sha256`.

Never reuse a published version: if something is wrong, publish a higher one.
