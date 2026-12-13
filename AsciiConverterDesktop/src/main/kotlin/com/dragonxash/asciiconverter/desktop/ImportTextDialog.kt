package com.dragonxash.asciiconverter.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import com.dragonxash.asciiconverter.core.AspFormat
import com.dragonxash.asciiconverter.core.StyleMarker
import java.io.File

/**
 * 文字导入对话框：粘贴字符画文本，或打开 TXT / ASP。
 * 打开时按 StyleMarker 标记 / ANSI 特征自动识别格式并预览识别结果，
 * 点「应用导入」后切到对应视觉预设并渲染成图片。
 */
@Composable
fun ImportTextDialog(state: AppState, onClose: () -> Unit) {
    val s = Strings[state.lang]
    var text by remember { mutableStateOf("") }
    val dlgState = rememberDialogState(position = WindowPosition.Aligned(Alignment.Center), width = 720.dp, height = 560.dp)

    // 实时识别格式（轻量，不渲染）
    val detected by remember(text) {
        mutableStateOf(if (text.isBlank()) null else StyleMarker.resolve(text).first)
    }

    fun openTextFile() {
        val file = FilePickers.open(s.openAsp, "txt", "asp") ?: return
        val raw = try {
            val content = file.readText(Charsets.UTF_8)
            if (file.extension.equals("asp", ignoreCase = true)) {
                AspFormat.decode(content.toByteArray())?.text ?: content
            } else content
        } catch (e: Exception) {
            state.showToast("${s.exportFail}${e.message}")
            return
        }
        text = raw
    }

    DialogWindow(onCloseRequest = onClose, state = dlgState, title = s.importText) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.importHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { openTextFile() }) { Text(s.openAsp) }
                    detected?.let { mark ->
                        val fmtName = when (mark.format) {
                            com.dragonxash.asciiconverter.core.AnsiTextFormat.Plain -> s.colorPlain
                            com.dragonxash.asciiconverter.core.AnsiTextFormat.Palette16 -> s.color16
                            com.dragonxash.asciiconverter.core.AnsiTextFormat.TrueColor -> s.colorTrue
                        }
                        val presetName = presetLabel(mark.preset, s)
                        Text("${s.importAutoStyle}：$fmtName / $presetName",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxSize().weight(1f),
                    label = { Text(s.importText) },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        fontSize = 13.sp
                    )
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    OutlinedButton(onClick = onClose) { Text(s.close) }
                    Button(onClick = {
                        if (text.isBlank()) return@Button
                        val mark = state.applyImportedText(text)
                        val fmtName = when (mark.format) {
                            com.dragonxash.asciiconverter.core.AnsiTextFormat.Plain -> s.colorPlain
                            com.dragonxash.asciiconverter.core.AnsiTextFormat.Palette16 -> s.color16
                            com.dragonxash.asciiconverter.core.AnsiTextFormat.TrueColor -> s.colorTrue
                        }
                        state.showToast("${s.importAutoStyle}：$fmtName / ${presetLabel(mark.preset, s)}")
                        onClose()
                    }, enabled = text.isNotBlank()) { Text(s.importApply) }
                }
            }
        }
    }
}

/** 预设名 → 当前语言文案。 */
internal fun presetLabel(preset: com.dragonxash.asciiconverter.core.Preset, s: Strings.S): String = when (preset) {
    com.dragonxash.asciiconverter.core.Preset.Terminal -> s.terminal
    com.dragonxash.asciiconverter.core.Preset.Newspaper -> s.newspaper
    com.dragonxash.asciiconverter.core.Preset.FullColor -> s.fullColor
    com.dragonxash.asciiconverter.core.Preset.Minimal -> s.minimal
    com.dragonxash.asciiconverter.core.Preset.DeepSea -> s.deepSea
    com.dragonxash.asciiconverter.core.Preset.Pc98 -> s.pc98
    com.dragonxash.asciiconverter.core.Preset.Colorful -> s.colorful
    com.dragonxash.asciiconverter.core.Preset.Custom -> s.custom
}
