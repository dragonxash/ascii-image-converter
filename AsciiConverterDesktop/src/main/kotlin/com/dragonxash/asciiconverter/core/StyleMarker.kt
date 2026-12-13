package com.dragonxash.asciiconverter.core

/**
 * 字符画文本里的「视觉风格标记」。
 *
 * 导出的 txt / asp 正文第一行会埋一行注释，写明这段文字是用哪种视觉预设 + 文本格式生成的。
 * 再导入时读这行标记，就能把界面直接切回原来的风格，导出→导入形成闭环。
 *
 * 为什么埋在正文而不是 ASP 头部：ASP 压缩的就是正文文本，标记跟着正文走，
 * txt 和 asp 两条路径就能共用一套读写逻辑，不必各改一遍容器格式。
 *
 * 标记长这样（首行，独立一行）：
 * ```
 * <!--ASCII_STYLE preset=FullColor;format=TrueColor-->
 * ```
 * 用 HTML 注释的写法是为了：粘贴到任何纯文本编辑器都无害、肉眼可删、不会和字符画争抢可见字符。
 */
object StyleMarker {

    /** 标记行的固定前缀。 */
    private const val PREFIX = "<!--ASCII_STYLE "

    /** 标记行的固定后缀。 */
    private const val SUFFIX = "-->"

    /** 解析出来的风格信息。 */
    data class Mark(val preset: Preset, val format: AnsiTextFormat)

    /**
     * 在正文前面嵌入（或更新）标记。
     *
     * 先剥掉可能存在的旧标记再写新的，保证重复导出不会产生两层标记。
     * 标记行后跟一个换行，与字符画正文分开。
     */
    fun embed(text: String, preset: Preset, format: AnsiTextFormat): String {
        val clean = strip(text)
        val line = PREFIX + "preset=" + preset.name + ";format=" + format.name + SUFFIX
        return if (clean.isEmpty()) line else line + "\n" + clean
    }

    /**
     * 读正文首行的标记。
     *
     * @return 解析出的风格；首行不是本 App 标记、或字段认不出来时返回 null，
     *   调用方据此退回按内容推断。
     */
    fun read(text: String): Mark? {
        val end = text.indexOf('\n')
        val first = if (end < 0) text else text.substring(0, end)
        val trimmed = first.trim()
        if (!trimmed.startsWith(PREFIX) || !trimmed.endsWith(SUFFIX)) {
            return null
        }
        val body = trimmed.substring(PREFIX.length, trimmed.length - SUFFIX.length)
        var presetName: String? = null
        var formatName: String? = null
        body.split(';').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) {
                return@forEach
            }
            when (pair.substring(0, eq).trim()) {
                "preset" -> presetName = pair.substring(eq + 1).trim()
                "format" -> formatName = pair.substring(eq + 1).trim()
            }
        }
        val preset = presetName?.let { runCatching { Preset.valueOf(it) }.getOrNull() }
        val format = formatName?.let { runCatching { AnsiTextFormat.valueOf(it) }.getOrNull() }
        if (preset == null || format == null) {
            return null
        }
        return Mark(preset, format)
    }

    /** @return 去掉首行标记后的正文；没有标记时原样返回。 */
    fun strip(text: String): String {
        if (read(text) == null) {
            return text
        }
        val end = text.indexOf('\n')
        return if (end < 0) "" else text.substring(end + 1)
    }

    /**
     * 按文本格式给出对应的视觉预设——这是没有标记时的兜底映射。
     *
     * - 真彩 → [Preset.FullColor]：色块模式直接用文本里的 24 位颜色；
     * - 16 色 → [Preset.Pc98]：色块模式用 PC-98 的 16 级颜色；
     * - 纯字符 → [Preset.Terminal]：单色绿字，最经典的终端观感。
     */
    fun presetFor(format: AnsiTextFormat): Preset = when (format) {
        AnsiTextFormat.TrueColor -> Preset.FullColor
        AnsiTextFormat.Palette16 -> Preset.Pc98
        AnsiTextFormat.Plain -> Preset.Terminal
    }

    /**
     * 解析导入文本，优先读标记，读不到就按 ANSI 特征推断。
     *
     * @return 风格信息（永远非空——最差也会推断出一个）+ 剥掉标记后的正文。
     */
    fun resolve(text: String): Pair<Mark, String> {
        val mark = read(text)
        val clean = if (mark == null) text else strip(text)
        val resolved = mark ?: run {
            val format = AnsiText.detectFormat(clean)
            Mark(presetFor(format), format)
        }
        return resolved to clean
    }
}
