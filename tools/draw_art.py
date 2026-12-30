#!/usr/bin/env python3
"""生成小猫贴纸的三种表情和应用图标（安卓矢量图）。改了造型就重新运行一遍。

用法：python3 tools/draw_art.py
"""
from pathlib import Path

RES = Path(__file__).resolve().parent.parent / "app/src/main/res/drawable"

INK, ORANGE, EAR, CREAM, YELLOW = "#221A12", "#FF5A36", "#FFB199", "#FFF1DC", "#FFD43A"
HEAD = ("M38,66C33,30 42,18 56,27L84,47C94,44 106,44 116,47L144,27C158,18 167,30 162,66"
        "C173,80 177,97 175,114C171,152 139,172 100,172C61,172 29,152 25,114C23,97 27,80 38,66Z")
EARS = ("M50,58C47,42 49,37 55,41L70,52C62,55 56,59 50,64ZM150,58C153,42 151,37 145,41L130,52C138,55 144,59 150,64Z")


def oval(cx, cy, rx, ry):
    return f"M{cx - rx},{cy}a{rx},{ry} 0 1,0 {2 * rx},0a{rx},{ry} 0 1,0 {-2 * rx},0Z"


def fill(d, color, alpha=1.0, rule=None):
    a = f' android:fillAlpha="{alpha}"' if alpha < 1 else ""
    t = f' android:fillType="{rule}"' if rule else ""
    return f'<path android:pathData="{d}" android:fillColor="{color}"{a}{t}/>'


def line(d, color, width=9):
    return (f'<path android:pathData="{d}" android:strokeColor="{color}" android:strokeWidth="{width}"'
            ' android:strokeLineCap="round" android:strokeLineJoin="round"/>')


def open_eye(cx, cy):
    return [fill(oval(cx, cy, 9.5, 12.5), INK), fill(oval(cx + 3, cy - 5, 3.6, 3.6), "#FFFFFF")]


SMILE = "M88,126C90,136 100,136 100,126C100,136 110,136 112,126"
FACES = {
    # 左眼是“>”，既是眨眼，也像播放键
    "happy": [line("M56,92L78,105L56,118", INK), line(SMILE, INK), *open_eye(134, 105)],
    "busy": [*open_eye(66, 105), *open_eye(134, 105), fill(oval(100, 131, 6, 7), INK)],
    "sad": [line("M54,108C60,100 72,100 78,108", INK), line("M122,108C128,100 140,100 146,108", INK),
            line("M90,136C94,128 106,128 110,136", INK),
            fill("M150,112C157,122 160,127 160,132a10,10 0 0,1 -20,0C140,127 143,122 150,112Z", "#7CD0FF")],
}


def cat(face):
    """白边是贴纸的裁切边：同一个轮廓先用粗白线描一圈。"""
    outline = (f'<path android:pathData="{HEAD}" android:fillColor="#FFFFFF" android:strokeColor="#FFFFFF"'
               ' android:strokeWidth="26" android:strokeLineJoin="round"/>')
    return [outline, fill(HEAD, ORANGE), fill(EARS, EAR), fill(oval(100, 128, 40, 26), CREAM), *FACES[face]]


def group(parts, scale, x, y):
    return [f'<group android:scaleX="{scale:.3f}" android:scaleY="{scale:.3f}" android:translateX="{x:.2f}" android:translateY="{y:.2f}">',
            *parts, "</group>"]


def save(name, parts, dp, viewport):
    body = "\n    ".join(parts)
    (RES / f"{name}.xml").write_text(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- 由 tools/draw_art.py 生成 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{dp}dp"
    android:height="{dp}dp"
    android:viewportWidth="{viewport}"
    android:viewportHeight="{viewport}">
    {body}
</vector>
''', encoding="utf-8")


for face in FACES:
    save(f"cat_{face}", group(cat(face), .9, 10, 10), 120, 200)

# 图标：108 见方，只有中间直径 66 的圆一定看得见
S = .305
X, Y = 54 - 100 * S, 54 - 97 * S
shadow = (f'<path android:pathData="{HEAD}" android:fillColor="#D99A00" android:strokeColor="#D99A00"'
          ' android:strokeWidth="26" android:strokeLineJoin="round"/>')
save("ic_foreground", [
    '<group android:rotation="-6" android:pivotX="54" android:pivotY="54">',
    *group([shadow], S, X + 1.2, Y + 3.2), *group(cat("happy"), S, X, Y), "</group>",
], 108, 108)
save("ic_background", [fill("M0,0h108v108h-108Z", YELLOW), fill(oval(54, 112, 66, 58), "#FFC31A")], 108, 108)
# 单色图标：五官镂空，跟随系统主题色
hole = ("M49,86L55,82L84,105L55,128L49,124L70,105Z" + oval(134, 105, 10, 13)
        + "M82,124h7c0,9 8,9 8,0h6c0,9 8,9 8,0h7c0,17 -14,18 -18,10c-4,8 -18,7 -18,-10Z")
save("ic_mono", group([fill(HEAD + hole, "#FFFFFF", rule="evenOdd")], S * 1.15, 54 - 115 * S, 54 - 111.5 * S), 108, 108)
