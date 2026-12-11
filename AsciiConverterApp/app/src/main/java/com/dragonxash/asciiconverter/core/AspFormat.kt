package com.dragonxash.asciiconverter.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * ASCII Picture（`.asp`）——字符画的高压缩容器。
 *
 * 纯文本字符画体积大（800 列 × 711 行约 556 KB），但压缩率很可观：
 * 实测同一张图 gzip -9 后 **11.7 倍**（556 KB → 47 KB）。
 *
 * 刻意**不加 RLE**：实测 RLE + gzip 反而更大（50 KB vs 47 KB），
 * 因为 RLE 会把数据打散成「长度+字符」的二元组，破坏 gzip 依赖的局部连续性。
 *
 * 结构（小端）：
 * ```
 * 0..3   "ASP1"
 * 4      版本 = 1
 * 5      保留 = 0
 * 6..7   列数 (u16)
 * 8..11  行数 (u32)
 * 12..15 未压缩字节数 (u32)，用于解压后校验
 * 16..   gzip 后的 UTF-8 正文
 * ```
 */
object AspFormat {

    const val EXTENSION = ".asp"
    const val MIME_TYPE = "application/x-ascii-picture"

    private val MAGIC = byteArrayOf('A'.code.toByte(), 'S'.code.toByte(), 'P'.code.toByte(), '1'.code.toByte())
    private const val VERSION = 1
    private const val HEADER_SIZE = 16

    /** 压缩结果与元信息。 */
    data class Encoded(val bytes: ByteArray, val columns: Int, val rows: Int) {
        val rawSize: Int get() = bytes.size
    }

    /** 解出来的内容。 */
    data class Decoded(val text: String, val columns: Int, val rows: Int)

    /**
     * 打包。
     *
     * @param text 完整的字符画正文（含换行）
     * @param columns 字符宽度（列数），用于导入时还原样式
     */
    fun encode(text: String, columns: Int): Encoded {
        val raw = text.toByteArray(Charsets.UTF_8)
        val rows = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
        val packed = ByteArrayOutputStream(raw.size / 4 + 64).use { sink ->
            sink.write(MAGIC)
            sink.write(VERSION)
            sink.write(0)
            sink.write(columns and 0xFF)
            sink.write((columns ushr 8) and 0xFF)
            sink.write(rows and 0xFF)
            sink.write((rows ushr 8) and 0xFF)
            sink.write((rows ushr 16) and 0xFF)
            sink.write((rows ushr 24) and 0xFF)
            sink.write(raw.size and 0xFF)
            sink.write((raw.size ushr 8) and 0xFF)
            sink.write((raw.size ushr 16) and 0xFF)
            sink.write((raw.size ushr 24) and 0xFF)
            GZIPOutputStream(sink, 64 * 1024).use { gzip ->
                gzip.write(raw)
                gzip.finish()
            }
            sink.toByteArray()
        }
        return Encoded(packed, columns, rows)
    }

    /**
     * 解开。
     *
     * @return 解析结果；**不是 `.asp`** 或结构损坏时返回 null（调用方据此报错，不要静默吞掉）。
     */
    fun decode(bytes: ByteArray): Decoded? {
        if (bytes.size <= HEADER_SIZE) {
            return null
        }
        for (i in MAGIC.indices) {
            if (bytes[i] != MAGIC[i]) {
                return null
            }
        }
        if (bytes[4].toInt() != VERSION) {
            return null
        }
        val columns = (bytes[6].toInt() and 0xFF) or ((bytes[7].toInt() and 0xFF) shl 8)
        val rows = (bytes[8].toInt() and 0xFF) or
            ((bytes[9].toInt() and 0xFF) shl 8) or
            ((bytes[10].toInt() and 0xFF) shl 16) or
            ((bytes[11].toInt() and 0xFF) shl 24)
        val expected = (bytes[12].toInt() and 0xFF) or
            ((bytes[13].toInt() and 0xFF) shl 8) or
            ((bytes[14].toInt() and 0xFF) shl 16) or
            ((bytes[15].toInt() and 0xFF) shl 24)

        val text = try {
            GZIPInputStream(ByteArrayInputStream(bytes, HEADER_SIZE, bytes.size - HEADER_SIZE)).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        } catch (e: Throwable) {
            return null
        }
        // 字节数对不上说明文件被截断或篡改
        if (expected > 0 && text.toByteArray(Charsets.UTF_8).size != expected) {
            return null
        }
        return Decoded(text, columns, rows)
    }
}
