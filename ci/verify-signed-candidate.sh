#!/usr/bin/env bash
# This only verifies an existing offline-signed candidate. No publish or key access.
set -euo pipefail
: "${TESTED_SHA:?}" "${TESTED_RUN:?}" "${UNSIGNED_SHA256:?}" "${SIGNED_SHA256:?}"
[[ "$TESTED_SHA" =~ ^[0-9a-f]{40}$ && "$TESTED_RUN" =~ ^[1-9][0-9]+$ && "$UNSIGNED_SHA256" =~ ^[0-9a-f]{64}$ && "$SIGNED_SHA256" =~ ^[0-9a-f]{64}$ ]] || { echo "Invalid pinned input" >&2; exit 1; }
repo=${GITHUB_REPOSITORY:?}
test "$repo" = RT-C-6668882025/Paper-Android
# Refuse runtime/build changes after the exact tested commit. Only public signer policy, verification and handoff docs may change.
git cat-file -e "$TESTED_SHA^{commit}"
git diff --exit-code "$TESTED_SHA" HEAD -- . ':!PROGRESS.md' ':!TRACKING.md' ':!RELEASE-0.5.0.md' ':!ci/production-signer.sha256' ':!ci/verify-signed-candidate.sh' ':!.github/workflows/verify-signed-candidate.yml'
gh api "repos/$repo/actions/runs/$TESTED_RUN" > tested-run.json
gh api "repos/$repo/actions/runs/$TESTED_RUN/jobs?per_page=100" > tested-jobs.json
python3 - <<'PY'
import json, os
run=json.load(open("tested-run.json"))
assert run["id"]==int(os.environ["TESTED_RUN"]),run["id"]
assert run["head_sha"]==os.environ["TESTED_SHA"],run["head_sha"]
assert run["head_branch"]=="paper/integration",run["head_branch"]
assert run["path"].split("@")[0]==".github/workflows/android.yml",run["path"]
assert run["conclusion"]=="success" and run["status"]=="completed",run["conclusion"]
jobs=json.load(open("tested-jobs.json"))["jobs"]
import re
found={j["name"] for j in jobs if j["status"]=="completed" and j["conclusion"]=="success"}
assert {"apk","gateway"} <= found,found
apis={int(m.group(1)) for name in found if (m:=re.fullmatch(r"emulator \((29|33|36), (default|google_apis)\)",name))}
assert apis=={29,33,36},f"Required successful Android API jobs missing: { {29,33,36}-apis }"
print("PAPER_TEST_RUN_VERIFIED",run["html_url"])
PY
mkdir -p release-verification/unsigned release-verification/signed
gh run download "$TESTED_RUN" --repo "$repo" --name unsigned-validation-build --dir release-verification/unsigned
unsigned=release-verification/unsigned/aligned.apk
# The offline signer uploads only the resulting signed APK into a private draft.
# No private signing material, password, or auth token ever enters this job.
# Draft tags may not exist yet. Select the sole actual matching draft from the authenticated release list.
gh api "repos/$repo/releases?per_page=100" > release-verification/releases.json
python3 - <<'PY'
import json, os
from pathlib import Path
items=[x for x in json.load(open("release-verification/releases.json")) if x.get("draft") is True and x.get("tag_name")=="v0.5.0"]
assert len(items)==1,"Expected exactly one private v0.5.0 draft; do not publish"
item=items[0]
assert item["target_commitish"] in (os.environ["TESTED_SHA"],"release-target-v0.5.0-a51a71d"),"Draft target must be the exact tested SHA or pinned release target"
assets=item.get("assets",[])
assert len(assets)==1 and assets[0].get("name")=="Paper-0.5.0.apk" and assets[0].get("state")=="uploaded","Expected exactly one complete signed APK"
asset=assets[0]
assert asset.get("size")==71246619,"Draft asset byte size must match offline-signed APK"
digest=asset.get("digest")
if digest:
    assert digest=="sha256:"+os.environ["SIGNED_SHA256"],"GitHub asset digest mismatch"
Path("release-verification/asset-id.txt").write_text(str(int(asset["id"])))
Path("release-verification/draft.json").write_text(json.dumps({"id":item["id"],"tag_name":item["tag_name"],"draft":True,"target_commitish":item["target_commitish"],"asset_id":asset["id"],"asset_size":asset["size"],"asset_digest":digest}))
PY
# The dedicated release target branch is pinned to the exact tested commit, not just its name.
test "$(gh api "repos/$repo/git/ref/heads/release-target-v0.5.0-a51a71d" --jq '.object.sha')" = "$TESTED_SHA"
# Existing tags must resolve to the tested SHA as well.
if git show-ref --verify --quiet refs/tags/v0.5.0; then
  test "$(git rev-parse 'refs/tags/v0.5.0^{commit}')" = "$TESTED_SHA"
fi
gh api "repos/$repo/releases/assets/$(cat release-verification/asset-id.txt)" -H "Accept: application/octet-stream" > release-verification/signed/Paper-0.5.0.apk
signed=release-verification/signed/Paper-0.5.0.apk
printf '%s  %s\n' "$UNSIGNED_SHA256" "$unsigned" | sha256sum -c -
printf '%s  %s\n' "$SIGNED_SHA256" "$signed" | sha256sum -c -
unzip -tq "$unsigned"
unzip -tq "$signed"
bt="${ANDROID_HOME:?}/build-tools/35.0.0"
"$bt/zipalign" -c 4 "$signed"
"$bt/apksigner" verify --verbose --print-certs "$signed" | tee release-verification/signed-cert.txt
# Independently verify the production signer from the actual baseline signed APK.
git show 0880fd8a43ad857c25aefc446651fbe6d2fe7665:release/Paper-0.4.0.apk > release-verification/legacy-signed.apk
printf '%s  %s\n' b87b73d73cead2e7649b179bd8cc7e3edab69351926c0257a97da072f956028e release-verification/legacy-signed.apk | sha256sum -c -
"$bt/apksigner" verify --verbose --print-certs release-verification/legacy-signed.apk | tee release-verification/legacy-cert.txt
python3 - <<'PY'
import re
from pathlib import Path
legacy="c26d16f38b20ea081bdbece804c0b182dc96bad7ae7c2311e64561ab24a82b6f"
expected=Path("ci/production-signer.sha256").read_text().strip()
assert re.fullmatch(r"[0-9a-f]{64}",expected) and expected != legacy,"0.5.0 uses new production signer approved 2026-12-29"
for filename, pin in (("signed-cert.txt",expected),("legacy-cert.txt",legacy)):
    s=Path("release-verification",filename).read_text()
    certs=re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})\s*$",s,re.M)
    assert certs==[pin],(filename,certs)
print("PAPER_NEW_SIGNER_OK (clean install required; NOT a 0.4.0 overlay upgrade)")
PY
"$bt/aapt" dump badging "$signed" > release-verification/signed-badging.txt
grep -F "package: name='studio.paper.workspace' versionCode='5' versionName='0.5.0'" release-verification/signed-badging.txt
grep -Fx "sdkVersion:'29'" release-verification/signed-badging.txt
grep -F "launchable-activity: name='studio.paper.workspace.Home'" release-verification/signed-badging.txt
python3 ci/compare-apk-payload.py "$unsigned" "$signed" | tee release-verification/payload.txt
printf 'Verified signed candidate against tested commit %s, run %s; draft unchanged. Actual production-signed clean install and physical/Muse acceptance remain release gates; old-version overlay is not supported.\n' "$TESTED_SHA" "$TESTED_RUN"
