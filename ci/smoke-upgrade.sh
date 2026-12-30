#/usr/bin/env bash
set -euo pipefail
mkdir -p smoke-evidence
failed=0
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 29 ]; then
  adb install -r test.apk
  adb install -r test-probe.apk
  mkdir -p /tmp/paper-approval-cert
  openssl req -x509 -newkey rsa:2048 -nodes -keyout /tmp/paper-approval-cert/key.pem -out /tmp/paper-approval-cert/cert.pem -days 1 -subj /CN=127.0.0.1 -addext subjectAltName=IP:127.0.0.1
  node ci/approval-relay.mjs /tmp/paper-approval-cert/key.pem /tmp/paper-approval-cert/cert.pem > smoke-evidence/approval-relay.log 2>&1 &
  relay_pid=$!
  sleep 1
  curl --fail --cacert /tmp/paper-approval-cert/cert.pem https://127.0.0.1:18789/health
  cat smoke-evidence/approval-relay.log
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
exit "$failed"
