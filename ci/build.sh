set -euo pipefail
curl -fsSL --retry 3 https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.33.0/ecj-3.33.0.jar -o ecj.jar
echo 'f7686c4960cf70c2ebc5c500a73a8cfc04541b730c18f1c5c21329889b137f45  ecj.jar'|sha256sum -c -
curl -fsSL --retry 3 https://dl.google.com/android/repository/build-tools_r34-linux.zip -o bt.zip
echo 'e858c4b60069d0431051b225d384413b1643e1289b00a4825aed347f25bd510f  bt.zip'|sha256sum -c -
unzip -qo bt.zip
curl -fsSL --retry 3 https://raw.githubusercontent.com/Sable/android-platforms/master/android-33/android.jar -o android.jar
echo '4fade8d5e04130bd8ccd74d5fec6c86b01ad75c3ee877ccc5d660255c4c78646  android.jar'|sha256sum -c -
UNSIGNED=1 bash src/build.sh
if test -f release/Paper-0.4.0.apk; then python ci/check.py; fi
android-14/aapt dump badging aligned.apk | grep launchable-activity
unzip -tq aligned.apk
sha256sum aligned.apk
mkdir probe
java -jar ecj.jar -1.8 -proc:none -classpath android.jar:classes.jar:pdf/classes.jar -d probe ci/Probe.java
android-14/d8 --min-api 29 --lib android.jar --classpath classes.jar --classpath pdf/classes.jar --output probe probe/studio/paper/workspace/*.class
android-14/aapt package -f -M ci/AndroidManifest.xml -I android.jar -F probe.apk
(cd probe;zip -q ../probe.apk classes.dex)
