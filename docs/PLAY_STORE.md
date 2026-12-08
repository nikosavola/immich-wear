# Play Store submission

The listing publishes both form factors from one package, `fi.nikosavola.immichwear`: the Wear OS
app (the `playstore` flavor of `:wear`) and the phone companion (`:mobile`). Both bundles must
carry the same upload key. The package name stays as it is because F-Droid users already have it.

The Play listing text lives here, not in `fastlane/`. F-Droid reads the fastlane directory and its
description says the build has no Google Play Services, which is not true of the Play build.

## Before creating the app

- Ask the Immich maintainers whether they are fine with "Immich" in the title, and keep the answer.
  Play's IP policy asks for written permission to use a third party's marks, and the Immich team
  has already said the logo is trademarked. The icon is original artwork and must stay that way.
- Build the signed bundles as described in [RELEASING.md](RELEASING.md).
- Register the package name for Android developer verification. The Play app signing key is the
  existing release key (see Signing key below), so the one fingerprint covers GitHub releases and
  Play. Play auto-registers keys it signs with, so check Play Console shows it and add it by hand
  if not.
- Publish the privacy policy at <https://nikosavola.github.io/immich-wear/privacy.html> by turning
  on GitHub Pages for the `docs/` folder on `main`.
- Stand up the reviewer demo server described under App access below.

## Create the app and upload

1. Play Console: Create app. Name `Immich Wear (Unofficial)`, default language English (United
   States), type App, free. Accept the developer program policies and US export declarations.
2. Set the package name `fi.nikosavola.immichwear`.
3. Under Form factors, add Wear OS. Phone is already present.
4. Create a release on the Internal testing track and upload both bundles. Opt in to Play App
   Signing with the existing release key, as described under Signing key below.
5. Fill the store listing and app content from the sections below, then promote the release.
6. If the dashboard asks for it, run a closed test with 12 testers for 14 days before applying for
   production. That applies to personal accounts created after 13 November 2023.

## Signing key

Play App Signing uses the existing release key, the one that signs the GitHub release APKs. That
way a GitHub phone app still pairs with a Play watch app, because the Data Layer needs the same
certificate on both sides.

1. On the first upload, choose to provide your own app signing key: Change app signing key, then
   one of the Export and upload options for a Java keystore.
2. Play Console shows the exact `pepk.jar` command and the encryption key to use. It looks like
   this, run against `immich-wear-release.jks` and its alias from [RELEASING.md](RELEASING.md):

   ```bash
   java -jar pepk.jar --keystore=immich-wear-release.jks --alias=immich-wear-release \
     --output=pepk-output.zip --include-cert --rsa-aes-encryption \
     --encryption-key-path=encryption_public_key.pem
   ```

   Upload `pepk-output.zip` to Play Console. Use the command Play Console shows if it differs.
3. Play also asks for an upload key. Reuse the release key here too, so the bundles from
   `release.yml` upload without any extra signing step.

The choice can be changed until a release goes to open testing or production. After that Play
keeps its own copy of the key and the options are an annual key upgrade or an upload key reset.
Reusing one key for both roles means there is no separate upload key to reset if it leaks, so keep
the backup of `immich-wear-release.jks` and its password safe. The key must stay RSA 2048-bit or
larger and valid past 22 October 2033, which the key from `RELEASING.md` is.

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

Still to capture on a real watch, since the Wear OS emulator does not boot reliably here:

- The Home screen. The copy in fastlane still shows the old "Immich" header from before the
  rename, so it is left out of `design/play/wear-screenshots/`.
- The tile, with a photo showing. Play recommends a tile screenshot. The same capture can replace
  the launcher icon that `ImmichTileService` uses as its tile preview (WO-V10).

Take them against a throwaway server with generated pictures, never a real library.

### Full description

```text
Immich Wear is an unofficial Wear OS client for your self-hosted Immich server. Browse your photos from your wrist, favorite the ones you like, and glance at a photo from a tile.

WHAT IT DOES

- Recent photos, albums, favorites and "on this day" memories, in a grid made for round watch screens.
- A full-screen viewer with pinch and double-tap zoom.
- Swipe to see EXIF details and to favorite or unfavorite a photo.
- A tile that shows a chosen photo or a random one from an album.
- Works with the phone companion app for sign-in, so you never type an API key on a watch.
- Keeps recent photos handy when your connection drops.

WHAT IT DOES NOT DO

- No account, no ads, no analytics and no tracking.
- No developer servers. The app talks only to the Immich server address you give it.
- It is not Immich and it is not an official client.

REQUIREMENTS

- A self-hosted Immich server your watch can reach, and an API key from it (Account settings, API Keys).
- A Wear OS 3 or newer watch paired with an Android phone.
- The Immich Wear companion app on that phone, used once to send your server details to the watch.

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
- App access: the app needs an Immich server and an API key, so reviewers need both. See Reviewer
  demo server below. Put its address and API key in the App access form, and tell reviewers to
  install the phone companion, send the details to the watch, then open the watch app.
- Target audience: 13 and older. The app shows whatever is on the user's own server, and
  selecting children would put it under the Families policy for no benefit.
- Data safety: the developer collects nothing and has no servers. The app does send requests to
  the server address the user typed in, so decide whether that counts as collection. The official
  Immich app (`app.alextran.immich`) declares Photos and Videos and Device or other IDs as optional
  data collected for app functionality, with nothing shared and data encrypted in transit. Immich
  Wear only reads photos from the user's server and sends back favorite changes and the API key.
  The watch manifest allows cleartext HTTP for home servers, so do not claim "encrypted in
  transit" without qualification. Pick one of the answers below and use it everywhere:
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

Run a throwaway Immich instance that stays up for the whole review and for any later update
review. It needs a Docker host and should not hold any real photos.

1. Install Immich with Docker Compose from the official install guide at
   <https://docs.immich.app/install/docker-compose>. Put it behind HTTPS if you can, because
   reviewers then see the same flow real users should use.
2. Create the admin account and a normal user for reviewers.
3. Make about a dozen generated pictures and upload them through the web UI. This needs no photo
   licenses:

   ```bash
   for i in $(seq 1 12); do
     magick -seed "$((i * 37))" -size 1024x768 plasma:fractal -blur 0x3 "demo-$i.jpg"
   done
   ```

4. Make two or three albums, favorite a few pictures, and check that the "on this day" memory
   list is empty or harmless.
5. In that user's account settings, create an API key with all permissions. The app reads
   albums, memories and asset details and can favorite a photo, so a narrower key can break it.
6. Before each submission, check that the address answers from outside your network and that the
   key still works, by signing in from the companion app.

## Review notes

- The watch app is a standalone app that asks the phone companion for sign-in only. Typing a
  username and password on the watch is what Wear OS quality rule WO-P6 forbids, and the Play
  flavor has no on-watch credential entry at all.
- Watch and phone apps share one package name and one signing key (WO-G7).
- The tile prompts for sign-in when signed out, and tapping it opens Settings (WO-V9).
- The tile preview is currently the launcher icon. Replace it with a real tile screenshot
  (WO-V10).
- The title says "Unofficial" and the description says the app is not affiliated with the Immich
  project. The icon is original and does not use the Immich logo or its flower motif.

## After the first upload

Play notifies the account once the bundles pass the pre-publish checks. Reviews for a Wear OS app
check the watch build on a paired device, so the internal testing track should include a watch
tester. A production release needs the store listing, app content and data safety forms complete
on every form factor.
