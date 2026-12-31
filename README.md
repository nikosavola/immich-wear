# <img src="design/wearos-icon/immich-wear-mark.svg" width="40" height="40" alt="Immich Wear icon"> Immich Wear

[![CI](https://github.com/nikosavola/immich-wear/actions/workflows/ci.yml/badge.svg)](https://github.com/nikosavola/immich-wear/actions/workflows/ci.yml)
[![codecov](https://codecov.io/gh/nikosavola/immich-wear/graph/badge.svg)](https://codecov.io/gh/nikosavola/immich-wear)
[![Quality gate status](https://sonarcloud.io/api/project_badges/measure?project=nikosavola_immich-wear&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=nikosavola_immich-wear)
[![License](https://img.shields.io/github/license/nikosavola/immich-wear)](LICENSE)
[![ZeroVer](https://img.shields.io/badge/versioning-ZeroVer-orange)](https://0ver.org)

______________________________________________________________________

An unofficial [Immich](https://immich.app/) client for Wear OS. Browse your recent photos,
albums, favorites, and "on this day" memories, favorite an asset, and glance at a random photo
from a tile, all from your wrist. Not affiliated with or endorsed by the Immich project.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="design/screenshots/home.webp" width="150" alt="Home menu"><br>Home</td>
    <td align="center"><img src="design/screenshots/recent-photos.webp" width="150" alt="Grid of all photos"><br>All photos</td>
    <td align="center"><img src="design/screenshots/photo-viewer.webp" width="150" alt="Full-screen photo viewer"><br>Photo viewer</td>
    <td align="center"><img src="design/screenshots/exif-favorite.webp" width="150" alt="EXIF details and favorite toggle"><br>Details</td>
    <td align="center"><img src="design/screenshots/favorites.webp" width="150" alt="Favorites grid"><br>Favorites</td>
  </tr>
</table>

## Requirements

- A Wear OS 3+ watch (Android API 30 or newer)
- A self-hosted [Immich](https://immich.app/) server you can reach from the watch. The phone app
  signs in with your email and password, and makes an API key for the watch. To sign in on the
  watch, or if your server has no password login, make a key yourself (**Account settings > API
  Keys** in the Immich web UI). It needs the permissions `user.read`, `asset.read`, `asset.view`,
  `asset.update`, `asset.statistics`, `album.read` and `memory.read`.

## Installation

**Watch app:** grab `wear-direct-release.apk` from the
[latest release](https://github.com/nikosavola/immich-wear/releases/latest) and sideload it with
`adb install`.

**Phone companion app** (optional, but recommended - see [Configuration](#configuration) below):
same release page, `mobile-release.apk`.

Or build both yourself:

```bash
git clone https://github.com/nikosavola/immich-wear.git
cd immich-wear
just assemble                    # watch app (direct flavor)
just install                     # build and install it on a connected watch
./gradlew :mobile:assembleDebug  # phone companion app
adb install mobile/build/outputs/apk/debug/mobile-debug.apk
```

Don't mix release and self-built (debug) APKs between the two apps, and don't install one over
the other: they're signed with different keys, so `adb install` will refuse to upgrade one signed
build with the other, and the phone-companion login only works when both apps share the exact same
signing certificate.

See [CONTRIBUTING.md](.github/CONTRIBUTING.md) for the full development setup.

## Configuration

This app ships as three flavors with different sign-in flows:

- **`direct`** - type the server URL and API key directly on the watch. The straightforward
  option if you're building from source for yourself.
- **`playstore`** - the flavor intended for eventual Play Store distribution. Wear OS's Play
  Store guidelines discourage typing credentials on a watch, so this flavor hides that entry
  entirely: install the **Immich Wear** companion app on your phone, sign in there with your
  email and password or an API key, and it sends the server URL and an API key to the watch over
  the Wear OS Data Layer. Each app offers to open the store page of the other one if it's missing.
- **`fdroid`** - like `direct`, without the companion app, which needs Google Play Services.

Either way, sign-in happens exactly once - after that, the watch app works entirely on its own.

## Features

- Recent photos, albums, favorites, and today's memories, in a grid built for a round display
- A jump to the photos of any day, for the years that are too far to scroll to
- Search by describing a photo, spoken or typed, with the smart search of your server
- Full-screen photo viewer with pinch/double-tap zoom and pan
- Swipe to reveal EXIF details and toggle favorite
- A tile showing a random favorite, or a random recent photo if you have no favorites, that opens
  when tapped
- The same on the watch face, as a complication: a small photo, or one that fills the face
- One-handed use on watches with Wear OS 7 gestures: a double pinch scrolls and goes to the next
  photo
- Phone companion app for credential-free setup on the watch (see [Configuration](#configuration))
- Dynamic color theming, following the system's Wear OS theme

## Privacy

The watch encrypts your API key at rest (AES/GCM via the Android Keystore) and sends it only
to the Immich server address you configured. Your password goes only to that server, and neither
app stores it. Nothing is collected,
logged, or sent anywhere by this app's developer.

## Published packages

The Immich REST client the watch app uses (`:immich-api`) is also published standalone to GitHub Packages as
`fi.nikosavola:immich-api`, one version per release tag. There is no official Immich JVM client, so this is meant to
be usable on its own by anything else talking to an Immich server. It needs Java 21 or newer:

```kotlin
repositories {
  maven {
    url = uri("https://maven.pkg.github.com/nikosavola/immich-wear")
    credentials {
      // Classic PAT with read:packages. GitHub Packages rejects anonymous reads even of a public
      // package, and doesn't accept fine-grained tokens at all.
      username = System.getenv("GITHUB_ACTOR")
      password = System.getenv("GITHUB_TOKEN")
    }
  }
}

dependencies { implementation("fi.nikosavola:immich-api:0.1.2") }
```

The artifact carries the same AGPL-3.0 license as this repository, which binds anything linking it too. Publishing
runs from `.github/workflows/publish.yml` on a `v*` tag.

## Contributing

See [CONTRIBUTING.md](.github/CONTRIBUTING.md) for development setup and guidelines, and
[CODE_OF_CONDUCT.md](.github/CODE_OF_CONDUCT.md) for community expectations. Found a security
issue? See [SECURITY.md](.github/SECURITY.md) instead of opening a public issue.

## Versioning

Version numbers follow [ZeroVer](https://0ver.org/): the major version stays at 0 indefinitely,
so a 0.y bump can carry breaking changes.

## License

[GNU Affero General Public License v3.0](LICENSE). The Immich name and logo are not covered by
this license. This project's icon is original artwork, see
[design/wearos-icon/NOTICE.md](design/wearos-icon/NOTICE.md).
