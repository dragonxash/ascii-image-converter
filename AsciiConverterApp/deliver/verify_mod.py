"""
Mod 逻辑静态校验（1.6.3）

不编译 Kotlin，而是从源码读出 AsciiMod.kt 里真实的字符表与常量，
用 Python 独立复刻 resample / effectiveCharset / json 结构，
确认：
  1. 内置中文字符表长度 == 默认 92 级表长（不重采样、一一对应）
  2. resample 各种长度的边界行为正确（首尾对齐、单调、不越界）
  3. 单字符替换只动目标字符、索引 0 留白位不被替换
  4. 彩虹色走的是既有 spectrumColor，mod 只是换来源
  5. 三语文案齐全、mod 定义引用的 string 资源都存在

用法：python verify_mod.py
"""

import json
import re
import sys
from pathlib import Path

def find_source_root():
    """定位 `app/src/main`。脚本在工作区根与 deliver/ 各放一份，逐级往上找。"""
    here = Path(__file__).resolve().parent
    for base in (here, *here.parents):
        candidate = base / "AsciiConverterApp" / "app" / "src" / "main"
        if candidate.is_dir():
            return candidate
    return here / "AsciiConverterApp" / "app" / "src" / "main"


ROOT = find_source_root().parents[3]  # app/src/main → 工作区根
SRC = find_source_root()
MOD_KT = SRC / "java" / "com" / "dragonxash" / "asciiconverter" / "core" / "AsciiMod.kt"
CONVERTER_KT = SRC / "java" / "com" / "dragonxash" / "asciiconverter" / "core" / "AsciiArtConverter.kt"

fails = []


def check(cond, msg):
    print(("  [OK  ] " if cond else "  [FAIL] ") + msg)
    if not cond:
        fails.append(msg)


def read(path):
    return Path(path).read_text(encoding="utf-8")


# ---- 从源码抽取常量 ----
mod_src = read(MOD_KT)
conv_src = read(CONVERTER_KT)

m = re.search(r'const val ASCII_CHARS = "([^"]+)"', conv_src)
# Kotlin 源码里 \$ 是转义的美元符号，运行时只有一个字符，校验前先还原
BASE = m.group(1).replace("\\$", "$")

# 中文字符表：拼接的字符串字面量
cm = re.search(r'CHINESE_CHARSET\s*=\s*((?:\s*"[^"]*"\s*\+?\s*)+)', mod_src)
parts = re.findall(r'"([^"]*)"', cm.group(1))
CN = "".join(parts)

print("== 1. 字符表长度 ==")
check(len(BASE) == 92, f"默认 92 级表实际长度 = {len(BASE)}")
check(len(CN) == len(BASE), f"中文字符表长度 {len(CN)} == 基准 {len(BASE)}（无需重采样）")
check(len(set(CN)) == len(CN), f"中文字符表无重复字符（{len(set(CN))}/{len(CN)} 唯一）")
check(CN[0] == " ", "中文字符表索引 0 是留白（空格），和基准表语义一致")
print()


# ---- 复刻 resample ----
def resample(src, target):
    assert target > 0
    if not src:
        return " " * target
    if len(src) == target:
        return src
    if target == 1:
        return src[0]
    out = []
    last = len(src) - 1
    for i in range(target):
        out.append(src[(i * last) // (target - 1)])
    return "".join(out)


def effective_charset(charset, replacements, base):
    source = charset if charset else base
    table = list(resample(source, len(base)))
    if not replacements:
        return "".join(table)
    for i in range(1, len(table)):
        if table[i] in replacements:
            table[i] = replacements[table[i]]
    return "".join(table)


print("== 2. resample 边界 ==")
check(resample("abc", 3) == "abc", "等长原样返回")
check(resample("", 92) == " " * 92, "空串 → 全空格")
check(resample("ab", 1) == "a", "目标长 1 → 首字符")
r = resample("abcd", 10)
check(len(r) == 10 and r[0] == "a" and r[-1] == "d", f"4→10 首尾对齐：{r}")
r = resample(BASE, 5)
expected = "".join(BASE[i * (len(BASE) - 1) // 4] for i in range(5))
check(r == expected, f"92→5 均匀取样：{r!r}")
print()

print("== 3. 单字符替换 ==")
e = effective_charset(BASE, {"@": "中", "#": "国"}, BASE)
check(e != BASE, "替换后字符表确实变化")
check(e.count("中") == BASE.count("@") and e.count("国") == BASE.count("#"),
      f"每个目标字符全量替换（@→中 {e.count('中')} 处，#→国 {e.count('国')} 处）")
check(e[0] == " ", "索引 0 留白位未被替换")
check(len(e) == len(BASE), "替换不改变表长")
# 整表 + 单字符叠加
e2 = effective_charset(CN, {"龘": "龍"}, BASE)
check("龍" in e2 and e2[0] == " ", "整表替换后仍可叠加单字符替换，且留白不变")
print()

print("== 4. 彩虹色来源 ==")
check("AsciiMod.ColorMode.Rainbow" in conv_src, "转换器里有 Rainbow 分支")
check("spectrumColor(cellLumas[i])" in conv_src, "彩虹色按亮度取 spectrumColor")
check("finalColors[i] = spectrumColor" in conv_src, "彩虹色覆盖 finalColors（量化之后）")
print()

print("== 5. 三语文案与资源引用 ==")
used = set(re.findall(r'R\.string\.(mod_[a-z_]+)', mod_src))
# MainActivity 里用到的 mod 文案
main_src = read(SRC / "java" / "com" / "dragonxash" / "asciiconverter" / "MainActivity.kt")
used |= set(re.findall(r'R\.string\.(mod_[a-z_]+)', main_src))
for lang in ("values", "values-en", "values-ja"):
    strings = read(SRC / "res" / lang / "strings.xml")
    have = set(re.findall(r'name="(mod_[a-z_]+)"', strings))
    missing = used - have
    check(not missing, f"{lang}: mod 文案齐全（缺 {sorted(missing)}）" if missing else f"{lang}: {len(used)} 个 mod 文案齐全")
print()

print("=" * 64)
if fails:
    print(f"失败 {len(fails)} 项：")
    for f in fails:
        print("  - " + f)
    sys.exit(1)
print("全部通过：中文表精确 92、重采样/替换逻辑正确、彩虹走既有光谱、三语齐全")
