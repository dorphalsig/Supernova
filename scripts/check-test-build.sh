#!/bin/bash
# Proves that -PtestBuild ends the version name in "-test".
set -euo pipefail
cd "$(dirname "$0")/.."
for type in debug release; do
    ./gradlew -q :app:assemble${type^} -PtestBuild
    grep -q '"versionName": "0.1-test"' app/build/outputs/apk/$type/output-metadata.json ||
        { echo "$type: the version name does not end in -test" >&2; exit 1; }
    echo "$type: 0.1-test"
done
