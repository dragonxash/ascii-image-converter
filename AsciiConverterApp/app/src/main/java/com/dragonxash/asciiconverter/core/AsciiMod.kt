package com.dragonxash.asciiconverter.core

import androidx.annotation.StringRes
import com.dragonxash.asciiconverter.R
import org.json.JSONObject

/**
 * 字符画 Mod：叠在转换流程上的一层"换皮"规则。
 *
 * 两类能力，可叠加：
 *  - [charset] 整表替换：把 92 级字符表整体换成另一套（如中文字符表，从疏到密）；
 *  - [replacements] 单字符替换：把字符表里某个字符换成另一个（如把 `@` 换成 `中`）；
 *  - [colorMode] 彩色算法：彩虹模式下不再用原图色，而是按每格亮度取彩虹渐变的颜色。
 *
 * Mod 是**正交**的：它不改动 [AsciiArtOptions] 的任何既有参数，切换预设也不会丢。
 * 所有输出（位图 / 纯文本 / ANSI / 色块）都从 [AsciiArtGrid] 取字符和颜色，
 * 因此规则只需要在网格层应用一次，四条路径自动一致。
 */
data class AsciiMod(
    /** 稳定标识。内置的固定，导入的从 json 里读或按内容生成。 */
    val id: String,
    /** 导入 mod 显示名；内置 mod 优先用 [labelRes]。 */
    val name: String,
    /** 内置 mod 的本地化标签，导入 mod 为 null。 */
    @param:StringRes val labelRes: Int? = null,
    /** 整表替换：任意长度，应用时重采样到基准表的 92 级。null = 用基准表。 */
    val charset: String? = null,
    /** 单字符替换：作用在（整表替换后的）字符表上。索引 0 的留白位不参与。 */
    val replacements: Map<Char, Char> = emptyMap(),
    /** 颜色来源。彩虹模式按亮度取色，覆盖原图色。 */
    val colorMode: ColorMode = ColorMode.Original
) {

    enum class ColorMode {
        /** 颜色照旧（原图色 / 前景色，取决于预设）。 */
        Original,
        /** 按每格亮度在彩虹渐变上取色，替换掉原图色。 */
        Rainbow
    }

    /** @return 这个 mod 是否会改变输出。 */
    val isEffective: Boolean
        get() = !charset.isNullOrEmpty() || replacements.isNotEmpty() || colorMode != ColorMode.Original

    /** @return 把本 mod 作用到基准 92 级字符表上、等长的新字符表。 */
    fun effectiveCharset(base: String): String {
        val source = charset?.takeIf { it.isNotEmpty() } ?: base
        val resampled = resample(source, base.length)
        if (replacements.isEmpty()) {
            return resampled
        }
        val chars = resampled.toCharArray()
        // 索引 0 是留白位：换成可见字符会让整幅画被填满，所以跳过它
        for (i in 1 until chars.size) {
            chars[i] = replacements[chars[i]] ?: chars[i]
        }
        return String(chars)
    }

    /** @return 可持久化的 json。内置 mod 的 labelRes 不写入（重建时按 id 找回）。 */
    fun toJson(): String = JSONObject().apply {
        put("id", id)
        put("name", name)
        if (charset != null) {
            put("charset", charset)
        }
        if (replacements.isNotEmpty()) {
            val obj = JSONObject()
            replacements.forEach { (from, to) ->
                obj.put(from.toString(), to.toString())
            }
            put("replacements", obj)
        }
        put("colorMode", colorMode.name)
    }.toString()

    companion object {

        /** 关闭 mod 的固定 id。 */
        const val NONE_ID = "none"

        /**
         * 彩虹色 mod：字符表不动，只把颜色来源换成按亮度的彩虹渐变。
         *
         * 和「彩色」预设叠用就是彩虹字符画；和 PC-98 全彩色块叠用是彩虹马赛克。
         */
        val Rainbow = AsciiMod(
            id = "builtin_rainbow",
            name = "Rainbow",
            labelRes = R.string.mod_builtin_rainbow,
            colorMode = ColorMode.Rainbow
        )

        /**
         * 中文字符表 mod：92 个汉字，从疏到密（大致按笔画与视觉密度）排列，
         * 对应默认的 92 级灰度。暗处用"一乙二"，亮处用笔画繁多的"鬱麤鑫"。
         */
        val Chinese = AsciiMod(
            id = "builtin_chinese",
            name = "Chinese",
            labelRes = R.string.mod_builtin_chinese,
            charset = CHINESE_CHARSET
        )

        /** 内置 mod 列表，顺序即界面顺序。 */
        val builtIn: List<AsciiMod> = listOf(Rainbow, Chinese)

        private const val CHINESE_CHARSET =
            " 一乙二十人八入儿几力刀匕又了乃卜厂广亡之" +
            "女子寸小山川土士干工弓巾己已巳幻幼开井夫" +
            "天无木水火日月目田由甲申白石禾米竹老而至" +
            "舟色西何你我明林空青花春星香夏海森淼焱垚" +
            "燚鑫靐麤鬱囍饕衢驫鱻龘"

        /**
         * 把任意长度的字符表重采样到 [targetLen] 级，首尾对齐、均匀取样。
         * 长度相等时原样返回，避免无谓复制。
         */
        fun resample(src: String, targetLen: Int): String {
            require(targetLen > 0) { "目标长度必须为正" }
            if (src.isEmpty()) {
                return " ".repeat(targetLen)
            }
            if (src.length == targetLen) {
                return src
            }
            if (targetLen == 1) {
                return src[0].toString()
            }
            val out = CharArray(targetLen)
            val last = src.length - 1
            for (i in 0 until targetLen) {
                out[i] = src[(i * last) / (targetLen - 1)]
            }
            return String(out)
        }

        /** @return 从 json 还原 mod；格式非法时抛 [IllegalArgumentException]。 */
        fun fromJson(json: String): AsciiMod {
            require(json.isNotBlank()) { "json 为空" }
            val obj = runCatching { JSONObject(json) }
                .getOrElse { throw IllegalArgumentException("不是合法的 json：${it.message}") }
            val id = obj.optString("id", "").trim()
                .ifEmpty { throw IllegalArgumentException("缺少 id") }
            val name = obj.optString("name", "").trim()
                .ifEmpty { throw IllegalArgumentException("缺少 name") }
            val charset = obj.optString("charset", "").takeIf { it.isNotEmpty() }
            val colorMode = runCatching {
                ColorMode.valueOf(obj.optString("colorMode", ColorMode.Original.name))
            }.getOrDefault(ColorMode.Original)
            val replacements = buildMap {
                val rep = obj.optJSONObject("replacements") ?: return@buildMap
                val keys = rep.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = rep.optString(key, "")
                    require(key.length == 1) { "替换的源必须是单个字符：$key" }
                    require(value.length == 1) { "替换的目标必须是单个字符：$value" }
                    put(key[0], value[0])
                }
            }
            require(!charset.isNullOrEmpty() || replacements.isNotEmpty() || colorMode != ColorMode.Original) {
                "这个 mod 没有定义任何有效规则"
            }
            // 导入 mod 用内容派生的 id，避免和内置撞名、也方便去重
            val stableId = if (id.startsWith("builtin_")) "imported_$id" else id
            return AsciiMod(
                id = stableId,
                name = name,
                charset = charset,
                replacements = replacements,
                colorMode = colorMode
            )
        }
    }
}
