package cn.ianzb.hyperrefine.hook.camera

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.min
import kotlin.math.sqrt

object M3Contract {
    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"
    const val CAMERA_PACKAGE = "com.android.camera"
    const val EDITOR_PACKAGE = "com.miui.mediaeditor"

    const val ACTION = "cn.ianzb.hyperrefine.action.M3_RENDER"
    const val EXTRA_MODE = "cn.ianzb.hyperrefine.extra.M3"
    const val EXTRA_PROGRESS = "cn.ianzb.hyperrefine.extra.M3_PROGRESS"
    const val EXTRA_RESULT = "cn.ianzb.hyperrefine.extra.M3_PASS"

    const val MODE_TEST = "test"
    const val MODE_RENDER = "render"

    const val FILM_M3 = "M3"
    const val FILM_M9 = "M9"
    const val FILM_M10R = "M10R"

    const val SERVICE_CLASS = "com.miui.mediaeditor.service.EditorService"
    const val PHOTO_EDITOR_CLASS = "com.miui.gallery.editor.photo.app.PhotoEditor"
    const val LEGENDARY_MODULE_CLASS = "com.android.camera.features.mode.legendary.LegendaryModule"
    const val CAMERA2_MODULE_CLASS = "com.android.camera.module.Camera2Module"
    const val LEGENDARY_ENTER_CLASS = "com.android.camera.features.mode.legendary.LegendaryEnter"
    const val LEGENDARY_SELECTED_ACTIVITY_CLASS = "com.android.camera.legend.activity.LegendarySelectedActivity"

    const val TAG = "HyperRefine.M3"
    const val MAX_RENDER_PIXELS = 13_000_000.0

    fun renderSize(width: Int, height: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val w = width.toDouble()
        val h = height.toDouble()
        val scale = min(1.0, sqrt((MAX_RENDER_PIXELS / w) / h))
        return (w * scale).toInt() to (h * scale).toInt()
    }

    fun acceptsOriginalSize(
        originalWidth: Int,
        originalHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): Boolean {
        if (originalWidth <= 0 || originalHeight <= 0) return false
        return (outputWidth == originalWidth && outputHeight == originalHeight) ||
            (outputWidth == originalHeight && outputHeight == originalWidth)
    }

    fun acceptsOutputSize(
        originalWidth: Int,
        originalHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): Boolean {
        val direct = renderSize(originalWidth, originalHeight) ?: return false
        val swapped = renderSize(originalHeight, originalWidth) ?: return false
        return (outputWidth == direct.first && outputHeight == direct.second) ||
            (outputWidth == swapped.first && outputHeight == swapped.second)
    }

    fun replaceIfUnchanged(
        original: File,
        temp: File,
        lastModified: Long,
        length: Long,
        verify: () -> Unit,
    ) {
        try {
            verify()
            if (original.lastModified() != lastModified ||
                original.length() != length ||
                !replaceFile(temp, original)
            ) {
                throw IOException("Original changed or replacement denied")
            }
        } finally {
            temp.delete()
        }
    }

    private fun replaceFile(source: File, target: File): Boolean {
        return try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            true
        } catch (t: AtomicMoveNotSupportedException) {
            runCatching {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }.isSuccess
        } catch (t: IOException) {
            false
        } catch (t: SecurityException) {
            false
        }
    }
}
