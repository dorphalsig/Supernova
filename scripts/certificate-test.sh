#!/bin/bash
# Proves on an emulator that a certificate added by the user counts in a debug build only.
# Needs one running emulator that allows "adb root" (not a Google Play image). Pick it with ANDROID_SERIAL.
set -euo pipefail
cd "$(dirname "$0")/.."
adb=${ANDROID_HOME:-/opt/android-sdk}/platform-tools/adb
port=${CERTIFICATE_PORT:-8443}
work=$(mktemp -d)
"$adb" root >/dev/null
"$adb" wait-for-device
store=/data/misc/user/0/cacerts-added
cleanup() {
    [ -n "${server:-}" ] && kill "$server" 2>/dev/null || true
    [ -n "${hash:-}" ] && "$adb" shell rm -f "$store/$hash.0" || true
    rm -rf "$work"
}
trap cleanup EXIT

openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj "/CN=Suprnova test CA" \
    -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign" \
    -keyout "$work/ca.key" -out "$work/ca.pem" 2>/dev/null
openssl req -newkey rsa:2048 -nodes -subj "/CN=10.0.2.2" -keyout "$work/server.key" -out "$work/server.csr" 2>/dev/null
printf 'subjectAltName=IP:10.0.2.2\nextendedKeyUsage=serverAuth\nbasicConstraints=CA:FALSE\n' > "$work/server.ext"
openssl x509 -req -in "$work/server.csr" -CA "$work/ca.pem" -CAkey "$work/ca.key" -CAcreateserial -days 2 \
    -extfile "$work/server.ext" -out "$work/server.pem" 2>/dev/null
hash=$(openssl x509 -in "$work/ca.pem" -noout -subject_hash_old)
"$adb" shell mkdir -p "$store"
"$adb" push "$work/ca.pem" "$store/$hash.0" >/dev/null
"$adb" shell "chmod 755 $store; chmod 644 $store/$hash.0; restorecon -R $store"

openssl s_server -accept "$port" -cert "$work/server.pem" -key "$work/server.key" -www -quiet >"$work/server.log" 2>&1 &
server=$!

# Installs and starts the test with adb, which is quicker and steadier on a slow emulator than Gradle's runner.
for type in ${CERTIFICATE_BUILDS:-debug release}; do
    echo "== $type build"
    ./gradlew -q :app:assemble${type^} :app:assemble${type^}AndroidTest -PdeviceTestBuildType=$type
    # Both types have the same ID but may differ in their key, so the old one goes first.
    "$adb" uninstall app.suprnova >/dev/null 2>&1 || true
    "$adb" uninstall app.suprnova.test >/dev/null 2>&1 || true
    "$adb" install -t app/build/outputs/apk/$type/app-$type.apk >/dev/null
    "$adb" install -t app/build/outputs/apk/androidTest/$type/app-$type-androidTest.apk >/dev/null
    result=$("$adb" shell am instrument -w -e class app.suprnova.CertificateTest \
        -e certificateServer https://10.0.2.2:$port/ app.suprnova.test/app.suprnova.SuprnovaTestRunner)
    echo "$result"
    grep -q '^OK (1 test)' <<<"$result" || exit 1
done
