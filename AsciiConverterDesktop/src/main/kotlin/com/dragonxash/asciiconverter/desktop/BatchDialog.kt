package com.dragonxash.asciiconverter.desktop

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import com.dragonxash.asciiconverter.core.AsciiArtConverter
import com.dragonxash.asciiconverter.core.AsciiArtOptions
import com.dragonxash.asciiconverter.core.AsciiArtResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 批量转换对话框：多选图片 → 用主界面当前参数逐张转换 → 全部导出到指定目录。
 * 与手机端 BatchActivity 等价，AWT 多选文件对话框替代 Android 照片选择器。
 */
@Composable
fun BatchDialog(state: AppState, onClose: () -> Unit) {
    val s = Strings[state.lang]
    val scope = rememberCoroutineScope()
    val dlgState = rememberDialogState(position = WindowPosition.Aligned(Alignment.Center), width = 820.dp, height = 680.dp)

    class Item(val name: String, val file: File) {
        var status by mutableStateOf(s.batchPending)
        var result: AsciiArtResult? = null
        var failed by mutableStateOf(false)
        var thumb by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    val items = remember { mutableStateListOf<Item>() }
    var converting by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }

    fun addImages() {
        val files = FilePickers.openMultiple(s.batchAdd, "png", "jpg", "jpeg", "bmp", "webp", "gif")
        for (f in files) {
            if (items.size >= 50) break
            if (items.any { it.file.absolutePath == f.absolutePath }) continue
            items.add(Item(f.name, f))
        }
    }

    fun startConvert() {
        if (converting || items.isEmpty()) return
        converting = true
        val optionsSnapshot = state.options.copy()
        scope.launch {
            val total = items.size
            for (i in items.indices) {
                val item = items[i]
                progress = "${i + 1}/$total"
                item.status = s.batchConverting
                try {
                    val bmp = withContext(Dispatchers.IO) { DesktopImageIO.decode(item.file) }
                    val r = withContext(Dispatchers.Default) {
                        AsciiArtConverter.convert(bmp, optionsSnapshot, needText = false)
                    }
                    item.result = r
                    item.status = "${s.batchDone} ${r.columns}×${r.rows}"
                    item.thumb = withContext(Dispatchers.Default) { r.bitmap.toComposeImage() }
                } catch (e: Exception) {
                    item.failed = true
                    item.status = "${s.batchFailed} ${e.message ?: ""}"
                }
            }
            converting = false
            progress = ""
        }
    }

    fun exportAll() {
        val done = items.filter { it.result != null }
        if (done.isEmpty()) return
        val dir = FilePickers.directory(s.batchExport) ?: return
        val ext = DesktopImageIO.extension(state.outputFormat)
        scope.launch {
            var saved = 0
            for (item in done) {
                try {
                    val out = File(dir, "${item.file.nameWithoutExtension}_ascii.$ext")
                    withContext(Dispatchers.IO) {
                        FileOutputStream(out).use { DesktopImageIO.write(item.result!!.bitmap, state.outputFormat, it) }
                    }
                    saved++
                } catch (_: Exception) { }
            }
            state.showToast("${s.batchSaved} $saved")
        }
    }

    DialogWindow(onCloseRequest = onClose, state = dlgState, title = s.batch) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { addImages() }) { Text(s.batchAdd) }
                    Button(onClick = { startConvert() }, enabled = items.isNotEmpty() && !converting) { Text(s.batchStart) }
                    Button(onClick = { exportAll() }, enabled = items.any { it.result != null }) { Text(s.batchExport) }
                    OutlinedButton(onClick = { items.clear() }) { Text(s.batchClear) }
                    if (progress.isNotEmpty()) Text(progress, color = MaterialTheme.colorScheme.primary)
                }

                if (items.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(s.batchEmpty, color = Color(0xFF888888))
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(items) { _, item ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                val thumb = item.thumb
                                if (thumb != null) {
                                    Image(thumb, contentDescription = null, modifier = Modifier.size(56.dp))
                                } else {
                                    Box(modifier = Modifier.size(56.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(item.status, style = MaterialTheme.typography.bodySmall,
                                        color = if (item.failed) Color(0xFFFF7A7A) else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.align(Alignment.End)) {
                    OutlinedButton(onClick = onClose) { Text(s.close) }
                }
            }
        }
    }
}
