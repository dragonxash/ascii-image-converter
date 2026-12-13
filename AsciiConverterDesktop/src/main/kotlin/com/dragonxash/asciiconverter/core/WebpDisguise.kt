package com.dragonxash.asciiconverter.core

import android.graphics.Bitmap
import com.luciad.imageio.webp.WebPWriteParam
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

/**
 * 桌面端 WebP 编码 + 「两帧动画 WebP」伪装容器拼装。
 *
 * 与 Android 版 [WebpDisguise] 等价：Android 靠 Bitmap.compress(WEBP) 产出静态 VP8 流，
 * 桌面端靠 webp-imageio（内含 native libwebp）产出同样的 VP8/VP8L 子块，再用同一套
 * RIFF/ANIM/ANMF 容器逻辑把两帧打包成动画 WebP。
 *
 * 容器结构与踩过的坑见 Android 版注释：ANMF 帧头 16 字节、loop count 用 1（播完停住）。
 */
object WebpDisguise {

    const val MIME_TYPE = "image/webp"
    const val EXTENSION = ".webp"

    /**
     * 静态 WebP 编码（供 OutputFormat.Webp 导出用）。
     * @param quality 0~100 的 lossy 质量
     */
    fun encodeStatic(bitmap: Bitmap, quality: Int = 90): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("webp").next()
            ?: error("webp-imageio 未注册 WebP writer")
        val param = writer.defaultWriteParam as WebPWriteParam
        param.compressionMode = ImageWriteParam.MODE_EXPLICIT
        param.compressionType = "Lossy"
        param.compressionQuality = (quality.coerceIn(0, 100) / 100.0f)
        val out = ByteArrayOutputStream()
        val ios = MemoryCacheImageOutputStream(out)
        writer.output = ios
        writer.write(null, IIOImage(bitmap.image, null, null), param)
        writer.dispose()
        ios.close()
        return out.toByteArray()
    }

    /**
     * 把两张图拼成两帧动画 WebP：第 1 帧外显图（决定画布分辨率），第 2 帧隐藏图。
     */
    fun encode(
        outerFrame: Bitmap,
        hiddenFrame: Bitmap,
        firstDurationMs: Int,
        secondDurationMs: Int,
        quality: Int = 90
    ): ByteArray {
        require(outerFrame.width > 0 && outerFrame.height > 0) { "外显图尺寸无效" }
        require(hiddenFrame.width > 0 && hiddenFrame.height > 0) { "隐藏图尺寸无效" }
        require(firstDurationMs in 1..60000 && secondDurationMs in 1..60000) {
            "帧时长超出范围（1~60000ms）"
        }
        val w = outerFrame.width
        val h = outerFrame.height
        val hidden = if (hiddenFrame.width == w && hiddenFrame.height == h) {
            hiddenFrame
        } else {
            Bitmap.createScaledBitmap(hiddenFrame, w, h, true)
        }
        val frame1 = extractBitstreamChunk(encodeStatic(outerFrame, quality))
        val frame2 = extractBitstreamChunk(encodeStatic(hidden, quality))
        return buildContainer(
            listOf(frame1 to firstDurationMs, frame2 to secondDurationMs), w, h
        )
    }

    /** 数一下字节流里有几个 ANMF 帧（自检用）。 */
    fun countFrames(webp: ByteArray): Int {
        var i = 12
        var count = 0
        while (i + 8 <= webp.size) {
            val fourCc = String(webp, i, 4, StandardCharsets.US_ASCII)
            val size = le32(webp, i + 4)
            if (size < 0 || i + 8 + size > webp.size) break
            if (fourCc == "ANMF") count++
            i += 8 + size + (size and 1)
        }
        return count
    }

    // region 编码细节

    /** 从静态 WebP 的 RIFF 流里取第一个 VP8 / VP8L 块（含 FourCC+size+payload+pad）。 */
    private fun extractBitstreamChunk(webp: ByteArray): ByteArray {
        fun ascii(start: Int, len: Int) = String(webp, start, len, StandardCharsets.US_ASCII)
        require(webp.size >= 12 && ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP") {
            "WebP writer 没有产出 WebP"
        }
        var i = 12
        while (i + 8 <= webp.size) {
            val fourCc = ascii(i, 4)
            val size = le32(webp, i + 4)
            if (fourCc == "VP8 " || fourCc == "VP8L") {
                require(size > 0 && i + 8 + size <= webp.size) { "VP8 块尺寸异常" }
                val chunk = ByteArray(8 + size + (size and 1))
                System.arraycopy(webp, i, chunk, 0, chunk.size)
                return chunk
            }
            i += 8 + size + (size and 1)
        }
        error("静态 WebP 里找不到 VP8/VP8L 块")
    }

    private fun buildContainer(frames: List<Pair<ByteArray, Int>>, w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun ascii(s: String) = out.write(s.toByteArray(StandardCharsets.US_ASCII))
        fun le32(v: Int) = out.write(
            byteArrayOf(
                (v and 0xFF).toByte(),
                (v shr 8 and 0xFF).toByte(),
                (v shr 16 and 0xFF).toByte(),
                (v shr 24 and 0xFF).toByte()
            )
        )
        fun u24(v: Int) = out.write(
            byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(), (v shr 16 and 0xFF).toByte())
        )

        ascii("RIFF"); le32(0); ascii("WEBP")
        ascii("VP8X"); le32(10); out.write(byteArrayOf(0x02, 0, 0, 0)); u24(w - 1); u24(h - 1)
        ascii("ANIM"); le32(6); out.write(byteArrayOf(-1, -1, -1, -1, 0x01, 0x00))
        for ((subchunk, durationMs) in frames) {
            ascii("ANMF")
            le32(16 + subchunk.size)
            u24(0); u24(0); u24(w - 1); u24(h - 1); u24(durationMs); out.write(0x02)
            out.write(subchunk)
        }
        val all = out.toByteArray()
        val riffSize = all.size - 8
        all[4] = (riffSize and 0xFF).toByte()
        all[5] = (riffSize shr 8 and 0xFF).toByte()
        all[6] = (riffSize shr 16 and 0xFF).toByte()
        all[7] = (riffSize shr 24 and 0xFF).toByte()
        return all
    }

    private fun le32(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xFF) or
            ((data[off + 1].toInt() and 0xFF) shl 8) or
            ((data[off + 2].toInt() and 0xFF) shl 16) or
            ((data[off + 3].toInt() and 0xFF) shl 24)

    // endregion
}
