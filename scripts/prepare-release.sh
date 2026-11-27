#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: $0 <versionName>" >&2
  exit 2
fi

VERSION_NAME=$1

if [[ ! "$VERSION_NAME" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.-]+)?$ ]]; then
  echo "Invalid semantic version: $VERSION_NAME" >&2
  exit 2
fi

GRADLE_FILE="app/build.gradle"
NAME_PREFIX="def baseVersion = project.findProperty('app.versionName') ?: '"
CODE_PREFIX="versionCode((project.findProperty('app.versionCode') ?: '"
TMP_FILE="${GRADLE_FILE}.tmp.$$"
NAME_COUNT=0
CODE_COUNT=0
CURRENT_CODE=

trap 'rm -f "$TMP_FILE"' EXIT

while IFS= read -r line || [[ -n "$line" ]]; do
  if [[ "$line" == *"$NAME_PREFIX"* ]]; then
    rest=${line#*"$NAME_PREFIX"}
    old_name=${rest%%\'*}
    line=${line/$NAME_PREFIX$old_name/$NAME_PREFIX$VERSION_NAME}
    ((NAME_COUNT += 1))
  fi

  if [[ "$line" == *"$CODE_PREFIX"* ]]; then
    rest=${line#*"$CODE_PREFIX"}
    old_code=${rest%%\'*}
    if [[ ! "$old_code" =~ ^[0-9]+$ ]]; then
      echo "Invalid fallback versionCode: $old_code" >&2
      exit 1
    fi
    NEXT_CODE=$((10#$old_code + 1))
    CURRENT_CODE=$NEXT_CODE
    line=${line/$CODE_PREFIX$old_code/$CODE_PREFIX$NEXT_CODE}
    ((CODE_COUNT += 1))
  fi

  printf '%s\n' "$line" >> "$TMP_FILE"
done < "$GRADLE_FILE"

if [[ $NAME_COUNT -ne 1 || $CODE_COUNT -ne 1 ]]; then
  echo "Could not find exactly one versionName and versionCode field" >&2
  exit 1
fi

mv "$TMP_FILE" "$GRADLE_FILE"
trap - EXIT

echo "Prepared release $VERSION_NAME (versionCode $CURRENT_CODE)"
