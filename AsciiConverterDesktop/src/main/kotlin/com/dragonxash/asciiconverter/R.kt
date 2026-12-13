package com.dragonxash.asciiconverter

/**
 * 桌面版的 R 常量桩。
 *
 * 核心算法文件里的枚举（Preset / OutputFormat / DitherFamily 等）用 R.string.* 作为
 * titleRes 构造参数——桌面 UI 有自己的多语言文案，不读这些 ID，这里只需给出唯一
 * 常量让代码零改动编译通过。数值保持稳定即可。
 */
object R {
    object string {
        const val dither_atkinson = 1
        const val dither_bayer16 = 2
        const val dither_bayer2 = 3
        const val dither_bayer4 = 4
        const val dither_blue = 5
        const val dither_burkes = 6
        const val dither_clustered = 7
        const val dither_diffuse = 8
        const val dither_family_diffuse = 9
        const val dither_family_noise = 10
        const val dither_family_none = 11
        const val dither_family_ordered = 12
        const val dither_jjn = 13
        const val dither_none = 14
        const val dither_ordered = 15
        const val dither_sierra_lite = 16
        const val dither_stucki = 17
        const val dither_white = 18
        const val mod_builtin_chinese = 19
        const val mod_builtin_rainbow = 20
        const val output_format_bmp = 21
        const val output_format_gif = 22
        const val output_format_jpg = 23
        const val output_format_png = 24
        const val preset_colorful = 25
        const val preset_custom = 26
        const val preset_deepsea = 27
        const val preset_fullcolor = 28
        const val preset_minimal = 29
        const val preset_newspaper = 30
        const val preset_pc98 = 31
        const val preset_terminal = 32
        const val preview_bg_dark_black = 33
        const val preview_bg_pure_black = 34
        const val preview_bg_transparent = 35
        const val preview_bg_white = 36
        const val text_format_16 = 37
        const val text_format_plain = 38
        const val text_format_true = 39
        const val lang_chinese = 40
        const val lang_english = 41
        const val lang_japanese = 42
        const val lang_system = 43
        const val output_format_webp = 44
    }
}
