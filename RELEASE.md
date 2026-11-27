# Release process

## 1. Develop

Create a feature/fix branch from `main`. CI may build a signed snapshot using:

- `versionName`: `<base>-SNAPSHOT-<short git sha>`
- `versionCode`: a monotonic CI run/build number

Snapshot builds may be replaced without uninstalling only when all builds use the
same signing certificate and every APK has a higher `versionCode`.

## 2. Prepare release

From the release branch, update the changelog and set the release version in
`app/build.gradle`:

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
