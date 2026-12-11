#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -lt 2 ]; then
  echo "Usage: $0 <versionCode> <versionName> [releaseNotes]"
  echo "Example: $0 2 1.0.1 \"Improved blink lock and sensitivity\""
  exit 1
fi

CODE="$1"
NAME="$2"
NOTES="${3:-Release v${NAME}}"

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"

sed -i "s/^APP_VERSION_CODE=.*/APP_VERSION_CODE=${CODE}/" "${ROOT_DIR}/gradle.properties"
sed -i "s/^APP_VERSION_NAME=.*/APP_VERSION_NAME=${NAME}/" "${ROOT_DIR}/gradle.properties"

python3 - "${ROOT_DIR}/update.json" "${CODE}" "${NAME}" "${NOTES}" <<'PY'
import json
import sys
from pathlib import Path

path = Path(sys.argv[1])
data = json.loads(path.read_text())
data["versionCode"] = int(sys.argv[2])
data["versionName"] = sys.argv[3]
data["releaseNotes"] = sys.argv[4]
path.write_text(json.dumps(data, indent=2) + "\n")
PY

echo "Updated gradle.properties and update.json to v${NAME} (${CODE})."
echo "Next steps:"
echo "  git add gradle.properties update.json"
echo "  git commit -m \"Release v${NAME}\""
echo "  git tag v${NAME} && git push origin main --tags"
