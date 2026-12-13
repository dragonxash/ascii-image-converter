package com.dragonxash.asciiconverter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dragonxash.asciiconverter.core.DitherFamily
import com.dragonxash.asciiconverter.core.DitherMode
import java.awt.Color as AwtColor
import javax.swing.JColorChooser

@Composable
private fun DialogFrame(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = Color.White, fontSize = 18.sp) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content) },
        confirmButton = {},
        dismissButton = {},
        containerColor = AppColors.BgElevated,
        titleContentColor = Color.White,
        textContentColor = AppColors.TextPrimary
    )
}

@Composable
private fun DialogButtons(onConfirm: () -> Unit, onDismiss: () -> Unit, s: Strings.S) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) { Text(s.cancel, color = AppColors.TextMuted) }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onConfirm,
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Green, contentColor = Color(0xFF04140A))) {
            Text(s.apply)
        }
    }
}

/** 单个数字输入弹窗。 */
@Composable
fun NumberDialog(
    title: String, hint: String, initial: Int, min: Int, max: Int,
    onConfirm: (Int) -> Unit, onDismiss: () -> Unit
) {
    val s = Strings[UiLang.Chinese]
    var text by remember { mutableStateOf(initial.toString()) }
    val parsed = text.toIntOrNull()
    val error = parsed == null || parsed < min || parsed > max
    DialogFrame(title, onDismiss) {
        Text(hint, color = AppColors.TextMuted, fontSize = 12.sp)
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = error,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = AppColors.Green, unfocusedBorderColor = AppColors.Divider
            ),
            modifier = Modifier.fillMaxWidth()
        )
        if (error) Text("请输入 $min - $max 之间的整数", color = Color(0xFFF87171), fontSize = 11.sp)
        DialogButtons(onConfirm = { parsed?.let { onConfirm(it.coerceIn(min, max)) } }, onDismiss = onDismiss, s = s)
    }
}

/** 两个数字输入（长按预设改参数：字符宽度 + 彩色填充）。 */
@Composable
fun NumberPairDialog(
    title: String, hint: String,
    initialA: Int, initialB: Int,
    aLabel: String, bLabel: String,
    minA: Int, maxA: Int, minB: Int, maxB: Int,
    onConfirm: (Int, Int) -> Unit, onDismiss: () -> Unit
) {
    val s = Strings[UiLang.Chinese]
    var aText by remember { mutableStateOf(initialA.toString()) }
    var bText by remember { mutableStateOf(initialB.toString()) }
    val a = aText.toIntOrNull()
    val b = bText.toIntOrNull()
    val error = a == null || a < minA || a > maxA || b == null || b < minB || b > maxB
    DialogFrame(title, onDismiss) {
        Text(hint, color = AppColors.TextMuted, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(aLabel, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            OutlinedTextField(value = aText, onValueChange = { aText = it }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = AppColors.Green, unfocusedBorderColor = AppColors.Divider),
                modifier = Modifier.width(110.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(bLabel + " (%)", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            OutlinedTextField(value = bText, onValueChange = { bText = it }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = AppColors.Green, unfocusedBorderColor = AppColors.Divider),
                modifier = Modifier.width(110.dp))
        }
        if (error) Text("数值超出范围", color = Color(0xFFF87171), fontSize = 11.sp)
        DialogButtons(onConfirm = {
            if (a != null && b != null) onConfirm(a.coerceIn(minA, maxA), b.coerceIn(minB, maxB))
        }, onDismiss = onDismiss, s = s)
    }
}

/** 调色板：16 色块，点击用 JColorChooser 改色；确定写回 customPalette。 */
@Composable
fun PaletteDialog(state: AppState, onDismiss: () -> Unit) {
    val s = Strings[UiLang.Chinese]
    val base = state.options.customPalette ?: autoPalette(state)
    val editing = remember { mutableStateListOf<Int>().apply { addAll(base) } }
    DialogFrame(s.paletteButton, onDismiss) {
        Text("16 色 · 点击色块修改", color = AppColors.TextMuted, fontSize = 12.sp)
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.height(220.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(16) { idx ->
                val argb = editing.getOrElse(idx) { 0xFF000000.toInt() }
                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(argb))
                        .border(1.dp, AppColors.Divider, RoundedCornerShape(6.dp))
                        .clickable {
                            val initial = AwtColor(argb)
                            val chosen = JColorChooser.showDialog(null, "选择颜色 #${idx + 1}", initial)
                            if (chosen != null) editing[idx] = chosen.rgb or 0xFF000000.toInt()
                        }
                )
            }
        }
        Row {
            TextButton(onClick = {
                state.updateOptions { it.copy(customPalette = null) }
                onDismiss()
            }) { Text(s.autoLabel, color = AppColors.Green) }
        }
        DialogButtons(
            onConfirm = { state.updateOptions { it.copy(customPalette = editing.take(16)) }; onDismiss() },
            onDismiss = onDismiss, s = s
        )
    }
}

/** 起始色：默认 PC-98 风格 16 色。 */
@Suppress("UNUSED_PARAMETER")
private fun autoPalette(state: AppState): List<Int> = listOf(
        0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF880000.toInt(), 0xFF00AA00.toInt(),
        0xFF0000AA.toInt(), 0xFF888800.toInt(), 0xFF880088.toInt(), 0xFF008888.toInt(),
        0xFFAAAAAA.toInt(), 0xFF444444.toInt(), 0xFFFF5555.toInt(), 0xFF55FF55.toInt(),
        0xFF5555FF.toInt(), 0xFFFFFF55.toInt(), 0xFFFF55FF.toInt(), 0xFF55FFFF.toInt()
    )

/** 长按抖动族芯片：弹出族内算法单选菜单。 */
@Composable
fun DitherFamilyMenu(family: DitherFamily, state: AppState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择算法", color = Color.White) },
        text = {
            Column {
                family.algorithms.forEach { algo ->
                    Text(
                        ditherLabelPublic(algo),
                        color = if (state.options.dither == algo) AppColors.Green else Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                state.ditherChoice[family] = algo
                                state.updateOptions { it.copy(dither = algo) }
                                onDismiss()
                            }
                            .padding(vertical = 8.dp)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        containerColor = AppColors.BgElevated
    )
}

private fun ditherLabelPublic(m: DitherMode): String = when (m) {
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
