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
VERSION_CODE=$(python3 - "$GRADLE_FILE" "$VERSION_NAME" <<'PY'
import re
import sys
from pathlib import Path

path = Path(sys.argv[1])
version_name = sys.argv[2]
text = path.read_text()

name_pattern = re.compile(
    r"(def baseVersion = project\.findProperty\('app\.versionName'\) \?: ')[^']+(')"
)
code_pattern = re.compile(
    r"(versionCode\(\(project\.findProperty\('app\.versionCode'\) \?: ')[^']+"
)

code_match = re.search(
    r"versionCode\(\(project\.findProperty\('app\.versionCode'\) \?: '([0-9]+)'",
    text,
)
if not code_match:
    raise SystemExit("Could not find the current fallback versionCode")

next_code = int(code_match.group(1)) + 1
text, count_name = name_pattern.subn(
    lambda match: match.group(1) + version_name + match.group(2),
    text,
)
text, count_code = code_pattern.subn(
    lambda match: match.group(1) + str(next_code),
    text,
)

if count_name != 1 or count_code != 1:
    raise SystemExit("Could not find exactly one version field to update")

path.write_text(text)
print(next_code)
PY
)

echo "Prepared release $VERSION_NAME (versionCode $VERSION_CODE)"
