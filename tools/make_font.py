#!/usr/bin/env python3
"""裁出界面标题和按钮用的字体，只留用得到的字。

汉字取自站酷快乐体，数字和字母取自 Fredoka，都是 OFL 许可。改了 strings.xml 里的标题或按钮文字后要重跑，
否则新字会退回系统字体。需要 pip install fonttools。

用法：python3 tools/make_font.py ZCOOLKuaiLe-Regular.ttf 'Fredoka[wdth,wght].ttf'
"""
import re
import sys
from pathlib import Path

from fontTools.merge import Merger
from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont
from fontTools.ttLib.scaleUpem import scale_upem
from fontTools.varLib.instancer import instantiateVariableFont

RES = Path(__file__).resolve().parent.parent / "app/src/main/res"
text = "".join(re.findall(r"<string [^>]*>(.*?)</string>", (RES / "values/strings.xml").read_text("utf-8"), re.S))
latin = {chr(c) for c in range(0x20, 0x7F)}
hanzi = {c for c in text if ord(c) > 0x7F}


def cut(font, chars, path):
    options = Options(layout_features=["kern"], hinting=False, name_IDs=[0, 1, 2, 4, 6, 13, 14])
    options.drop_tables += ["GSUB", "GDEF", "GPOS", "vhea", "vmtx", "STAT", "MVAR", "HVAR", "avar", "gvar", "fvar"]
    subsetter = Subsetter(options)
    subsetter.populate(text="".join(chars))
    subsetter.subset(font)
    font.save(path)
    return path


cjk = TTFont(sys.argv[1])
lat = instantiateVariableFont(TTFont(sys.argv[2]), {"wght": 600, "wdth": 100})
scale_upem(lat, cjk["head"].unitsPerEm)
merged = Merger().merge([cut(cjk, hanzi, "/tmp/_cjk.ttf"), cut(lat, latin, "/tmp/_lat.ttf")])
for record in merged["name"].names:
    if record.nameID in (1, 4, 6):
        record.string = "XGifSticker"
out = RES / "font/sticker.ttf"
out.parent.mkdir(exist_ok=True)
merged.save(out)
print(out.name, out.stat().st_size, "字节，", len(hanzi), "个汉字和标点")
