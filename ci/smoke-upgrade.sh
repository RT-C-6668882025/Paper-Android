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
  adb shell dumpsys package studio.paper.workspace.stable > smoke-evidence/package.txt || true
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
adb shell am start -W -n studio.paper.workspace.stable/studio.paper.workspace.Home
adb shell am force-stop studio.paper.workspace.stable
adb install -r test.apk
if stage_result bash ci/smoke.sh; then echo PAPER_UPGRADE_PHASE_OK; fi
preserve_results smoke-evidence/upgrade-results.txt
adb logcat -d -s PaperProbe:I -v raw | tee smoke-evidence/upgrade-module-log.txt || true
adb exec-out screencap -p > smoke-evidence/post-smoke.png || true
adb logcat -d -s PaperShot:I -v raw > smoke-evidence/screenshots.log || true
# A clean install must actually be clean; optional probe may have failed before installation.
if adb shell pm path studio.paper.probe | grep -q '^package:'; then adb uninstall studio.paper.probe; fi
adb uninstall studio.paper.workspace.stable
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
if stage_result instrument smoke-evidence/linked.txt PAPER_LINKED_OK -e restart_phase linked; then echo PAPER_LINKED_PHASE_OK; fi
adb logcat -d -s PaperShot:I -v raw | grep "^READER_AI=" > smoke-evidence/assistant.log || true
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 29 ]; then
  if stage_result instrument smoke-evidence/restart-seed.txt PAPER_RESTART_SEED_OK -e restart_phase seed; then
    adb shell am force-stop studio.paper.workspace.stable
    adb shell am force-stop studio.paper.probe
    if stage_result instrument smoke-evidence/restart-verify.txt PAPER_RESTART_VERIFY_OK -e restart_phase verify; then echo PAPER_RESTART_PHASE_OK; fi
  fi
  if stage_result instrument smoke-evidence/batch-100.txt PAPER_BATCH_100_OK -e benchmark true; then echo PAPER_BATCH_PHASE_OK; fi
fi
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 36 ]; then
  adb shell am force-stop studio.paper.workspace.stable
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
  adb shell am force-stop studio.paper.workspace.stable
  if stage_result instrument smoke-evidence/ui-appearance.txt PAPER_UI_APPEARANCE_OK -e ui_appearance true; then echo PAPER_APPEARANCE_PHASE_OK; fi
  if ! restore_appearance; then failed=1; fi
  adb logcat -d -s PaperShot:I -v raw > smoke-evidence/screenshots.log || true
fi
exit "$failed"
