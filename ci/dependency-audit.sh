#!/usr/bin/env bash
set -euo pipefail
apk=aligned.apk
if test "$#" -gt 0; then apk="$1"; fi
test -s "$apk"
mkdir -p build/dependency-audit
python3 ci/test-dependency-audit.py
# Reuse the normal Gradle cache; no runtime SDK download.
bash gradlew --no-daemon -I ci/dependency-audit.gradle paperRuntimeAudit
python3 ci/dependency-audit.py \
  --apk "$apk" \
  --runtime build/paper-dependency-input/runtime.json \
  --gateway-lock gateway/package-lock.json \
  --output build/dependency-audit
