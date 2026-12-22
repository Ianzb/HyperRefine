package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class SystemAppState(
    val loading: Boolean = true,
    val installed: Boolean = false,
    val icon: ImageBitmap? = null,
)

/**
 * 系统应用安装状态与图标的异步缓存：PackageManager 查询与图标解码都在后台线程完成，
 * 页面显示时只读 Compose 状态，回到前台时刷新安装状态。
 */
internal object SystemAppPackages {
    private val states = mutableStateMapOf<String, SystemAppState>()
    private val inFlight = HashSet<String>()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "system-app-packages").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun request(context: Context, packageName: String) {
        if (packageName.isBlank() || states.containsKey(packageName) || !inFlight.add(packageName)) return
        val appContext = context.applicationContext
        executor.execute {
            val resolved = resolve(appContext, packageName)
            mainHandler.post {
                inFlight.remove(packageName)
                states[packageName] = resolved
            }
        }
    }

    fun refresh(context: Context, packageName: String) {
        if (packageName.isBlank() || !inFlight.add(packageName)) return
        val appContext = context.applicationContext
        executor.execute {
            val resolved = resolve(appContext, packageName)
            mainHandler.post {
                inFlight.remove(packageName)
                states[packageName] = resolved
            }
        }
    }

    private fun resolve(context: Context, packageName: String): SystemAppState {
        val packageManager = context.packageManager
        val info = runCatching { packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
            ?: return SystemAppState(loading = false, installed = false)
        val sizePx = with(context.resources.displayMetrics) { (40f * density).toInt() }.coerceAtLeast(40)
        val icon = runCatching {
            packageManager.getApplicationIcon(info)
                .toBitmap(sizePx, sizePx)
                .asImageBitmap()
        }.getOrNull()
        return SystemAppState(loading = false, installed = true, icon = icon)
    }

    fun state(packageName: String): SystemAppState =
        states[packageName] ?: SystemAppState(loading = packageName.isNotBlank())
}

@Composable
internal fun rememberSystemAppState(packageName: String): SystemAppState {
    val context = LocalContext.current.applicationContext
    val state = if (packageName.isBlank()) {
        SystemAppState(loading = false)
    } else {
        SystemAppPackages.state(packageName)
    }
    LaunchedEffect(context, packageName) {
        if (packageName.isNotBlank()) SystemAppPackages.request(context, packageName)
    }
    return state
}

/**
 * 聚合多个目标包的安装状态；[preferredIconPackage] 只决定图标来源，不参与可用性判定。
 */
@Composable
internal fun rememberAppInstallState(
    packages: List<String>,
    preferredIconPackage: String? = null,
): SystemAppState {
    val targets = remember(packages) { realTargetPackages(packages) }
    val targetStates = buildList {
        targets.forEach { target -> add(target to rememberSystemAppState(target)) }
    }
    val preferred = preferredIconPackage?.takeIf { it.isNotBlank() }
    val extraIconState = preferred
        ?.takeIf { it !in targets }
        ?.let { rememberSystemAppState(it) }
    val aggregate = aggregateInstallStatus(
        targetStates.map { (_, state) ->
            AppInstallStatus(loading = state.loading, installed = state.installed)
        },
    )
    if (targets.isEmpty()) {
        return SystemAppState(
            loading = aggregate.loading,
            installed = aggregate.installed,
            icon = extraIconState?.icon,
        )
    }
    val preferredState = preferred?.let { pkg ->
        targetStates.firstOrNull { it.first == pkg }?.second ?: extraIconState
    }
    val iconState = preferredState?.takeIf { !it.loading && it.installed }
        ?: targetStates.firstOrNull { !it.second.loading && it.second.installed }?.second
        ?: preferredState
        ?: targetStates.first().second
    return SystemAppState(
        loading = aggregate.loading,
        installed = aggregate.installed,
        icon = iconState.icon,
    )
}

/** 单个功能项是否可用：空包列表不门控，否则任一真实目标包已安装即可用。 */
@Composable
internal fun rememberOptionAvailability(packages: List<String>): Boolean {
    val targets = remember(packages) { realTargetPackages(packages) }
    if (targets.isEmpty()) return true
    val states = buildList { targets.forEach { add(rememberSystemAppState(it)) } }
    val aggregate = aggregateInstallStatus(
        states.map { AppInstallStatus(loading = it.loading, installed = it.installed) },
    )
    return !aggregate.loading && aggregate.installed
}

@Composable
internal fun SystemAppInstallRefresh(packages: List<String>) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val owner = rememberLifecycleOwner(context)
    DisposableEffect(owner, packages) {
        if (owner == null || packages.isEmpty()) return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                packages.forEach { packageName -> SystemAppPackages.refresh(appContext, packageName) }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun rememberLifecycleOwner(context: Context): LifecycleOwner? {
    return androidx.compose.runtime.remember(context) {
        var current: Context? = context
        while (current is ContextWrapper && current !is LifecycleOwner) {
            current = current.baseContext
        }
        current as? LifecycleOwner
    }
}

@Composable
internal fun SystemAppIcon(state: SystemAppState, size: Dp) {
    val colors = MiuixTheme.colorScheme
    if (state.icon != null) {
        Icon(
            bitmap = state.icon,
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(size).alpha(if (state.installed) 1f else 0.45f),
        )
    } else {
        Box(modifier = Modifier.size(size).alpha(if (state.installed) 1f else 0.45f)) {
            Icon(
                painter = painterResource(android.R.drawable.sym_def_app_icon),
                contentDescription = null,
                tint = if (state.installed) colors.onSurface else colors.disabledOnSecondaryVariant,
                modifier = Modifier.size(size),
            )
        }
    }
}
