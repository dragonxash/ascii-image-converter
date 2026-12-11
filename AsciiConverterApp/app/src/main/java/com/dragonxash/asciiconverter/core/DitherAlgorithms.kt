package com.dragonxash.asciiconverter.core

import android.graphics.Color
import androidx.annotation.StringRes
import com.dragonxash.asciiconverter.R
import kotlin.math.sqrt

/**
 * 抖动算法的四个**族**。
 *
 * 分族的依据是"阈值从哪来"——这决定了观感和适用场景：
 *
 * | 族 | 阈值来源 | 观感 |
 * | --- | --- | --- |
 * | [None] | 不比较，直接取最近色 | 色块、断层最硬 |
 * | [Ordered] | 固定的阈值矩阵（Bayer / 聚点半色调） | 规则网点，稳定不闪 |
 * | [Diffuse] | 把量化误差摊给邻居 | 有机、平滑，有轻微噪点 |
 * | [Noise] | 噪声函数算出的阈值（蓝噪声 / 白噪声） | 无可见图案，最自然 |
 *
 * UI 上每个族一个按钮，长按弹出族内算法列表。
 */
enum class DitherFamily(@param:StringRes val titleRes: Int) {

    None(R.string.dither_family_none),
    Ordered(R.string.dither_family_ordered),
    Diffuse(R.string.dither_family_diffuse),
    Noise(R.string.dither_family_noise);

    /** 该族下的具体算法，顺序即菜单显示顺序。 */
    val algorithms: List<DitherMode>
        get() = DitherMode.entries.filter { it.family == this }

    /** 该族的代表算法：短按族按钮 / 首次切入该族时用。 */
    val representative: DitherMode
        get() = when (this) {
            None -> DitherMode.None
            // 默认用最细的 Bayer 2×2：网点颗粒小、过渡自然，
            // 8×8 的粗网点只作可选算法，不再是默认
            Ordered -> DitherMode.Bayer2
            Diffuse -> DitherMode.Diffuse
            Noise -> DitherMode.BlueNoise
        }

    companion object {
        fun of(mode: DitherMode): DitherFamily = mode.family
    }
}

/**
 * 具体的抖动算法。
 *
 * **枚举名就是持久化用的 key**（savedState / 预设比较都按 name 存），
 * 所以 `None` / `Ordered` / `Diffuse` 这三个旧名字必须原样保留，
 * 否则老用户升级后偏好会读不出来。三者的含义也维持不变：
 * `Ordered` = Bayer 8×8，`Diffuse` = Floyd–Steinberg。
 */
enum class DitherMode(
    @param:StringRes val titleRes: Int,
    val family: DitherFamily
) {

    // 不抖动
    None(R.string.dither_none, DitherFamily.None),

    // 有序抖动
    Bayer2(R.string.dither_bayer2, DitherFamily.Ordered),
    Bayer4(R.string.dither_bayer4, DitherFamily.Ordered),
    /** 经典 Bayer 8×8 网点，保持旧名 Ordered。 */
    Ordered(R.string.dither_ordered, DitherFamily.Ordered),
    Bayer16(R.string.dither_bayer16, DitherFamily.Ordered),
    Clustered(R.string.dither_clustered, DitherFamily.Ordered),

    // 误差扩散
    /** Floyd–Steinberg，保持旧名 Diffuse。 */
    Diffuse(R.string.dither_diffuse, DitherFamily.Diffuse),
    Atkinson(R.string.dither_atkinson, DitherFamily.Diffuse),
    Stucki(R.string.dither_stucki, DitherFamily.Diffuse),
    Burkes(R.string.dither_burkes, DitherFamily.Diffuse),
    SierraLite(R.string.dither_sierra_lite, DitherFamily.Diffuse),
    Jjn(R.string.dither_jjn, DitherFamily.Diffuse),

    // 噪声抖动
    BlueNoise(R.string.dither_blue, DitherFamily.Noise),
    WhiteNoise(R.string.dither_white, DitherFamily.Noise);

    companion object {
        /** @return 按持久化名找回算法；未知名字（老版本脏数据）返回 null。 */
        fun fromStoredName(name: String?): DitherMode? =
            entries.firstOrNull { it.name == name }
    }
}

