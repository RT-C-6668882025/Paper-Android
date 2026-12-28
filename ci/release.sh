set -euo pipefail
apk=release/Paper-0.3.0.apk
echo "88cbb35164ca45be4052f5c1a6d73f1d6e646c8055955e7c921e6c240d0eec86  $apk" |sha256sum -c -
signer="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)/apksigner"
"$signer" verify --print-certs "$apk" |grep -F 'certificate SHA-256 digest: c26d16f38b20ea081bdbece804c0b182dc96bad7ae7c2311e64561ab24a82b6f'
python ci/check.py
if gh release view v0.3.0 >/dev/null 2>&1; then exit 0; fi
gh release create v0.3.0 "$apk" --target "$GITHUB_SHA" --title "纸页 Paper 0.3.0" --notes-file ci/release.md
gh release view v0.3.0 --json url,assets
