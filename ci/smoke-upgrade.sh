#!/usr/bin/env bash
set -euo pipefail
mkdir -p smoke-evidence
failed=0
appearance_active=0
old_show_ime=""
restore_appearance() {
  local restore_failed=0
  adb shell cmd uimode night no || restore_failed=1
  adb shell settings put system font_scale 1.0 || restore_failed=1
  if [[ "$old_show_ime" = "null" || -z "$old_show_ime" ]]; then
    adb shell settings delete secure show_ime_with_hard_keyboard || restore_failed=1
  else
    adb shell settings put secure show_ime_with_hard_keyboard "$old_show_ime" || restore_failed=1
  fi
  if [[ "$restore_failed" = 0 ]]; then appearance_active=0; fi
  return "$restore_failed"
}
# Preserve all independent acceptance phases even when one fails. Every failed
# phase still rejects the job, and setup/install failures can never be ignored.
capture() {
  if [[ "$appearance_active" = 1 ]]; then restore_appearance || true; fi
  adb logcat -d -b crash > smoke-evidence/crashes.txt || true
  adb shell dumpsys package studio.paper.workspace > smoke-evidence/package.txt || true
  adb logcat -d -s PaperProbe:I -v raw | tee smoke-evidence/final-module-log.txt || true
  adb logcat -d -s PaperRecognition:I -v raw | tee smoke-evidence/recognition-metrics.txt || true
  adb logcat -d -s PaperBench:I -v raw | tee smoke-evidence/batch-metrics.txt || true
}
trap capture EXIT
stage_result() {
  if "$@"; then return 0; else
    failed=1; printf 'PAPER_PHASE_FAILED %s\n' "$*" >&2; return 1
  fi
}
preserve_results() {
  if test -f results.txt; then cp results.txt "$1"; fi
}
adb install -r legacy.apk
adb shell am start -W -n studio.paper.workspace/.Home
adb shell am force-stop studio.paper.workspace
adb install -r test.apk
if stage_result bash ci/smoke.sh; then echo PAPER_UPGRADE_PHASE_OK; fi
preserve_results smoke-evidence/upgrade-results.txt
adb logcat -d -s PaperProbe:I -v raw | tee smoke-evidence/upgrade-module-log.txt || true
adb exec-out screencap -p > smoke-evidence/post-smoke.png || true
adb logcat -d -s PaperShot:I -v raw > smoke-evidence/screenshots.log || true
# A clean install must actually be clean; optional probe may have failed before installation.
if adb shell pm path studio.paper.probe | grep -q '^package:'; then adb uninstall studio.paper.probe; fi
adb uninstall studio.paper.workspace
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 29 ]; then
  adb install -r test.apk
  adb install -r test-probe.apk
  mkdir -p /tmp/paper-approval-cert
  openssl req -x509 -newkey rsa:2048 -nodes -keyout /tmp/paper-approval-cert/key.pem -out /tmp/paper-approval-cert/cert.pem -days 1 -subj /CN=127.0.0.1 -addext subjectAltName=IP:127.0.0.1
  node ci/approval-relay.mjs /tmp/paper-approval-cert/key.pem /tmp/paper-approval-cert/cert.pem > smoke-evidence/approval-relay.log 2>&1 &
  relay_pid=$!
  sleep 1
  adb reverse tcp:18789 tcp:18789
  approval_cert="$(openssl x509 -in /tmp/paper-approval-cert/cert.pem -outform DER | base64 -w0)"
  adb shell am instrument -w -e restart_phase approval -e approval_cert "$approval_cert" studio.paper.probe/studio.paper.workspace.Probe | tee smoke-evidence/slow-approval-results.txt
  grep -F PAPER_SLOW_APPROVAL_OK smoke-evidence/slow-approval-results.txt || failed=1
  adb logcat -d -s PaperProbe:I -v raw | tee smoke-evidence/slow-approval-log.txt
  adb reverse --remove tcp:18789
  kill "$relay_pid" || true
  adb uninstall studio.paper.probe
  adb uninstall studio.paper.workspace
fi
adb shell svc wifi disable
adb shell svc data disable
adb shell cmd connectivity airplane-mode enable || true
rm -f results.txt
if REQUIRE_OFFLINE=true stage_result bash ci/smoke.sh; then echo PAPER_OFFLINE_PHASE_OK; fi
preserve_results smoke-evidence/offline-results.txt
adb logcat -d -s PaperProbe:I -v raw | tee smoke-evidence/offline-module-log.txt || true
instrument() {
  local result_file=$1 marker=$2; shift 2
  adb shell am instrument -w -e require_offline true "$@" studio.paper.probe/studio.paper.workspace.Probe | tee "$result_file" || return 1
  grep -F "$marker" "$result_file"
}
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 29 ]; then
  if stage_result instrument smoke-evidence/restart-seed.txt PAPER_RESTART_SEED_OK -e restart_phase seed; then
    adb shell am force-stop studio.paper.workspace
    adb shell am force-stop studio.paper.probe
    if stage_result instrument smoke-evidence/restart-verify.txt PAPER_RESTART_VERIFY_OK -e restart_phase verify; then echo PAPER_RESTART_PHASE_OK; fi
  fi
  if stage_result instrument smoke-evidence/batch-100.txt PAPER_BATCH_100_OK -e benchmark true; then echo PAPER_BATCH_PHASE_OK; fi
fi
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 36 ]; then
  adb shell am force-stop studio.paper.workspace
  adb shell wm size 1600x2560
  adb shell wm density 240
  if stage_result instrument smoke-evidence/tablet-review.txt PAPER_TABLET_REVIEW_OK -e tablet_review true; then echo PAPER_TABLET_PHASE_OK; fi
  adb shell wm size reset
  adb shell wm density reset
  adb logcat -d -s PaperShot:I -v raw > smoke-evidence/screenshots.log || true
  old_show_ime=$(adb shell settings get secure show_ime_with_hard_keyboard | tr -d "\r")
  appearance_active=1
  adb shell cmd uimode night yes
  adb shell settings put system font_scale 1.35
  adb shell settings put secure show_ime_with_hard_keyboard 1
  adb shell am force-stop studio.paper.workspace
  if stage_result instrument smoke-evidence/ui-appearance.txt PAPER_UI_APPEARANCE_OK -e ui_appearance true; then echo PAPER_APPEARANCE_PHASE_OK; fi
  if ! restore_appearance; then failed=1; fi
  adb logcat -d -s PaperShot:I -v raw > smoke-evidence/screenshots.log || true
fi
exit "$failed"
