package com.dragonxash.asciiconverter.core

import android.content.Context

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

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
