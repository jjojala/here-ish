# Contributing

## Local build and checks

Install JDK 17 and the Android SDK, including platform SDK 35 and build tools
35.0.0, using Android Studio's SDK Manager or the Android command-line tools.
Set `ANDROID_HOME` to the SDK directory, or create an untracked
`local.properties` containing `sdk.dir=...`. The first build needs internet
access to download Gradle and the Android Gradle plugin.

Build a debug APK from the project directory:

```sh
./gradlew assembleDebug
```

On Windows Command Prompt, use `gradlew.bat assembleDebug`. The APK is at
`app/build/outputs/apk/debug/app-debug.apk`; install with
`adb install -r app/build/outputs/apk/debug/app-debug.apk` or transfer it to a
device. Debug APKs use the local Android debug key; release APKs require your
own signing configuration.

Run the relevant checks before opening a PR:

- `./gradlew testDebugUnitTest createDebugUnitTestCoverageReport` runs JVM
  tests and creates a JaCoCo report in
  `app/build/reports/coverage/test/debug`.
- `./gradlew lintDebug` runs Android lint.
- `./gradlew connectedDebugAndroidTest` runs Android smoke tests using the
  simulated receiver; CI runs these on an Android 7.1 (API 25) emulator.

On Windows, replace `./gradlew` with `gradlew.bat` in these commands.

## Project website

The static GitHub Pages site is maintained in `site/`. The Pages workflow
deploys it from `main` after changes to the site, README or workflow. To enable
deployment for a new repository, set **Settings > Pages > Build and deployment
> Source** to **GitHub Actions**.

Screenshots in `site/screenshots/` should be genuine app captures using the
simulated receiver. Do not include real coordinates, account details or other
private field data. Simulated screenshots demonstrate the interface only; they
are not evidence of GNSS accuracy or NTRIP performance.

The GitHub Actions workflow publishes the debug APK as an artifact. When
release signing secrets are configured, it also publishes a signed snapshot
whose version is the Gradle app version followed by `-SNAPSHOT-` and the short
commit SHA. Update the version in `app/build.gradle` for both APKs.

The manifest currently uses Android 14+'s `specialUse` foreground-service
type as a placeholder. A production implementation must choose and justify
the appropriate type and permissions for its actual work, including any
Google Play policy requirements.

For receiver recovery changes, supplement automated tests with a real-device
soak test. Record the app, tablet and Android version, receiver and firmware,
transport, audio settings, timestamps, observed delays and pass/fail results.
Run the service for at least 30 minutes over Bluetooth SPP and TCP, including
abrupt link loss and a connected but silent receiver. Confirm fixes and mock
updates recover without restarting, backoff caps at 15 seconds, alerts stop
after recovery, and stopping the service cancels retries and alerts. Also test
the simulated receiver. This is a test procedure, not evidence that a soak has
been performed.

## Branches

- Fork the repository and create a focused feature or fix branch in your fork.
- Create branches from an up-to-date `main` branch.
- Documentation and CI-only changes may be merged without changing the app version.
- App, behavior, and API changes do not require a version bump while on a feature branch.
  CI supplies snapshot version information.

## Pull requests

Use the PR template and include a concise changelog summary only for user-visible
changes. The summary is used for release notes and should describe behavior, not
implementation detail. Documentation, CI, tests, and refactoring PRs have no
changelog entry unless they also deliver a user-visible change.

Push the branch to a fork and open a PR against `jjojala/here-ish:main`. Do not
create a Git tag or publish a release.

## Testing and snapshot builds

Run the relevant local tests and checks before opening a PR. Snapshot builds keep
the release `versionName` in Gradle and add `-SNAPSHOT-<sha>` for the signed CI
artifact. Every installable build uses a higher `versionCode`.

CI normally supplies `app.snapshotSha` and `app.versionCode` as Gradle properties.
Do not change the fallback version in `app/build.gradle` as part of normal feature
or fix work.

When preparing an approved release, maintainers update the fallback version in
`app/build.gradle`, verify the release, merge it to `main`, and create the tag.
See [RELEASE.md](RELEASE.md) for the maintainer workflow.
