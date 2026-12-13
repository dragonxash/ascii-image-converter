package com.dragonxash.asciiconverter.desktop

import com.dragonxash.asciiconverter.core.AsciiArtConverter
import java.util.prefs.Preferences

/** 桌面端偏好持久化：常用宽度。等价于手机端 AppPrefs 的对应槽位。 */
object DesktopPrefs {
    private val prefs = Preferences.userNodeForPackage(DesktopPrefs::class.java)
    private const val KEY_W1 = "quick_width_1"
    private const val KEY_W2 = "quick_width_2"
    private const val DEFAULT_W1 = 120
    private const val DEFAULT_W2 = 320

    fun quickWidth(slot: Int): Int {
        val key = if (slot == 2) KEY_W2 else KEY_W1
        val fallback = if (slot == 2) DEFAULT_W2 else DEFAULT_W1
        return prefs.getInt(key, fallback).coerceIn(
            AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
            AsciiArtConverter.MAX_CHAR_LINE_WIDTH
        )
    }

    fun setQuickWidth(slot: Int, width: Int) {
        val key = if (slot == 2) KEY_W2 else KEY_W1
        prefs.putInt(key, width.coerceIn(
            AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
            AsciiArtConverter.MAX_CHAR_LINE_WIDTH
        ))
    }
}
