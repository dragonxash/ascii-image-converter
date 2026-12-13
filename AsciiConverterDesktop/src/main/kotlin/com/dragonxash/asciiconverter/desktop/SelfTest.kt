package com.dragonxash.asciiconverter.desktop

import android.graphics.Bitmap
import com.dragonxash.asciiconverter.core.AsciiArtConverter
import com.dragonxash.asciiconverter.core.AsciiArtOptions
import com.dragonxash.asciiconverter.core.AnsiText
import com.dragonxash.asciiconverter.core.OutputFormat
import com.dragonxash.asciiconverter.core.Preset
import java.awt.image.BufferedImage
import java.io.File
import java.io.FileOutputStream

/** 命令行自测：验证核心算法在 JVM 上能跑通（无需 UI）。 */
object SelfTest {
    @JvmStatic
    fun main(args: Array<String>) {
        val outDir = File(System.getProperty("java.io.tmpdir"), "ascii-desktop-selftest")
        outDir.mkdirs()
        println("[selftest] outDir = ${outDir.absolutePath}")

        // 造一张 400x300 的渐变测试图
        val w = 400; val h = 300
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = x * 255 / w
                val g = y * 255 / h
                val b = ((x + y) * 255 / (w + h))
                img.setRGB(x, y, (0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b)
            }
        }
        val bitmap = Bitmap.fromAwt(img)
        println("[selftest] source = ${bitmap.width}x${bitmap.height}")

        for (preset in listOf(Preset.Terminal, Preset.Pc98, Preset.FullColor)) {
            val options = preset.applyTo(AsciiArtOptions())
            val result = AsciiArtConverter.convert(bitmap, options, needText = true)
            val png = File(outDir, "selftest_${preset.name}.png")
            FileOutputStream(png).use { DesktopImageIO.write(result.bitmap, OutputFormat.Png, it) }
            val fmt = AnsiText.detectFormat(result.text.orEmpty())
            println("[selftest] ${preset.name}: ${result.columns}x${result.rows} " +
                "chars=${result.charCount} bitmap=${result.bitmap.width}x${result.bitmap.height} " +
                "png=${png.length()}B textFormat=$fmt")
        }

        // GIF / BMP / JPG 导出冒烟
        val options = Preset.Colorful.applyTo(AsciiArtOptions())
        val result = AsciiArtConverter.convert(bitmap, options, needText = false)
        for (fmt in OutputFormat.entries) {
            val f = File(outDir, "selftest_export.${DesktopImageIO.extension(fmt)}")
            FileOutputStream(f).use { DesktopImageIO.write(result.bitmap, fmt, it) }
            println("[selftest] export ${fmt.name} -> ${f.length()}B")
        }

        // WebP 静态编码 + 两帧动画伪装：验证 native libwebp 在 JVM 上可用
        val webp = com.dragonxash.asciiconverter.core.WebpDisguise.encodeStatic(result.bitmap, 90)
        val magic = String(webp, 0, 4, Charsets.US_ASCII)
        require(magic == "RIFF") { "静态 WebP 编码失败：magic=$magic" }
        println("[selftest] WebP static -> ${webp.size}B magic=$magic")
        val anim = com.dragonxash.asciiconverter.core.WebpDisguise.encode(
            result.bitmap, result.bitmap, 1000, 4000, 90
        )
        val frames = com.dragonxash.asciiconverter.core.WebpDisguise.countFrames(anim)
        println("[selftest] WebP animated -> ${anim.size}B frames=$frames")
        require(frames == 2) { "动画 WebP 帧数错误：$frames" }
        println("[selftest] ALL OK")
    }
}
