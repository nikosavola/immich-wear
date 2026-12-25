# Releasing

How to sign and release the watch app and its phone companion, and get them
onto GitHub Releases without triggering Android's "unverified developer" warning on certified
devices.

## 1. One-time keystore generation

Generate a release keystore once, on a machine you control, and never commit it:

```bash
keytool -genkeypair -v \
  -keystore immich-wear-release.jks \
  -alias immich-wear-release \
  -keyalg RSA -keysize 2048 -validity 10000
```

Modern `keytool` defaults to a PKCS12 keystore, which doesn't support separate store and key
passwords - it silently reuses the store password for both, so there's only one password to keep
track of, not two.

**This is the actual key that ends up on end users' devices for GitHub releases.** The Play Store
build is re-signed by Google, and this key is only its upload key. For GitHub installs there is no
Google-side reset process if it's lost or leaked: losing it permanently breaks the
upgrade path for anyone who installed a prior release (they'd have to uninstall and reinstall
under a new signature). Keep an offline backup of both the `.jks` file and its password somewhere
durable - a password manager's file-attachment feature, an encrypted backup, etc. - not just on
the machine that generated it. GitHub Actions secrets (section 3) are write-only: once set, not
even you can read them back, so they are not a backup.

`.gitignore` already excludes `*.jks`, `*.keystore`, `keystore.properties`, so none of this can be
accidentally committed.

## 2. Encoding the keystore for CI

```bash
base64 immich-wear-release.jks | tr -d '\n'
```

(`base64 -w0` also works, but that flag is GNU-specific and isn't available on macOS/BSD `base64`.)

Copy the single line of output; that's the value for the `RELEASE_KEYSTORE_BASE64` secret below.

## 3. GitHub repository secrets

Settings -> Secrets and variables -> Actions -> New repository secret. Add all four:

| Secret                    | Value                                             |
| -------------------------- | -------------------------------------------------- |
| `RELEASE_KEYSTORE_BASE64` | Output of the `base64 \| tr -d '\n'` command above |
| `RELEASE_STORE_PASSWORD`  | The keystore password from `keytool`              |
| `RELEASE_KEY_ALIAS`       | The `-alias` value from `keytool`                 |
| `RELEASE_KEY_PASSWORD`    | The key password from `keytool` (same value as the store password, per the PKCS12 note above) |

These map directly onto the `RELEASE_STORE_FILE`/`RELEASE_STORE_PASSWORD`/`RELEASE_KEY_ALIAS`/
`RELEASE_KEY_PASSWORD` properties `wear/build.gradle.kts` and `mobile/build.gradle.kts` already
read via `keystoreProp()` - `release.yml` decodes `RELEASE_KEYSTORE_BASE64` to a temp file and
exports its path as `RELEASE_STORE_FILE` itself, so there's no separate path secret. Setting none
of them leaves `release` builds signed with the debug keystore instead (this is also what a local
`./gradlew :wear:assembleDirectDebug` sees without any of this configured - day-to-day development
is unaffected).

**Local signed builds without exporting env vars**: create a gitignored `keystore.properties` in
the repo root, copying `keystore.properties.example` and filling in `RELEASE_STORE_FILE` (an
absolute path, or a path relative to the repo root works too since both modules resolve it via
`rootProject.file(...)`), `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

## 4. Registering the key for Android developer verification

Starting September 30, 2026 (in select regions first, global rollout in 2027), an app installed on
a certified Android device must be signed by a key registered to a verified developer identity, or
installation is blocked (with a one-time "advanced user" bypass available). This applies to
sideloaded APKs same as Play Store ones.

Once you're a verified developer in Play Console (a one-time identity check, separate from
publishing anything to Play), register this app **without needing a Play Store listing**:

1. Play Console -> Android developer verification -> Package names.
2. If `fi.nikosavola.immichwear` isn't listed yet, register it (it may already exist as a draft
   package name if a Play Store listing draft was ever started for it).
3. Open the package name's key list and add the SHA-256 certificate fingerprint of the release key
   from section 1:

   ```bash
   keytool -list -v -keystore immich-wear-release.jks -alias immich-wear-release
   ```

   Look for the `Certificate fingerprints: SHA256:` line and paste that value (colon-separated hex)
   into the "Add key" dialog.

This is independent of, and does not require or create, a Play Store listing - registering it here
doesn't move `fi.nikosavola.immichwear` any closer to being published on Play.

## 5. Cutting a release

1. Bump `releaseNumber` in `gradle.properties` (`:mobile` derives its `versionCode` from it - see
   the comments in `mobile/build.gradle.kts`).
2. Bump `versionName` in both `wear/build.gradle.kts` and `mobile/build.gradle.kts` - these are
   independent literals, not derived from anything, and must be bumped in both places by hand.
3. Bump `:wear`'s literal `versionCode` in `wear/build.gradle.kts` to the new `releaseNumber +
   1000`. It's a literal rather than derived from `releaseNumber` because F-Droid's update
   checker (`fdroid checkupdates`) can only parse a literal integer out of the build file, and a
   broken parse fails the fdroiddata CI - see the comment in `wear/build.gradle.kts`.
   `release.yml` fails loudly if the two drift apart.
4. Write what's new, at most 500 characters, in
   `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, one file for the phone's
   `versionCode` and one for the watch's. Play, F-Droid and the GitHub Release show these.
5. Merge that, then run the "Release" workflow. It builds both signed APKs and both Play bundles,
   checks they all share one certificate, puts the bundles in Play's internal testing, and attaches
   everything to a draft GitHub Release. A draft has no tag yet, so F-Droid can't see it.
6. Install the update from Play as an internal tester and try it. For another try, fix it, bump the
   version codes and run the workflow again. The version name can stay.
7. Publish the draft on GitHub. That creates the tag, and each channel takes it from there:

| Channel | What happens |
| --- | --- |
| GitHub Release | The APKs are public. Apps such as Obtainium find them there. |
| Google Play | `google-play.yml` promotes the tested bundles to production. Google reviews them first. |
| F-Droid | Its bot finds the new tag, usually within a day, builds the `fdroid` flavor from source and signs it with its own key. The build and publishing take a few more days. |
| GitHub Packages | `publish.yml` publishes `fi.nikosavola:immich-api`. |

Don't push a `v*` tag by hand. F-Droid and `publish.yml` react to any of them, and GitHub Packages
won't let a version be overwritten. If a publish fails halfway, delete that version on the package
page and run `publish.yml` by hand.

## 6. Google Play access

The Play jobs are skipped until the repository variables `PLAY_SERVICE_ACCOUNT` and
`PLAY_IDENTITY_PROVIDER` are set. The setup, and what to do when Play refuses a release, are in
[Wear for AnkiDroid's release guide](https://github.com/nikosavola/Wear-for-AnkiDroid/blob/main/docs/RELEASING.md#google-play),
which has the action both apps use. The store texts and screenshots are not uploaded, see
[PLAY_STORE.md](PLAY_STORE.md).

## 7. F-Droid

The recipe lives in fdroiddata, with `AutoUpdateMode: Version` and `UpdateCheckMode: Tags`, so a new
tag is all F-Droid needs. The copy in `metadata/` is only for `fdroid.yml`, which checks on every
pull request that F-Droid's tools still accept the app. Bump its versions with every release. A
change to the recipe itself, such as a new build step, needs a merge request to fdroiddata.
