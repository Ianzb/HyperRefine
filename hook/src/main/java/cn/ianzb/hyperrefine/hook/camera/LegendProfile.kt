package cn.ianzb.hyperrefine.hook.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.hardware.DisplayLuts
import android.hardware.LutProperties
import android.renderscript.Allocation
import android.renderscript.Element
import android.renderscript.RenderScript
import android.renderscript.ScriptIntrinsic3DLUT
import android.renderscript.Type
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * 小米徕卡预览配置：17³ RGB 立方体，按曝光与色温分段选择。
 * 配置由相机 / 相册编辑共用，目前随模块 assets 分发。
 */
internal class LegendProfile(input: ByteArray) {
    private val data = input
    private val tables: Int
    private val common: Array<Band>

    private data class Band(
        val start: Int,
        val end: Int,
        val index: Int,
        val colors: Array<Band>?,
    )

    init {
        if (data.size < 10) throw IOException("Unsupported Leica profile")
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val scenes = buf.readU16()
        val sceneEnd = buf.position() + scenes * 2
        if (scenes <= 0 || sceneEnd + 6 > data.size) throw IOException("Unsupported Leica profile")
        buf.position(sceneEnd)
        val directory = buf.readU16()
        tables = buf.readU16()
        val edge = buf.readU16()
        if (edge != EDGE || directory + 64 > data.size) throw IOException("Unsupported Leica profile")
        if (directory + 6 > data.size ||
            !String(data, directory, 6, StandardCharsets.US_ASCII).contentEquals("common")
        ) {
            throw IOException("Unsupported Leica profile")
        }
        buf.position(directory + 64)
        common = readBands(buf, true)
    }

    private fun readBands(buf: ByteBuffer, lux: Boolean): Array<Band> {
        if (buf.remaining() < 2) throw IOException("Truncated Leica profile")
        val count = buf.readU16()
        if (count <= 0) throw IOException("Unsupported Leica profile")
        return Array(count) {
            if (buf.remaining() < (if (lux) 4 else 6)) throw IOException("Truncated Leica profile")
            val start = buf.readU16()
            val end = buf.readU16()
            if (lux) {
                Band(start, end, -1, readBands(buf, false))
            } else {
                val tableIndex = buf.readU16()
                val offset = tables.toLong() + tableIndex.toLong() * CUBE_BYTES
                if (offset < 0 || offset + CUBE_BYTES > data.size) throw IOException("Truncated Leica table")
                Band(start, end, offset.toInt(), null)
            }
        }
    }

    fun select(lux: Float, cct: Int): ByteArray = sample(common, lux, cct)

    private fun sample(bands: Array<Band>, value: Float, cct: Int): ByteArray {
        var i = 0
        while (i + 1 < bands.size && value > bands[i].end) i++
        val band = bands[i]
        val rgb = table(band, cct)
        if (i > 0 && value < band.start) {
            val prev = bands[i - 1]
            val denominator = (band.start - prev.end).toFloat()
            val weight = if (denominator == 0f) 0f else (value - prev.end) / denominator
            val left = table(prev, cct)
            for (j in rgb.indices) {
                rgb[j] = Math.round((left[j].toInt() and 255) * (1 - weight) + (rgb[j].toInt() and 255) * weight).toByte()
            }
        }
        return rgb
    }

    private fun table(band: Band, cct: Int): ByteArray =
        if (band.colors == null) data.copyOfRange(band.index, band.index + CUBE_BYTES)
        else sample(band.colors, cct.toFloat(), cct)

    private fun ByteBuffer.readU16(): Int = getChar().code

    companion object {
        const val M10R = M10rPackage.PREVIEW_ASSET
        const val M9 = "leica_filter_param_m9_preview.bin"
        const val EDGE = 17
        const val SIZE = EDGE * EDGE * EDGE
        const val CUBE_BYTES = SIZE * 3

        /**
         * SurfaceFlinger 在线性光空间采样；相机表的两轴均为编码后的 sRGB，
         * 因此这里把网格从线性光转换回 sRGB 再插值，输出时转回线性光。
         */
        fun preview(rgb: ByteArray): DisplayLuts {
            if (rgb.size != CUBE_BYTES) throw IllegalArgumentException("Invalid Leica cube")
            val space = ColorSpace.get(ColorSpace.Named.SRGB) as ColorSpace.Rgb
            val encode = space.oetf
            val decode = space.eotf
            val grid = FloatArray(EDGE) { i ->
                (encode.applyAsDouble(i.toDouble() / (EDGE - 1)) * (EDGE - 1)).toFloat()
            }
            val planes = FloatArray(SIZE * 3)
            for (i in 0 until SIZE) {
                val r = grid[i % EDGE]
                val g = grid[(i / EDGE) % EDGE]
                val b = grid[i / (EDGE * EDGE)]
                val x = minOf(r.toInt(), EDGE - 2)
                val y = minOf(g.toInt(), EDGE - 2)
                val z = minOf(b.toInt(), EDGE - 2)
                val base = 3 * (x + EDGE * (y + EDGE * z))
                for (channel in 0 until 3) {
                    val low = slice(rgb, base + channel, r - x, g - y)
                    val high = slice(rgb, base + channel + 3 * EDGE * EDGE, r - x, g - y)
                    planes[channel * SIZE + i] = decode.applyAsDouble(
                        ((low + (high - low) * (b - z)) / 255.0),
                    ).toFloat()
                }
            }
            val luts = DisplayLuts()
            luts.set(DisplayLuts.Entry(planes, LutProperties.THREE_DIMENSION, LutProperties.SAMPLING_KEY_RGB))
            return luts
        }

        private fun slice(rgb: ByteArray, base: Int, x: Float, y: Float): Float {
            val next = base + 3 * EDGE
            val a = (rgb[base].toInt() and 255) * (1 - x) + (rgb[base + 3].toInt() and 255) * x
            val b = (rgb[next].toInt() and 255) * (1 - x) + (rgb[next + 3].toInt() and 255) * x
            return a + (b - a) * y
        }

        @Suppress("DEPRECATION")
        fun apply(context: Context, bitmap: Bitmap, rgb: ByteArray) {
            if (rgb.size != CUBE_BYTES) throw IOException("Invalid Leica cube")
            val rgba = ByteArray(SIZE * 4)
            for (i in 0 until SIZE) {
                System.arraycopy(rgb, i * 3, rgba, i * 4, 3)
                rgba[i * 4 + 3] = -1
            }
            val rs = RenderScript.createMultiContext(
                context,
                RenderScript.ContextType.NORMAL,
                0,
                context.applicationInfo.targetSdkVersion,
            )
            try {
                val pixel = Element.RGBA_8888(rs)
                val cube = Allocation.createTyped(
                    rs,
                    Type.Builder(rs, pixel).setX(EDGE).setY(EDGE).setZ(EDGE).create(),
                )
                cube.copyFrom(rgba)
                val lut = ScriptIntrinsic3DLUT.create(rs, pixel)
                lut.setLUT(cube)
                val src = Allocation.createFromBitmap(
                    rs,
                    bitmap,
                    Allocation.MipmapControl.MIPMAP_NONE,
                    Allocation.USAGE_SCRIPT,
                )
                val dest = Allocation.createTyped(rs, src.type)
                lut.forEach(src, dest)
                dest.copyTo(bitmap)
            } finally {
                rs.destroy()
            }
        }
    }
}
