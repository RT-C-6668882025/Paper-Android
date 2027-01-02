set -euo pipefail
adb install -r test.apk
adb install -r -t test-probe.apk
adb shell am instrument -w -e restart_phase linked studio.paper.probe/studio.paper.workspace.Probe | tee results.txt
grep -F PAPER_LINKED_OK results.txt
