package com.dragonxash.asciiconverter.desktop

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 桌面端配色：照搬手机端样式设置页。
 * - 背景深蓝黑 #141A22
 * - 主色终端绿 #22C55E
 * - 选中芯片 暗绿底 / 浅绿字；未选中 紫灰底 #4A4458 / 白字
 * - 正文小字灰 #8B93A1
 */
object AppColors {
    val Bg = Color(0xFF141A22)
    val BgElevated = Color(0xFF1B2330)
    val Green = Color(0xFF22C55E)
    val GreenBright = Color(0xFF4ADE80)
    val GreenSoft = Color(0xFF86EFAC)
    val ChipOnBg = Color(0xFF1E3A2C)
    val ChipOffBg = Color(0xFF4A4458)
    val TextPrimary = Color(0xFFE6EDF3)
    val TextMuted = Color(0xFF8B93A1)
    val TextDisabled = Color(0xFF6B7280)
    val Divider = Color(0xFF2A3441)
    val Track = Color(0xFF3A4351)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AppColors.Green,
            onPrimary = Color(0xFF04140A),
            primaryContainer = AppColors.ChipOnBg,
            onPrimaryContainer = AppColors.GreenSoft,
            secondary = AppColors.GreenBright,
            onSecondary = Color(0xFF04140A),
            background = AppColors.Bg,
            onBackground = AppColors.TextPrimary,
            surface = AppColors.Bg,
            onSurface = AppColors.TextPrimary,
            surfaceVariant = AppColors.BgElevated,
            onSurfaceVariant = AppColors.TextMuted,
            outline = AppColors.Divider,
            outlineVariant = AppColors.Divider,
            error = Color(0xFFF87171),
            onError = Color.White
        ),
        shapes = Shapes(
            small = RoundedCornerShape(6.dp),
            medium = RoundedCornerShape(10.dp),
            large = RoundedCornerShape(14.dp)
        ),
        content = content
    )
}
