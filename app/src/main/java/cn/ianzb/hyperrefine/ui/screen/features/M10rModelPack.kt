package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.camera.M10rDownload
import cn.ianzb.hyperrefine.hook.camera.CameraKeys
import cn.ianzb.hyperrefine.hook.camera.M10rPackage
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ModelPackState(
    val installed: PackageInfo? = null,
    val release: Boolean = false,
    val hasPreview: Boolean = false,
) {
    val current: Boolean
        get() = installed != null && installed.longVersionCode >= M10rDownload.VERSION && release
}

private fun readModelPackState(context: Context): ModelPackState {
    val pm = context.packageManager
    val installed = runCatching { pm.getPackageInfo(M10rPackage.NAME, 0) }.getOrNull()
    val release = installed != null && M10rPackage.isRelease(pm)
    val preview = runCatching {
        context.assets.open(M10rPackage.PREVIEW_ASSET).use { true }
    }.getOrDefault(false)
    return ModelPackState(installed, release, preview)
}

private tailrec fun findLifecycleOwner(context: Context): LifecycleOwner? = when (context) {
    is LifecycleOwner -> context
    is ContextWrapper -> findLifecycleOwner(context.baseContext)
    else -> null
}

/**
 * M10-R 离线模型包的下载 / 更新 / 卸载操作行。
 *
 * [enabled] 由目录项的依赖与可用性作用域统一计算；依赖未满足时行保留并灰显。
 */
@Composable
internal fun M10rModelPackRow(
    spec: OptionSpec,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val lifecycleOwner = remember(context) { findLifecycleOwner(context) }
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<ModelPackState?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var installToken by remember { mutableIntStateOf(0) }
    var requireUninstalledForInstall by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (appContext.packageManager.canRequestPackageInstalls()) installToken++
    }
    val uninstallLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        refresh++
        if (requireUninstalledForInstall) installToken++
    }
    val installerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        refresh++
    }

    fun toast(messageRes: Int) {
        Toast.makeText(appContext, messageRes, Toast.LENGTH_LONG).show()
    }

    fun launch(launcher: ActivityResultLauncher<Intent>, intent: Intent) {
        runCatching { launcher.launch(intent) }.onFailure {
            toast(R.string.m10r_installer_error)
        }
    }

    fun launchUninstall() {
        launch(
            uninstallLauncher,
            Intent(Intent.ACTION_DELETE, Uri.parse("package:${M10rPackage.NAME}"))
                .putExtra(Intent.EXTRA_RETURN_RESULT, true),
        )
    }

    fun performInstall(latest: ModelPackState) {
        val pm = appContext.packageManager
        val apk = M10rDownload.apk(appContext.cacheDir)
        if (!apk.isFile) {
            toast(R.string.m10r_unavailable)
            return
        }
        if (!pm.canRequestPackageInstalls()) {
            launch(
                permissionLauncher,
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}"),
                ),
            )
            return
        }
        if (latest.installed != null && !latest.release) {
            val trusted = M10rPackage.isTrusted(pm) { name ->
                runCatching { appContext.assets.open(name) }.getOrNull()
            }
            if (trusted) {
                requireUninstalledForInstall = true
                launchUninstall()
            } else {
                toast(R.string.m10r_wrong_signature)
            }
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(
                appContext,
                appContext.packageName + ".updates",
                apk,
            )
        }.getOrElse {
            toast(R.string.m10r_unavailable)
            return
        }
        launch(
            installerLauncher,
            Intent(Intent.ACTION_INSTALL_PACKAGE, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    DisposableEffect(lifecycleOwner) {
        val owner = lifecycleOwner ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(refresh) {
        state = withContext(Dispatchers.IO) {
            val loaded = readModelPackState(appContext)
            if (loaded.current) {
                runCatching { M10rDownload.apk(appContext.cacheDir).delete() }
            }
            loaded
        }
    }

    LaunchedEffect(installToken) {
        if (installToken == 0) return@LaunchedEffect
        val fresh = withContext(Dispatchers.IO) { readModelPackState(appContext) }
        state = fresh
        if (requireUninstalledForInstall) {
            requireUninstalledForInstall = false
            if (fresh.installed == null) performInstall(fresh)
        } else {
            performInstall(fresh)
        }
    }

    val packState = state
    val installed = packState?.installed

    if (spec.key == CameraKeys.M10R_DOWNLOAD) {
        if (packState == null || packState.current || !packState.hasPreview) {
            return
        }
        val title = stringResource(
            if (installed == null) R.string.m10r_download else R.string.m10r_update,
        )
        val summary = if (downloading) {
            stringResource(R.string.m10r_progress, progress)
        } else {
            stringResource(R.string.m10r_download_desc)
        }
        val canClick = enabled && !downloading
        AppArrowPreference(
            title = title,
            summary = summary,
            enabled = canClick,
            onClick = if (canClick) {
                {
                    downloading = true
                    progress = 0
                    scope.launch {
                        val ok = try {
                            M10rDownload.download(appContext.cacheDir) { percent ->
                                withContext(Dispatchers.Main.immediate) { progress = percent }
                            }
                        } catch (t: CancellationException) {
                            throw t
                        } catch (t: Exception) {
                            false
                        }
                        downloading = false
                        if (ok) {
                            installToken++
                        } else {
                            refresh++
                            toast(R.string.m10r_unavailable)
                        }
                    }
                }
            } else {
                null
            },
            modifier = modifier,
        )
        return
    }

    if (spec.key == CameraKeys.M10R_UNINSTALL) {
        val info = installed ?: return
        val canClick = enabled && !downloading
        AppArrowPreference(
            title = stringResource(R.string.m10r_uninstall),
            summary = stringResource(
                R.string.m10r_installed,
                info.versionName ?: info.longVersionCode.toString(),
            ),
            enabled = canClick,
            onClick = if (canClick) {
                {
                    requireUninstalledForInstall = false
                    launchUninstall()
                }
            } else {
                null
            },
            modifier = modifier,
        )
    }
}
