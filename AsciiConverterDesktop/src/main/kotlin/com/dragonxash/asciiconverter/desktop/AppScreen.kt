package com.dragonxash.asciiconverter.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dragonxash.asciiconverter.core.DitherMode
import com.dragonxash.asciiconverter.core.OutputFormat
import com.dragonxash.asciiconverter.core.Preset
import com.dragonxash.asciiconverter.core.PreviewBackground
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream

@Composable
fun AppScreen(state: AppState, scope: CoroutineScope) {
    val s = Strings[state.lang]
    var exportBusy by remember { mutableStateOf(false) }

    var showImport by remember { mutableStateOf(false) }
    var showDisguise by remember { mutableStateOf(false) }
    var batchDialog by remember { mutableStateOf(false) }
    var textOutputExpanded by remember { mutableStateOf(false) }

    val previewImage = remember(state.result) { state.result?.bitmap?.toComposeImage() }

    // Toast（全局）
    state.toast?.let { msg ->
        LaunchedEffect(msg) {
            delay(2500)
            state.clearToast()
        }
    }

    AppTheme {
        Row(modifier = Modifier.fillMaxSize().background(AppColors.Bg)) {
            // 左侧：照搬手机端的样式设置页
            StyleSettings(state)

            // 右侧预览区
            Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 功能入口
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        FilePickers.open(s.selectImage, "png", "jpg", "jpeg", "bmp", "webp", "gif")?.let { state.loadImage(it) }
                    }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Green, contentColor = Color(0xFF04140A))) {
                        Text(s.openImage, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { showImport = true }, modifier = Modifier.weight(1f)) { Text(s.importText, fontSize = 12.sp) }
                    OutlinedButton(onClick = { showDisguise = true }, modifier = Modifier.weight(1f)) { Text(s.disguise, fontSize = 12.sp) }
                    OutlinedButton(onClick = { batchDialog = true }, modifier = Modifier.weight(1f)) { Text(s.batch, fontSize = 12.sp) }
                }
                val srcName = if (state.sourceIsText) "文字源" else state.sourceFile?.name
                if (srcName != null) Text(srcName, color = AppColors.TextMuted, fontSize = 12.sp)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (state.busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    // 旋转源图 90°（含角度提示，四次回到原位）；文字源点了会提示先开图
                    OutlinedButton(
                        onClick = { state.rotateSource() },
                        modifier = Modifier.height(32.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text(if (state.rotation == 0) "↻ 旋转" else "↻ ${state.rotation}°", fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    SegmentedControl(items = listOf(false, true), selected = state.previewTextMode,
                        label = { if (it) s.textPreview else s.imagePreview }) { state.previewTextMode = it }
                }

                // 缩放控制（图片预览）
                if (!state.previewTextMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${(state.zoom * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(52.dp))
                        OutlinedButton(onClick = { state.zoomOut() }, modifier = Modifier.size(40.dp), contentPadding = PaddingValues(0.dp)) { Text("−") }
                        Spacer(Modifier.width(4.dp))
                        OutlinedButton(onClick = { state.zoomIn() }, modifier = Modifier.size(40.dp), contentPadding = PaddingValues(0.dp)) { Text("+") }
                        Spacer(Modifier.width(4.dp))
                        OutlinedButton(onClick = { state.resetZoom() }) { Text(s.resetZoom, fontSize = 12.sp) }
                    }
                }

                // 文本着色模式（仅文本预览）
                if (state.previewTextMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.textColor, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.width(8.dp))
                        SegmentedControl(items = TextPreviewColor.entries, selected = state.textColorMode,
                            label = { when (it) {
                                TextPreviewColor.Plain -> s.colorPlain
                                TextPreviewColor.Sixteen -> s.color16
                                TextPreviewColor.TrueColor -> s.colorTrue
                            } }) { state.textColorMode = it }
                    }
                }

                // 预览画布
                Box(
                    modifier = Modifier.fillMaxSize().weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(previewBgColor(state.previewBackground))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.result == null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(s.noImage, style = MaterialTheme.typography.titleMedium, color = Color(0xFF8B949E))
                            Spacer(Modifier.height(8.dp))
                            Text(s.noImageHint, color = Color(0xFF6E7681), fontSize = 13.sp)
                        }
                    } else if (state.previewTextMode) {
                        TextPreviewPane(state)
                    } else if (previewImage != null) {
                        ZoomableImage(previewImage, state.zoom)
                    }
                }

                // 导出按钮
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        exportBusy = true
                        val r = state.result
                        if (r == null) { exportBusy = false; return@Button }
                        val ext = DesktopImageIO.extension(state.outputFormat)
                        FilePickers.save(s.saveAs, "ascii.$ext", ext)?.let { file ->
                            scope.launch(Dispatchers.Default) {
                                try {
                                    FileOutputStream(file).use { DesktopImageIO.write(r.bitmap, state.outputFormat, it) }
                                    withContext(Dispatchers.Main) { state.showToast(s.exportDone + file.name) }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) { state.showToast(s.exportFail + e.message) }
                                } finally {
                                    withContext(Dispatchers.Main) { exportBusy = false }
                                }
                            }
                        } ?: run { exportBusy = false }
                    }, modifier = Modifier.weight(1f), enabled = !exportBusy && state.result != null) {
                        if (exportBusy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Text("${s.exportImage} (${state.outputFormat.name})", fontSize = 12.sp)
                    }
                    // 文本导出：TXT / ASP 切换
                    Box(modifier = Modifier.weight(1f)) {
                        Button(onClick = { textOutputExpanded = true }, modifier = Modifier.fillMaxWidth(), enabled = state.result != null) {
                            Text("${if (state.textExportFormat == AppState.TextExportFormat.Txt) s.exportTxt else s.exportAsp}", fontSize = 12.sp)
                        }
                        DropdownMenu(expanded = textOutputExpanded, onDismissRequest = { textOutputExpanded = false }) {
                            DropdownMenuItem(text = { Text(s.exportTxt) }, onClick = {
                                textOutputExpanded = false
                                val text = state.textForExport()
                                if (text.isEmpty()) return@DropdownMenuItem
                                FilePickers.save(s.saveAs, "ascii.txt", "txt")?.let { f ->
                                    f.writeText(text, Charsets.UTF_8)
                                    state.showToast(s.exportDone + f.name)
                                }
                            })
                            DropdownMenuItem(text = { Text(s.exportAsp) }, onClick = {
                                textOutputExpanded = false
                                val bytes = state.encodeAsp() ?: return@DropdownMenuItem
                                FilePickers.save(s.saveAs, "ascii.asp", "asp")?.let { f ->
                                    FileOutputStream(f).use { it.write(bytes) }
                                    state.showToast(s.exportDone + f.name)
                                }
                            })
                        }
                    }
                }
            }
        }

        // Toast
        state.toast?.let { msg ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Snackbar(modifier = Modifier.padding(16.dp)) { Text(msg) }
            }
        }
    }

    if (showImport) ImportTextDialog(state) { showImport = false }
    if (showDisguise) DisguiseDialog(state) { showDisguise = false }
    if (batchDialog) BatchDialog(state) { batchDialog = false }
}

