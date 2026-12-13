package android.graphics

import java.awt.image.BufferedImage
import java.io.OutputStream
import javax.imageio.ImageIO

/**
 * Android Bitmap 的桌面兼容实现：内部就是一个 TYPE_INT_ARGB 的 BufferedImage。
 *
 * 像素 Int 的口径与 Android 完全一致（0xAARRGGBB），因此核心算法可以直接复用。
 */
class Bitmap internal constructor(val image: BufferedImage) {

    val width: Int get() = image.width
    val height: Int get() = image.height
    val isRecycled: Boolean get() = recycled
    private var recycled = false

    fun hasAlpha(): Boolean = image.colorModel.hasAlpha()

    fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        for (row in 0 until height) {
            image.getRGB(x, y + row, width, 1, pixels, offset + row * stride, stride)
        }
    }

    fun setPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        for (row in 0 until height) {
            image.setRGB(x, y + row, width, 1, pixels, offset + row * stride, stride)
        }
    }

    fun eraseColor(color: Int) {
        val g = image.createGraphics()
        g.color = java.awt.Color(color, true)
        g.fillRect(0, 0, width, height)
        g.dispose()
    }

    fun compress(format: CompressFormat, quality: Int, stream: OutputStream): Boolean = try {
        when (format) {
            CompressFormat.PNG -> ImageIO.write(image, "png", stream)
            CompressFormat.JPEG -> {
                // JPEG 不支持 alpha，先铺白底再写
                val opaque = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                val g = opaque.createGraphics()
                g.color = java.awt.Color.WHITE
                g.fillRect(0, 0, width, height)
                g.drawImage(image, 0, 0, null)
                g.dispose()
                val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
                val params = writer.defaultWriteParam
                params.compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT
                params.compressionQuality = quality / 100.0f
                val ios = ImageIO.createImageOutputStream(stream)
                writer.output = ios
                writer.write(null, javax.imageio.IIOImage(opaque, null, null), params)
                writer.dispose()
                ios.close()
                true
            }
            CompressFormat.WEBP, CompressFormat.WEBP_LOSSY -> {
                // 桌面端没有内置 WebP 编码器：PNG 兜底（伪装 WebP 是移动端专属功能，
                // 桌面版主转换流程不需要真正的 WebP 输出）。
                ImageIO.write(image, "png", stream)
            }
        }
    } catch (e: Exception) {
        false
    }

    fun recycle() {
        recycled = true
    }

    /** 给绘图代码取底层 graphics；回收后不再可用。 */
    internal fun graphics(): java.awt.Graphics2D? = if (recycled) null else image.createGraphics()

    enum class Config { ARGB_8888, RGB_565, ALPHA_8 }

    enum class CompressFormat { PNG, JPEG, WEBP, WEBP_LOSSY }

    companion object {
        @JvmStatic
        fun createBitmap(width: Int, height: Int, config: Config = Config.ARGB_8888): Bitmap {
            val type = when (config) {
                Config.ARGB_8888 -> BufferedImage.TYPE_INT_ARGB
                Config.RGB_565 -> BufferedImage.TYPE_INT_RGB
                Config.ALPHA_8 -> BufferedImage.TYPE_BYTE_GRAY
            }
            return Bitmap(BufferedImage(width.coerceAtLeast(1), height.coerceAtLeast(1), type))
        }

        /** 从 AWT BufferedImage 包装（自动转 TYPE_INT_ARGB 保证 alpha 口径一致）。 */
        @JvmStatic
        fun fromAwt(source: BufferedImage): Bitmap {
            val argb = if (source.type == BufferedImage.TYPE_INT_ARGB) {
                source
            } else {
                val copy = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB)
                val g = copy.createGraphics()
                g.drawImage(source, 0, 0, null)
                g.dispose()
                copy
            }
            return Bitmap(argb)
        }

        @JvmStatic
        fun createBitmap(source: Bitmap): Bitmap {
            val copy = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB)
            copy.setRGB(0, 0, source.width, source.height, source.image.getRGB(
                0, 0, source.width, source.height, null, 0, source.width
            ), 0, source.width)
            return Bitmap(copy)
        }

        @JvmStatic
        fun createScaledBitmap(src: Bitmap, dstWidth: Int, dstHeight: Int, filter: Boolean): Bitmap {
            val type = if (src.image.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
            val out = BufferedImage(dstWidth.coerceAtLeast(1), dstHeight.coerceAtLeast(1), type)
            val g = out.createGraphics()
            if (filter) {
                g.setRenderingHint(
                    java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR
                )
            }
            g.drawImage(src.image, 0, 0, dstWidth, dstHeight, null)
            g.dispose()
            return Bitmap(out)
        }
    }
}
