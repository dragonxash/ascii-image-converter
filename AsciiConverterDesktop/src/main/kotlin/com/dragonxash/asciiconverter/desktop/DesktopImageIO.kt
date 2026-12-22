package com.dragonxash.asciiconverter.desktop

import android.graphics.Bitmap
import com.dragonxash.asciiconverter.core.BmpEncoder
import com.dragonxash.asciiconverter.core.GifEncoder
import com.dragonxash.asciiconverter.core.OutputFormat
import com.dragonxash.asciiconverter.core.WebpDisguise
import java.awt.image.BufferedImage
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import javax.imageio.ImageIO

/** 桌面端图片解码与导出：ImageIO 读图 + 复用核心编码器写文件。 */
object DesktopImageIO {

    /** 从文件解码成 Bitmap（ARGB_8888）。 */
    fun decode(file: java.io.File): Bitmap {
        val image = ImageIO.read(file)
            ?: throw IllegalArgumentException("无法解码图片：${file.absolutePath}")
        val argb = if (image.colorModel.hasAlpha()) {
            image
        } else {
            val rgba = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
            rgba.setRGB(0, 0, image.width, image.height,
                image.getRGB(0, 0, image.width, image.height, null, 0, image.width),
                0, image.width)
            rgba
        }
        return Bitmap.fromAwt(argb)
    }

    fun decode(bytes: ByteArray): Bitmap = try {
        val stream = java.io.ByteArrayInputStream(bytes)
        val image = ImageIO.read(stream)
            ?: throw IllegalArgumentException("无法解码图片数据")
        Bitmap.fromAwt(image)
    } catch (e: Exception) {
        throw IllegalArgumentException("图片解码失败：${e.message}", e)
    }

    /**
     * 顺时针旋转 90° 的整数倍（degrees ∈ {90,180,270}），像素精确、无插值。
     * 用 Graphics2D 把源图按象限变换画到新尺寸的画布上，兼容性最好。
     */
    fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return bitmap
        val src = bitmap.image
        val out = BufferedImage(
            if (normalized == 180) src.width else src.height,
            if (normalized == 180) src.height else src.width,
            BufferedImage.TYPE_INT_ARGB
        )
        val g = out.createGraphics()
        // 先把原点平移到目标位置，再旋转，源图左上角自然落到正确象限
        when (normalized) {
            90 -> {
                g.translate(out.width.toDouble(), 0.0)
                g.rotate(Math.toRadians(90.0))
                g.drawImage(src, 0, 0, null)
            }
            180 -> {
                g.translate(out.width.toDouble(), out.height.toDouble())
                g.rotate(Math.toRadians(180.0))
                g.drawImage(src, 0, 0, null)
            }
            270 -> {
                g.translate(0.0, out.height.toDouble())
                g.rotate(Math.toRadians(270.0))
                g.drawImage(src, 0, 0, null)
            }
        }
        g.dispose()
        return Bitmap.fromAwt(out)
    }

    /** 按格式把位图写到输出流。 */
    fun write(bitmap: Bitmap, format: OutputFormat, output: OutputStream) {
        when (format) {
            OutputFormat.Png -> require(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG 编码失败" }
            OutputFormat.Jpg -> require(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)) { "JPG 编码失败" }
            OutputFormat.Bmp -> {
                val bytes = BmpEncoder.encode(bitmap.width, bitmap.height, pixelsOf(bitmap))
                output.write(bytes)
            }
            OutputFormat.Gif -> {
                // GIF 编码需要像素数组；复用核心 GifEncoder
                val bytes = GifEncoder.encode(
                    bitmap.width, bitmap.height,
                    listOf(GifEncoder.Frame(pixelsOf(bitmap), delayCs = 10))
                )
                output.write(bytes)
            }
            OutputFormat.Webp -> output.write(WebpDisguise.encodeStatic(bitmap, 90))
        }
    }

    private fun pixelsOf(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels
    }

    fun extension(format: OutputFormat): String = when (format) {
        OutputFormat.Png -> "png"
        OutputFormat.Jpg -> "jpg"
        OutputFormat.Bmp -> "bmp"
        OutputFormat.Gif -> "gif"
        OutputFormat.Webp -> "webp"
    }
}
