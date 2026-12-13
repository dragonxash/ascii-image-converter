package com.dragonxash.asciiconverter.core

import java.io.ByteArrayOutputStream
import java.util.Arrays

/**
 * 纯 JVM 的 GIF89a 编码器（零三方依赖——Android 没有 GIF 编码 API）。
 *
 * 整条链路：median-cut 256 色量化（全部帧共享一张全局调色板）
 * → Floyd-Steinberg 抖动 → LZW 压缩 → 拼容器。
 *
 * LZW 采用「emit 码 → 分配字典 → `next == (1<<bits)+1` 时增长位数」的口径，
 * 经 Pillow 金标准对拍验证：同一份索引数据下编码字节与 Pillow 无损解码一致，
 * 另外两种常见变体（先增长再 emit / pre 分配键值）在 Pillow 下均报
 * broken data stream，已被排除。
 *
 * 为什么有这个类：QQ 用「图片」方式发送动画 WebP 会转码成静态图（取第 1 帧），
 * 而 GIF 不会被 QQ 转码——所以伪装动画输出从 WebP 换成了 GIF，
 * 主功能的输出图片格式也随之多了一个 GIF 选项。
 */
object GifEncoder {

    /** 单帧：ARGB_8888 像素数组（长度必须等于 width×height）+ 停留时长（厘秒，1cs=10ms）。 */
    class Frame(val pixels: IntArray, val delayCs: Int)

    const val MIME_TYPE = "image/gif"
    const val EXTENSION = ".gif"

    private const val MAX_PALETTE_SIZE = 256

    /** 每帧合起来的降采样上限：超过就隔点取样，避免大图把编码时间拖爆。 */
    private const val MAX_SAMPLES = 32768

    /** 相邻色缓存：RGB 各取高 5 位拼成 15 位索引，命中即跳过最近色搜索。 */
    private const val CACHE_SIZE = 1 shl 15

    /**
     * @param width  画布宽（所有帧同尺寸）
     * @param height 画布高
     * @param frames 帧序列，至少一帧
     * @param loop   循环次数：0 = 无限循环，n = 播 n 遍后停在最后一帧
     */
    fun encode(width: Int, height: Int, frames: List<Frame>, loop: Int = 0): ByteArray {
        require(width > 0 && height > 0) { "画布尺寸无效" }
        require(frames.isNotEmpty()) { "至少要有一帧" }
        frames.forEach { require(it.pixels.size == width * height) { "帧像素数与画布不符" } }

        val palette = buildPalette(frames, width * height)
        val cache = IntArray(CACHE_SIZE) { -1 }

        val out = ByteArrayOutputStream(width * height / 2 + 1024)

        // ===== 头部 + 逻辑屏幕描述符（全局色表 256 项，packed=0xF7）=====
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeLe16(out, width)
        writeLe16(out, height)
        out.write(0xF7)
        out.write(0)   // 背景色索引
        out.write(0)   // 像素宽高比
        for (i in 0 until MAX_PALETTE_SIZE) {
            val c = if (i < palette.size) palette[i] else 0
            out.write((c shr 16) and 0xFF)
            out.write((c shr 8) and 0xFF)
            out.write(c and 0xFF)
        }

        // ===== NETSCAPE2.0 循环扩展 =====
        out.write(0x21)
        out.write(0xFF)
        out.write(0x0B)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(0x03)
        out.write(0x01)
        writeLe16(out, loop and 0xFFFF)
        out.write(0x00)

        // ===== 各帧 =====
        for (frame in frames) {
            val indices = ditherToPalette(frame.pixels, width, height, palette, cache)

            // Graphic Control Extension：disposal=1（不清屏），无透明色
            out.write(0x21)
            out.write(0xF9)
            out.write(0x04)
            out.write(0x04)
            writeLe16(out, frame.delayCs.coerceIn(0, 65535))
            out.write(0x00)  // 透明色索引（未使用）
            out.write(0x00)

            // Image Descriptor（无局部色表，整帧铺满画布）
            out.write(0x2C)
            writeLe16(out, 0)
            writeLe16(out, 0)
            writeLe16(out, width)
            writeLe16(out, height)
            out.write(0x00)

            // LZW 图像数据：min code size 固定 8（对应 256 色全局表）
            out.write(8)
            writeSubBlocks(out, lzwCompress(indices))
            out.write(0x00)  // 本帧数据块结束
        }

        out.write(0x3B)  // trailer
        return out.toByteArray()
    }

