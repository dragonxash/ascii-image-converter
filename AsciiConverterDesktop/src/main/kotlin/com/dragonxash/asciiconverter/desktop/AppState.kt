package com.dragonxash.asciiconverter.desktop

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dragonxash.asciiconverter.core.AnsiText
import com.dragonxash.asciiconverter.core.AnsiTextFormat
import com.dragonxash.asciiconverter.core.AsciiArtConverter
import com.dragonxash.asciiconverter.core.AsciiArtOptions
import com.dragonxash.asciiconverter.core.AsciiArtResult
import com.dragonxash.asciiconverter.core.AspFormat
import com.dragonxash.asciiconverter.core.DitherFamily
import com.dragonxash.asciiconverter.core.DitherMode
import com.dragonxash.asciiconverter.core.OutputFormat
import com.dragonxash.asciiconverter.core.Preset
import com.dragonxash.asciiconverter.core.PreviewBackground
import com.dragonxash.asciiconverter.core.StyleMarker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 桌面版界面语言。 */
enum class UiLang(val display: String) { Chinese("中文"), English("English"), Japanese("日本語") }

/** 文本预览的着色模式。 */
enum class TextPreviewColor { Plain, Sixteen, TrueColor }

/**
 * 全局界面状态：持有源图/导入文本、转换参数、结果，负责后台转换、导入识别、批量、伪装。
 *
 * 与手机端一一对齐：
 * - [importedText]/[importedRawText]：文字源（剥标记正文 / 带标记原文）
 * - [previewBackground]：全局预览背景（图片+文本共用），切预设时按推荐联动
 * - [zoom]：图片预览缩放（0.25..16）
 * - 批量与伪装各自在 BatchState / DisguiseState 里（见对应文件）
 */
class AppState(private val scope: CoroutineScope) {
    var sourceFile by mutableStateOf<File?>(null)
    var sourceBitmap by mutableStateOf<Bitmap?>(null)
    /** 源图顺时针旋转角度（0/90/180/270），换图/导入文字归零。 */
    var rotation by mutableStateOf(0)
    var result by mutableStateOf<AsciiArtResult?>(null)
    var options by mutableStateOf(Preset.Terminal.applyTo(AsciiArtOptions()))
    var activePreset by mutableStateOf<Preset>(Preset.Terminal)
    var outputFormat by mutableStateOf(OutputFormat.Png)
    var lang by mutableStateOf(UiLang.Chinese)

