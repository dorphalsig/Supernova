#!/bin/bash
# Proves that the app of this checkout keeps the user's data when it is installed over an older one. UpdateSetUpTest sets up
# the app of the older commit, and UpdateTest looks at what is left after the update. Needs an Android tablet emulator.
#   UPDATE_FROM=<commit> scripts/update-test.sh build    only builds, so that it can run before the emulator starts
#   scripts/update-test.sh                               installs and tests what was built. Removes an installed Suprnova
# The builds are those that the owner installs: release without R8. All have the debug key of this machine.
set -euo pipefail
cd "$(dirname "$0")/.."
adb=${ANDROID_HOME:-/opt/android-sdk}/platform-tools/adb
out=$PWD/build/update-test
tests=app/src/androidTest/kotlin/app/suprnova

# The release app and its tests of the checkout in folder $1, as $2.apk and $2-test.apk.
build() {
    (cd "$1" && ./gradlew --no-daemon :app:assembleRelease :app:assembleReleaseAndroidTest -PdeviceTestBuildType=release)
    cp "$1/app/build/outputs/apk/release/app-release.apk" "$out/$2.apk"
    cp "$1/app/build/outputs/apk/androidTest/release/app-release-androidTest.apk" "$out/$2-test.apk"
}

# Installs $1.apk and its tests over what is there and runs the class $2.
run() {
    echo "== $2 on the $1 app"
    "$adb" install -r -t "$out/$1.apk"
    "$adb" install -r -t "$out/$1-test.apk"
    result=$("$adb" shell am instrument -w -e class "app.suprnova.$2" -e update true app.suprnova.test/app.suprnova.SuprnovaTestRunner)
    echo "$result"
    grep -q '^OK (1 test)' <<<"$result"
}

if [ "${1:-}" = build ]; then
    rm -rf "$out"
    mkdir -p "$out"
    git worktree prune
    git worktree add --detach "$out/older" "${UPDATE_FROM:?the older commit}"
    cp "$tests/UpdateSetUpTest.kt" "$out/older/$tests/"
    build "$out/older" older
    build . newer
    git worktree remove --force "$out/older"
    exit
fi

trap '"$adb" logcat -d -s TestResult:I AndroidRuntime:E DEBUG:F libc:F' EXIT
"$adb" uninstall app.suprnova >/dev/null 2>&1 || true
"$adb" uninstall app.suprnova.test >/dev/null 2>&1 || true
run older UpdateSetUpTest
run newer UpdateTest
