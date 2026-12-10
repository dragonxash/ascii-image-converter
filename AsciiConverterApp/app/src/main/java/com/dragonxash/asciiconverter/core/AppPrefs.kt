package com.dragonxash.asciiconverter.core

import android.content.Context
import org.json.JSONArray

/**
 * 全局设置的存取入口。
 *
 * 键名集中放这里，免得各处散着写字面量、改一个漏一个。
 */
object AppPrefs {

    /** 设置文件的唯一名字，[AppLanguage] 也用这个。 */
    const val FILE = "asciiconverter_settings"

    private const val KEY_TEXT_FORMAT = "text_format"

    private const val KEY_OUTPUT_FORMAT = "output_format"

    /** 是否开启「启动时检测更新」。默认关——App 的定位是本地工具，不联网。 */
    private const val KEY_CHECK_UPDATE = "check_update_on_start"

    /** 当前选中的 mod：存 id（内置）或完整 json（导入）。空串 = 不启用。 */
    private const val KEY_MOD_ID = "mod_id"

    /** 用户导入过的 mod 列表，存 json 字符串数组。 */
    private const val KEY_IMPORTED_MODS = "imported_mods"

    /** @return 上次选的文本输出格式，默认纯字符。 */
    fun textFormat(context: Context): AnsiTextFormat {
        val stored = prefs(context).getString(KEY_TEXT_FORMAT, null)
        return AnsiTextFormat.entries.firstOrNull { it.name == stored } ?: AnsiTextFormat.Plain
    }

    fun setTextFormat(context: Context, format: AnsiTextFormat) {
        prefs(context).edit().putString(KEY_TEXT_FORMAT, format.name).apply()
    }

    /**
     * @return 上次选的**输出图片格式**，默认 PNG。
     *
     * 这份设置是**全局**的：主界面存图、分享、批量页「全部保存」读的都是它，
     * 所以批量页不需要另设一项——改一次，三处一起变。
     */
    fun outputFormat(context: Context): OutputFormat {
        val stored = prefs(context).getString(KEY_OUTPUT_FORMAT, null)
        return OutputFormat.entries.firstOrNull { it.name == stored } ?: OutputFormat.default
    }

    fun setOutputFormat(context: Context, format: OutputFormat) {
        prefs(context).edit().putString(KEY_OUTPUT_FORMAT, format.name).apply()
    }

    /** @return 是否在启动时检测更新，默认关闭。 */
    fun checkUpdateOnStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CHECK_UPDATE, false)

    fun setCheckUpdateOnStart(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CHECK_UPDATE, enabled).apply()
    }

    /**
     * @return 当前选中的 mod：内置的直接按 id 找回，导入的从 json 还原。
     *   找不到 / 解析失败一律当"没启用"，不让一段坏数据把整个 App 带崩。
     */
    fun selectedMod(context: Context): AsciiMod? {
        val stored = prefs(context).getString(KEY_MOD_ID, "").orEmpty()
        if (stored.isEmpty() || stored == AsciiMod.NONE_ID) {
            return null
        }
        AsciiMod.builtIn.firstOrNull { it.id == stored }?.let { return it }
        return runCatching { AsciiMod.fromJson(stored) }.getOrNull()
    }

    fun setSelectedMod(context: Context, mod: AsciiMod?) {
        val stored = when {
            mod == null -> AsciiMod.NONE_ID
            AsciiMod.builtIn.any { it.id == mod.id } -> mod.id
            else -> mod.toJson()
        }
        prefs(context).edit().putString(KEY_MOD_ID, stored).apply()
    }

    /** @return 用户导入过的 mod 列表。坏的条目跳过，不让单个坏文件毁掉整个列表。 */
    fun importedMods(context: Context): List<AsciiMod> {
        val stored = prefs(context).getString(KEY_IMPORTED_MODS, "[]").orEmpty()
        val array = runCatching { JSONArray(stored) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                runCatching { AsciiMod.fromJson(array.getString(i)) }.getOrNull()?.let(::add)
            }
        }
    }

    fun setImportedMods(context: Context, mods: List<AsciiMod>) {
        val array = JSONArray()
        mods.forEach { array.put(it.toJson()) }
        prefs(context).edit().putString(KEY_IMPORTED_MODS, array.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
