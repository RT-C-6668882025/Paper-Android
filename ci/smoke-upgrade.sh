#!/usr/bin/env bash
set -euo pipefail
mkdir -p smoke-evidence
trap 'adb logcat -d -b crash > smoke-evidence/crashes.txt || true; adb shell dumpsys package studio.paper.workspace > smoke-evidence/package.txt || true; adb logcat -d -s PaperProbe:I -v raw > smoke-evidence/final-module-log.txt || true' EXIT
adb install -r legacy.apk
adb shell am start -W -n studio.paper.workspace/.Home
# Do not interact with personal data; test the installation/replacement contract on
# disposable fixtures only. Commercial-key continuity remains a separate gate.
adb shell am force-stop studio.paper.workspace
adb install -r test.apk
bash ci/smoke.sh
cp results.txt smoke-evidence/upgrade-results.txt
adb logcat -d -s PaperProbe:I -v raw > smoke-evidence/upgrade-module-log.txt || true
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
adb logcat -d -s PaperProbe:I -v raw > smoke-evidence/offline-module-log.txt || true
# Force-stop between actual UI seed and verify on the API 29 no-GMS image.
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 29 ]; then
  adb shell am instrument -w -e require_offline true -e restart_phase seed studio.paper.probe/studio.paper.workspace.Probe | tee smoke-evidence/restart-seed.txt
  grep PAPER_RESTART_SEED_OK smoke-evidence/restart-seed.txt
  adb shell am force-stop studio.paper.workspace
  adb shell am force-stop studio.paper.probe
  adb shell am instrument -w -e require_offline true -e restart_phase verify studio.paper.probe/studio.paper.workspace.Probe | tee smoke-evidence/restart-verify.txt
  grep PAPER_RESTART_VERIFY_OK smoke-evidence/restart-verify.txt
  adb shell am instrument -w -e require_offline true -e benchmark true studio.paper.probe/studio.paper.workspace.Probe | tee smoke-evidence/batch-100.txt
  adb logcat -d -s PaperBench:I -v raw > smoke-evidence/batch-metrics.txt || true
  grep PAPER_BATCH_100_OK smoke-evidence/batch-100.txt
fi
