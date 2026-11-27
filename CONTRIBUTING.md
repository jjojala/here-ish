# Contributing

## Branches

- Work on a focused feature or fix branch.
- Documentation and CI-only changes may be merged without changing the app version.
- App, behavior, and API changes do not require a version bump while on a feature branch.

## Pull requests

Use the PR template and include a concise changelog summary. The summary is used
for release notes and should describe user-visible behavior, not implementation detail.

## Snapshot builds

Snapshot builds keep the release `versionName` in Gradle and add `-SNAPSHOT-<sha>`
for the signed CI artifact. Every installable build uses a higher `versionCode`.

CI normally supplies `app.snapshotSha` and `app.versionCode` as Gradle properties.

## Release changes

Before a release, use `scripts/prepare-release.sh` to set `versionName` and
`versionCode`, then open a release PR. The release PR must include the changelog
entry and pass CI.
