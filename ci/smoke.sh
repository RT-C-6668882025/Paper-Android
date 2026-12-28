set -eu
adb install -r test.apk
adb shell am start -W -n studio.paper.workspace/.Home
sleep 2
adb shell uiautomator dump /sdcard/ui.xml
adb shell cat /sdcard/ui.xml | grep -q '打开 PDF' || { adb logcat -d -b crash;exit 1; }
echo PAPER_HOME_OK
adb install -r test-probe.apk
adb shell am instrument -w studio.paper.probe/studio.paper.workspace.Probe | tee results.txt
grep PAPER_ENGINE_OK results.txt
