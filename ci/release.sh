set -euo pipefail
apk=release/Paper-0.4.0.apk
echo "b87b73d73cead2e7649b179bd8cc7e3edab69351926c0257a97da072f956028e  $apk" |sha256sum -c -
signer="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)/apksigner"
"$signer" verify --print-certs "$apk" |grep -F 'certificate SHA-256 digest: c26d16f38b20ea081bdbece804c0b182dc96bad7ae7c2311e64561ab24a82b6f'
python ci/check.py
if gh release view v0.4.0 >/dev/null 2>&1; then exit 0; fi
gh release create v0.4.0 "$apk" --target "$GITHUB_SHA" --title "纸页 Paper 0.4.0" --notes-file ci/release.md
gh release view v0.4.0 --json url,assets
