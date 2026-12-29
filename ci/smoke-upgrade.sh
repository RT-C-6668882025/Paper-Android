#!/usr/bin/env bash
set -euo pipefail
mkdir -p smoke-evidence
trap 'adb logcat -d -b crash > smoke-evidence/crashes.txt || true; adb shell dumpsys package studio.paper.workspace > smoke-evidence/package.txt || true' EXIT
adb install -r legacy.apk
adb shell am start -W -n studio.paper.workspace/.Home
# Do not interact with personal data; test the installation/replacement contract on
# disposable fixtures only. Commercial-key continuity remains a separate gate.
adb shell am force-stop studio.paper.workspace
adb install -r test.apk
bash ci/smoke.sh
cp results.txt smoke-evidence/upgrade-results.txt
adb exec-out screencap -p > smoke-evidence/post-smoke.png
adb logcat -d -s PaperShot:I -v raw > smoke-evidence/screenshots.log || true
# Fresh install with radios disabled: verify launch/legacy probes still work offline.
adb uninstall studio.paper.probe
adb uninstall studio.paper.workspace
adb shell svc wifi disable
adb shell svc data disable
adb shell cmd connectivity airplane-mode enable || true
REQUIRE_OFFLINE=true bash ci/smoke.sh
cp results.txt smoke-evidence/offline-results.txt
adb logcat -d -s PaperProbe:I -v raw > smoke-evidence/module-log.txt || true
