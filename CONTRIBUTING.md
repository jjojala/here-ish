# Contributing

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
