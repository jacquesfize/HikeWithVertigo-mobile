# HikeWithVertigo for Android

Native Android version (Kotlin) of [HikeWithVertigo](web/README.md): it reads a GPX file and shows
which sections of a hike may be hard for people with a fear of heights. iOS may follow.

It helps prepare an outing. It is not a safety guarantee or medical advice.

**Status:** in preparation, no app to install yet.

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
