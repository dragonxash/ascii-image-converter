package android.graphics

import java.awt.Font
import java.awt.font.FontRenderContext

/** Android Paint 的桌面兼容实现：只覆盖核心算法用到的文本/填充能力。 */
class Paint(flags: Int = 0) {
    var color: Int = Color.BLACK
    var textSize: Float = 12f
    var typeface: Typeface = Typeface.DEFAULT
    var textAlign: Align = Align.LEFT
    var isFilterBitmap: Boolean = flags and FILTER_BITMAP_FLAG != 0

    val antiAlias: Boolean = flags and ANTI_ALIAS_FLAG != 0
    val flags: Int = flags

    enum class Align { LEFT, CENTER, RIGHT }

    /** 模拟 Android Paint.FontMetrics：只需要 top / bottom 两个字段。 */
    data class FontMetricsInfo(val top: Float, val bottom: Float, val ascent: Float, val descent: Float)
    val fontMetrics: FontMetricsInfo
        get() {
            val fontSize = textSize.coerceAtLeast(1f).toInt()
            val font = awtFont().deriveFont(fontSize.toFloat())
            val frc = FontRenderContext(null, antiAlias, false)
            val lm = font.getLineMetrics("Mg", frc)
            // Android 的 baseline 在 top..bottom 之间；AWT ascent/descent 语义接近，直接映射
            return FontMetricsInfo(-lm.ascent, lm.descent, -lm.ascent, lm.descent)
        }

    fun measureText(text: String): Float {
        if (text.isEmpty()) return 0f
        val fontSize = textSize.coerceAtLeast(1f).toInt()
        val font = awtFont().deriveFont(fontSize.toFloat())
        val frc = FontRenderContext(null, antiAlias, false)
        return font.getStringBounds(text, frc).width.toFloat()
    }

    internal fun awtFont(): Font = when (typeface) {
        Typeface.MONOSPACE -> Font(Font.MONOSPACED, Font.PLAIN, 12)
        else -> Font(Font.SANS_SERIF, Font.PLAIN, 12)
    }

    companion object {
        const val ANTI_ALIAS_FLAG = 0x01
        const val SUBPIXEL_TEXT_FLAG = 0x02
        const val FILTER_BITMAP_FLAG = 0x04
    }
}
