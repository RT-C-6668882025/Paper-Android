#!/usr/bin/env bash
# Use a reproducible, redistributable static TrueType instance; no runtime download.
set -euo pipefail
out=${1:?Gradle build directory required}
work="$out/font-toolchain"
fonts="$out/generated/paper-fonts/fonts"
mkdir -p "$work" "$fonts"
pin_download() {
    local path=$1 sha=$2 url=$3
    if ! test -f "$path" || ! printf '%s  %s\n' "$sha" "$path" | sha256sum -c --status; then
        curl -fsSL --retry 3 "$url" -o "$path.tmp"
        printf '%s  %s\n' "$sha" "$path.tmp" | sha256sum -c -
        mv "$path.tmp" "$path"
    fi
}
base=https://raw.githubusercontent.com/google/fonts/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/notosanssc
pin_download "$work/source.ttf" a3041811a78c361b1de50f953c805e0244951c21c5bd412f7232ef0d899af0da "$base/NotoSansSC%5Bwght%5D.ttf"
pin_download "$work/OFL.txt" 1c05c68c34f9708415aada51f17e1b0092d2cea709bf4a94cd38114f9e73d7d9 "$base/OFL.txt"
wheel="$work/fonttools-4.55.3-py3-none-any.whl"
pin_download "$wheel" f412604ccbeee81b091b420272841e5ec5ef68967a9790e80bffd0e30b8e2977 'https://files.pythonhosted.org/packages/99/3b/406d17b1f63e04a82aa621936e6e1c53a8c05458abd66300ac85ea7f9ae9/fonttools-4.55.3-py3-none-any.whl'
PYTHONPATH="$wheel" python3 ci/static-font.py "$work/source.ttf" "$fonts/PaperSansSC-Regular.ttf.tmp"
mv "$fonts/PaperSansSC-Regular.ttf.tmp" "$fonts/PaperSansSC-Regular.ttf"
cp "$work/OFL.txt" "$fonts/OFL-NotoSansSC.txt"
printf '%s\n' 'Paper Sans SC is a modified Regular (weight 400) static TrueType instance of Noto Sans SC. Renamed to avoid any reserved font name. Shared Unicode aliases have dedicated glyph IDs with identical outlines and metrics for exact PDF text extraction. Upstream source: google/fonts commit d50d12f162efc7bde4ce60f64b03949c56c9f317. License: SIL Open Font License 1.1 (see OFL-NotoSansSC.txt).' > "$fonts/FONT-SOURCE.txt"
printf '%s  %s\n' c970c1f869945f7e5a2621d8dd8521d6c6493e28356a63d771282d9c4e40b2cf "$fonts/PaperSansSC-Regular.ttf" | sha256sum -c -
sha256sum "$fonts/PaperSansSC-Regular.ttf"
