package com.dragonxash.asciiconverter.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dragonxash.asciiconverter.core.AsciiArtConverter
import com.dragonxash.asciiconverter.core.DitherFamily
import com.dragonxash.asciiconverter.core.DitherMode
import com.dragonxash.asciiconverter.core.OutputFormat
import com.dragonxash.asciiconverter.core.Preset
import com.dragonxash.asciiconverter.core.PreviewBackground

/**
 * 左侧样式设置面板——照搬手机端 dialog_style 的结构与视觉：
 * 大标题 → 预设芯片 → 常用宽度 → 字符宽度 → 彩色填充 → 两组开关 →
 * PC-98 条件区 → 灰置禁用区 → 文本预览开关 → 其它设置（输出/背景/语言）。
 */
@Composable
fun StyleSettings(state: AppState) {
    val s = Strings[state.lang]
    var editPreset by remember { mutableStateOf<Preset?>(null) }
    var editWidthSlot by remember { mutableStateOf<Int?>(null) }
    var editNumber by remember { mutableStateOf<NumberEdit?>(null) }
    var showPalette by remember { mutableStateOf(false) }
    var ditherMenuFamily by remember { mutableStateOf<DitherFamily?>(null) }
    val minW = AsciiArtConverter.MIN_CHAR_LINE_WIDTH
    val maxW = AsciiArtConverter.MAX_CHAR_LINE_WIDTH

    Column(
        modifier = Modifier
            .width(360.dp)
            .fillMaxHeight()
            .background(AppColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 大标题
        Text(s.styleSettings, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp)

        // 预设风格（可左右滑动）
        SectionCaption(s.presetSwipe)
        FadingRow {
            Preset.selectablePresets.forEach { p ->
                SelectableChip(
                    label = stylePresetLabel(p, s),
                    selected = state.activePreset == p,
                    onClick = { state.applyPreset(p) },
                    onLongClick = { editPreset = p },
                    description = "${stylePresetLabel(p, s)}。${s.presetLongPressHint}"
                )
            }
        }

        // 常用宽度（长按修改）
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(s.quickWidthHint, color = AppColors.TextMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            WidthPill(s.widthOriginal) { state.applyOriginalWidth() }
            Spacer(Modifier.width(6.dp))
            WidthPill("${state.quickWidth1.value} ${s.columnsUnit}") { state.applyQuickWidth(1) }
            Spacer(Modifier.width(6.dp))
            WidthPill("${state.quickWidth2.value} ${s.columnsUnit}") { state.applyQuickWidth(2) }
        }
        // 长按改预设值的隐藏入口：说明文字可点也可长按
        Text("(${s.columnsUnit}: 1=${state.quickWidth1.value} · 2=${state.quickWidth2.value})",
            color = AppColors.TextDisabled, fontSize = 10.sp,
            modifier = Modifier.combinedClickable(
                onClick = { editWidthSlot = 1 },
                onLongClick = { editWidthSlot = 2 }
            ))

        val o = state.options

        // 字符宽度（数值可点输入）
        ValueSlider(
            label = s.charWidth,
            valueText = "${o.charLineWidth} ${s.columnsUnit}",
            value = o.charLineWidth.toFloat(), min = minW.toFloat(), max = maxW.toFloat(),
            onValue = { v -> state.updateOptions { cfg -> cfg.copy(charLineWidth = v.toInt()) } },
            onValueClick = { editNumber = NumberEdit.CharWidth(o.charLineWidth) }
        )

        // 原图彩色填充（数值可点输入）
        ValueSlider(
            label = s.colorFill,
            valueText = "${(o.colorFillRate * 100).toInt()}%",
            value = o.colorFillRate, min = 0f, max = 1f,
            onValue = { state.updateOptions { cfg -> cfg.copy(colorFillRate = it) } },
            onValueClick = { editNumber = NumberEdit.ColorFill((o.colorFillRate * 100).toInt()) },
            caption = s.colorFillHint
        )

        DividerRow()

        // 开关 1：只保留色块
        SwitchBlock(
            title = s.blocksOnly, subtitle = s.blocksOnlySub,
            checked = o.blocksOnly,
            onChecked = { state.updateOptions { cfg -> cfg.copy(blocksOnly = it) } }
        )

        // 开关 2：PC-98 画风
        SwitchBlock(
            title = s.pc98Palette, subtitle = s.pc98Sub,
            checked = o.pc98Palette,
            onChecked = { state.updateOptions { cfg -> cfg.copy(pc98Palette = it) } }
        )

        // 条件区：仅 PC-98 开启显示
        AnimatedVisibility(
            visible = o.pc98Palette,
            enter = expandVertically(), exit = shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(s.ditherTitle, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(s.ditherSub, color = AppColors.TextMuted, fontSize = 12.sp)
                FadingRow {
                    DitherFamily.entries.forEach { fam ->
                        val algo = state.ditherChoice[fam] ?: fam.representative
                        SelectableChip(
                            label = ditherLabel(algo),
                            selected = o.dither == algo,
                            onClick = {
                                state.ditherChoice[fam] = algo
                                state.updateOptions { cfg -> cfg.copy(dither = algo) }
                            },
                            onLongClick = { if (fam.algorithms.size > 1) ditherMenuFamily = fam },
                            description = "${ditherLabel(algo)}。长按选择同族其它算法"
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(s.paletteHint, color = AppColors.TextMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.autoLabel, color = AppColors.Green, fontSize = 14.sp,
                        modifier = Modifier.combinedClickable(onClick = {
                            state.updateOptions { cfg -> cfg.copy(customPalette = null) }
                            state.showToast("调色板：自动")
                        }))
                    Spacer(Modifier.weight(1f))
                    Text(s.paletteButton, color = AppColors.Green, fontSize = 14.sp,
                        modifier = Modifier.combinedClickable(onClick = { showPalette = true }))
                }
            }
        }

        DividerRow()

        // 灰置禁用区：仅色块开启时，字符相关开关不可用
        val charDisabled = o.blocksOnly
        DisabledBlock(disabled = charDisabled, reason = s.disabledByBlocksOnly) {
            SwitchBlock(s.reverseChar, s.reverseCharSub, o.reverseChar,
                { state.updateOptions { cfg -> cfg.copy(reverseChar = it) } }, enabled = !charDisabled)
            SwitchBlock(s.reverseColor, s.reverseColorSub, o.reverseColor,
                { state.updateOptions { cfg -> cfg.copy(reverseColor = it) } }, enabled = !charDisabled)
            SwitchBlock(s.keepImageColor, s.keepImageColorSub, o.keepImageColor,
                { state.updateOptions { cfg -> cfg.copy(keepImageColor = it) } }, enabled = !charDisabled)
            SwitchBlock(s.monospace, s.monospaceSub, o.useMonospaceFont,
                { state.updateOptions { cfg -> cfg.copy(useMonospaceFont = it) } }, enabled = !charDisabled)
        }

        DividerRow()

        // 文本预览（HTML）
        SwitchBlock(s.textPreview + "（HTML）", s.textPreviewHtmlSub, state.previewTextMode,
            { state.previewTextMode = it })

        DividerRow()

        // 其它设置：输出格式 / 预览背景 / 语言（桌面端必要，但视觉风格统一）
        SectionCaption(s.queueSettings)
        SectionCaption(s.outputFormat)
        SegmentedControl(items = OutputFormat.entries, selected = state.outputFormat,
            label = { it.name }) { state.outputFormat = it }
        SectionCaption(s.previewBackground)
        SegmentedControl(items = PreviewBackground.entries, selected = state.previewBackground,
            label = { when (it) {
                PreviewBackground.PureBlack -> s.bgPureBlack
                PreviewBackground.DarkBlack -> s.bgDarkBlack
                PreviewBackground.White -> s.bgWhite
                PreviewBackground.Transparent -> s.bgTransparent
            } }) { state.previewBackground = it }
        SectionCaption(s.language)
        SegmentedControl(items = UiLang.entries, selected = state.lang,
            label = { it.display }) { state.lang = it }
    }

    // 弹窗层
    editPreset?.let { p ->
        val cur = state.presetOverrides[p]
        val base = p.applyTo(com.dragonxash.asciiconverter.core.AsciiArtOptions())
        NumberPairDialog(
            title = s.editPresetParams, hint = s.presetParamHint,
            initialA = (cur?.charWidth ?: base.charLineWidth),
            initialB = ((cur?.colorFill ?: base.colorFillRate) * 100).toInt(),
            aLabel = s.charWidth, bLabel = s.colorFill,
            minA = minW, maxA = maxW, minB = 0, maxB = 100,
            onConfirm = { a, b ->
                state.presetOverrides[p] = AppState.PresetParams(a, b / 100f)
                state.applyPreset(p)
            }, onDismiss = { editPreset = null }
        )
    }
    editWidthSlot?.let { slot ->
        NumberDialog(
            title = if (slot == 1) s.widthCustom1 else s.widthCustom2, hint = "${minW}-${maxW}",
            initial = if (slot == 1) state.quickWidth1.value else state.quickWidth2.value,
            min = minW, max = maxW,
            onConfirm = { state.setQuickWidth(slot, it) }, onDismiss = { editWidthSlot = null }
        )
    }
    editNumber?.let { e ->
        when (e) {
            is NumberEdit.ColorFill -> NumberDialog(
                title = s.colorFill, hint = "${s.colorFillHint} (0-100)",
                initial = e.value, min = 0, max = 100,
                onConfirm = { state.updateOptions { cfg -> cfg.copy(colorFillRate = it / 100f) } },
                onDismiss = { editNumber = null }
            )
            is NumberEdit.CharWidth -> NumberDialog(
                title = s.charWidth, hint = "${minW}-${maxW}",
                initial = e.value, min = minW, max = maxW,
                onConfirm = { state.updateOptions { cfg -> cfg.copy(charLineWidth = it) } },
                onDismiss = { editNumber = null }
            )
        }
    }
    if (showPalette) PaletteDialog(state) { showPalette = false }
    ditherMenuFamily?.let { fam ->
        DitherFamilyMenu(fam, state) { ditherMenuFamily = null }
    }
}

sealed class NumberEdit {
    data class ColorFill(val value: Int) : NumberEdit()
    data class CharWidth(val value: Int) : NumberEdit()
}

@Composable
private fun SectionCaption(text: String) {
    Text(text, color = AppColors.TextMuted, fontSize = 12.sp)
}

@Composable
private fun DividerRow() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.Divider))
}

