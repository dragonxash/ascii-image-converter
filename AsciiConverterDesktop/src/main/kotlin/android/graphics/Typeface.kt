package android.graphics

/** Android Typeface 的占位实现。 */
class Typeface private constructor() {
    companion object {
        @JvmField val DEFAULT = Typeface()
        @JvmField val MONOSPACE = Typeface()
        @JvmField val BOLD = Typeface()
        @JvmField val ITALIC = Typeface()
    }
}
