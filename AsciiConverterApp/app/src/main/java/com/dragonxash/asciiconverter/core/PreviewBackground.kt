package com.dragonxash.asciiconverter.core

import android.graphics.Color
import androidx.annotation.StringRes
import com.dragonxash.asciiconverter.R

/**
 * 预览背景。四种：纯黑、深黑、白、透明（棋盘格）。
 *
 * 作用于**所有预览**：HTML 文本预览和图片预览共用同一份设置，不再只针对文本预览。
 * 图形编辑软件里"透明"惯例用灰白棋盘格表示，这里照搬，方便看清字符边缘和镂空。
 *
 * 作用于所有预览（图片 + HTML），所见即所得：切换预设时按 [recommendedFor]
 * 联动一个默认背景——报纸风格用白底，其余一律纯黑；用户仍可手动改。
 */
enum class PreviewBackground(
    @param:StringRes val titleRes: Int
) {
    PureBlack(R.string.preview_bg_pure_black),
    DarkBlack(R.string.preview_bg_dark_black),
    White(R.string.preview_bg_white),
    Transparent(R.string.preview_bg_transparent);

    /**
     * 图片预览用的实色（ARGB）。透明模式没有单一颜色，返回 null——
     * 调用方改用棋盘格 drawable 铺底。
     */
    val solidArgb: Int?
        get() = when (this) {
            PureBlack -> Color.BLACK
            DarkBlack -> 0xFF121212.toInt()
            White -> Color.WHITE
            Transparent -> null
        }

    /**
     * @return 用于 CSS `background` 属性的完整值。
     *
     * 纯色直接给 #RRGGBB；透明用两层 45° 渐变拼出棋盘格。conic-gradient 在
     * 新版 WebView 支持，但为兼容旧内核这里用最稳的 linear-gradient 四层写法。
     */
    val cssBackground: String
        get() = when (this) {
            PureBlack -> "#000000"
            DarkBlack -> "#121212"
            White -> "#FFFFFF"
            Transparent -> CHECKERBOARD_CSS
        }

    /**
     * @return 棋盘格下"亮格"的颜色（HTML 上色时用来判断哪些格子该省 span）。
     *   纯色背景返回 null——那种情况由调用方拿 [cssBackground] 直接比。
     */
    val checkerLightCss: String?
        get() = if (this == Transparent) "#FFFFFF" else null

    companion object {
        /** 灰白棋盘格：16px 一格，两色交错。 */
        private const val CHECKERBOARD_CSS =
            "repeating-conic-gradient(#4A4A4A 0% 25%, #D8D8D8 0% 50%) 0 0 / 16px 16px"

        /** 默认纯黑：绝大多数预设都是黑底，报纸是唯一例外。 */
        val default = PureBlack

        /**
         * 按预设推荐背景：报纸预设本身是米白底黑字，配白底；其余预设一律纯黑。
         * 仅在切换预设时联动一次，用户之后仍可手动覆盖。
         */
        fun recommendedFor(preset: Preset): PreviewBackground =
            if (preset == Preset.Newspaper) White else PureBlack

        /** 从偏好里存的名字还原；认不出来就回默认，不让坏数据把界面带崩。 */
        fun fromStored(name: String?): PreviewBackground =
            entries.firstOrNull { it.name == name } ?: default
    }
}
