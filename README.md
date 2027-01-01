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
| Update over an older version keeps the data (emulator 36) | `UPDATE_FROM=<commit> scripts/update-test.sh build`, then `scripts/update-test.sh` |
| Tests on the emulator of one module | `./gradlew :app:connectedDebugAndroidTest` |
| Install the app | `./gradlew :app:installDebug` |
| Test build (version name ends in `-test`) | add `-PtestBuild` |

Modules: `core` (everything without layout), `tv` and `tablet` (screens), `app` (activities and manifest),
`fakeprovider` (invented provider for tests). Fakes of `core` for tests are in `core/src/testFixtures/`.

## Proxies

The app doesn't use a proxy set on the device. VPN apps work as usual.

## Finding an error

Read the code first. If that does not explain it, stop the program and look at the values. All commands run from
the repository. They were tried in a cloud session, which has no interactive terminal, so `scripts/jdb.sh` feeds
`jdb`: it takes the breakpoints, runs `where` and `locals` at every stop (change with `AT_STOP`) and goes on.

**In a unit test** (also Robolectric). Start the test so that it waits on port 5005, then attach:

    ./gradlew :core:testDebugUnitTest --tests '*PlainListTest.theShareDecidesAtTheLimit' --debug-jvm > /tmp/test.log 2>&1 &
    scripts/jdb.sh 'stop in app.suprnova.core.screens.LiveTvKt.isPlainList'

- A method is `package.Class.method`. A top-level function of `LiveTv.kt` is in the class `LiveTvKt`. A line is
  `stop at package.Class:72`.
- Values of objects: `AT_STOP=$'where\nlocals\nprint facts\nprint list.topic' scripts/jdb.sh ...`
- **Stop where an exception is thrown.** `up 4` goes from JUnit's `assertEquals` to the test. Take the number
  from `where`:

        AT_STOP=$'where\nup 4\nlocals' scripts/jdb.sh 'catch all java.lang.AssertionError'

- A test that Gradle holds to be up to date does not start and does not wait. Add `--rerun` then.
- Stop a waiting test that nobody attaches to with `./gradlew --stop`.

**In the debug app** on a running emulator (`scripts/emulator.sh 26`; without KVM it needs about 10 minutes to
start and 5 to install):

    adb=$ANDROID_HOME/platform-tools/adb
    ./gradlew :app:installDebug
    $adb shell am set-debug-app -w app.suprnova          # the next start waits for the debugger
    $adb shell am start -n app.suprnova/.TvActivity      # tablet: .TabletActivity
    $adb forward tcp:8700 jdwp:$($adb shell pidof app.suprnova | tr -d '\r')
    scripts/jdb.sh -p 8700 'stop in app.suprnova.TvActivity.onCreate'
    $adb shell am clear-debug-app

To attach to an app that already runs, leave out `set-debug-app` and `am start`. `adb shell pidof` answers
nothing while the app is not up yet; repeat the `forward` line then.

**Logs.** Parts log through SLF4J into the app's log. `CoreGraph.logFile` opens it. Until something does, up to
500 lines wait in memory and show nowhere. No code of the app does that yet.

- In a Robolectric test, put `CoreGraph(context, emptySet()).logFile.setDebug(true)` at its start and
  `println(File(context.filesDir, "log/log.txt").readText())` at its end. The lines are then in
  `<module>/build/test-results/testDebugUnitTest/*.xml`, under `system-out`.
- A test build (`-PtestBuild`) includes debug messages. `$adb logcat -s Suprnova` shows them, and
  `$adb shell cat /sdcard/Android/data/app.suprnova/files/log.txt` prints the file.
- A debug build writes nothing to logcat: `$adb shell run-as app.suprnova cat files/log/log.txt`. Debug messages
  are there only with the setting for them on.
- A text value is written as `[String removed]`, and a line with `://` is left out.
- Crashes: `$adb logcat -b crash`.

Do not log with `android.util.Log` in the app's code. A test refuses it.

A pull request starts the workflow `PR`. It runs both builds and all tests without an emulator, and beside them these
emulator tests: `FirstJoinTest`, each test class that the
pull request adds or changes, and those that its text names, for example `Device tests: HomeTest TabletHomeTest`.
`scripts/device-tests-of-pr.py` chooses them and the Android version. The workflow uploads a debug APK artifact and
deploys it to the secret-free `preview` environment. The check `ready to review` is green only when the build, device
tests, and preview deployment succeed. Feature-branch tests run through the PR workflow only. The workflow `push`
runs on `main` to build and publish APKs without repeating the PR tests; it can also be started manually for a build.

An approval of the current PR head also starts `approved PR APK`, which uploads a debug APK for the exact approved
commit. GitHub starts review-triggered workflows only after they are present on the default branch.

All emulator tests run once for each milestone, on the workflow `emulator`, which is started by hand (Actions,
"emulator", "Run workflow") and covers Android 8 and 16.

Each merge puts two signed APKs on the page "Releases" (`scripts/release-apk.sh`): the normal one, and one that ends
in `-test` and writes a log. They install over earlier ones because they have the same signing key.

**Signing key.** It is the secret `TEST_SIGNING_KEYSTORE` (the key store in base64) of the environment `release`, not of
the repository: every branch could read a secret of the repository. Set it up in this order, under Settings, "Environments":

1. Create `release`, or open it if GitHub already made it. GitHub makes a missing environment without any rule.
2. Under "Deployment branches and tags" choose "Selected branches and tags" and add the branch `main`.
3. Only then add the secret there.

**PR preview deployment.** The `PR` workflow uses the secret-free environment `preview`; GitHub creates it automatically
when the workflow first runs if it does not exist. In Settings, "Rulesets", edit `Main` and require a deployment to
`preview` before merging, replacing `release` in that requirement. Keep `preview` separate from `release` and do not
put signing secrets in it; `release` is restricted to `main` so only merged code can publish.

Without the secret nothing is published, and the job `publish` shows a warning.

The issue "KPI dashboard" shows how much the build gets done for its tokens. `.github/scripts/kpi.py` redraws it at
each merge; its header says which comments hold the measured token
figures and how the rest is estimated.

A machine without `/dev/kvm` runs the emulator in software, which is very slow. Start it once, keep it running,
and let the tests install into it.

Tests of screens run without an emulator, under Robolectric with SDK 35.
