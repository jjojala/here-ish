# Contributing

## Branches

- Work on a focused feature or fix branch.
- Documentation and CI-only changes may be merged without changing the app version.
- App, behavior, and API changes do not require a version bump while on a feature branch.

## Pull requests

Use the PR template and include a concise changelog summary only for user-visible
changes. The summary is used for release notes and should describe behavior, not
implementation detail. Documentation, CI, tests, and refactoring PRs have no
changelog entry unless they also deliver a user-visible change.

## Snapshot builds

Snapshot builds keep the release `versionName` in Gradle and add `-SNAPSHOT-<sha>`
for the signed CI artifact. Every installable build uses a higher `versionCode`.

CI normally supplies `app.snapshotSha` and `app.versionCode` as Gradle properties.

## Release changes

Before a release, use `scripts/prepare-release.sh <versionName>` to set the
release name and increment `versionCode`, then open a release PR. The release PR
must include applicable changelog entries and pass CI.
