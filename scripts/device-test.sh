#!/bin/bash
# All tests that need an emulator or a device, on the one that is running.
#   scripts/device-test.sh build    only builds what they install, so that it can run before the emulator starts
set -euo pipefail
cd "$(dirname "$0")/.."
if [ "${1:-}" = build ]; then
    ./gradlew assembleDebug assembleDebugAndroidTest
    ./gradlew :app:assembleRelease :app:assembleReleaseAndroidTest -PdeviceTestBuildType=release
    ./gradlew --stop
    exit
fi
./gradlew connectedDebugAndroidTest
scripts/certificate-test.sh
