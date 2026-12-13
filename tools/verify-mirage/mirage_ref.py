# Mirage_Colored 算法的 Python 参考实现（忠实复刻 JS 语义）
#
# 用途：生成 mirage_ref.png，作为 Kotlin 版 MirageTank 的逐像素比对基准。
# JS 侧的关键语义（务必保持一致）：
#   - Uint8ClampedArray 写入 = 先 clamp 到 [0,255]，再 round-half-to-even
#   - 彩色分支的 alpha = (255 + li - lc)/255，clamp 到 [0,1]
#   - 黑白分支的 a = 255 + li - lc（不除 255！），直接写入 alpha 通道
#   - a == 0 时除零得到 NaN/±Infinity，按 Uint8ClampedArray 规则落成 0/255
import os
import sys
from PIL import Image

def u8(v):
    """等价于 JS 写入 Uint8ClampedArray：先 clamp，再 round-half-to-even。"""
    if v != v:          # NaN
        return 0
    if v <= 0:
        return 0
    if v >= 255:
        return 255
    return int(round(v))   # Python round = banker's rounding = half-to-even


def generate(inner, cover, params, w, h):
    """inner/cover: RGB tuple 列表；返回 RGBA tuple 列表。"""
    is_colored, scale_i, scale_c, desat_i, desat_c, weight_i = params
    scale_c = 1 - scale_c   # JS: this._scale_c = 1 - scale_c

    def gray(px):
        return u8(0.299 * px[0] + 0.587 * px[1] + 0.114 * px[2])

    inner_gray = [gray(p) for p in inner]
    cover_gray = [gray(p) for p in cover]

    out = []
    for idx in range(w * h):
        ip = inner[idx]
        cp = cover[idx]
        ig = inner_gray[idx]
        cg = cover_gray[idx]

        if is_colored:
            # 里图缓存：先缩放，再向灰度插值
            ir = u8(ip[0] * scale_i + (ig * scale_i - ip[0] * scale_i) * desat_i)
            ig2 = u8(ip[1] * scale_i + (ig * scale_i - ip[1] * scale_i) * desat_i)
            ib = u8(ip[2] * scale_i + (ig * scale_i - ip[2] * scale_i) * desat_i)
            # 表图缓存：反相缩放，再向灰度插值
            cr = u8((255 - (255 - cp[0]) * scale_c) + ((255 - (255 - cg) * scale_c) - (255 - (255 - cp[0]) * scale_c)) * desat_c)
            cg2 = u8((255 - (255 - cp[1]) * scale_c) + ((255 - (255 - cg) * scale_c) - (255 - (255 - cp[1]) * scale_c)) * desat_c)
            cb = u8((255 - (255 - cp[2]) * scale_c) + ((255 - (255 - cg) * scale_c) - (255 - (255 - cp[2]) * scale_c)) * desat_c)

            li = ig * scale_i
            lc = 255 - (255 - cg) * scale_c
            a = min(1.0, max(0.0, (255 + li - lc) / 255))
            ai = 255 * a

            def mix(iv, cv):
                if a == 0:
                    num = (iv - ai + 255 - cv) * weight_i + ai - 255 + cv
                    if num > 0:
                        return 255
                    return 0
                return u8(((iv - ai + 255 - cv) * weight_i + ai - 255 + cv) / a)

            out.append((mix(ir, cr), mix(ig2, cg2), mix(ib, cb), u8(a * 255)))
        else:
            li = ig * scale_i
            lc = 255 - (255 - cg) * scale_c
            a = 255 + li - lc
            l = 0 if a == 0 else li * 255 / a
            lum = u8(l)
            out.append((lum, lum, lum, u8(a)))
    return out


if __name__ == "__main__":
    base = sys.argv[1] if len(sys.argv) > 1 else "."
    # 素材缺失就现场生成（仓库不收二进制素材，保证 clone 下来就能验证）
    for name in ("inner.png", "cover.png"):
        if not os.path.exists(os.path.join(base, name)):
            import make_samples
            make_samples.make_inner(os.path.join(base, "inner.png"))
            make_samples.make_cover(os.path.join(base, "cover.png"))
            break
    inner_im = Image.open(base + "/inner.png").convert("RGB")
    cover_im = Image.open(base + "/cover.png").convert("RGB")
    assert inner_im.size == cover_im.size, "输入图尺寸必须一致"

    params = (True, 0.3, 0.2, 0.0, 0.0, 0.7)   # 默认参数，与 defaultArgumentsConfig.json 一致
    w, h = inner_im.size
    pixels = generate(list(inner_im.getdata()), list(cover_im.getdata()), params, w, h)

    result = Image.new("RGBA", inner_im.size)
    result.putdata(pixels)
    result.save(base + "/mirage_ref.png")
    print("mirage_ref.png written:", result.size, "params:", params)