/** 图片预览：支持滚轮/拖拽缩放（1..16×），配合外层按钮缩放。 */
@Composable
private fun ZoomableImage(image: androidx.compose.ui.graphics.ImageBitmap, zoom: Float) {
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    Box(modifier = Modifier.fillMaxSize().horizontalScroll(hScroll).verticalScroll(vScroll), contentAlignment = Alignment.Center) {
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom)
        )
    }
}

@Composable
private fun previewBgColor(bg: PreviewBackground): Color = when (bg) {
    PreviewBackground.PureBlack -> Color(0xFF000000)
    PreviewBackground.DarkBlack -> Color(0xFF121212)
    PreviewBackground.White -> Color(0xFFFFFFFF)
    PreviewBackground.Transparent -> Color(0xFF4A4A4A) // 棋盘格简化为中性灰；文本/图片边缘仍可见
}

@Composable
private fun TextPreviewPane(state: AppState) {
    val raw = remember(state.result, state.textColorMode) { state.previewText() }
    // 虚拟滚动：按行解码，LazyColumn 只组合可见行，大文本不卡顿、可选中复制
    val lines = remember(raw) { ansiLineAnnotations(raw) }
    val fg = if (state.previewBackground == PreviewBackground.White) Color(0xFF111111) else Color(0xFFD0D0D0)
    SelectionContainer {
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.fillMaxSize().padding(8.dp)
        ) {
            items(lines.size) { index ->
                val hScroll = rememberScrollState()
                Box(modifier = Modifier.horizontalScroll(hScroll)) {
                    Text(
                        text = lines[index],
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 11.sp,
                        color = fg,
                        softWrap = false,
                        maxLines = 1
                    )
                }
            }
        }
    }
}


