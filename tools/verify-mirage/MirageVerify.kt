import com.dragonxash.asciiconverter.core.MirageTank
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess

/**
 * 幻影坦克算法的桌面验证程序（纯 JVM，不进 APK）。
 *
 * 读 tools/verify-mirage/ 下的 inner.png / cover.png / mirage_ref.png，
 * 用 Kotlin 版 MirageTank 重新生成，与 Python 参考实现（mirage_ref.py，
 * 忠实复刻原项目的 JS 语义）逐像素比对。
 *
 * 跑法：./gradlew verifyMirage
 */
fun main(args: Array<String>) {
    val dir = File(args[0])
    val innerImage = ImageIO.read(File(dir, "inner.png"))
    val coverImage = ImageIO.read(File(dir, "cover.png"))
    val refImage = ImageIO.read(File(dir, "mirage_ref.png"))
    require(innerImage != null && coverImage != null && refImage != null) { "参考图读取失败" }

    val w = innerImage.width
    val h = innerImage.height
    require(coverImage.width == w && coverImage.height == h) { "两张输入图尺寸必须一致" }
    require(refImage.width == w && refImage.height == h) { "参考图尺寸不一致" }

    val inner = innerImage.getRGB(0, 0, w, h, null, 0, w)
    val cover = coverImage.getRGB(0, 0, w, h, null, 0, w)
    val ref = refImage.getRGB(0, 0, w, h, null, 0, w)

    val out = MirageTank.generate(inner, cover, w, h, MirageTank.Params())

    var mismatchedChannels = 0
    var maxDiff = 0
    var firstBadIndex = -1
    for (i in out.indices) {
        val a = out[i]
        val b = ref[i]
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val d = Math.abs(((a shr shift) and 0xFF) - ((b shr shift) and 0xFF))
            if (d != 0) {
                mismatchedChannels++
                if (d > maxDiff) maxDiff = d
                if (firstBadIndex < 0) firstBadIndex = i
            }
        }
    }

    // 顺带输出黑底/白底合成图，方便肉眼确认表图结构
    val black = MirageTank.compositeOver(0xFF000000.toInt(), out)
    val white = MirageTank.compositeOver(0xFFFFFFFF.toInt(), out)
    writePng(toBuffered(out, w, h), File(dir, "mirage_kotlin.png"))
    writePng(toBuffered(black, w, h), File(dir, "mirage_kotlin_black.png"))
    writePng(toBuffered(white, w, h), File(dir, "mirage_kotlin_white.png"))

    println("size=${w}x$h  pixels=${out.size}")
    println("mismatchedChannels=$mismatchedChannels  maxDiff=$maxDiff")
    if (mismatchedChannels > 0) {
        val idx = firstBadIndex
        println("firstBad: index=$idx kotlin=%08X ref=%08X" .format(out[idx], ref[idx]))
        println("VERIFICATION FAILED")
        exitProcess(1)
    }
    println("VERIFICATION PASSED（与 Python 参考实现逐像素完全一致）")
}

private fun toBuffered(argb: IntArray, w: Int, h: Int): BufferedImage {
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    img.setRGB(0, 0, w, h, argb, 0, w)
    return img
}

private fun writePng(img: BufferedImage, file: File) {
    ImageIO.write(img, "png", file)
}
