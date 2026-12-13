package com.dragonxash.asciiconverter.desktop

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image as SkiaImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.dragonxash.asciiconverter.core.AnsiText
import java.awt.image.BufferedImage

/** 把兼容层 Bitmap 转成 Compose ImageBitmap（经 PNG 字节 + Skia 解码）。 */
fun Bitmap.toComposeImage(): ImageBitmap {
    val bytes = ByteArrayOutputStream().use { out ->
        ImageIO.write(image, "png", out)
        out.toByteArray()
    }
    return SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
}

/** ANSI 转义文本 → Compose AnnotatedString（带真实颜色）。超大文本截断保护。 */
fun ansiToAnnotated(raw: String, maxChars: Int = 200_000): AnnotatedString {
    val text = if (raw.length > maxChars) raw.substring(0, maxChars) + "\n…（预览已截断，完整内容请导出）" else raw
    val lines = AnsiText.decode(text)
    if (lines == null) {
        return AnnotatedString(text)
    }
    return buildAnnotatedString {
        lines.forEachIndexed { index, line ->
            if (index > 0) append('\n')
            val colors = line.colors
            if (colors == null) {
                append(line.text)
            } else {
                var i = 0
                while (i < line.text.length) {
                    val color = if (i < colors.size) colors[i] else 0
                    var j = i + 1
                    while (j < line.text.length && j < colors.size && colors[j] == color) j++
                    val segment = line.text.substring(i, j)
                    if (color == 0) {
                        append(segment)
                    } else {
                        withStyle(SpanStyle(color = Color(0xFF000000.toInt() or color))) {
                            append(segment)
                        }
                    }
                    i = j
                }
            }
        }
    }
}

/**
 * ANSI 文本按行解码成 AnnotatedString 列表（虚拟滚动用）。
 * 每行独立着色，LazyColumn 只组合可见行，10 万字符也能流畅滚动。
 */
fun ansiLineAnnotations(raw: String): List<AnnotatedString> {
    val lines = AnsiText.decode(raw) ?: return raw.split('\n').map { AnnotatedString(it) }
    return lines.map { line ->
        buildAnnotatedString {
            val colors = line.colors
            if (colors == null) {
                append(line.text)
            } else {
                var i = 0
                while (i < line.text.length) {
                    val color = if (i < colors.size) colors[i] else 0
                    var j = i + 1
                    while (j < line.text.length && j < colors.size && colors[j] == color) j++
                    val segment = line.text.substring(i, j)
                    if (color == 0) {
                        append(segment)
                    } else {
                        withStyle(SpanStyle(color = Color(0xFF000000.toInt() or color))) {
                            append(segment)
                        }
                    }
                    i = j
                }
            }
        }
    }
}

@Composable
fun ImagePreview(bitmap: Bitmap?, modifier: Modifier = Modifier, zoom: Float = 1f) {
    Box(modifier.fillMaxSize().background(Color(0xFF0B0B0B)), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            val image = remember(bitmap) { bitmap.toComposeImage() }
            val hScroll = rememberScrollState()
            Box(modifier = Modifier.fillMaxSize().horizontalScroll(hScroll)) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Text("—", color = Color(0xFF555555))
        }
    }
}

@Composable
fun TextPreview(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 12.sp,
    background: Color = Color(0xFF0B0B0B),
    foreground: Color = Color(0xFFD0D0D0)
) {
    val annotated = remember(text) { ansiToAnnotated(text) }
    val hScroll = rememberScrollState()
    Box(modifier.fillMaxSize().background(background)) {
        androidx.compose.foundation.text.selection.SelectionContainer {
            androidx.compose.foundation.layout.Box(modifier = Modifier.horizontalScroll(hScroll)) {
                Text(
                    text = annotated,
                    fontFamily = FontFamily.Monospace,
                    fontSize = fontSize,
                    color = foreground,
                    softWrap = false,
                    lineHeight = fontSize * 1.2f
                )
            }
        }
    }
}
