#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
  echo "Usage: $0 <versionName> <versionCode>" >&2
  exit 2
fi

VERSION_NAME=$1
VERSION_CODE=$2

if [[ ! "$VERSION_NAME" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.-]+)?$ ]]; then
  echo "Invalid semantic version: $VERSION_NAME" >&2
  exit 2
fi

if [[ ! "$VERSION_CODE" =~ ^[0-9]+$ ]] || (( VERSION_CODE < 1)); then
  echo "Invalid versionCode: $VERSION_CODE" >&2
  exit 2
fi

GRADLE_FILE="app/build.gradle"
python3 - "$GRADLE_FILE" "$VERSION_NAME" "$VERSION_CODE" <<'PY'
import re
import sys
from pathlib import Path

path = Path(sys.argv[1])
version_name = sys.argv[2]
version_code = sys.argv[3]
text = path.read_text()

name_pattern = re.compile(
    r"(def baseVersion = project\.findProperty\('app\.versionName'\) \?: ')[^']+(')"
)
code_pattern = re.compile(
    r"(versionCode\(\(project\.findProperty\('app\.versionCode'\) \?: ')[^']+"
)
text, count_name = name_pattern.subn(
    lambda match: match.group(1) + version_name + match.group(2),
    text,
)
text, count_code = code_pattern.subn(
    lambda match: match.group(1) + version_code,
    text,
)

if count_name != 1 or count_code != 1:
    raise SystemExit("Could not find exactly one version field to update")

path.write_text(text)
PY

echo "Prepared release $VERSION_NAME (versionCode $VERSION_CODE)"