/** 误差扩散的单个 taps：(相对列偏移, 相对行偏移, 权重)。 */
private data class Tap(val dx: Int, val dy: Int, val weight: Float)

/**
 * 全部抖动算法的实现。刻意不依赖任何 android.graphics 之外的东西，
 * 阈值全部由坐标**确定性**算出——同一张图反复渲染结果完全一致，不会闪。
 */
object DitherAlgorithms {

    /**
     * 把每个格子映射到调色板上，必要时抖动。
     *
     * @param colors 逐格的原始颜色（长度 = columns × rows）
     * @param palette 自动取色或用户手选的 16 色
     * @return 映射后的颜色，长度同 [colors]
     */
    fun apply(
        colors: IntArray,
        columns: Int,
        rows: Int,
        palette: IntArray,
        mode: DitherMode
    ): IntArray {
        if (palette.isEmpty()) {
            return colors
        }
        return when (mode.family) {
            DitherFamily.None -> IntArray(colors.size) {
                Pc98Quantizer.nearestIn(palette, colors[it])
            }
            DitherFamily.Ordered -> orderedDither(colors, columns, rows, palette, matrixFor(mode))
            DitherFamily.Diffuse -> diffuseDither(colors, columns, rows, palette, kernelFor(mode))
            DitherFamily.Noise -> noiseDither(colors, columns, rows, palette, mode)
        }
    }

    // region 有序抖动

    /** 聚点半色调 8×8：相同阈值的格子聚成圆点，模拟印刷网点。 */
    private val CLUSTERED_8 = intArrayOf(
        24, 16, 8, 0, 8, 16, 24, 32,
        16, 8, 0, 8, 16, 24, 32, 40,
        8, 0, 8, 16, 24, 32, 40, 48,
        0, 8, 16, 24, 32, 40, 48, 56,
        8, 16, 24, 32, 40, 48, 56, 48,
        16, 24, 32, 40, 48, 56, 48, 40,
        24, 32, 40, 48, 56, 48, 40, 32,
        32, 40, 48, 56, 48, 40, 32, 24
    )

    /** @return size×size 的标准 Bayer 矩阵，取值 0..size²-1。 */
    private fun bayerMatrix(size: Int): IntArray {
        var matrix = intArrayOf(0)
        var n = 1
        while (n < size) {
            val width = n * 2
            val next = IntArray(width * width)
            for (y in 0 until n) {
                for (x in 0 until n) {
                    val base = matrix[y * n + x] * 4
                    next[y * 2 * width + x * 2] = base
                    next[y * 2 * width + x * 2 + 1] = base + 2
                    next[(y * 2 + 1) * width + x * 2] = base + 3
                    next[(y * 2 + 1) * width + x * 2 + 1] = base + 1
                }
            }
            matrix = next
            n = width
        }
        return matrix
    }

    private fun matrixFor(mode: DitherMode): IntArray = when (mode) {
        DitherMode.Bayer2 -> bayerMatrix(2)
        DitherMode.Bayer4 -> bayerMatrix(4)
        DitherMode.Ordered -> bayerMatrix(8)
        DitherMode.Bayer16 -> bayerMatrix(16)
        DitherMode.Clustered -> CLUSTERED_8
        else -> bayerMatrix(8)
    }