    // region 调色板：median-cut

    /**
     * 对所有帧的像素降采样后跑 median-cut，产出 ≤256 色的 RGB 调色板。
     * 所有帧共用这一张调色板（GIF 全局色表），帧与帧之间色调才不会跳变。
     */
    private fun buildPalette(frames: List<Frame>, total: Int): IntArray {
        val sampleTotal = total * frames.size
        val step = if (sampleTotal <= MAX_SAMPLES) 1 else (sampleTotal + MAX_SAMPLES - 1) / MAX_SAMPLES
        var counter = 0
        val samples = ArrayList<Int>(minOf(sampleTotal, MAX_SAMPLES))
        for (frame in frames) {
            for (i in 0 until total) {
                val seq = counter++
                if (seq % step != 0) continue
                val argb = frame.pixels[i]
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                samples.add((r shl 16) or (g shl 8) or b)
            }
        }
        if (samples.isEmpty()) samples.add(0xFFFFFF)

        var boxes = listOf(samples.toIntArray())
        while (boxes.size < MAX_PALETTE_SIZE) {
            // 选样本最多、且某个通道还有色差的箱子切一刀
            var bestBox = -1
            var bestChannel = -1
            var bestCount = 0
            boxes.forEachIndexed { bi, arr ->
                if (arr.size < 2) return@forEachIndexed
                var rMin = 255; var rMax = 0
                var gMin = 255; var gMax = 0
                var bMin = 255; var bMax = 0
                for (s in arr) {
                    val r = (s shr 16) and 0xFF
                    val g = (s shr 8) and 0xFF
                    val b = s and 0xFF
                    if (r < rMin) rMin = r; if (r > rMax) rMax = r
                    if (g < gMin) gMin = g; if (g > gMax) gMax = g
                    if (b < bMin) bMin = b; if (b > bMax) bMax = b
                }
                var channel = -1
                var maxRange = 0
                if (rMax - rMin > maxRange) { maxRange = rMax - rMin; channel = 0 }
                if (gMax - gMin > maxRange) { maxRange = gMax - gMin; channel = 1 }
                if (bMax - bMin > maxRange) { maxRange = bMax - bMin; channel = 2 }
                if (channel >= 0 && arr.size > bestCount) {
                    bestBox = bi; bestChannel = channel; bestCount = arr.size
                }
            }
            if (bestBox < 0) break  // 没有可切的箱子了：颜色种类不足 256

            val shift = when (bestChannel) { 0 -> 16; 1 -> 8; else -> 0 }
            val arr = boxes[bestBox]
            val sorted = arr.toList().sortedBy { (it shr shift) and 0xFF }.toIntArray()
            val mid = sorted.size / 2
            val left = Arrays.copyOfRange(sorted, 0, mid)
            val right = Arrays.copyOfRange(sorted, mid, sorted.size)
            boxes = buildList {
                addAll(boxes.subList(0, bestBox))
                add(left)
                add(right)
                addAll(boxes.subList(bestBox + 1, boxes.size))
            }
        }

        return IntArray(boxes.size) { bi ->
            val arr = boxes[bi]
            var r = 0L; var g = 0L; var b = 0L
            for (s in arr) {
                r += (s shr 16) and 0xFF
                g += (s shr 8) and 0xFF
                b += s and 0xFF
            }
            val n = arr.size
            ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
        }
    }

    // endregion

    // region 抖动：Floyd-Steinberg

