# center-crop 几何验证：
#   我的实现 = 先裁切源区域、再缩放到画布（Android drawBitmap(src,dst) 就是这个语义）
#   PIL fit  = 先缩放整图、再裁切（网页版 drawImage 语义）
# 两者几何等价，只是插值时机不同；用低频色块图比对，差异应只出现在块边界。
import sys
from PIL import Image, ImageOps

def crop_then_scale(src, w, h):
    srcW, srcH = src.size
    scale = max(w / srcW, h / srcH)
    scaledW, scaledH = srcW * scale, srcH * scale
    cropW = int(srcW * (w / scaledW))
    cropH = int(srcH * (h / scaledH))
    left = (srcW - cropW) // 2
    top = (srcH - cropH) // 2
    region = src.crop((left, top, left + cropW, top + cropH))
    return region.resize((w, h), Image.Resampling.BILINEAR), (cropW, cropH, left, top)

def compare(src, dst_w, dst_h, label):
    mine, geo = crop_then_scale(src, dst_w, dst_h)
    ref = ImageOps.fit(src, (dst_w, dst_h), method=Image.Resampling.BILINEAR, centering=(0.5, 0.5))
    pm, pr = mine.load(), ref.load()
    diff = 0
    total = dst_w * dst_h * 3
    maxd = 0
    for y in range(dst_h):
        for x in range(dst_w):
            a, b = pm[x, y], pr[x, y]
            for c in range(3):
                d = abs(a[c] - b[c])
                if d > 8:
                    diff += 1
                    maxd = max(maxd, d)
    ratio = diff * 100.0 / total
    print(f"{label}: src={src.size} dst={dst_w}x{dst_h} crop={geo[0]}x{geo[1]} at({geo[2]},{geo[3]})")
    print(f"   mismatch(>8)={diff}/{total} ratio={ratio:.2f}% maxDiff={maxd}")
    return ratio

if __name__ == "__main__":
    # 低频色块图
    W, H, GX, GY = 800, 600, 8, 6
    src = Image.new("RGB", (W, H))
    px = src.load()
    for y in range(H):
        for x in range(W):
            px[x, y] = ((x * GX // W) * 31 % 256, (y * GY // H) * 47 % 256,
                        ((x * GX // W + y * GY // H) * 23) % 256)

    ratios = [
        compare(src, 724, 1024, "源更宽→目标更高"),
        compare(src, 1024, 724, "源更宽→目标更宽"),
        compare(src, 600, 600, "同比例"),
    ]
    worst = max(ratios)
    print("PASSED" if worst < 12.0 else "FAILED", f"(worst ratio={worst:.2f}%)")
    sys.exit(0 if worst < 12.0 else 1)
