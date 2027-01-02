package cn.ianzb.hyperrefine.hook.camera

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.media.ExifInterface
import android.util.Xml
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.max
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

internal data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = left >= right || top >= bottom
}

internal object LeicaWatermark {
    private val SUBIMAGE = Regex("<subimage\\b[^>]*>")

    // Xiaomi 将可移除水印的底图保存在未旋转传感器坐标系的 XMP <subimage> 中。
    @Throws(IOException::class, XmlPullParserException::class)
    fun locate(image: Bitmap, jpeg: InputStream): Rect? {
        val xmp = ExifInterface(jpeg).getAttributeBytes("Xmp") ?: return null
        val text = String(xmp, StandardCharsets.UTF_8)
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
        val tag = SUBIMAGE.find(text)?.value ?: return null
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(tag))
        parser.nextTag()
        val x = attr(parser, "paddingx")
        val y = attr(parser, "paddingy")
        val w = attr(parser, "width")
        val h = attr(parser, "height")
        val rotation = attr(parser, "rotation")
        val region = rotatedRegion(x, y, w, h, rotation, image.width, image.height) ?: return null
        val badge = locateBadge(region) { rowY, out ->
            image.getPixels(out, 0, out.size, region.left, rowY, out.size, 1)
        } ?: return null
        return Rect(badge.left, badge.top, badge.right, badge.bottom)
    }

    private fun attr(parser: XmlPullParser, name: String): Int {
        val value = parser.getAttributeValue(null, name) ?: return 0
        return Integer.parseInt(value)
    }

    internal fun rotatedRegion(
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        rotation: Int,
        width: Int,
        height: Int,
    ): PixelRect? {
        val region = when (rotation) {
            0 -> PixelRect(x, y, x + w, y + h)
            90 -> PixelRect(width - y - h, x, width - y, x + w)
            180 -> PixelRect(width - x - w, height - y - h, width - x, height - y)
            270 -> PixelRect(y, height - x - w, y + h, height - x)
            else -> return null
        }
        if (region.isEmpty || region.left < 0 || region.top < 0 ||
            region.right > width || region.bottom > height
        ) {
            return null
        }
        return region
    }

    /**
     * subimage 区域还包含透明留白与文字，只还原圆形红色徕卡标。
     * [readRow] 每次读取指定行到 [out]，长度等于区域宽度。
     */
    internal fun locateBadge(region: PixelRect, readRow: (y: Int, out: IntArray) -> Unit): PixelRect? {
        if (region.isEmpty) return null
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = 0
        var bottom = 0
        var count = 0
        val row = IntArray(region.width)
        for (j in region.top until region.bottom) {
            readRow(j, row)
            for (i in row.indices) {
                val pixel = row[i]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                if (red > 165 && green < 75 && blue < 90) {
                    val x = region.left + i
                    if (x < left) left = x
                    if (x + 1 > right) right = x + 1
                    if (j < top) top = j
                    if (j + 1 > bottom) bottom = j + 1
                    count++
                }
            }
        }
        val w = right - left
        val h = bottom - top
        val diameter = max(w, h)
        if (diameter == 0 || abs(w - h) > diameter / 10 ||
            count < 0.45f * diameter * diameter || count > 0.82f * diameter * diameter
        ) {
            return null
        }
        return PixelRect(left, top, right, bottom)
    }

    fun restore(original: Bitmap, mono: Bitmap, badge: Rect) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = BitmapShader(original, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        Canvas(mono).drawCircle(
            badge.exactCenterX(),
            badge.exactCenterY(),
            max(badge.width(), badge.height()) / 2f,
            paint,
        )
    }
}