    /** 误差扩散比例：右 7/16、左下 3/16、正下 5/16、右下 1/16。 */
    private fun ditherToPalette(
        pixels: IntArray,
        width: Int,
        height: Int,
        palette: IntArray,
        cache: IntArray
    ): ByteArray {
        val indices = ByteArray(pixels.size)
        var cur = FloatArray(width * 3)
        var next = FloatArray(width * 3)
        for (y in 0 until height) {
            val rowStart = y * width
            val isLastRow = y == height - 1
            for (x in 0 until width) {
                val base = x * 3
                val argb = pixels[rowStart + x]
                val r = (((argb shr 16) and 0xFF) + cur[base]).coerceIn(0f, 255f).toInt()
                val g = (((argb shr 8) and 0xFF) + cur[base + 1]).coerceIn(0f, 255f).toInt()
                val b = ((argb and 0xFF) + cur[base + 2]).coerceIn(0f, 255f).toInt()
                val pi = nearestPalette(r, g, b, palette, cache)
                indices[rowStart + x] = pi.toByte()
                val c = palette[pi]
                val er = r - ((c shr 16) and 0xFF)
                val eg = g - ((c shr 8) and 0xFF)
                val eb = b - (c and 0xFF)
                // 右（当前行）
                if (x + 1 < width) {
                    cur[base + 3] += er * 7f / 16f
                    cur[base + 4] += eg * 7f / 16f
                    cur[base + 5] += eb * 7f / 16f
                }
                if (!isLastRow) {
                    // 左下
                    if (x > 0) {
                        next[base - 3] += er * 3f / 16f
                        next[base - 2] += eg * 3f / 16f
                        next[base - 1] += eb * 3f / 16f
                    }
                    // 正下
                    next[base] += er * 5f / 16f
                    next[base + 1] += eg * 5f / 16f
                    next[base + 2] += eb * 5f / 16f
                    // 右下
                    if (x + 1 < width) {
                        next[base + 3] += er / 16f
                        next[base + 4] += eg / 16f
                        next[base + 5] += eb / 16f
                    }
                }
            }
            val t = cur; cur = next; next = t
            Arrays.fill(next, 0f)
        }
        return indices
    }

    /** 最近调色板色（欧氏距离），带 15 位粗桶缓存。 */
    private fun nearestPalette(r: Int, g: Int, b: Int, palette: IntArray, cache: IntArray): Int {
        val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
        val cached = cache[key]
        if (cached >= 0) return cached
        var best = 0
        var bestDist = Int.MAX_VALUE
        for (i in palette.indices) {
            val c = palette[i]
            val dr = r - ((c shr 16) and 0xFF)
            val dg = g - ((c shr 8) and 0xFF)
            val db = b - (c and 0xFF)
            val d = dr * dr + dg * dg + db * db
            if (d < bestDist) { bestDist = d; best = i }
        }
        cache[key] = best
        return best
    }

    // endregion

    // region LZW（已验证口径）

    /**
     * GIF LZW 压缩。
     *
     * 顺序是关键，每个码点做三件事、一步都不能乱：
     * 1. emit 当前 prefix（按当前位数）
     * 2. 分配字典：`dict[key] = next; next++`
     * 3. 增长条件：`next == (1<<bits) + 1 && bits < 12` → bits++
     *
     * next 涨到 4096：emit clear 码 → 字典清空 → next=258、bits=9。
     */
    private fun lzwCompress(indices: ByteArray): ByteArray {
        val bw = BitWriter()
        var bits = 9
        var next = 258
        val dict = HashMap<Int, Int>()
        bw.write(256, bits)  // clear code
        var prefix = -1
        for (k in indices) {
            val code = k.toInt() and 0xFF
            if (prefix < 0) { prefix = code; continue }
            val key = (prefix shl 8) or code
            val found = dict[key]
            if (found != null) {
                prefix = found
                continue
            }
            bw.write(prefix, bits)
            if (next < 4096) {
                dict[key] = next
                next++
                if (next == (1 shl bits) + 1 && bits < 12) bits++
            } else {
                bw.write(256, bits)  // clear：字典溢出，全部重置
                dict.clear()
                next = 258
                bits = 9
            }
            prefix = code
        }
        if (prefix >= 0) bw.write(prefix, bits)
        bw.write(257, bits)  // end of information
        return bw.flush()
    }

    /** LSB-first 位打包器：GIF 的 LZW 码流从低位开始装字节。 */
    private class BitWriter {
        private val out = ByteArrayOutputStream()
        private var cur = 0
        private var bits = 0

        fun write(code: Int, width: Int) {
            cur = cur or (code shl bits)
            bits += width
            while (bits >= 8) {
                out.write(cur and 0xFF)
                cur = cur ushr 8
                bits -= 8
            }
        }

        fun flush(): ByteArray {
            if (bits > 0) out.write(cur and 0xFF)
            cur = 0
            bits = 0
            return out.toByteArray()
        }
    }

    /** 按 GIF 规定切成 ≤255 字节的数据子块。 */
    private fun writeSubBlocks(out: ByteArrayOutputStream, data: ByteArray) {
        var i = 0
        while (i < data.size) {
            val chunk = minOf(255, data.size - i)
            out.write(chunk)
            out.write(data, i, chunk)
            i += chunk
        }
    }

    // endregion

    private fun writeLe16(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
    }
}