    var previewTextMode by mutableStateOf(false)   // false=图片预览, true=文本预览
    var textColorMode by mutableStateOf(TextPreviewColor.TrueColor)
    var previewBackground by mutableStateOf(PreviewBackground.default)
    var zoom by mutableStateOf(DesktopPrefs.previewZoom())
    var status by mutableStateOf("就绪")
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)

    // 文字源
    var importedText by mutableStateOf<String?>(null)
    var importedRawText by mutableStateOf<String?>(null)
    var sourceIsText by mutableStateOf(false)
    var importOutputWidth by mutableStateOf(1200)

    // 导出文本格式：TXT / ASP
    enum class TextExportFormat { Txt, Asp }
    var textExportFormat by mutableStateOf(TextExportFormat.Txt)

    private var convertJob: Job? = null

    // ---- 样式设置页（手机端同款） ----

    /** 常用宽度两个槽位（出厂值：终端 120 / PC-98 320），落盘不丢。 */
    val quickWidth1 = mutableStateOf(DesktopPrefs.quickWidth(1))
    val quickWidth2 = mutableStateOf(DesktopPrefs.quickWidth(2))

    /** 抖动族内当前选中的具体算法（长按族芯片切换成员）。 */
    val ditherChoice = mutableStateMapOf<DitherFamily, DitherMode>().apply {
        DitherFamily.entries.forEach { this[it] = it.representative }
    }

    /** 长按预设芯片改出来的参数覆盖（只改字符宽度/彩色填充）。 */
    data class PresetParams(val charWidth: Int, val colorFill: Float)
    val presetOverrides = mutableStateMapOf<Preset, PresetParams>()

    fun setQuickWidth(slot: Int, width: Int) {
        val w = width.coerceIn(
            com.dragonxash.asciiconverter.core.AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
            com.dragonxash.asciiconverter.core.AsciiArtConverter.MAX_CHAR_LINE_WIDTH
        )
        DesktopPrefs.setQuickWidth(slot, w)
        if (slot == 1) quickWidth1.value = w else quickWidth2.value = w
    }

    fun applyQuickWidth(slot: Int) {
        val w = if (slot == 1) quickWidth1.value else quickWidth2.value
        updateOptions { it.copy(charLineWidth = w) }
    }

    /** 原始大小：取当前图的最大可用列数（超出会提示）。 */
    fun applyOriginalWidth() {
        val target = maxUsefulColumnsNow()
        if (target <= 0) {
            showToast("请先打开图片")
            return
        }
        updateOptions { it.copy(charLineWidth = target) }
        if (target < (sourceBitmap?.width ?: 0)) {
            showToast("字符宽度受内存/原图限制，已设为 $target 列")
        }
    }

    /** 当前原图的最大可用列数；文字源或未打开图返回 0（表示不限制）。 */
    fun maxUsefulColumnsNow(): Int {
        val bmp = sourceBitmap ?: return 0
        return com.dragonxash.asciiconverter.core.AsciiArtConverter.maxUsefulColumns(bmp.width, bmp.height)
    }

    fun showToast(message: String) {
        toast = message
    }

    fun clearToast() { toast = null }

    fun loadImage(file: File) {
        sourceFile = file
        clearTextSource()
        error = null
        scope.launch(Dispatchers.Default) {
            try {
                val bmp = DesktopImageIO.decode(file)
                withContext(Dispatchers.Main) {
                    sourceBitmap = bmp
                    rotation = 0 // 新图从原始方向开始
                    status = "${file.name}  ${bmp.width}×${bmp.height}"
                    requestConvert()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    error = "打开失败：${e.message}"
                    status = "打开失败"
                }
            }
        }
    }

    fun applyPreset(preset: Preset) {
        activePreset = preset
        var applied = preset.applyTo(options)
        presetOverrides[preset]?.let { p ->
            applied = applied.copy(charLineWidth = p.charWidth, colorFillRate = p.colorFill)
        }
        // 抖动族选择记忆：用该族当前选中的具体算法覆盖预设代表值
        val fam = DitherFamily.of(applied.dither)
        ditherChoice[fam]?.let { applied = applied.copy(dither = it) }
        options = applied
        // 切预设联动背景：报纸白底，其余纯黑
        previewBackground = PreviewBackground.recommendedFor(preset)
        requestConvert()
    }

    /** 改了任一参数，手动把预设标记为 Custom 由调用方负责。 */
    fun updateOptions(transform: (AsciiArtOptions) -> AsciiArtOptions) {
        options = transform(options)
        activePreset = Preset.detect(options)
        requestConvert()
    }

    /**
     * 顺时针旋转源图 90°（四次回到原位）。旋转作用在源图上、会重新转换，
     * 因此字符画内容与导出方向一致。文字源无旋转概念，忽略。
     */
    fun rotateSource() {
        val bmp = sourceBitmap
        if (bmp == null || sourceIsText) {
            showToast("请先打开图片")
            return
        }
        val next = (rotation + 90) % 360
        sourceBitmap = DesktopImageIO.rotate(bmp, 90)
        rotation = next
        showToast("已旋转 $next°")
        requestConvert(0L)
    }

    /** 缩放后记住倍数，重启 / 换图直接恢复；复位角标写回 1× 等于清除记忆。 */
    fun zoomIn() { applyZoom((zoom * 1.25f).coerceAtMost(16f)) }
    fun zoomOut() { applyZoom((zoom / 1.25f).coerceAtLeast(0.25f)) }
    fun resetZoom() { applyZoom(1f) }

    // 不叫 setZoom：zoom 是 var 属性，Kotlin 已生成同签名的 setter，会撞 JVM 签名
    private fun applyZoom(value: Float) {
        zoom = value
        DesktopPrefs.setPreviewZoom(value)
    }

    /** 换了一批内容后恢复上次记住的倍数，不再强制回 1×。 */
    private fun restoreZoom() {
        zoom = DesktopPrefs.previewZoom()
    }

    /** 防抖触发转换。图片源走 convert，文字源走 importText。 */
    fun requestConvert(delayMs: Long = 60L) {
        convertJob?.cancel()
        convertJob = scope.launch {
            delay(delayMs)
            if (sourceIsText) {
                val text = importedText
                if (text != null) doImportRender(text)
                return@launch
            }
            val bmp = sourceBitmap ?: return@launch
            busy = true
            val snapshot = options
            val converted = withContext(Dispatchers.Default) {
                AsciiArtConverter.convert(bmp, snapshot, needText = true)
            }
            result = converted
            busy = false
            status = "${converted.columns}×${converted.rows}  ${converted.charCount} 字符"
        }
    }

    private suspend fun doImportRender(text: String) {
        busy = true
        try {
            val width = importOutputWidth
            val snapshot = options
            val rendered = withContext(Dispatchers.Default) {
                AsciiArtConverter.importText(text, snapshot, width)
            }
            result = rendered
            status = "文字 ${rendered.columns}×${rendered.rows}  ${rendered.charCount} 字符"
        } catch (e: Exception) {
            error = "文字渲染失败：${e.message}"
            status = "渲染失败"
        } finally {
            busy = false
        }
    }

    /**
     * 导入文字：优先读 StyleMarker 标记，读不到按 ANSI 特征自动识别格式并切视觉预设。
     * @return 实际生效的风格（供提示语用）
     */
    fun applyImportedText(text: String): StyleMarker.Mark {
        val (mark, cleanText) = StyleMarker.resolve(text)
        // Custom 的 applyTo 原样返回，套上去等于没动，无需特判
        options = mark.preset.applyTo(options)
        activePreset = mark.preset
        previewBackground = PreviewBackground.recommendedFor(mark.preset)

        importedText = cleanText
        importedRawText = text
        sourceIsText = true
        sourceFile = null
        sourceBitmap = null
        rotation = 0              // 文字源没有旋转概念
        previewTextMode = false   // 导入的目的是看图
        restoreZoom()
        requestConvert(0L)
        return mark
    }

    /** 清空文字源，回到图片模式。 */
    fun clearTextSource() {
        importedText = null
        importedRawText = null
        sourceIsText = false
    }

    /** 当前文本预览要显示的文字（按所选着色模式编码）。 */
    fun previewText(): String {
        val r = result ?: return ""
        val grid = r.grid
        if (grid == null) return r.text.orEmpty()
        return AnsiText.encode(grid, when (textColorMode) {
            TextPreviewColor.Plain -> AnsiTextFormat.Plain
            TextPreviewColor.Sixteen -> AnsiTextFormat.Palette16
            TextPreviewColor.TrueColor -> AnsiTextFormat.TrueColor
        })
    }

    /** 导出文本正文：埋风格标记，供再次导入自动识别。 */
    fun textForExport(): String {
        val r = result ?: return ""
        val raw = r.text.orEmpty()
        val format = AnsiText.detectFormat(raw)
        return StyleMarker.embed(raw, activePreset, format)
    }

    /** 生成 ASP 字节（用导出正文 + 字符宽度）。 */
    fun encodeAsp(): ByteArray? {
        val r = result ?: return null
        val raw = r.text.orEmpty()
        val format = AnsiText.detectFormat(raw)
        val body = StyleMarker.embed(raw, activePreset, format)
        return AspFormat.encode(body, r.columns).bytes
    }
}
