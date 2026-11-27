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

Before a release, update `app/build.gradle` to set the fallback
`app.versionName` value and raise the fallback `app.versionCode` value. For
example, a `0.6.0` release may set `baseVersion` to `0.6.0` and increment the
fallback `versionCode` by one.

You can make those two updates automatically with
`scripts/prepare-release.sh 0.6.0`, then run `scripts/verify-release.sh` and
review `git diff`. CI properties for `app.versionName` and `app.versionCode`
can override the Gradle fallback values.

The release PR must include applicable changelog entries and pass CI.

### Example feature-to-release flow

1. On `main`, create `my-new-feature`:
   `git switch main && git pull --ff-only && git switch -c my-new-feature`.
2. Develop on `my-new-feature`; CI applies snapshot naming and version information
   without requiring a version bump in the feature branch.
3. When the feature is ready, stay on `my-new-feature`, update the changelog,
   and run `scripts/prepare-release.sh 0.6.0`.
4. Review and commit the Gradle and changelog changes, then run
   `scripts/verify-release.sh`. Push `my-new-feature` and open a PR to `main`.
5. After the PR is merged, switch to `main`, pull the merge commit, tag it as
   `v0.6.0`, and push the tag. Tagging belongs on `main`, after the merge.
