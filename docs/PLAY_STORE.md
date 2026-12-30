# Play Store submission

The listing publishes both form factors from one package, `fi.nikosavola.immichwear`: the Wear OS
app (the `playstore` flavor of `:wear`) and the phone companion (`:mobile`). Both bundles must
carry the same upload key. The package name stays as it is because F-Droid users already have it.

The Play listing text lives here, not in `fastlane/`. F-Droid reads the fastlane directory and its
description says the build has no Google Play Services, which is not true of the Play build.

## Before creating the app

- The Immich maintainers were not asked about the name. Play's IP policy asks for permission to use
  a third party's marks, and the Immich team has said the logo is trademarked, so the icon is
  original artwork and must stay that way.
- Build the signed bundles by pushing a version tag, as described in [RELEASING.md](RELEASING.md).
- Register the package name for Android developer verification. Play signs the Play builds with
  its own key (see Signing key below), so that key and the GitHub release key are two separate
  fingerprints. Play auto-registers keys it signs with, so check Play Console shows it. The GitHub
  release key is registered by hand, as described in [RELEASING.md](RELEASING.md).
- The privacy policy is published from `docs/` through GitHub Pages at
  <https://nikosavola.github.io/immich-wear/privacy.html>.
- Reviewers use the official Immich demo, described under Reviewer demo server below.

## Create the app and upload

1. Play Console: Create app. Name `Immich Wear (Unofficial)`, default language English (United
   States), type App, free. Accept the developer program policies and US export declarations.
2. Set the package name `fi.nikosavola.immichwear`.
3. Under Form factors, add Wear OS. Phone is already present.
4. Create a release on the Internal testing track and upload both bundles. Accept Play App
   Signing with the Google-managed key, as described under Signing key below.
5. Fill the store listing and app content from the sections below, then promote the release.

## Signing key

Google manages the app signing key. Accept Play App Signing when the first release is created and
leave the default, a Google-generated key. The release key from [RELEASING.md](RELEASING.md), the
one `release.yml` signs with, is only the upload key. Play checks the upload signature on each
bundle and re-signs it with its own key. This is the same setup as the other Wear OS apps.

- Nothing needs exporting. There is no `pepk.jar` step.
- If the upload key is lost or leaked, Play Console can reset it. The app signing key stays safe.
- Play builds and GitHub or F-Droid builds carry different signatures, so one cannot update the
  other. Install both the phone and watch app from Play, or both from GitHub, never a mix, because
  the Data Layer needs the same certificate on both sides.
- The key choice is fixed once a release goes to an open track or production.

## Store listing

| Field | Value |
| --- | --- |
| App name (30 characters max) | `Immich Wear (Unofficial)` |
| Short description (80 characters max) | `Browse your self-hosted Immich photos from your wrist` |
| Full description | see below |
| App icon, 512 x 512 | `design/wearos-icon/play-store-icon-512.png` |
| Feature graphic, 1024 x 500 | `design/play/feature-graphic.png`, source in `design/play/feature-graphic.svg` |
| Wear screenshots | `design/play/wear-screenshots/` |
| Phone screenshots | `design/play/phone-screenshots/` |

All of these are 24-bit PNGs with no alpha channel, as Play asks. The Wear ones are square. The
phone ones are 1080 x 1920 captures from the debug companion app on a Pixel emulator, with the
status bar in demo mode and example values in the fields.

The watch screenshots show drawn landscapes from a small stand-in for an Immich server, never a real
library. `just screenshots <emulator>` takes them again, for the README and F-Droid as well. The tile
screenshot was taken by hand. It is also the tile preview shipped in
`wear/src/main/res/drawable-nodpi/tile_preview.png` (WO-V10).

### Full description

```text
Immich Wear is an unofficial Wear OS client for your self-hosted Immich server. Browse your photos from your wrist, search them by describing what is on them, favorite the ones you like, and glance at a photo from a tile or your watch face.

WHAT IT DOES

- Recent photos, albums, favorites and "on this day" memories, in a grid made for round watch screens.
- A full-screen viewer with pinch and double-tap zoom.
- Swipe to see EXIF details and to favorite or unfavorite a photo.
- A tile and a watch face complication that show a random favorite, or a random recent photo if you have no favorites.
- Search by describing a photo, spoken or typed, with the smart search of your server.
- Sign in once on your phone with your email and password or an API key. No typing on the watch.
- Keeps recent photos handy when your connection drops.

WHAT IT DOES NOT DO

- No account, no ads, no analytics and no tracking.
- No developer servers. The app talks only to the Immich server address you give it.
- It is not Immich and it is not an official client.

REQUIREMENTS

- A self-hosted Immich server that your watch and phone can reach.
- A Wear OS 3 or newer watch paired with an Android phone.
- The Immich Wear companion app on that phone, used once to sign in.

Privacy policy: https://nikosavola.github.io/immich-wear/privacy.html
Source code: https://github.com/nikosavola/immich-wear

Immich and the Immich logo are trademarks of their respective owners. Immich Wear is an unofficial third-party app and is not affiliated with or endorsed by the Immich project.
```

