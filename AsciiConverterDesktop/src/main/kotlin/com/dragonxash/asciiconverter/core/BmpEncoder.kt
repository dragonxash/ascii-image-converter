package com.dragonxash.asciiconverter.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * 手写的 24 位 BMP 编码器。
 *
 * **为什么不用 `Bitmap.CompressFormat`**：Android 压根没有 BMP 这个枚举值
 * （只有 PNG / JPEG / WEBP）。而 BMP 恰恰是最简单的位图格式，
 * 自己写反而比绕路更省事。
 *
 * **文件结构**（全部小端）：
 *
 * ```
 * 偏移  长度  内容
 *   0     2   "BM"
 *   2     4   文件总长
 *   6     4   保留（0）
 *  10     4   像素数据偏移（固定 54）
 *  14    40   BITMAPINFOHEADER
 *  54   ...  像素数据
 * ```
 *
 * **像素数据**：每像素 3 字节 **BGR**（注意不是 RGB）、
 * **自底向上**（图像的最后一行排在文件最前面）、**每行按 4 字节对齐**（不足补 0）。
 *
 * 后面两条最容易写错：
 * - **BGR 不是 RGB** —— 写反了会红蓝互换，画面看着"诡异但很像"，很难一眼看出问题；
 * - **行对齐** —— 漏了它，每行的起始偏移会逐行累积偏移，整张图会斜着走。
 *
 * 这个类**刻意不依赖任何 Android API**（只用 `java.io`），
 * 这样才能脱离设备离线编译运行、拿产出的字节去和一个**独立实现**的解析器对拍。
 * 这是手写位图编码器唯一能做的真验证——项目至今没有真机，
 * 而位图格式的错（颜色错位、偏移错位）在纯静态检查里是查不出来的。
 */
object BmpEncoder {

    /** BITMAPFILEHEADER(14) + BITMAPINFOHEADER(40)，也是像素数据的起始偏移。 */
    const val HEADER_SIZE = 54

    /** 每行字节数（已按 4 字节对齐）。 */
    fun rowStride(width: Int): Int = ((width * 3 + 3) / 4) * 4

    /** 像素数据区长度。 */
    fun pixelDataSize(width: Int, height: Int): Int = rowStride(width) * height

    /**
     * 把 [height] 行像素写成 24 位 BMP。
     *
     * @param rows 取第 y 行（**自上而下**，y 从 0 开始）的 ARGB_8888 像素，
     *             长度必须是 [width]。**按需取行**即可，不必一次性备齐整张图——
     *             这样峰值内存只多一行，而不是整张。
     */
    fun write(width: Int, height: Int, rows: (Int) -> IntArray, out: OutputStream) {
        require(width > 0 && height > 0) { "尺寸非法：${width}x$height" }
        val stride = rowStride(width)
        val dataSize = stride * height

        val header = ByteArray(HEADER_SIZE)
        // ── BITMAPFILEHEADER（偏移 0..13）──
        header[0] = 'B'.code.toByte()
        header[1] = 'M'.code.toByte()
        writeIntLE(header, 2, HEADER_SIZE + dataSize)   // 文件总长
        writeIntLE(header, 6, 0)                       // 保留 1 + 保留 2（各 2 字节，一起清零）
        writeIntLE(header, 10, HEADER_SIZE)             // 像素数据偏移 = 54
        // ── BITMAPINFOHEADER（偏移 14..53）──
        writeIntLE(header, 14, 40)                     // 本头长度
        writeIntLE(header, 18, width)
        writeIntLE(header, 22, height)                 // 正数 = 自底向上
        writeShortLE(header, 26, 1)                    // 颜色平面数
        writeShortLE(header, 28, 24)                   // 每像素位数
        writeIntLE(header, 30, 0)                      // 压缩方式 BI_RGB（无压缩）
        writeIntLE(header, 34, dataSize)               // 图像数据大小
        writeIntLE(header, 38, 0)                      // 水平分辨率
        writeIntLE(header, 42, 0)                      // 垂直分辨率
        writeIntLE(header, 46, 0)                      // 使用的调色板颜色数
        writeIntLE(header, 50, 0)                      // 重要颜色数
        out.write(header)

        // ── 像素数据：自底向上，所以从最后一行开始写 ──
        val line = ByteArray(stride)
        for (y in height - 1 downTo 0) {
            val pixels = rows(y)
            require(pixels.size == width) { "第 $y 行长度对不上：${pixels.size} != $width" }
            var o = 0
            for (x in 0 until width) {
                val argb = pixels[x]
                line[o++] = (argb and 0xFF).toByte()          // B
                line[o++] = ((argb shr 8) and 0xFF).toByte()   // G
                line[o++] = ((argb shr 16) and 0xFF).toByte()  // R
            }
            while (o < stride) {
                line[o++] = 0                                // 4 字节对齐的填充
            }
            out.write(line)
        }
        out.flush()
    }

    /** 便捷写法：一次性给整张图的像素，返回整个文件的字节。 */
    fun encode(width: Int, height: Int, pixels: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        write(width, height, { y ->
            pixels.copyOfRange(y * width, (y + 1) * width)
        }, out)
        return out.toByteArray()
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }
}
