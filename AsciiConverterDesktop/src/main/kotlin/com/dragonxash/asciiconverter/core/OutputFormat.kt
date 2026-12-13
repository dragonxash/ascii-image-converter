package com.dragonxash.asciiconverter.core

import androidx.annotation.StringRes
import com.dragonxash.asciiconverter.R

/**
 * 输出图片的格式。
 *
 * 这是**导出**层面的设置（存图 / 批量保存 / 分享时用哪种格式编码），
 * **不是渲染层面**的——渲染出来的永远是同一张 ARGB_8888 位图，
 * 换格式只是换一种编码方式，**画面内容一个像素都不会变**。
 *
 * 所以它不进 [AsciiArtOptions]（那是渲染参数，混进去会让"改格式"变成"重新渲染"），
 * 而是单独存在 [AppPrefs] 里——**主界面与批量页读同一份**，
 * 批量页因此不需要另设一项，改一次两边都跟着变。
 */
enum class OutputFormat(
    @param:StringRes val titleRes: Int,
    /** 存进 MediaStore / 分享时用的 MIME 类型。 */
    val mimeType: String,
    /** 输出文件名后缀（含分隔点）。 */
    val fileSuffix: String
) {

    /** PNG：无损、带透明通道、兼容性最好。默认。 */
    Png(R.string.output_format_png, "image/png", "_ascii.png"),

    /**
     * JPG：有损压缩、体积小，**没有透明通道**。
     *
     * 本 App 渲染出来的位图本来就是不透明的（画完会铺满背景色），
     * 所以丢掉 alpha 通道没有任何损失。
     */
    Jpg(R.string.output_format_jpg, "image/jpeg", "_ascii.jpg"),

    /**
     * BMP：24 位无压缩位图。
     *
     * **Android 根本没有 BMP 这个 `Bitmap.CompressFormat`**，只能自己写编码器
     * （见 [BmpEncoder]）。体积最大（未压缩 = 宽×高×3 字节），
     * 但对逐像素处理的流程最省事——不用解码器也能读。
     */
    Bmp(R.string.output_format_bmp, "image/bmp", "_ascii.bmp"),

    /**
     * GIF：Android 同样没有 GIF 编码 API，走自己写的 [GifEncoder]
     * （median-cut 量化 + 抖动 + LZW）。静态图就是单帧 GIF；
     * QQ 发 GIF 不会被转码——伪装动画正是看中了这一点。
     */
    Gif(R.string.output_format_gif, "image/gif", "_ascii.gif"),

    /**
     * WebP：现代格式，体积比 PNG 小、支持透明通道。桌面端走 webp-imageio（内含 native libwebp）。
     */
    Webp(R.string.output_format_webp, "image/webp", "_ascii.webp");

    companion object {

        /** 默认格式：PNG（无损、兼容性最好）。 */
        val default: OutputFormat = Png
    }
}
