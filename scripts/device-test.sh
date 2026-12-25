#!/bin/bash
# All tests that need an emulator or a device, on the one that is running.
#   scripts/device-test.sh build    only builds what they install, so that it can run before the emulator starts
# TEST_CLASS=app.suprnova.core.playback.PlaybackDeviceTest runs, or builds, only this class.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -n "${TEST_CLASS:-}" ]; then
    # Alone it would skip itself and look passed.
    if [[ $TEST_CLASS == *.CertificateTest ]]; then echo "CertificateTest needs scripts/certificate-test.sh" >&2; exit 1; fi
    file=$(ls */src/androidTest/kotlin/"${TEST_CLASS//.//}".kt) || { echo "No emulator test $TEST_CLASS" >&2; exit 1; }
    module=${file%%/*}
    if [ "${1:-}" = build ]; then
        ./gradlew ":$module:assembleDebugAndroidTest"
        ./gradlew --stop
    else
        # What a test wrote with the tag TestResult, and each crash of the app or of a decoder. Also after a failed test.
        trap 'adb logcat -d -s TestResult:I AndroidRuntime:E DEBUG:F libc:F' EXIT
        ./gradlew ":$module:connectedDebugAndroidTest" "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS"
    fi
    exit
fi
if [ "${1:-}" = build ]; then
    ./gradlew assembleDebug assembleDebugAndroidTest
    ./gradlew :app:assembleRelease :app:assembleReleaseAndroidTest -PdeviceTestBuildType=release
    ./gradlew --stop
    exit
fi
./gradlew connectedDebugAndroidTest
scripts/certificate-test.sh
