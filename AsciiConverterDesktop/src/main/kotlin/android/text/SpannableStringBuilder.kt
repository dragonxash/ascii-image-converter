package android.text

/**
 * Android SpannableStringBuilder 的桌面占位实现。
 * 桌面版的彩色文本走 HTML/Canvas 预览，不需要真正的 span；
 * 这里只保留 CharSequence 语义，保证核心算法文件零改动编译通过。
 */
class SpannableStringBuilder : CharSequence {
    private val sb = StringBuilder()

    override val length: Int get() = sb.length
    override fun get(index: Int): Char = sb[index]
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = sb.subSequence(startIndex, endIndex)
    override fun toString(): String = sb.toString()

    fun append(c: Char): SpannableStringBuilder { sb.append(c); return this }
    fun append(s: CharSequence?): SpannableStringBuilder { sb.append(s); return this }
    fun append(s: String?): SpannableStringBuilder { sb.append(s); return this }
    fun clear() { sb.setLength(0) }

    /** 桌面端不渲染 span，仅记录以便将来扩展。 */
    fun setSpan(what: Any?, start: Int, end: Int, flags: Int) { }
    fun getSpans(start: Int, end: Int, type: Class<*>): Array<Any> = emptyArray()
}

object Spanned {
    const val SPAN_EXCLUSIVE_EXCLUSIVE = 0x11
    const val SPAN_INCLUSIVE_EXCLUSIVE = 0x21
    const val SPAN_EXCLUSIVE_INCLUSIVE = 0x12
    const val SPAN_INCLUSIVE_INCLUSIVE = 0x22
}
