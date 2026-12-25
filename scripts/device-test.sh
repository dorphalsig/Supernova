#!/bin/bash
# All tests that need an emulator or a device, on the one that is running.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew connectedDebugAndroidTest
scripts/certificate-test.sh
