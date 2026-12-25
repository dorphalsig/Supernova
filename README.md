# Suprnova

An IPTV client for Android TV and Android tablets. `testbuild/` holds an older measuring app that is not part of it.

Claude, Anthropic's AI model, is the main author of this code.

## Work on it

On a fresh Ubuntu machine, as root:

    scripts/setup-machine.sh            # JDK 17 and Android SDK. Add "emulator" if you need the emulator
    export ANDROID_HOME=/opt/android-sdk JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64

| To do | Run |
| --- | --- |
| Debug and release build, all tests on the computer | `./gradlew assembleDebug assembleRelease testDebugUnitTest :fakeprovider:test` |
| Tests of one module | `./gradlew :core:testDebugUnitTest` |
| Start the emulator (26: Android 8 TV, 36: Android 16 tablet) | `scripts/emulator.sh 26` |
| Tests on the running emulator | `ANDROID_SERIAL=emulator-5554 scripts/device-test.sh` |
| Tests on the emulator of one module | `./gradlew :app:connectedDebugAndroidTest` |
| Install the app | `./gradlew :app:installDebug` |
| Test build (version name ends in `-test`) | add `-PtestBuild` |

Modules: `core` (everything without layout), `tv` and `tablet` (screens), `app` (activities and manifest),
`fakeprovider` (invented provider for tests). Fakes of `core` for tests are in `core/src/testFixtures/`.

A pull request runs the check `build`: both builds and all tests without an emulator. A change of documents only
starts nothing. The check also runs on main when the build setup changes, to fill its caches.

It runs no emulator tests. Those run once for each milestone, on the check `emulator`, which is started by hand
(Actions, "emulator", "Run workflow") and covers Android 8 and 16.

A machine without `/dev/kvm` runs the emulator in software, which is very slow. Start it once, keep it running,
and let the tests install into it.

Tests of screens run without an emulator, under Robolectric with SDK 35.
