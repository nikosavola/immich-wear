# Contributing

## Setup

This is a three-module Gradle project: `:wear` (the watch app, in `direct`, `fdroid`, and `playstore`
flavors - see [wear/build.gradle.kts](../wear/build.gradle.kts)), `:mobile` (the phone companion)
and `:immich-api` (the client for the server, also published on its own). It builds with Java 27 and the Android SDK platform 37.2. The Gradle wrapper is
committed and fetches the JDK that it compiles with, so any JDK from 21 on can start it:

```bash
./gradlew :wear:assembleDirectDebug
```

Everything below is also available as a [`just`](https://github.com/casey/just) recipe; run
`just --list` to see them all.

`fdroid` must never depend on a non-free Google library (directly or transitively) - it's the
flavor intended for F-Droid, which rejects such apps outright. `direct` and `playstore` both need
Google Play Services for the phone-companion login over the Wear OS Data Layer; that code lives in
a `src/googlePlayServices/` source set shared by those two flavors (wired up in
`wear/build.gradle.kts`'s `sourceSets` block) rather than `src/main`, which `fdroid` also builds
from. `./gradlew :wear:verifyFdroidFlavorHasNoGoogleServices` (part of `just verify`/`lintAll`)
enforces this by inspecting the actual resolved classpath of every `fdroid` variant, not just the
dependencies block.

## Linting and formatting

ktfmt, ktlint and detekt run as Gradle tasks, so the same versions are used locally and in CI:

```bash
just lint      # check only
just format    # auto-fix ktfmt/ktlint issues
```

## Testing

```bash
just test            # direct flavor's full Robolectric/JUnit suite
just test playstore  # playstore flavor
just verify          # lint + build and test every flavor, matching CI
```

The tests of the on-watch sign-in form are skipped in `playstore`, which has no such form.

## Building and installing on a device

```bash
just assemble  # build the direct-flavor debug APK
just install   # build and install it on a connected watch
```

A release build needs a signing key: copy `keystore.properties.example` to `keystore.properties`
(gitignored) and fill in the four `RELEASE_*` properties, or set the equivalent `RELEASE_STORE_*`
environment variables. Without one, release builds fall back to debug signing. See
[docs/RELEASING.md](../docs/RELEASING.md) for generating a real key and cutting a signed GitHub
Release.

## Before opening a pull request

- `just verify` passes.
- Keep commits atomic: one logical change per commit, with an imperative-mood message ("Add x",
  not "Added x" or "Adds x").
- New behavior gets a test; a bug fix gets a regression test.

## AI usage policy

Using AI tools to accelerate your workflow, whether for prototyping, writing tests, or improving
documentation, is **encouraged** - most of this project has been built with them.

However, as a contributor, you remain **fully responsible** for the code and content you submit.
Please ensure the following:

1. **No "AI slop"**: don't submit unreviewed, low-quality, or redundant AI-generated content.
1. **Verify and test**: all AI-generated code must be reviewed, tested, and verified to work as
   intended.
1. **Maintainability**: the content must be clear, idiomatic, and maintainable by a human.
