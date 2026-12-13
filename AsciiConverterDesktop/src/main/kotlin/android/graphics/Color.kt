package android.graphics

import kotlin.math.roundToInt

/** Android Color 的桌面兼容实现：ARGB 用 Int 表示，与 Android 完全同构。 */
object Color {
    const val BLACK: Int = 0xFF000000.toInt()
    const val WHITE: Int = 0xFFFFFFFF.toInt()
    const val TRANSPARENT: Int = 0x00000000

    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        (alpha and 0xFF shl 24) or (red and 0xFF shl 16) or (green and 0xFF shl 8) or (blue and 0xFF)

    fun rgb(red: Int, green: Int, blue: Int): Int = argb(0xFF, red, green, blue)

    fun alpha(color: Int): Int = color ushr 24 and 0xFF
    fun red(color: Int): Int = color ushr 16 and 0xFF
    fun green(color: Int): Int = color ushr 8 and 0xFF
    fun blue(color: Int): Int = color and 0xFF

    fun parseColor(colorString: String): Int {
        require(colorString.isNotEmpty()) { "colorString cannot be empty" }
        var s = colorString.trim()
        if (s[0] == '#') s = s.substring(1)
        // 支持 #RRGGBB / #AARRGGBB（Android 还接受 3/4 位，这里也补上）
        when (s.length) {
            3 -> {
                val r = hex(s[0]); val g = hex(s[1]); val b = hex(s[2])
                return rgb(r * 17, g * 17, b * 17)
            }
            4 -> {
                val a = hex(s[0]); val r = hex(s[1]); val g = hex(s[2]); val b = hex(s[3])
                return argb(a * 17, r * 17, g * 17, b * 17)
            }
            6 -> {
                val r = (hex(s[0]) shl 4) or hex(s[1])
                val g = (hex(s[2]) shl 4) or hex(s[3])
                val b = (hex(s[4]) shl 4) or hex(s[5])
                return rgb(r, g, b)
            }
            8 -> {
                val a = (hex(s[0]) shl 4) or hex(s[1])
                val r = (hex(s[2]) shl 4) or hex(s[3])
                val g = (hex(s[4]) shl 4) or hex(s[5])
                val b = (hex(s[6]) shl 4) or hex(s[7])
                return argb(a, r, g, b)
            }
            else -> throw IllegalArgumentException("Unknown color: $colorString")
        }
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> throw IllegalArgumentException("Invalid hex: $c")
    }

    fun HSVToColor(hsv: FloatArray): Int = HSVToColor(0xFF, hsv)

    fun HSVToColor(alpha: Int, hsv: FloatArray): Int {
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]
        if (s == 0f) {
            val gray = (v * 255).roundToInt().coerceIn(0, 255)
            return argb(alpha, gray, gray, gray)
        }
        val sector = (h / 60f).toInt() % 6
        val f = h / 60f - (h / 60f).toInt()
        val p = v * (1 - s)
        val q = v * (1 - s * f)
        val t = v * (1 - s * (1 - f))
        val (r, g, b) = when (sector) {
            0 -> Triple(v, t, p)
            1 -> Triple(q, v, p)
            2 -> Triple(p, v, t)
            3 -> Triple(p, q, v)
            4 -> Triple(t, p, v)
            else -> Triple(v, p, q)
        }
        return argb(
            alpha,
            (r * 255).roundToInt().coerceIn(0, 255),
            (g * 255).roundToInt().coerceIn(0, 255),
            (b * 255).roundToInt().coerceIn(0, 255)
        )
    }
}
