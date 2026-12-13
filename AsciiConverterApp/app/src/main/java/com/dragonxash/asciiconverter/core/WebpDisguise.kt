package com.dragonxash.asciiconverter.core

import android.graphics.Bitmap
import android.os.Build
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * 把两张图拼成一个「两帧动画 WebP」：
 * 第一帧是伪装页（聊天软件的气泡预览显示它），第二帧是真图（点开原图才看到）。
 *
 * Android 没有动画 WebP 的编码 API，但静态 WebP 可以用 `Bitmap.compress` 编出来，
 * 而动画 WebP 本质只是 RIFF 容器把多个裸 VP8 流按 ANMF 帧打包——所以走
 * 「compress 出静态流 → 手工拼容器」的路子，纯 Kotlin、零三方依赖。
 *
 * 容器结构对照 libwebp 实际产出的真实样本逐字节验证过（Python 原型 + Pillow/libwebp
 * 读回校验：帧数、时长、像素均正确）：
 * ```
 * RIFF(size) WEBP
 *   VP8X(10)  flags=0x02(动画) + reserved(3) + canvasW-1(3) + canvasH-1(3)
 *   ANIM(6)   背景色 BGRA=FFFFFFFF + loop count=1（播一遍停在最后一帧）
 *   ANMF(n)   帧头 16 字节: x(3) y(3) w-1(3) h-1(3) durationMs(3) flags(1)=0x02
 *             + 裸流子块（VP8 / VP8L）
 * ```
 * 注意两个坑，都是从真实样本里踩出来的：
 * - ANMF 帧头是 **16 字节**（flags 只有 1 字节），不是某些资料写的 17 字节；
 *   偏移差 1 字节整个文件就解不出来。
 * - loop count 用 1（播完停住）而不是 0（无限循环），否则点开原图后会在
 *   伪装页和真图之间来回闪，伪装直接露馅。
 */
object WebpDisguise {

    const val MIME_TYPE = "image/webp"
    const val EXTENSION = ".webp"

    /**
     * 画布分辨率固定取 [outerFrame]（外显图）：预览里显示的就是它，分辨率不该被隐藏图带偏。
     * [hiddenFrame]（隐藏图）尺寸不一致时会被强制拉伸到外显图的宽高。
     *
     * @param outerFrame       外显图，聊天预览看到的第 1 帧，同时决定画布分辨率
     * @param hiddenFrame      隐藏图，点开原图后显示的第 2 帧，强制缩放到外显图尺寸
     * @param firstDurationMs  第一帧停留时长（毫秒）
     * @param secondDurationMs 第二帧停留时长（毫秒）
     * @param quality          lossy 压缩质量
     */
    fun encode(
        outerFrame: Bitmap,
        hiddenFrame: Bitmap,
        firstDurationMs: Int,
        secondDurationMs: Int,
        quality: Int = 90,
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
        val frame1 = extractBitstreamChunk(compressWebpLossy(outerFrame, quality))
        val frame2 = extractBitstreamChunk(compressWebpLossy(hidden, quality))
        return buildContainer(
            listOf(frame1 to firstDurationMs, frame2 to secondDurationMs),
            w,
            h,
        )
    }

    /**
     * 自检：数一下生成字节流里实际有几个 ANMF 帧。
     * 用来区分「编码只写了一帧」和「发送端把动画转成了静态图」两种情况。
     */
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

    private fun compressWebpLossy(bmp: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        // API 30+ 才有 WEBP_LOSSY 常量；老系统上 WEBP 本身就是 lossy，语义相同
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        bmp.compress(format, quality, out)
        return out.toByteArray()
    }

    /**
     * 从静态 WebP 的 RIFF 流里取第一个 VP8 / VP8L 块。
     * 返回完整子块（FourCC + size + payload + pad），ANMF 内可以直接拼。
     */
    private fun extractBitstreamChunk(webp: ByteArray): ByteArray {
        fun ascii(start: Int, len: Int) = String(webp, start, len, StandardCharsets.US_ASCII)
        require(webp.size >= 12 && ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP") {
            "Bitmap.compress 没有产出 WebP"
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
                (v shr 24 and 0xFF).toByte(),
            )
        )
        fun u24(v: Int) = out.write(
            byteArrayOf(
                (v and 0xFF).toByte(),
                (v shr 8 and 0xFF).toByte(),
                (v shr 16 and 0xFF).toByte(),
            )
        )

        // RIFF 容器头，size 先占位、最后回填
        ascii("RIFF")
        le32(0)
        ascii("WEBP")

        // VP8X：动画标志 + 画布尺寸
        ascii("VP8X")
        le32(10)
        out.write(byteArrayOf(0x02, 0, 0, 0))
        u24(w - 1)
        u24(h - 1)

        // ANIM：背景色 BGRA 白、loop=1 播一遍停在最后一帧
        ascii("ANIM")
        le32(6)
        out.write(byteArrayOf(-1, -1, -1, -1, 0x01, 0x00))

        // ANMF 帧
        for ((subchunk, durationMs) in frames) {
            ascii("ANMF")
            le32(16 + subchunk.size)
            u24(0)               // x
            u24(0)               // y
            u24(w - 1)           // frame width - 1
            u24(h - 1)           // frame height - 1
            u24(durationMs)      // duration
            out.write(0x02)      // flags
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
