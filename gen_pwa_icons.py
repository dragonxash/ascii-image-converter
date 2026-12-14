# -*- coding: utf-8 -*-
"""生成网页版 PWA 图标（192 / 512 / apple-touch 180）。

视觉与 Android 启动图标一致：深蓝黑底 #0E1420 + 终端绿点阵 A #4CE38B，
点阵坐标直接取自 drawable/ic_launcher_foreground.xml（viewport 108x108）。
脚本从自身所在目录向上找 AsciiConverterWeb，换电脑/盘符仍可直接运行。
"""
import os

from PIL import Image, ImageDraw

BG = "#0E1420"
FG = "#4CE38B"
VIEWPORT = 108.0
R = 2.75
# (cx, cy) —— 与 ic_launcher_foreground.xml 逐点对齐
DOTS = [
    (43, 29.25), (54, 29.25), (65, 29.25),
    (32, 40.25), (76, 40.25),
    (32, 51.25), (43, 51.25), (54, 51.25), (65, 51.25), (76, 51.25),
    (32, 62.25), (76, 62.25),
    (32, 73.25), (76, 73.25),
]


def web_dir():
    d = os.path.dirname(os.path.abspath(__file__))
    while True:
        candidate = os.path.join(d, "AsciiConverterWeb")
        if os.path.isdir(candidate):
            return candidate
        parent = os.path.dirname(d)
        if parent == d:
            raise SystemExit("没找到 AsciiConverterWeb 目录")
        d = parent


def make(size):
    s = size / VIEWPORT
    im = Image.new("RGB", (size, size), BG)
    dr = ImageDraw.Draw(im)
    for cx, cy in DOTS:
        x, y, r = cx * s, cy * s, R * s
        dr.ellipse([x - r, y - r, x + r, y + r], fill=FG)
    return im


if __name__ == "__main__":
    out = web_dir()
    for name, size in [("icon-192.png", 192), ("icon-512.png", 512),
                       ("apple-touch-icon.png", 180)]:
        im = make(size)
        path = os.path.join(out, name)
        im.save(path, "PNG", optimize=True)
        print("wrote", path, im.size)
