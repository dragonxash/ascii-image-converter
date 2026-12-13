# 生成验证用的合成测试图（无需外部素材，仓库自包含）
#
#   python make_samples.py [目录]
#
# 生成 inner.png（里图：彩色渐变+色块+圆）与 cover.png（表图：另一种结构），
# 尺寸相同，足够暴露数值差异。
from PIL import Image, ImageDraw
import os
import sys

W, H = 480, 640


def make_inner(path):
    img = Image.new("RGB", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            px[x, y] = (x * 255 // W, y * 255 // H, (x * y) % 256)
    d = ImageDraw.Draw(img)
    for i in range(6):
        for j in range(4):
            v = (i * 4 + j) * 10 % 256
            d.rectangle([i * W // 6 + 4, j * H // 4 + 4,
                         (i + 1) * W // 6 - 4, (j + 1) * H // 4 - 4],
                        fill=(v, 255 - v, (v * 3) % 256))
    d.ellipse([W // 6, H // 6, W * 5 // 6, H * 5 // 6], outline=(255, 255, 255), width=6)
    img.save(path)


def make_cover(path):
    img = Image.new("RGB", (W, H), (250, 250, 250))
    d = ImageDraw.Draw(img)
    # 横条 + 竖条，像素块化的"文字"结构
    for i in range(9):
        y = 80 + i * 56
        d.rectangle([60, y, 60 + (W - 120) * (0.5 + 0.5 * ((i * 7) % 5) / 4.0), y + 34],
                    fill=(60, 60, 60))
    d.rectangle([W // 2 - 12, 40, W // 2 + 12, H - 40], fill=(200, 40, 40))
    img.save(path)


if __name__ == "__main__":
    base = sys.argv[1] if len(sys.argv) > 1 else "."
    os.makedirs(base, exist_ok=True)
    make_inner(os.path.join(base, "inner.png"))
    make_cover(os.path.join(base, "cover.png"))
    print(f"测试素材已生成：{base}/inner.png, {base}/cover.png ({W}x{H})")
