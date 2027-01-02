set -eu
adb install -r test.apk
adb shell am start -W -n studio.paper.workspace.stable/studio.paper.workspace.Home
sleep 2
adb shell uiautomator dump /sdcard/ui.xml
adb shell cat /sdcard/ui.xml | grep -q 'text="知识库"' || { adb logcat -d -b crash;exit 1; }
echo PAPER_HOME_OK
adb install -r test-probe.apk
adb shell am instrument -w -e require_offline "${REQUIRE_OFFLINE:-false}" studio.paper.probe/studio.paper.workspace.Probe | tee results.txt
adb logcat -d -s PaperShot:I -v raw | grep -E "^(HOME|PAGE|SELECT|MOVE|INK|WIDE|SOURCE_NATIVE|SOURCE_SCAN)=" || true
grep PAPER_UI_OK results.txt
grep PAPER_MODULES_OK results.txt

if [ "${REQUIRE_OFFLINE:-false}" = true ]; then grep PAPER_OFFLINE_NETWORK_OK results.txt; fi
