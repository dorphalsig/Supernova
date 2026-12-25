#!/bin/bash
# Proves that -PtestBuild ends the version name in "-test".
# With --built it only reads what a build with -PtestBuild has already made.
set -euo pipefail
cd "$(dirname "$0")/.."
for type in debug release; do
    [ "${1:-}" = --built ] || ./gradlew -q :app:assemble${type^} -PtestBuild
    grep -q '"versionName": "0.1-test"' app/build/outputs/apk/$type/output-metadata.json ||
        { echo "$type: the version name does not end in -test" >&2; exit 1; }
    echo "$type: 0.1-test"
done
