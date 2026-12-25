#!/bin/bash
# Prepares a fresh Ubuntu machine: JDK 17 and the Android SDK. Run it as root from the repository.
#   scripts/setup-machine.sh            build and unit tests
#   scripts/setup-machine.sh emulator   also the emulator and its two system images (about 3 GB of downloads)
set -euo pipefail
SDK=${ANDROID_HOME:-/opt/android-sdk}
needed=()
[ -d /usr/lib/jvm/java-17-openjdk-amd64 ] || needed+=(openjdk-17-jdk-headless)
command -v curl >/dev/null || needed+=(curl ca-certificates)
command -v unzip >/dev/null || needed+=(unzip)
if [ ${#needed[@]} -gt 0 ]; then apt-get update -qq; apt-get install -y -qq "${needed[@]}" >/dev/null; fi
M="$SDK/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$M" ]; then
    tmp=$(mktemp -d)
    curl -fsSL --retry 3 -o "$tmp/tools.zip" https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip
    unzip -q "$tmp/tools.zip" -d "$tmp"
    mkdir -p "$SDK/cmdline-tools"
    mv "$tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
    rm -rf "$tmp"
fi
yes | "$M" --sdk_root="$SDK" --licenses >/dev/null || true
packages=("platform-tools" "platforms;android-37.1" "build-tools;36.0.0")
if [ "${1:-}" = emulator ]; then
    packages+=("emulator" "system-images;android-26;android-tv;x86" "system-images;android-36;default;x86_64")
fi
"$M" --sdk_root="$SDK" "${packages[@]}" >/dev/null

# Where Maven Central does not answer, as in Claude's cloud sessions, use Google's copy of it.
if ! curl -fsS -o /dev/null https://repo.maven.apache.org/maven2/junit/junit/4.13.2/junit-4.13.2.pom; then
    mirror=https://maven-central.storage-download.googleapis.com/maven2/
    mkdir -p ~/.gradle/init.d
    cat > ~/.gradle/init.d/mirror.gradle <<GRADLE
beforeSettings { s ->
    s.pluginManagement.repositories { maven { url = '$mirror' }; google(); gradlePluginPortal() }
    s.dependencyResolutionManagement.repositories { google(); maven { url = '$mirror' }; mavenCentral() }
}
GRADLE
    grep -qs robolectric.repo ~/.gradle/gradle.properties || echo "robolectric.repo=$mirror" >> ~/.gradle/gradle.properties
fi
echo "Ready. Now: export ANDROID_HOME=$SDK JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64"
