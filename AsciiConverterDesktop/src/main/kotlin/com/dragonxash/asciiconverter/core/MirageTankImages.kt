package com.dragonxash.asciiconverter.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 幻影坦克的位图侧辅助：尺寸对齐 + 像素数组转换。
 *
 * 尺寸规则照搬网页版（TankFactory/Mirage_Colored）：
 * - **里图**决定画布：长边缩到 [maxSize]，比例不变；
 * - **表图**按「等比缩放铺满、居中裁切」的方式对齐到画布（即 cover 裁切）。
 *
 * 算法本身在 [MirageTank]（纯 Kotlin，可脱离 Android 跑桌面验证）。
 */
object MirageTankImages {

    /** 网页版默认输出尺寸上限（长边 1200）。 */
    const val DEFAULT_MAX_SIZE = 1200

    /** 把里图缩放到长边不超过 [maxSize]。 */
    fun scaleInner(bitmap: Bitmap, maxSize: Int = DEFAULT_MAX_SIZE): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return bitmap
        val longest = max(w, h)
        if (longest <= maxSize) return bitmap
        val ratio = maxSize.toDouble() / longest
        val nw = max(1, (w * ratio).roundToInt())
        val nh = max(1, (h * ratio).roundToInt())
        return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
    }

    /**
     * 把表图按「等比缩放铺满画布、居中裁掉溢出部分」对齐到 [width]×[height]。
     *
     * 对应网页版的 drawImage(img, startx, starty, newWidth, newHeight)：
     * 等比缩放 + 居中，目标区域超出画布的部分被裁掉。
     *
     * 实现上刻意**不用「dst 越界」来表达裁切**——各平台 Canvas 对越界目标矩形的
     * 裁剪时机不一致（有的先裁 dst 再缩放，会让整张图错位）。
     * 这里改成先算出源图上实际露出的那一块（src），再整块映射到画布（dst），
     * 两边都落在有效范围内，结果稳定。
     */
    fun coverCrop(bitmap: Bitmap, width: Int, height: Int): Bitmap {
        if (bitmap.width == width && bitmap.height == height) return bitmap
        val srcW = bitmap.width
        val srcH = bitmap.height
        // 铺满所需的缩放倍数：取宽高比例中较大的那个（cover 语义）
        val scale = max(width.toDouble() / srcW, height.toDouble() / srcH)
        val scaledW = srcW * scale
        val scaledH = srcH * scale
        // 居中裁切后，源图上真正露出的区域
        val cropW = (srcW * (width / scaledW)).toInt()
        val cropH = (srcH * (height / scaledH)).toInt()
        val left = (srcW - cropW) / 2
        val top = (srcH - cropH) / 2
        val src = Rect(left, top, left + cropW, top + cropH)
        val dst = Rect(0, 0, width, height)

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(bitmap, src, dst, paint)
        return out
    }

    /** 位图 → ARGB 像素数组。 */
    fun toArgb(bitmap: Bitmap): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return pixels
    }

    /** ARGB 像素数组 → 位图。 */
    fun fromArgb(pixels: IntArray, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, width, 0, 0, width, height)
        return out
    }
}
