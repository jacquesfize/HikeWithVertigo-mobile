# HikeWithVertigo for Android

Native Android version (Kotlin) of [HikeWithVertigo](web/README.md): it reads a GPX file and shows
which sections of a hike may be hard for people with a fear of heights. iOS may follow.

It helps prepare an outing. It is not a safety guarantee or medical advice.

**Status:** in preparation, no app to install yet. User guide, in French: [docs/guide.md](docs/guide.md).

The web app is a git submodule in `web/`, used as the reference for the detection:

```sh
git submodule update --init
```

## Tools needed

Android Studio 2026.2 or later, with SDK Platform 37, Build-Tools, Platform-Tools, Emulator and
Command-line Tools (Settings > Android SDK). Then, in `~/.zshrc`:

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export PATH="$PATH:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin"
```

Docker is needed only to record the reference data again.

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

For each release, raise `versionCode` and `versionName` in `app/build.gradle.kts`, then use `v` and the
version name as the tag, such as `v0.1.0`. Any other tag is refused.
