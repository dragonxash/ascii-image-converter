#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
静态校验「输出图片格式」这套东西有没有被改坏。

背景：1.6.0 加了输出格式选项（PNG / JPG / BMP），默认 PNG。
这件事牵动的地方比看上去多，而且**每一处漏掉都是静默失效**：

1. **BMP 没有 `Bitmap.CompressFormat`** —— Android 压根没有这个枚举值
   （只有 PNG / JPEG / WEBP），所以 BMP 必须自己写编码器。
   而手写位图编码器的错（**BGR 写成 RGB**、行没按 4 字节对齐、
   **自底向上写成自顶向下**）**编译期查不出来**，装到手机上才炸。
   这个脚本能钉住结构；字节正确性靠 `bmpcheck/` 那套离线对拍另证。
2. **格式必须走同一份设置** —— 主界面存图、分享、批量页「全部保存」
   读的是同一个 `AppPrefs.outputFormat`。要是批量页自己另存一份，
   就会出现"设置里选了 JPG、批量存出来还是 PNG"。
3. **格式不能进渲染参数** —— `AsciiArtOptions` 是渲染参数，
   把格式混进去会让"改格式"变成"重新转换"，而且批量页拿不到（它只带渲染参数过来）。

不依赖第三方库，直接 `python verify_export_formats.py` 跑。
"""

import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
AAPT = "{http://schemas.android.com/apk/res-auto}"


def find_source_root():
    """定位 `app/src/main`。

    这个脚本在**工作区根目录**和 **`deliver/` 交付目录**各放一份，
    所以不能写死 `脚本所在目录 / AsciiConverterApp`——`deliver/` 底下没有这个子目录，
    那一份会直接崩在"读不到文件"。从脚本所在目录逐级往上找最稳。
    """
    here = pathlib.Path(__file__).resolve().parent
    for base in (here, *here.parents):
        candidate = base / "AsciiConverterApp" / "app" / "src" / "main"
        if candidate.is_dir():
            return candidate
    return pathlib.Path(
        r"D:/WorkBuddyWorkSpace/2026-09-15-22-55-59/AsciiConverterApp/app/src/main"
    )


def find_workspace_root():
    """定位工作区根目录（要读根目录下的 build-app.sh 之外的东西时用）。"""
    here = pathlib.Path(__file__).resolve().parent
    for base in (here, *here.parents):
        if (base / "AsciiConverterApp" / "app" / "src" / "main").is_dir():
            return base
    return here


SRC = find_source_root()
JAVA = SRC / "java/com/dragonxash/asciiconverter"
RES = SRC / "res"
CORE = JAVA / "core"

results = []


def check(name, ok, detail=""):
    results.append((name, bool(ok), detail))


def strip_comments(text):
    """剔掉整行注释再比对（注释里写一句「不要用 X」就会把 X 的检查判成失败）。"""
    kept = []
    in_block = False
    for line in text.splitlines():
        stripped = line.strip()
        if in_block:
            if "*/" in stripped:
                in_block = False
            continue
        if stripped.startswith("/*"):
            if "*/" not in stripped:
                in_block = True
            continue
        if stripped.startswith("//") or stripped.startswith("*"):
            continue
        kept.append(line)
    return "\n".join(kept)


def read(path):
    return path.read_text(encoding="utf-8")


def call_args(source, func):
    """取某个调用的实参文本（括号配平，能正确跨过 baseName() 这种嵌套括号）。

    只看"源码里出现过某个方法名"是不够的——
    曾经有过一条检查写成 `"AppPrefs.outputFormat(this)" in BATCH`，
    结果把批量页改成写死 `OutputFormat.Png` 它照样通过（那行读取还在，只是没用上）。
    **必须看实参里传的是不是那个变量。**
    """
    idx = source.find(func + "(")
    if idx < 0:
        return ""
    start = idx + len(func) + 1
    depth = 1
    i = start
    while i < len(source) and depth > 0:
        if source[i] == "(":
            depth += 1
        elif source[i] == ")":
            depth -= 1
        i += 1
    return source[start:i - 1]


def uses_format_var(args):
    """实参里是不是用的那个 `format` 变量（而不是写死某个格式）。"""
    return re.search(r"\bformat\b", args) is not None


# ── 1. OutputFormat 枚举 ───────────────────────────────────────────────
format_kt_path = CORE / "OutputFormat.kt"
check("core/OutputFormat.kt 存在", format_kt_path.is_file())
FORMAT = strip_comments(read(format_kt_path)) if format_kt_path.is_file() else ""

entries = {}
for m in re.finditer(
    r"\b(Png|Jpg|Bmp)\s*\(\s*R\.string\.(\w+)\s*,\s*\"([^\"]+)\"\s*,\s*\"([^\"]+)\"\s*\)",
    FORMAT,
):
    entries[m.group(1)] = (m.group(2), m.group(3), m.group(4))

check("OutputFormat 有 Png / Jpg / Bmp 三项", set(entries) == {"Png", "Jpg", "Bmp"}, str(sorted(entries)))
if "Png" in entries:
    check("PNG 的 MIME 是 image/png", entries["Png"][1] == "image/png", entries["Png"][1])
    check("PNG 的后缀是 _ascii.png", entries["Png"][2] == "_ascii.png", entries["Png"][2])
if "Jpg" in entries:
    check("JPG 的 MIME 是 image/jpeg", entries["Jpg"][1] == "image/jpeg", entries["Jpg"][1])
    check("JPG 的后缀是 _ascii.jpg（不是 .jpeg）", entries["Jpg"][2] == "_ascii.jpg", entries["Jpg"][2])
if "Bmp" in entries:
    check("BMP 的 MIME 是 image/bmp", entries["Bmp"][1] == "image/bmp", entries["Bmp"][1])
    check("BMP 的后缀是 _ascii.bmp", entries["Bmp"][2] == "_ascii.bmp", entries["Bmp"][2])
check(
    "三种格式的 titleRes 各不相同（否则菜单里三个标签长得一样）",
    len({v[0] for v in entries.values()}) == len(entries),
    str([v[0] for v in entries.values()]),
)
check("默认格式是 PNG", "val default: OutputFormat = Png" in FORMAT)
check(
    "格式没混进渲染参数 AsciiArtOptions",
    "AsciiArtOptions" not in FORMAT.split("enum class OutputFormat")[-1].split("companion object")[0],
    "OutputFormat 不该出现在 AsciiArtOptions 里",
)

# ── 2. 三种格式的文案都在 ───────────────────────────────────────────────
for lang, rel in (
    ("zh", "values/strings.xml"),
    ("en", "values-en/strings.xml"),
    ("ja", "values-ja/strings.xml"),
):
    path = RES / rel
    if not path.is_file():
        check(f"{lang} 资源存在", False, str(path))
        continue
    names = {n.get("name") for n in ET.parse(path).getroot().findall("string")}
    need = {v[0] for v in entries.values()} | {
        "settings_output_format",
        "settings_output_format_desc",
    }
    missing = sorted(need - names)
    check(f"{lang}：格式相关文案齐全", not missing, "缺：" + "、".join(missing) if missing else "")

# ── 3. 导出层按格式分派 ────────────────────────────────────────────────
exporter_path = CORE / "AsciiArtExporter.kt"
check("core/AsciiArtExporter.kt 存在", exporter_path.is_file())
EXPORTER = strip_comments(read(exporter_path)) if exporter_path.is_file() else ""

check("导出层有按格式分派的 writeBitmap", "fun writeBitmap(" in EXPORTER)
check("PNG 走 CompressFormat.PNG", "Bitmap.CompressFormat.PNG" in EXPORTER)
check("JPG 走 CompressFormat.JPEG", "Bitmap.CompressFormat.JPEG" in EXPORTER)
check("BMP 走 BmpEncoder（Android 没有 BMP 的 CompressFormat）", "BmpEncoder.write(" in EXPORTER)
check(
    "三个格式分支都写到了",
    all(f"OutputFormat.{f}" in EXPORTER for f in ("Png", "Jpg", "Bmp")),
)
check(
    "JPG 有独立的质量参数（不是复用 PNG 的 100）",
    "JPG_QUALITY" in EXPORTER and "Bitmap.CompressFormat.JPEG, JPG_QUALITY" in EXPORTER,
)
check(
    "导出层不再硬编码 PNG 的 MIME 与后缀",
    "PNG_MIME_TYPE" not in EXPORTER and "PNG_FILE_SUFFIX" not in EXPORTER,
)
check(
    "保存与分享走同一个 saveImage / writeImageToCache 入口",
    "fun saveImage(" in EXPORTER and "fun writeImageToCache(" in EXPORTER,
)

# ── 4. BmpEncoder 的位图结构 ───────────────────────────────────────────
bmp_path = CORE / "BmpEncoder.kt"
check("core/BmpEncoder.kt 存在", bmp_path.is_file())
BMP = strip_comments(read(bmp_path)) if bmp_path.is_file() else ""

check("BMP 编码器不依赖 Android API（能离线编译验证）",
      "import android" not in BMP and "Bitmap" not in BMP)
check("文件头 14 + 信息头 40 = 54 字节", "HEADER_SIZE = 54" in BMP)
check("24 位色深", "writeShortLE(header, 28, 24)" in BMP)
check("压缩方式 BI_RGB（无压缩）", "writeIntLE(header, 30, 0)" in BMP)
check("高度写正数 = 自底向上", "writeIntLE(header, 22, height)" in BMP)
check("像素数据偏移 = 54", "writeIntLE(header, 10, HEADER_SIZE)" in BMP)
check(
    "像素按 BGR 顺序写（BGR 写成 RGB 会红蓝互换）",
    "(argb and 0xFF)" in BMP
    and "((argb shr 8) and 0xFF)" in BMP
    and "((argb shr 16) and 0xFF)" in BMP,
)
check(
    "行跨度按 4 字节对齐（漏了整张图会斜着走）",
    "fun rowStride(width: Int): Int = ((width * 3 + 3) / 4) * 4" in BMP,
)
check(
    "自底向上写像素（从最后一行开始）",
    "for (y in height - 1 downTo 0)" in BMP,
)

# ── 5. 设置只存一份，主界面与批量页读同一份 ────────────────────────────
prefs_path = CORE / "AppPrefs.kt"
check("core/AppPrefs.kt 存在", prefs_path.is_file())
PREFS = strip_comments(read(prefs_path)) if prefs_path.is_file() else ""
check("AppPrefs 里有 outputFormat 读取", "fun outputFormat(" in PREFS)
check("AppPrefs 里有 outputFormat 写入", "fun setOutputFormat(" in PREFS)
check(
    "读不到设置时回落到默认 PNG",
    "OutputFormat.default" in PREFS,
)

main_path = JAVA / "MainActivity.kt"
batch_path = JAVA / "BatchActivity.kt"
MAIN = strip_comments(read(main_path)) if main_path.is_file() else ""
BATCH = strip_comments(read(batch_path)) if batch_path.is_file() else ""

check("主界面存图读 AppPrefs.outputFormat", "AppPrefs.outputFormat(this)" in MAIN)
check("主界面分享读 AppPrefs.outputFormat", "AppPrefs.outputFormat(this)" in MAIN)
check(
    "主界面存图走 saveImage（不是写死 PNG）",
    "AsciiArtExporter.saveImage(" in MAIN and "AsciiArtExporter.savePng(" not in MAIN,
)
check(
    "主界面分享走 writeImageToCache（不是写死 PNG）",
    "AsciiArtExporter.writeImageToCache(" in MAIN
    and "AsciiArtExporter.writePngToCache(" not in MAIN,
)
main_save_args = call_args(MAIN, "AsciiArtExporter.saveImage")
main_share_args = call_args(MAIN, "AsciiArtExporter.writeImageToCache")
check(
    "主界面存图传进去的确实是设置里那份格式",
    uses_format_var(main_save_args) and "OutputFormat.Png" not in main_save_args,
    main_save_args.replace("\n", " ").strip(),
)
check(
    "主界面分享传进去的确实是设置里那份格式",
    uses_format_var(main_share_args) and "OutputFormat.Png" not in main_share_args,
    main_share_args.replace("\n", " ").strip(),
)
check("批量页读 AppPrefs.outputFormat", "AppPrefs.outputFormat(this)" in BATCH)
check(
    "批量页走 saveImage（不是写死 PNG）",
    "AsciiArtExporter.saveImage(" in BATCH and "AsciiArtExporter.savePng(" not in BATCH,
)
batch_save_args = call_args(BATCH, "AsciiArtExporter.saveImage")
check(
    "批量页存图传进去的确实是设置里那份格式",
    uses_format_var(batch_save_args) and "OutputFormat.Png" not in batch_save_args,
    batch_save_args.replace("\n", " ").strip(),
)
check(
    "批量页没有硬编码任何格式",
    "OutputFormat." not in BATCH.replace("import com.dragonxash.asciiconverter.core.OutputFormat", ""),
)

# 批量页**不许**有自己的格式选项
batch_layout = SRC / "res/layout/activity_batch.xml"
batch_item = SRC / "res/layout/item_batch.xml"
for lp in (batch_layout, batch_item):
    if not lp.is_file():
        continue
    xml = strip_comments(read(lp))
    check(
        f"{lp.name} 里没有输出格式选项（批量页跟设置走同一份）",
        "output_format" not in xml and "outputFormat" not in xml,
    )

# ── 6. 设置面板里的那一项 ───────────────────────────────────────────────
style_layout = SRC / "res/layout/dialog_style.xml"
check("res/layout/dialog_style.xml 存在", style_layout.is_file())
if style_layout.is_file():
    style_xml = strip_comments(read(style_layout))
    check("设置面板有 output_format_group", "output_format_group" in style_xml)
    check(
        "设置面板引用了输出格式的文案",
        "@string/settings_output_format" in style_xml
        and "@string/settings_output_format_desc" in style_xml,
    )
    check(
        "格式标签是 ChipGroup 单选（跟「中间色处理」同一套写法）",
        'android:id="@+id/output_format_group"' in style_xml
        and 'app:singleSelection="true"' in style_xml,
    )

check(
    "MainActivity 按枚举建格式标签（加格式不用改这里）",
    "OutputFormat.entries.forEach" in MAIN,
)
check("MainActivity 有选中态同步", "syncOutputFormatChips" in MAIN)
check(
    "切换格式不触发重新转换（格式不影响渲染）",
    "setOutputFormat(this@MainActivity, format)" in MAIN
    and "updateOptions { it.copy(outputFormat" not in MAIN,
)

# ── 汇总 ──────────────────────────────────────────────────────────────
passed = sum(1 for _, ok, _ in results if ok)
print(f"输出格式校验：{passed}/{len(results)} 项通过")
print()
width = max(len(name) for name, _, _ in results)
for name, ok, detail in results:
    mark = "OK  " if ok else "FAIL"
    line = f"  [{mark}] {name.ljust(width)}"
    if detail:
        line += f"  ← {detail}"
    print(line)
print()

failed = [name for name, ok, _ in results if not ok]
if failed:
    print("未通过：")
    for name in failed:
        print("  ·", name)
    sys.exit(1)
print("全部通过：三种格式分派正确，批量页与主界面共用同一份设置，BMP 编码结构无误。")
