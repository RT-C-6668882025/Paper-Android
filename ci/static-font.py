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
# Keep copyright, license and URL metadata unchanged.
cmap = font.getBestCmap()
for text in ("非谓语动词", "中文手写校对", "I want to learn English", "表格，来源。"):
    assert all(ord(c) in cmap for c in text), ("missing glyphs", text)
font.save(dst, reorderTables=True)
