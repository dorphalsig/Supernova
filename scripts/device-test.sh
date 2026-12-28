#!/bin/bash
# All tests that need an emulator or a device, on the one that is running.
#   scripts/device-test.sh build    only builds what they install, so that it can run before the emulator starts
# TEST_CLASS=app.suprnova.core.playback.PlaybackDeviceTest runs, or builds, only this class. Classes of app
# run on a release build without R8.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -n "${TEST_CLASS:-}" ]; then
    # Alone it would skip itself and look passed.
    if [[ $TEST_CLASS == *.CertificateTest ]]; then echo "CertificateTest needs scripts/certificate-test.sh" >&2; exit 1; fi
    if [[ $TEST_CLASS == *.Update*Test ]]; then echo "$TEST_CLASS needs scripts/update-test.sh" >&2; exit 1; fi
    file=$(ls */src/androidTest/kotlin/"${TEST_CLASS//.//}".kt) || { echo "No emulator test $TEST_CLASS" >&2; exit 1; }
    module=${file%%/*}
    # The app is tested as it ships, only without R8. The other modules have debug tests only.
    type=Debug; options=()
    if [ "$module" = app ]; then type=Release; options=(-PdeviceTestBuildType=release); fi
    if [ "${1:-}" = build ]; then
        ./gradlew ":$module:assemble$type" ":$module:assemble${type}AndroidTest" "${options[@]}"
        ./gradlew --stop
    else
        # What a test wrote with the tag TestResult, and each crash of the app or of a decoder. Also after a failed test.
        trap 'adb logcat -d -s TestResult:I AndroidRuntime:E DEBUG:F libc:F' EXIT
        ./gradlew ":$module:connected${type}AndroidTest" "${options[@]}" "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS"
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
