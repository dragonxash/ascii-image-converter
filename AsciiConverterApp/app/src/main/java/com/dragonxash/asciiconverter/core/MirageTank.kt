package com.dragonxash.asciiconverter.core

import kotlin.math.abs

/**
 * 全彩幻影坦克（Mirage Tank）生成器。
 *
 * 移植自 [TankFactory/Mirage_Colored](https://github.com/TankFactory/Mirage_Colored)（MIT），
 * 算法与原实现逐行对应，数值语义也完全一致（见 [clampRound] 的说明）。
 *
 * ## 原理
 *
 * 一张图里同时藏两张图：
 * - **RGB 通道**放"里图"（inner）——肉眼直接看就是它；
 * - **alpha 通道**放"表图"（cover）的灰度结构——叠在纯色背景上才看得出轮廓。
 *
 * 两图靠灰度正交分离：先给里图乘上缩放系数 `scale_i`、给表图做反相缩放
 * `255-(255-v)*(1-scale_c)`，两者灰度差就是 alpha：
 *
 * ```
 * a = clamp((255 + 里图灰度*scale_i - 表图反相灰度) / 255, 0, 1)
 * ```
 *
 * alpha 归一化后反解回 RGB，得到既有里图颜色、又藏住表图的合成像素。
 *
 * ## 参数
 *
 * - [Params.scaleInner] 里图色阶缩放（越低里图越暗）
 * - [Params.scaleCover] 表图色阶缩放（越高表图越亮）
 * - [Params.desatInner] / [Params.desatCover] 去色程度（0=保留彩色，1=黑白）
 * - [Params.weightInner] 里图混合权重（越高里图色彩越准，灰度模式下无效）
 *
 * 与原项目的区别：原版是浏览器实时预览，这里是移动端离线生成，
 * 但**核心算法与参数含义完全一致**，同参数出图应当一致。
 */
object MirageTank {

    /** 生成参数，默认值与原项目 `defaultArgumentsConfig.json` 一致。 */
    data class Params(
        /** 全彩输出；false = 黑白（alpha 承载里图信息）。 */
        val isColored: Boolean = true,
        /** 里图色阶缩放 0~1，越低里图越暗。 */
        val scaleInner: Double = 0.3,
        /** 表图色阶缩放 0~1，越高表图越亮。 */
        val scaleCover: Double = 0.2,
        /** 里图去色 0~1，越高越趋近黑白。 */
        val desatInner: Double = 0.0,
        /** 表图去色 0~1，减少表里色彩干扰。 */
        val desatCover: Double = 0.0,
        /** 里图混合权重 0~1，越高里图色彩越准（灰度模式下无效）。 */
        val weightInner: Double = 0.7
    )

