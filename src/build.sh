set -eu
B=${B:-android-14}
if ! test -f pdf.aar;then
 curl -fsSL https://repo.maven.apache.org/maven2/com/tom-roush/pdfbox-android/2.0.27.0/pdfbox-android-2.0.27.0.aar -o pdf.aar
fi
echo '30277f879cfd571db2a137582c95516a0d4ea6778e945519bc58ca93d57d88c7  pdf.aar'|sha256sum -c -
unzip -qo pdf.aar -d pdf
cp src/LICENSE-Apache.txt pdf/assets/
rm -rf classes out
mkdir -p classes out
java -jar ecj.jar -1.8 -proc:none -classpath android.jar:pdf/classes.jar -d classes src/*.java
(cd classes; zip -Xqr ../classes.zip .)
mv classes.zip classes.jar
"$B/d8" --lib android.jar --min-api 29 --output out classes.jar pdf/classes.jar
"$B/aapt" package -f -M src/AndroidManifest.xml -S src/res -A pdf/assets -I android.jar -F base.apk
(cd out; zip -q ../base.apk classes.dex)
"$B/zipalign" -f 4 base.apk aligned.apk
if [ "${UNSIGNED:-0}" = 1 ]; then exit 0; fi
"$B/apksigner" sign --ks local.p12 --ks-pass file:pw --out Paper-0.4.0.apk aligned.apk
"$B/apksigner" verify --verbose Paper-0.4.0.apk
