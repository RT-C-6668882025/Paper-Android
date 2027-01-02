#!/usr/bin/env bash
set -euo pipefail
echo '498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17  gradle/wrapper/gradle-wrapper.jar' | sha256sum -c -
bash gradlew --no-daemon -PpaperMultiAbi=true assembleRelease assembleReleaseAndroidTest testReleaseUnitTest
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK not selected}}
BT="$SDK/build-tools/35.0.0"
copy_single() {
    local pattern=$1 output=$2
    local -a apks
    mapfile -t apks < <(find build/outputs/apk -type f -name "$pattern")
    test "${#apks[@]}" -eq 1 || { printf 'Expected one %s, found %s\n' "$pattern" "${#apks[@]}" >&2; exit 1; }
    cp "${apks[0]}" "$output"
}
copy_single '*release-unsigned.apk' aligned.apk
copy_single '*release-androidTest.apk' probe.apk
badging=$("$BT/aapt" dump badging aligned.apk)
grep -F "package: name='studio.paper.workspace.stable' versionCode='45' versionName='0.6.35'" <<< "$badging"
grep -Fx "sdkVersion:'29'" <<< "$badging"
grep -Fx "targetSdkVersion:'33'" <<< "$badging"
grep -F "launchable-activity: name='studio.paper.workspace.Home'" <<< "$badging"
"$BT/zipalign" -c 4 aligned.apk
unzip -tq aligned.apk
unzip -tq probe.apk
sha256sum aligned.apk probe.apk
wc -c aligned.apk probe.apk