/** 两端淡出渐隐的可横滑芯片行。 */
@Composable
private fun FadingRow(content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
        // 两端渐隐遮罩（深蓝黑背景）
        Box(Modifier.align(Alignment.CenterStart).width(18.dp).fillMaxHeight()
            .background(Brush.horizontalGradient(listOf(AppColors.Bg, Color.Transparent))))
        Box(Modifier.align(Alignment.CenterEnd).width(18.dp).fillMaxHeight()
            .background(Brush.horizontalGradient(listOf(Color.Transparent, AppColors.Bg))))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectableChip(
    label: String, selected: Boolean, onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null, description: String = label
) {
    val bg = if (selected) AppColors.ChipOnBg else AppColors.ChipOffBg
    val fg = if (selected) AppColors.GreenSoft else Color.White
    Text(
        label,
        color = fg, fontSize = 13.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { contentDescription = description }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WidthPill(label: String, onClick: () -> Unit) {
    Text(label, color = Color.White, fontSize = 12.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(AppColors.ChipOffBg)
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp))
}

/** 标签 + 绿色数值（可点） + 滑杆 + 可选副提示。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ValueSlider(
    label: String, valueText: String, value: Float, min: Float, max: Float,
    onValue: (Float) -> Unit, onValueClick: (() -> Unit)? = null, caption: String? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Text(valueText, color = AppColors.Green, fontSize = 15.sp,
                modifier = if (onValueClick != null) Modifier.combinedClickable(onClick = onValueClick)
                           else Modifier)
        }
        Slider(
            value = value.coerceIn(min, max), valueRange = min..max,
            onValueChange = onValue,
            colors = SliderDefaults.colors(
                thumbColor = AppColors.Green,
                activeTrackColor = AppColors.Green,
                inactiveTrackColor = AppColors.Track
            )
        )
        caption?.let { Text(it, color = AppColors.TextMuted, fontSize = 11.sp) }
    }
}

@Composable
private fun SwitchBlock(
    title: String, subtitle: String, checked: Boolean,
    onChecked: (Boolean) -> Unit, enabled: Boolean = true
) {
    val modifier = if (enabled) Modifier else Modifier.alpha(0.42f)
    Row(
        modifier = modifier.fillMaxWidth()
            .semantics { if (!enabled) disabled() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = AppColors.TextMuted, fontSize = 11.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked, onCheckedChange = { if (enabled) onChecked(it) },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AppColors.Green,
                checkedTrackColor = AppColors.ChipOnBg,
                uncheckedThumbColor = AppColors.TextMuted,
                uncheckedTrackColor = AppColors.Track
            )
        )
    }
}

@Composable
private fun DisabledBlock(disabled: Boolean, reason: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.semantics {
            if (disabled) contentDescription = reason
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

// 文案映射：与手机端预设标题一致
private fun stylePresetLabel(p: Preset, s: Strings.S): String = when (p) {
    Preset.Terminal -> "终端绿"
    Preset.Newspaper -> s.newspaper
    Preset.FullColor -> s.fullColor
    Preset.Minimal -> s.minimal
    Preset.DeepSea -> s.deepSea
    Preset.Pc98 -> s.pc98
    Preset.Colorful -> s.colorful
    Preset.Custom -> s.custom
}

private fun ditherLabel(m: DitherMode): String = when (m) {
    DitherMode.None -> "不抖动"
    DitherMode.Bayer2 -> "有序抖动·Bayer 2×2"
    DitherMode.Bayer4 -> "有序抖动·Bayer 4×4"
    DitherMode.Ordered -> "有序抖动·Bayer 8×8"
    DitherMode.Bayer16 -> "有序抖动·Bayer 16×16"
    DitherMode.Clustered -> "有序抖动·聚点"
    DitherMode.Diffuse -> "误差扩散·Floyd–Steinberg"
    DitherMode.Atkinson -> "误差扩散·Atkinson"
    DitherMode.Stucki -> "误差扩散·Stucki"
    DitherMode.Burkes -> "误差扩散·Burkes"
    DitherMode.SierraLite -> "误差扩散·Sierra Lite"
    DitherMode.Jjn -> "误差扩散·J JN"
    DitherMode.BlueNoise -> "噪声·蓝噪声"
    DitherMode.WhiteNoise -> "噪声·白噪声"
}