## App content answers

- Category: Photography. Tags: gallery, photos, self-hosted.
- Privacy policy: the GitHub Pages URL above.
- Ads: No.
- Advertising ID: No.
- In-app purchases: No.
- App access: the app needs an Immich server and an account on it, so reviewers need both. See
  Reviewer demo server below for the text to put in the App access form.
- Target audience: 13 and older. The app shows whatever is on the user's own server, and
  selecting children would put it under the Families policy for no benefit.
- Data safety: the developer collects nothing and has no servers. The app does send requests to
  the server address the user typed in, so decide whether that counts as collection. The official
  Immich app (`app.alextran.immich`) declares Photos and Videos and Device or other IDs as optional
  data collected for app functionality, with nothing shared and data encrypted in transit. Immich
  Wear only reads photos from the user's server and sends back favorite changes, the API key, and
  the email and password at sign-in. Both manifests allow cleartext HTTP for home
  servers, so do not claim "encrypted in transit" without qualification. Pick one of the answers
  below and use it everywhere:
  - Nothing collected, nothing shared. Defensible because the developer never receives any data.
  - Match Immich: Photos and Videos plus Device or other IDs, optional, app functionality, not
    shared.
- Content rating: Utility, Productivity, Communication or Other. Answer No to violence, sexuality,
  language, controlled substances and gambling. The app shows the user's own content, so also
  describe it that way if the questionnaire asks about user-generated content.
- Government app, financial features, health features, news app: No.
- Data deletion: there are no accounts. Signing out clears what the watch stored, and the privacy
  policy says so.

## Reviewer demo server

Use the official Immich demo at <https://demo.immich.app>. Its login page publishes a demo user,
and the demo is reset regularly. The phone app signs in with that user and makes the API key itself.
Checked on 8 December 2026 against Immich 3.4.2: the demo login works, creating an API key
with all permissions works, and every call the app makes (user, statistics, albums, memories,
metadata search, thumbnails, asset details) answers as expected. Uploads are disabled on the demo,
which does not matter here because the app only reads photos and favorites them. The demo moved to
Immich 4 since then. By its API description and source, every call the app makes is still there.

Before a submission, sign in to the demo once with the phone app of that release. That has not been
tried yet.

Put this in the App access form, together with the email and password of the demo user in their own
fields. The text takes at most 500 characters. It is for the first version after
0.1.7, because the phone app of 0.1.7 only takes an API key:

```text
Use a watch paired with a phone and install Immich Wear on both, because the watch signs in through the phone app.
1) On the phone, open Immich Wear. It shows the name of the connected watch.
2) Enter the server https://demo.immich.app and the email and password given here, and tap Sign in.
3) Open Immich Wear on the watch. It shows the photos of the demo server.
The demo resets regularly. If the watch asks to sign in again, repeat step 2.
```

The demo is someone else's server, so it can change or go away. If it stops working before a
review, or Play asks for fixed credentials, run your own instead:

1. Install Immich with Docker Compose from <https://docs.immich.app/install/docker-compose> and
   put it behind HTTPS if you can.
2. Create an admin and a reviewer user, upload about a dozen generated pictures (made with
   `magick -seed N -size 1024x768 plasma:fractal -blur 0x3 demo-N.jpg`), add two or three
   albums, and favorite a few pictures.
3. Give its address, and the email and password of the reviewer user, in the App access form.
4. Before each submission, check that the address answers from outside your network and that the
   sign-in still works.

## Review notes

- The Play watch app declares itself as not standalone, because it can only sign in through the
  phone companion. Typing a username and password on the watch is what Wear OS quality rule WO-P6
  forbids, and the Play flavor has no on-watch credential entry at all. A reviewer needs a watch
  paired with a phone that has the companion installed, so say that in the App access notes.
- 0.1.5 was rejected because the companion did not connect, and the reviewer was right. Up to 0.1.6
  the release builds had neither the class of the sign-in service nor the capability that the phone
  looks for, so no release could sign in from the phone. Debug builds are not shrunk, so try the
  sign-in with release builds on a real phone and watch before a submission. `release.yml` checks
  that both parts are in the files it publishes.
- The splash screen is the launcher icon at 48dp on black (WO-V15). The foreground layer alone is
  dark grey and disappears on black, so the splash drawable wraps the whole launcher icon.
- Watch and phone apps share one package name, and Play signs both with the same key (WO-G7).
- The tile prompts for sign-in when signed out, and tapping it opens Settings (WO-V9).
- The tile preview is a real capture of the tile (WO-V10).
- The title says "Unofficial" and the description says the app is not affiliated with the Immich
  project. The icon is original and does not use the Immich logo or its flower motif.

## After the first upload

Play notifies the account once the bundles pass the pre-publish checks. Reviews for a Wear OS app
check the watch build on a paired device, so the internal testing track should include a watch
tester. A production release needs the store listing, app content and data safety forms complete
on every form factor.
