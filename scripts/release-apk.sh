#!/bin/bash
# Makes the APKs of the checked out commit for a tablet or TV and puts them on GitHub as a release.
#   scripts/release-apk.sh build <folder>     the normal APK and the "-test" one, which writes its log to logcat
#   scripts/release-apk.sh publish <folder>   signs them with the test key and creates the release
# publish needs KEYSTORE (the key store in base64), GH_TOKEN and GITHUB_REPOSITORY. Only the workflow `build` runs it.
set -euo pipefail
cd "$(dirname "$0")/.."
folder=$2
sha=$(git rev-parse HEAD); short=${sha:0:7}
name="suprnova-$(TZ=UTC git show -s --format=%cd --date=format-local:%F HEAD)-$short"

if [ "$1" = build ]; then
    mkdir -p "$folder"
    for kind in "" -test; do
        extra=(); [ -z "$kind" ] || extra=(-PtestBuild)
        # A release build without R8, so that the device runs the same code as the emulator tests.
        ./gradlew :app:assembleRelease -PdeviceTestBuildType=release "${extra[@]}"
        cp app/build/outputs/apk/release/app-release.apk "$folder/$name$kind.apk"
    done
    exit
fi

# The certificate of the APKs handed out so far. An APK signed with another key does not install over them.
certificate=367d4a0e6f66984b42d31d314a628a996506f95d727f5d3a6840019f8382884d
apksigner=$(ls "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)
key=$(mktemp); trap 'rm -f "$key"' EXIT
base64 -d <<< "$KEYSTORE" > "$key" || { echo "The secret is not base64" >&2; exit 1; }
unset KEYSTORE
for apk in "$folder/$name.apk" "$folder/$name-test.apk"; do
    "$apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android "$apk"
    rm -f "$apk.idsig"
    certs=$("$apksigner" verify --print-certs "$apk")
    [[ $certs == *"SHA-256 digest: $certificate"* ]] ||
        { echo "$apk has another certificate than the APKs before it" >&2; exit 1; }
done

# A slower run of an older merge must not become the newest release.
latest=true; range=("-5"); since=""
last=$(gh api "repos/$GITHUB_REPOSITORY/releases/latest" --jq .tag_name 2>/dev/null) || last=""
if [ -n "$last" ]; then
    since=" since $last"
    if git merge-base --is-ancestor "$last" HEAD; then range=("$last..HEAD"); else latest=false; range=("-1"); since=""; fi
fi
{
    echo "**Install \`$name.apk\`.** It installs over the version you have and keeps your data."
    echo "The file that ends in \`-test\` is the same app and also writes a log for finding faults."
    echo; echo "What is new$since:"
    git log --format='- %s' "${range[@]}"
    echo; echo "Commit $sha"
} > "$folder/notes.md"
gh release create "$name" "$folder/$name.apk" "$folder/$name-test.apk" --repo "$GITHUB_REPOSITORY" \
    --target "$sha" --title "$name" --notes-file "$folder/notes.md" --latest=$latest
