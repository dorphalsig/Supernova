#!/bin/bash
# Starts an emulator without a window and returns when Android has started.
#   scripts/emulator.sh 26    Android 8, TV
#   scripts/emulator.sh 36    Android 16, tablet size
# Without /dev/kvm it runs in software: starting takes many minutes, so keep it running and reinstall into it.
set -euo pipefail
SDK=${ANDROID_HOME:-/opt/android-sdk}
export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-$HOME/.android/avd}
case "${1:-}" in
    26) image="system-images;android-26;android-tv;x86"; device=tv_1080p; port=5554 ;;
    36) image="system-images;android-36;default;x86_64"; device=medium_tablet; port=5556 ;;
    *) echo "usage: $0 26|36" >&2; exit 2 ;;
esac
name=suprnova$1
mkdir -p "$ANDROID_AVD_HOME"
[ -f "$ANDROID_AVD_HOME/$name.ini" ] ||
    echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n "$name" -k "$image" -d "$device" >/dev/null
accel=()
if [ ! -w /dev/kvm ]; then accel=(-accel off); export ANDROID_I_WANT_MY_TCG=yes; fi
nohup "$SDK/emulator/emulator" -avd "$name" -port "$port" -no-window -no-audio -no-boot-anim -no-snapshot \
    -gpu swiftshader_indirect -memory 3072 "${accel[@]}" > "/tmp/$name.log" 2>&1 &
adb="$SDK/platform-tools/adb -s emulator-$port"
for _ in $(seq 1 360); do
    if [ "$($adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
        echo "emulator-$port is ready"; exit 0
    fi
    kill -0 $! 2>/dev/null || { tail -20 "/tmp/$name.log" >&2; exit 1; }
    sleep 10
done
echo "emulator-$port did not start within an hour. Log: /tmp/$name.log" >&2
exit 1