    /**
     * 有序抖动：按矩阵给每格加一个固定偏移再找最近色。
     *
     * 偏移幅度取"调色板内相邻两色的平均距离"的一半——太小球没效果，
     * 太大整张图会糊。用调色板自己的间距来定幅度，换任何一套 16 色都能自适应。
     */
    private fun orderedDither(
        colors: IntArray,
        columns: Int,
        rows: Int,
        palette: IntArray,
        matrix: IntArray
    ): IntArray {
        val size = sqrt(matrix.size.toFloat()).toInt()
        val max = (matrix.maxOrNull() ?: 0) + 1
        val amplitude = neighbourSpacing(palette)
        val out = IntArray(colors.size)
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val index = row * columns + column
                val threshold = (matrix[(row % size) * size + (column % size)] + 0.5f) / max - 0.5f
                out[index] = shiftedNearest(palette, colors[index], threshold * amplitude)
            }
        }
        return out
    }

    // endregion

    // region 噪声抖动

    /**
     * 噪声抖动：阈值由坐标的确定性函数算出。
     *
     * 蓝噪声用 interleaved gradient noise——一个无需预计算纹理、
     * 频谱接近蓝噪声的公式，点分布均匀且没有 Bayer 那种可见网格。
     * 白噪声用整数哈希（不是随机数发生器），保证同一坐标永远同一个值。
     */
    private fun noiseDither(
        colors: IntArray,
        columns: Int,
        rows: Int,
        palette: IntArray,
        mode: DitherMode
    ): IntArray {
        val amplitude = neighbourSpacing(palette)
        val out = IntArray(colors.size)
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val index = row * columns + column
                val threshold = when (mode) {
                    DitherMode.BlueNoise -> interleavedGradientNoise(column, row)
                    DitherMode.WhiteNoise -> whiteNoise(column, row)
                    else -> 0.5f
                }
                out[index] = shiftedNearest(palette, colors[index], (threshold - 0.5f) * amplitude)
            }
        }
        return out
    }

    /** Jimenez 的 interleaved gradient noise，返回 0..1。 */
    private fun interleavedGradientNoise(x: Int, y: Int): Float {
        val v = 52.9829189 * frac(0.06711056 * x + 0.00583715 * y)
        return v.toFloat()
    }

    private fun frac(value: Double): Double = value - Math.floor(value)

    /** 基于坐标的整数哈希，返回 0..1，确定性且跨平台一致。 */
    private fun whiteNoise(x: Int, y: Int): Float {
        var h = x.toLong() * 374761393L + y.toLong() * 668265263L + 0x9E3779B9L
        h = (h xor (h shr 13)) * 1274126177L
        h = h xor (h shr 16)
        return (h and 0x7FFFFFFFL).toFloat() / 0x7FFFFFFFL.toFloat()
    }

    // endregion

    // region 误差扩散

    private fun kernelFor(mode: DitherMode): List<Tap> = when (mode) {
        DitherMode.Diffuse -> listOf(
            Tap(1, 0, 7f / 16f), Tap(-1, 1, 3f / 16f),
            Tap(0, 1, 5f / 16f), Tap(1, 1, 1f / 16f)
        )
        // Atkinson 只摊掉 6/8 的误差（另 2/8 直接丢弃），所以高光暗部更干净、对比更强
        DitherMode.Atkinson -> listOf(
            Tap(1, 0, 1f / 8f), Tap(2, 0, 1f / 8f),
            Tap(-1, 1, 1f / 8f), Tap(0, 1, 1f / 8f), Tap(1, 1, 1f / 8f),
            Tap(0, 2, 1f / 8f)
        )
        DitherMode.Stucki -> listOf(
            Tap(1, 0, 8f / 32f), Tap(2, 0, 4f / 32f),
            Tap(-2, 1, 2f / 32f), Tap(-1, 1, 4f / 32f),
            Tap(0, 1, 8f / 32f), Tap(1, 1, 4f / 32f), Tap(2, 1, 2f / 32f),
            Tap(-2, 2, 1f / 32f), Tap(-1, 2, 2f / 32f),
            Tap(0, 2, 4f / 32f), Tap(1, 2, 2f / 32f), Tap(2, 2, 1f / 32f)
        )
        DitherMode.Burkes -> listOf(
            Tap(1, 0, 8f / 32f), Tap(2, 0, 4f / 32f),
            Tap(-2, 1, 2f / 32f), Tap(-1, 1, 4f / 32f),
            Tap(0, 1, 8f / 32f), Tap(1, 1, 4f / 32f), Tap(2, 1, 2f / 32f)
        )
        DitherMode.SierraLite -> listOf(
            Tap(1, 0, 2f / 4f), Tap(-1, 1, 1f / 4f), Tap(0, 1, 1f / 4f)
        )
        DitherMode.Jjn -> listOf(
            Tap(1, 0, 7f / 48f), Tap(2, 0, 5f / 48f),
            Tap(-2, 1, 3f / 48f), Tap(-1, 1, 5f / 48f),
            Tap(0, 1, 7f / 48f), Tap(1, 1, 5f / 48f), Tap(2, 1, 3f / 48f),
            Tap(-2, 2, 1f / 48f), Tap(-1, 2, 3f / 48f),
            Tap(0, 2, 5f / 48f), Tap(1, 2, 3f / 48f), Tap(2, 2, 1f / 48f)
        )
        else -> kernelFor(DitherMode.Diffuse)
    }

    /** 通用误差扩散：把"想显示的颜色"与"实际给的颜色"之差按核摊给邻居。 */
    private fun diffuseDither(
        colors: IntArray,
        columns: Int,
        rows: Int,
        palette: IntArray,
        kernel: List<Tap>
    ): IntArray {
        val out = IntArray(colors.size)
        // 浮点缓冲：误差带小数，整数缓冲会被截断抹平
        val buffer = FloatArray(colors.size * 3)
        for (i in colors.indices) {
            buffer[i * 3] = Color.red(colors[i]).toFloat()
            buffer[i * 3 + 1] = Color.green(colors[i]).toFloat()
            buffer[i * 3 + 2] = Color.blue(colors[i]).toFloat()
        }
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val index = row * columns + column
                val base = index * 3
                val want = Color.rgb(
                    clamp(buffer[base]), clamp(buffer[base + 1]), clamp(buffer[base + 2])
                )
                val got = Pc98Quantizer.nearestIn(palette, want)
                out[index] = got
                val errR = Color.red(want) - Color.red(got)
                val errG = Color.green(want) - Color.green(got)
                val errB = Color.blue(want) - Color.blue(got)
                for (tap in kernel) {
                    spread(
                        buffer, columns, rows,
                        column + tap.dx, row + tap.dy,
                        errR, errG, errB, tap.weight
                    )
                }
            }
        }
        return out
    }

    private fun spread(
        buffer: FloatArray,
        columns: Int,
        rows: Int,
        column: Int,
        row: Int,
        errR: Int,
        errG: Int,
        errB: Int,
        weight: Float
    ) {
        if (column < 0 || column >= columns || row < 0 || row >= rows) {
            return
        }
        val base = (row * columns + column) * 3
        buffer[base] += errR * weight
        buffer[base + 1] += errG * weight
        buffer[base + 2] += errB * weight
    }

    // endregion

    // region 公共工具

    /** 给颜色三通道加同一个偏移，再取调色板最近色。 */
    private fun shiftedNearest(palette: IntArray, color: Int, shift: Float): Int =
        Pc98Quantizer.nearestIn(
            palette,
            Color.rgb(
                clamp(Color.red(color) + shift),
                clamp(Color.green(color) + shift),
                clamp(Color.blue(color) + shift)
            )
        )

    /** @return 调色板里每个色到"最近另一个色"的平均距离（按通道平均）的一半。 */
    private fun neighbourSpacing(palette: IntArray): Float {
        if (palette.size < 2) {
            return 0f
        }
        var total = 0f
        for (i in palette.indices) {
            var best = Float.MAX_VALUE
            for (j in palette.indices) {
                if (i == j) {
                    continue
                }
                val dr = Color.red(palette[i]) - Color.red(palette[j])
                val dg = Color.green(palette[i]) - Color.green(palette[j])
                val db = Color.blue(palette[i]) - Color.blue(palette[j])
                val d = sqrt((dr * dr + dg * dg + db * db).toFloat()) / sqrt(3f)
                if (d < best) {
                    best = d
                }
            }
            total += best
        }
        return total / palette.size * 0.5f
    }

    private fun clamp(value: Float): Int = value.toInt().coerceIn(0, 255)

    // endregion
}
