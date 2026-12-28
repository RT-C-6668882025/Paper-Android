set -eu
adb install -r test.apk
adb shell am start -W -n studio.paper.workspace/.Home
sleep 2
adb shell uiautomator dump /sdcard/ui.xml
adb shell cat /sdcard/ui.xml | grep -q '打开 PDF' || { adb logcat -d -b crash;exit 1; }
echo PAPER_HOME_OK
