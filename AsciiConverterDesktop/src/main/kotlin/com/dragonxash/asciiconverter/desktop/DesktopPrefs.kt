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

    /** 预览缩放倍数，记住用户上次的倍数；范围与 AppState 的 0.25..16 一致。 */
    private const val KEY_ZOOM = "preview_zoom"
    private const val DEFAULT_ZOOM = 1.0

    fun previewZoom(): Float {
        val v = prefs.getFloat(KEY_ZOOM, DEFAULT_ZOOM.toFloat())
        return if (v.isFinite()) v.coerceIn(0.25f, 16f) else 1f
    }

    fun setPreviewZoom(zoom: Float) {
        prefs.putFloat(KEY_ZOOM, zoom.coerceIn(0.25f, 16f))
    }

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
