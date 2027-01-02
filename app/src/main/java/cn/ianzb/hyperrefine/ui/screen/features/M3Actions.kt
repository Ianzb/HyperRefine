package cn.ianzb.hyperrefine.ui.screen.features

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.camera.M3Contract
import cn.ianzb.hyperrefine.hook.mediaeditor.MediaEditorKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 相册编辑页的 M3 渲染测试 / 副本生成操作行。
 */
@Composable
internal fun M3ActionRow(
    spec: OptionSpec,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingMode by remember { mutableStateOf<String?>(null) }

    val editorLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val mode = pendingMode
        pendingMode = null
        if (mode == null) return@rememberLauncherForActivityResult
        val passed = result.resultCode == Activity.RESULT_OK &&
            result.data?.getBooleanExtra(M3Contract.EXTRA_RESULT, false) == true
        val message = if (passed) {
            if (mode == M3Contract.MODE_TEST) R.string.monopan_ok else R.string.monopan_saved
        } else {
            R.string.monopan_failed
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun startEditor(mode: String, source: Uri?) {
        if (!enabled) return
        pendingMode = mode
        scope.launch {
            val intent = withContext(Dispatchers.IO) {
                createEditorIntent(context, mode, source)
            }
            if (intent != null && intent.resolveActivity(context.packageManager) != null) {
                runCatching { editorLauncher.launch(intent) }.onFailure {
                    pendingMode = null
                    Toast.makeText(context, R.string.monopan_failed, Toast.LENGTH_LONG).show()
                }
            } else {
                pendingMode = null
                Toast.makeText(context, R.string.monopan_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val picked = result.data?.data ?: return@rememberLauncherForActivityResult
        startEditor(M3Contract.MODE_RENDER, picked)
    }

    AppArrowPreference(
        title = stringResource(spec.titleRes),
        summary = spec.summaryRes.takeIf { it != 0 }?.let { stringResource(it) },
        enabled = enabled,
        onClick = if (!enabled) {
            null
        } else {
            {
                if (spec.key == MediaEditorKeys.MONOPAN_TEST) {
                    startEditor(M3Contract.MODE_TEST, null)
                } else {
                    pickerLauncher.launch(
                        Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"),
                    )
                }
            }
        },
        modifier = modifier,
    )
}

private fun createEditorIntent(context: Context, mode: String, source: Uri?): Intent? = try {
    val file = File(context.cacheDir, "m3/chart.png")
    file.parentFile?.mkdirs()
    val bitmap = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        val paint = Paint()
        val colors = intArrayOf(-1167328, -14623675, -14401300, -9184)
        for (i in 0 until 4) {
            paint.color = colors[i]
            canvas.drawRect(
                (i * 192).toFloat(),
                0.0f,
                ((i + 1) * 192).toFloat(),
                768.0f,
                paint,
            )
        }
        FileOutputStream(file).use { stream ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                throw IOException("Unable to write M3 chart")
            }
        }
    } finally {
        bitmap.recycle()
    }
    val chartUri = FileProvider.getUriForFile(
        context,
        context.packageName + ".updates",
        file,
    )
    val intent = Intent(Intent.ACTION_EDIT)
        .setPackage(MediaEditorKeys.TARGET_PACKAGE)
        .setDataAndType(chartUri, "image/png")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .putExtra(M3Contract.EXTRA_MODE, mode)
        .putExtra(M3Contract.EXTRA_PROGRESS, context.getString(R.string.monopan_progress))
    intent.clipData = ClipData.newRawUri("M3", source ?: chartUri)
    intent
} catch (t: IOException) {
    null
} catch (t: RuntimeException) {
    null
}
