#!/usr/bin/env python3
"""Generate static TrueType CJK font for PDFBox from the pinned variable font."""
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
import sys
src, dst = sys.argv[1:]
font = TTFont(src, recalcTimestamp=False)
assert "glyf" in font and "fvar" in font
font = instantiateVariableFont(font, {"wght": 400}, inplace=True)
assert "glyf" in font and "fvar" not in font and "CFF2" not in font
font.recalcTimestamp = False
names = {
    1: "Paper Sans SC", 2: "Regular", 3: "Paper Sans SC-Regular;400",
    4: "Paper Sans SC Regular", 6: "PaperSansSC-Regular",
    16: "Paper Sans SC", 17: "Regular", 20: "PaperSansSC-Regular",
    21: "Paper Sans SC", 22: "Regular"
}
for entry in font["name"].names:
    if entry.nameID in names:
        entry.string = names[entry.nameID].encode(entry.getEncoding())
# PDFBox 2.x reverse lookup chooses the first Unicode alias for a glyph.
# Keep every standard/radical/compatibility codepoint, but give aliases their
# own GID with byte-equivalent outlines and identical horizontal/vertical metrics.
from copy import deepcopy
from collections import defaultdict
original_cmap = dict(font.getBestCmap())
by_glyph = defaultdict(list)
for codepoint, glyph in sorted(font.getBestCmap().items()):
    by_glyph[glyph].append(codepoint)
order = list(font.getGlyphOrder())
original_count = len(order)
for glyph, codepoints in by_glyph.items():
    for cp in codepoints[1:]:
        alias = "paperAlias%06X" % cp
        assert alias not in font["glyf"]
        font["glyf"][alias] = deepcopy(font["glyf"][glyph])
        for metric_table in ("hmtx", "vmtx"):
            if metric_table in font:
                font[metric_table].metrics[alias] = font[metric_table].metrics[glyph]
        order.append(alias)
        for table in font["cmap"].tables:
            if table.isUnicode():
                if table.cmap.get(cp) == glyph:
                    table.cmap[cp] = alias
# Subsetting/rendering in PDFBox uses cmap and glyf only; shaping remains in the
# source font and is not required by the direct per-codepoint PDF text exporter.
assert len(order) < 65535
font.setGlyphOrder(order)
assert len(set(font.getBestCmap().values())) == len(font.getBestCmap())
print("PAPER_FONT_UNIQUE_UNICODE_GLYPHS", len(order)-original_count, len(font.getBestCmap()))
# Keep copyright, license and URL metadata unchanged.
cmap = font.getBestCmap()
for text in ("非谓语动词", "中文手写校对", "I want to learn English", "表格，来源。"):
    assert all(ord(c) in cmap for c in text), ("missing glyphs", text)
font.save(dst, reorderTables=True)
# Fail the build if the compiled output lost codepoints or has shared GIDs.
with TTFont(dst) as check:
    cmap = check.getBestCmap()
    assert cmap.keys() == original_cmap.keys()
    assert len({check.getGlyphID(g) for g in cmap.values()}) == len(cmap)