    /**
     * 生成幻影坦克图。
     *
     * @param inner 里图像素（ARGB，长度 = width×height）
     * @param cover 表图像素（ARGB，长度 = width×height）
     * @return 输出像素（ARGB，带 alpha 通道）
     */
    fun generate(
        inner: IntArray,
        cover: IntArray,
        width: Int,
        height: Int,
        params: Params
    ): IntArray {
        val count = width * height
        require(inner.size == count && cover.size == count) { "像素数组长度与尺寸不符" }

        // 原实现里 _scale_c = 1 - scale_c（表图反相缩放的系数）
        val scaleC = 1.0 - params.scaleCover
        val scaleI = params.scaleInner
        val desatI = params.desatInner
        val desatC = params.desatCover
        val weightI = params.weightInner

        // 灰度：0.299R + 0.587G + 0.114B，写进 Uint8ClampedArray 会取整
        val innerGray = IntArray(count)
        val coverGray = IntArray(count)
        for (i in 0 until count) {
            innerGray[i] = grayOf(inner[i])
            coverGray[i] = grayOf(cover[i])
        }

        val output = IntArray(count)

        if (params.isColored) {
            // 里图：先按 scale_i 缩放，再按 desat_i 向灰度插值
            val innerCache = IntArray(count)
            for (i in 0 until count) {
                val p = inner[i]
                val rs = ((p shr 16) and 0xFF) * scaleI
                val gs = ((p shr 8) and 0xFF) * scaleI
                val bs = (p and 0xFF) * scaleI
                val ls = innerGray[i] * scaleI
                innerCache[i] = (clampRound(rs + (ls - rs) * desatI) shl 16) or
                    (clampRound(gs + (ls - gs) * desatI) shl 8) or
                    clampRound(bs + (ls - bs) * desatI)
            }
            // 表图：反相缩放（255-(255-v)*scaleC），再按 desat_c 向灰度插值
            val coverCache = IntArray(count)
            for (i in 0 until count) {
                val p = cover[i]
                val rs = 255.0 - (255.0 - ((p shr 16) and 0xFF)) * scaleC
                val gs = 255.0 - (255.0 - ((p shr 8) and 0xFF)) * scaleC
                val bs = 255.0 - (255.0 - (p and 0xFF)) * scaleC
                val ls = 255.0 - (255.0 - coverGray[i]) * scaleC
                coverCache[i] = (clampRound(rs + (ls - rs) * desatC) shl 16) or
                    (clampRound(gs + (ls - gs) * desatC) shl 8) or
                    clampRound(bs + (ls - bs) * desatC)
            }

            for (i in 0 until count) {
                val li = innerGray[i] * scaleI
                val lc = 255.0 - (255.0 - coverGray[i]) * scaleC
                var a = (255.0 + li - lc) / 255.0
                if (a < 0.0) a = 0.0
                if (a > 1.0) a = 1.0
                val ai = 255.0 * a
                val ic = innerCache[i]
                val cc = coverCache[i]
                val ir = (ic shr 16) and 0xFF
                val ig = (ic shr 8) and 0xFF
                val ib = ic and 0xFF
                val cr = (cc shr 16) and 0xFF
                val cg = (cc shr 8) and 0xFF
                val cb = cc and 0xFF
                val r = if (a == 0.0) zeroLike(ir - ai + 255.0 - cr) else
                    ((ir - ai + 255.0 - cr) * weightI + ai - 255.0 + cr) / a
                val g = if (a == 0.0) zeroLike(ig - ai + 255.0 - cg) else
                    ((ig - ai + 255.0 - cg) * weightI + ai - 255.0 + cg) / a
                val b = if (a == 0.0) zeroLike(ib - ai + 255.0 - cb) else
                    ((ib - ai + 255.0 - cb) * weightI + ai - 255.0 + cb) / a
                val alpha = clampRound(a * 255.0)
                output[i] = (alpha shl 24) or (clampRound(r) shl 16) or (clampRound(g) shl 8) or clampRound(b)
            }
        } else {
            // 黑白模式：alpha 直接承载里图信息（注意这里不除 255，与彩色分支不同）
            for (i in 0 until count) {
                val li = innerGray[i] * scaleI
                val lc = 255.0 - (255.0 - coverGray[i]) * scaleC
                val a = 255.0 + li - lc
                val l = if (a == 0.0) 0.0 else li * 255.0 / a
                val lum = clampRound(l)
                val alpha = clampRound(a)
                output[i] = (alpha shl 24) or (lum shl 16) or (lum shl 8) or lum
            }
        }

        return output
    }

    /**
     * 把带 alpha 的结果合成到纯色背景上（黑底/白底预览用）。
     *
     * 这正是原项目 blackCanvas / whiteCanvas 的效果：**alpha 通道里的表图结构，
     * 只有叠在纯色背景上才看得出来**。
     */
    fun compositeOver(backgroundColor: Int, pixels: IntArray): IntArray {
        val br = (backgroundColor shr 16) and 0xFF
        val bg = (backgroundColor shr 8) and 0xFF
        val bb = backgroundColor and 0xFF
        val out = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            val inv = 255 - a
            val r = (((p shr 16) and 0xFF) * a + br * inv) / 255
            val g = (((p shr 8) and 0xFF) * a + bg * inv) / 255
            val b = ((p and 0xFF) * a + bb * inv) / 255
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    // region 内部工具

    /** 灰度：0.299R + 0.587G + 0.114B。 */
    private fun grayOf(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return clampRound(0.299 * r + 0.587 * g + 0.114 * b)
    }

    /**
     * 等价于 JS 的 `Uint8ClampedArray` 写入语义：
     * 先夹到 [0,255]，再**四舍五入到偶数**（round half to even）。
     *
     * 这点必须和原实现一致，否则同参数出图会有 ±1 的差异。
     */
    private fun clampRound(value: Double): Int {
        if (value.isNaN()) return 0
        val clamped = if (value < 0.0) 0.0 else if (value > 255.0) 255.0 else value
        return Math.rint(clamped.toDouble()).toInt()
    }

    /** a=0 时的除零处理：JS 里会得到 ±Infinity，clamp 后是 255 或 0；NaN 则是 0。 */
    private fun zeroLike(numerator: Double): Double =
        if (numerator > 0.0) 255.0 else 0.0

    // endregion
}
