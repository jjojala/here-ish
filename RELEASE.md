# Release process

## 1. Develop

Create a feature/fix branch from `main`. CI may build a signed snapshot using:

- `versionName`: `<base>-SNAPSHOT-<short git sha>`
- `versionCode`: a monotonic CI run/build number

Snapshot builds may be replaced without uninstalling only when all builds use the
same signing certificate and every APK has a higher `versionCode`.

## 2. Prepare release

This step is normally performed on a release branch or on the feature branch
once it is ready. It is not performed on ordinary feature branches during
development.

Update the changelog and set the fallback release version in `app/build.gradle`.
For example:

```groovy
def baseVersion = project.findProperty('app.versionName') ?: '0.5.3'
versionCode((project.findProperty('app.versionCode') ?: '7') as Integer)
```

For example, use `0.6.0` in place of `0.5.3` and increment the fallback
`versionCode` when preparing a 0.6.0 release. CI properties `app.versionName`
and `app.versionCode` override these fallback values.

To perform the fallback updates automatically, run:

```bash
scripts/prepare-release.sh 0.5.3
scripts/verify-release.sh
git diff
```

The shell-only script updates the matching `baseVersion` and fallback
`versionCode` fields in `app/build.gradle`. It does not create a tag or publish
an APK.

Open a release PR and merge it only after CI and field testing pass.

### Example workflow

1. On `main`, where the fallback version is `0.5.2`, create a feature branch:

   ```bash
   git switch main
   git pull --ff-only
   git switch -c my-new-feature
   ```

2. Develop on `my-new-feature`. Leave the Gradle fallback unchanged during
   feature work; CI may add `-SNAPSHOT-<sha>` and supply a monotonic
   `app.versionCode`.
3. After the feature is complete, update the changelog and run the release
   preparation while still on `my-new-feature`:

   ```bash
   scripts/prepare-release.sh 0.6.0
   git diff
   git add app/build.gradle CHANGELOG.md
   git diff --cached
   git commit -m "Prepare 0.6.0 release"
   scripts/verify-release.sh
   ```

   The script updates `app/build.gradle`; the commit keeps the working tree
   clean so `verify-release.sh` can pass.
4. Push `my-new-feature` and open the PR into `main`. Merge it only after CI
   and field testing pass.
5. After the merge commit is on `main`, switch to `main`, pull it, and create
   the release tag:

   ```bash
   git switch main
   git pull --ff-only
   git tag -a v0.6.0 -m "Here-ish 0.6.0"
   git push origin v0.6.0
   ```

Do not run release preparation or tagging on `main` before the feature PR is
ready. Do not retag or edit `app/build.gradle` after the tagged build exists.

## 3. Tag and publish

After the release commit is on `main`:

```bash
git switch main
git pull --ff-only
git tag -a v0.5.3 -m "Here-ish 0.5.3"
git push origin v0.5.3
```

CI should build and sign the tagged APK, verify the Gradle version against the
tag, attach the APK to a GitHub Release, and publish release notes.

Do not edit `app/build.gradle` or re-tag after the tagged build is created.

## 4. Fixes

Create a fix branch from the latest released tag or `main`. Add a patch release
entry, let `prepare-release.sh` increment `versionCode`, set the next
`versionName`, merge, and tag.

Documentation-only and CI-only changes do not require a version bump or tag.
