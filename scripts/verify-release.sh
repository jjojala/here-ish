#!/usr/bin/env bash
set -euo pipefail

TAG=${1:-}
GRADLE_FILE="app/build.gradle"

VERSION_NAME=$(python3 - "$GRADLE_FILE" <<'PY'
import re
import sys
from pathlib import Path

text = Path(sys.argv[1]).read_text()
match = re.search(r"def baseVersion = project\.findProperty\('app\.versionName'\) \?: '([^']+)'", text)
if not match:
    raise SystemExit("Cannot read base versionName")
print(match.group(1))
PY
)

VERSION_CODE=$(python3 - "$GRADLE_FILE" <<'PY'
import re
import sys
from pathlib import Path

text = Path(sys.argv[1]).read_text()
match = re.search(r"versionCode\(\(project\.findProperty\('app\.versionCode'\) \?: '([0-9]+)'", text)
if not match:
    raise SystemExit("Cannot read versionCode")
print(match.group(1))
PY
)

if [[ -n "$TAG" && "$TAG" != "v$VERSION_NAME" ]]; then
  echo "Tag $TAG does not match app version v$VERSION_NAME" >&2
  exit 1
fi

if [[ -n "$(git status --porcelain)" ]]; then
  echo "Working tree has uncommitted changes" >&2
  exit 1
fi

echo "Verified release versionName=$VERSION_NAME versionCode=$VERSION_CODE"
