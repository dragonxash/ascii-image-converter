package android.graphics

import java.awt.AlphaComposite
import java.awt.RenderingHints
import java.awt.font.FontRenderContext

/** Android Canvas 的桌面兼容实现：只覆盖核心算法用到的绘制能力。 */
class Canvas(private val bitmap: Bitmap) {
    private val g = bitmap.image.createGraphics()

    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.composite = AlphaComposite.SrcOver
    }

    fun drawColor(color: Int) {
        g.color = java.awt.Color(color, true)
        g.composite = AlphaComposite.Src
        g.fillRect(0, 0, bitmap.width, bitmap.height)
        g.composite = AlphaComposite.SrcOver
    }

    fun drawBitmap(source: Bitmap, left: Float, top: Float, paint: Paint? = null) {
        val w = source.width
        val h = source.height
        val hint = if (paint?.isFilterBitmap == true) {
            RenderingHints.VALUE_INTERPOLATION_BILINEAR
        } else {
            RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, hint)
        g.drawImage(source.image, left.toInt(), top.toInt(), w, h, null)
    }

    fun drawBitmap(source: Bitmap, src: Rect, dst: Rect, paint: Paint? = null) {
        val hint = if (paint?.isFilterBitmap == true) {
            RenderingHints.VALUE_INTERPOLATION_BILINEAR
        } else {
            RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, hint)
        g.drawImage(
            source.image,
            dst.left, dst.top, dst.right, dst.bottom,
            src.left, src.top, src.right, src.bottom,
            null
        )
    }

    fun drawRect(rect: Rect, paint: Paint) {
        g.color = java.awt.Color(paint.color, true)
        g.fillRect(rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top)
    }

    fun drawText(text: String, x: Float, baseline: Float, paint: Paint) {
        val fontSize = paint.textSize.coerceAtLeast(1f)
        val font = paint.awtFont().deriveFont(fontSize)
        g.font = font
        g.color = java.awt.Color(paint.color, true)
        // Android 的 drawText 以 baseline 为锚点，AWT drawString 同样以 baseline 为锚点
        val drawX = when (paint.textAlign) {
            Paint.Align.LEFT -> x
            Paint.Align.CENTER -> x - paint.measureText(text) / 2f
            Paint.Align.RIGHT -> x - paint.measureText(text)
        }
        g.drawString(text, drawX, baseline)
    }

    fun save() { /* AWT Graphics2D 无需显式 save，绘制状态由本对象持有 */ }
    fun restore() { /* 同上 */ }
}
