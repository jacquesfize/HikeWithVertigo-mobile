<div align="center">

<img src="docs/images/logo.svg" width="96" alt="HikeWithVertigo logo">

# HikeWithVertigo for Android

**See where a hike runs beside a drop, before you go.**

[![Release](https://img.shields.io/github/v/release/jacquesfize/HikeWithVertigo-mobile?color=6AB04C)](https://github.com/jacquesfize/HikeWithVertigo-mobile/releases/latest)
[![Release build](https://img.shields.io/github/actions/workflow/status/jacquesfize/HikeWithVertigo-mobile/release.yml?label=release%20build)](https://github.com/jacquesfize/HikeWithVertigo-mobile/actions/workflows/release.yml)
[![Android 8+](https://img.shields.io/badge/Android-8%2B-12343B?logo=android&logoColor=white)](#get-started)
[![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white)](CONTRIBUTING.md)
[![MIT licence](https://img.shields.io/badge/licence-MIT-12343B)](LICENSE)

[Get started](#get-started) · User guide: [English](docs/en/guide.md), [français](docs/guide.md) · [Contributing](CONTRIBUTING.md) · [Web app](https://github.com/jacquesfize/HikeWithVertigo)

</div>

HikeWithVertigo reads the GPX file of a hike, measures the terrain on both sides of the trail and shows
which sections may be hard for people with a fear of heights.

<table>
  <tr>
    <td><img src="docs/images/en/map.webp" width="200" alt="3D map of a hike, with its difficult sections in colour and the elevation profile"></td>
    <td><img src="docs/images/en/section.webp" width="200" alt="A section rated extreme: 69° slope and 34 m drop on the right"></td>
    <td><img src="docs/images/en/walk.webp" width="200" alt="The same section seen at eye level"></td>
    <td><img src="docs/images/en/details.webp" width="200" alt="Sensitivity settings and list of the sections"></td>
  </tr>
  <tr>
    <td align="center">The whole hike in 3D</td>
    <td align="center">Why a section is flagged</td>
    <td align="center">The section on foot</td>
    <td align="center">Your own sensitivity</td>
  </tr>
</table>

> [!WARNING]
> The app helps prepare an outing. It is not a safety guarantee or medical advice. It does not see the width of
> the path, vegetation, snow or small ledges: detecting nothing does not mean that there is no danger.

## Features

- **3D map** with the difficult sections in four levels, from noticeable to extreme.
- **Trees and rocks** up close, in France, placed from IGN data. They are scenery and play no part in the detection.
- **Your sensitivity**: three presets, or each factor on its own (height of the drop, slope, ridges and so on).
- **On foot**: see a section at eye level before being there.
- **Alerts while hiking**: the phone vibrates before a section, even with the screen off.
- **Offline**: save hikes at home, open them without network.
- **Exports**: annotated GPX, picture of the map, PDF report.
- **Private**: no account, advertising or tracking. Your file and position stay on the phone; map services
  only receive the areas to load, which show roughly where the hike is.

The app is in French and English. Terrain is precise in France (IGN), much coarser elsewhere: the app then says so.

## Get started

You need a phone with Android 8 or later.

1. On the phone, download the `.apk` file of the [latest release](https://github.com/jacquesfize/HikeWithVertigo-mobile/releases/latest).
2. Open it. If Android asks, allow your browser or file manager to install apps.
3. In the app, touch **Try the example**, or **Choose a GPX file** to open your own hike.

After version 0.3.0, the app looks for updates itself and offers to install them. Up to 0.3.0, install the newer `.apk` over the app. Your saved hikes stay either way.

<details>
<summary>Check the downloaded file (optional)</summary>

Each release comes with a `.sha256` file. With both files in the same folder on a computer:

```sh
shasum -a 256 -c HikeWithVertigo-*.apk.sha256
```

</details>

The [user guide](docs/en/guide.md) explains each screen. To build the app yourself, see [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

The code is under the [MIT licence](LICENSE). What comes from others keeps its own:

| What | Licence |
|---|---|
| Libraries in the app: AndroidX, Jetpack Compose, Kotlin, OkHttp, Okio | Apache 2.0 |
| [Public Suffix List](https://publicsuffix.org/), inside OkHttp | [MPL 2.0](https://mozilla.org/MPL/2.0/) |
| Protocol Buffers, inside AndroidX DataStore | BSD 3-Clause |
| [Overpass](https://github.com/RedHatOfficial/Overpass) font | [SIL OFL 1.1](app/src/main/assets/licences/overpass-OFL.txt) |
| [docsify](https://docsify.js.org/), for the site of the user guide only | [MIT](docs/vendor/docsify/LICENSE) |
| Example hike, and the OpenStreetMap data in `testdata/` | [ODbL](https://opendatacommons.org/licenses/odbl/1-0/), © OpenStreetMap contributors |
| Terrain and maps, also in `testdata/` and the pictures above | © [IGN – Géoplateforme](https://geoservices.ign.fr/) |
