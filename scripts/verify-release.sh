#!/usr/bin/env bash
set -euo pipefail

TAG=${1:-}
GRADLE_FILE="app/build.gradle"
NAME_PREFIX="def baseVersion = project.findProperty('app.versionName') ?: '"
CODE_PREFIX="versionCode((project.findProperty('app.versionCode') ?: '"
VERSION_NAME=
VERSION_CODE=

while IFS= read -r line || [[ -n "$line" ]]; do
  if [[ "$line" == *"$NAME_PREFIX"* ]]; then
    rest=${line#*"$NAME_PREFIX"}
    VERSION_NAME=${rest%%\'*}
  fi

  if [[ "$line" == *"$CODE_PREFIX"* ]]; then
    rest=${line#*"$CODE_PREFIX"}
    VERSION_CODE=${rest%%\'*}
  fi
done < "$GRADLE_FILE"

if [[ -z "$VERSION_NAME" ]]; then
  echo "Cannot read base versionName" >&2
  exit 1
fi

if [[ ! "$VERSION_CODE" =~ ^[0-9]+$ ]]; then
  echo "Cannot read base versionCode" >&2
  exit 1
fi

if [[ -n "$TAG" && "$TAG" != "v$VERSION_NAME" ]]; then
  echo "Tag $TAG does not match app version v$VERSION_NAME" >&2
  exit 1
fi

if [[ -n "$(git status --porcelain)" ]]; then
  echo "Working tree has uncommitted changes" >&2
  exit 1
fi

echo "Verified release versionName=$VERSION_NAME versionCode=$VERSION_CODE"
