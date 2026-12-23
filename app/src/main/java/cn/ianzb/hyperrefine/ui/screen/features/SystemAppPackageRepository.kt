package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.drawable.toBitmap
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.ui.component.pref.rememberEffectiveDeviceType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import cn.ianzb.hyperrefine.ui.icons.AppIconPlaceholder
import cn.ianzb.hyperrefine.ui.util.loadIconOrNull
import cn.ianzb.hyperrefine.xposed.ScopeRequestResult
import java.util.concurrent.Executors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class SystemAppState(
    val loading: Boolean = true,
    val installed: Boolean = false,
    val icon: ImageBitmap? = null,
    val label: String = "",
)

/**
 * 系统应用安装状态与图标的异步缓存：PackageManager 查询与图标解码都在后台线程完成，
 * 页面显示时只读 Compose 状态，回到前台时刷新安装状态。
 */
internal object SystemAppPackages {
    private val states = mutableStateMapOf<String, SystemAppState>()
    private val refreshTracker = InstallRefreshTracker()
    private val iconCache = AppIconCache<ImageBitmap>(maxEntries = 128)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "system-app-packages").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun request(context: Context, packageName: String) {
        if (packageName.isBlank() || states.containsKey(packageName)) return
        if (!refreshTracker.onRequest(packageName)) return
        enqueueResolve(context.applicationContext, packageName)
    }

    fun refresh(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        if (!refreshTracker.onRefresh(packageName)) return
        enqueueResolve(context.applicationContext, packageName)
    }

    private fun enqueueResolve(appContext: Context, packageName: String) {
        executor.execute {
            val resolved = loadIconOrNull { resolve(appContext, packageName) }
                ?: SystemAppState(loading = false, installed = false)
            mainHandler.post {
                val requeue = refreshTracker.onComplete(packageName)
                states[packageName] = resolved
                if (requeue) enqueueResolve(appContext, packageName)
            }
        }
    }

    private fun resolve(context: Context, packageName: String): SystemAppState {
        val packageManager = context.packageManager
        val info = runCatching { packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        if (info == null) {
            iconCache.remove(packageName)
            return SystemAppState(loading = false, installed = false)
        }
        val sizePx = systemAppIconSizePx(context.resources.displayMetrics.density)
        val sourceDir = info.sourceDir.orEmpty()
        val lastModified = runCatching { java.io.File(sourceDir).lastModified() }.getOrDefault(0L)
        val cachedIcon = iconCache.get(packageName, sourceDir, lastModified, sizePx)
        val icon = cachedIcon ?: loadIconOrNull {
            packageManager.getApplicationIcon(info)
                .toBitmap(sizePx, sizePx)
                .asImageBitmap()
        }
        if (icon != null) iconCache.put(packageName, sourceDir, lastModified, sizePx, icon)
        val label = runCatching { info.loadLabel(packageManager).toString().trim() }.getOrDefault("")
        return SystemAppState(loading = false, installed = true, icon = icon, label = label)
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
    val iconState = if (preferredState != null && (preferredState.loading || preferredState.installed)) {
        preferredState
    } else {
        targetStates.firstOrNull { !it.second.loading && it.second.installed }?.second
            ?: preferredState
            ?: targetStates.first().second
    }
    return SystemAppState(
        loading = aggregate.loading,
        installed = aggregate.installed,
        icon = iconState.icon,
    )
}

/** 由安装状态与设备形态同源计算可用性和不可用原因文案（纯计算 + stringResource，不触发订阅）。 */
@Composable
internal fun buildCatalogOptionAvailability(
    targets: List<String>,
    statuses: List<AppInstallStatus>,
    labels: List<String>,
    deviceScope: Set<DeviceType>?,
): CatalogOptionAvailability {
    val deviceType = rememberEffectiveDeviceType()
    val shortNames = realTargetPackages(targets).mapIndexed { index, pkg ->
        shortPackageNameRes(pkg)?.let { stringResource(it) }
            ?: labels.getOrNull(index)?.trim()?.takeIf { it.isNotEmpty() && it != pkg }
    }
    val decision = resolveOptionAvailability(
        targets = targets,
        statuses = statuses,
        shortNames = shortNames,
        deviceScope = deviceScope,
        currentDeviceType = deviceType,
    )
    val reason = when (decision.kind) {
        OptionUnavailableKind.NONE -> null
        OptionUnavailableKind.PACKAGE_NOT_INSTALLED -> {
            if (decision.reasonNames.isEmpty()) {
                stringResource(R.string.option_unavailable_not_installed_generic)
            } else {
                stringResource(R.string.option_unavailable_not_installed_named, decision.reasonNames.joinToString("、"))
            }
        }
        OptionUnavailableKind.DEVICE_SCOPE -> decision.deviceReasonRes?.let { stringResource(it) }
    }
    return CatalogOptionAvailability(
        available = decision.available,
        loading = decision.loading,
        reason = reason,
    )
}

/** 详情页、跨页入口与搜索共用的可用性入口：每个目标包只读取一次安装状态，同时产出可用性与原因。 */
@Composable
internal fun rememberCatalogOptionAvailability(
    packages: List<String>,
    deviceScope: Set<DeviceType>? = null,
): CatalogOptionAvailability {
    val targets = remember(packages) { realTargetPackages(packages) }
    val states = targets.map { rememberSystemAppState(it) }
    return buildCatalogOptionAvailability(
        targets = targets,
        statuses = states.map { AppInstallStatus(it.loading, it.installed) },
        labels = states.map { it.label },
        deviceScope = deviceScope,
    )
}

/** 页面进入门控的安装状态：[entryAvailable] 只按门控包聚合，绝不借用可用性包聚合出的 installed。 */
internal data class PageEntryInstall(
    val loading: Boolean,
    val hostInstalled: Boolean,
    val entryAvailable: Boolean,
)

@Composable
internal fun rememberPageEntryInstall(gatePackages: List<String>): PageEntryInstall {
    val gateState = rememberAppInstallState(packages = gatePackages)
    return entryInstallFromAggregate(
        gatePackages = gatePackages,
        aggregate = AppInstallStatus(gateState.loading, gateState.installed),
    )
}

/** 门控包与可用性包一致时复用已读取的 [availabilityState]，避免首页/搜索/详情对同一组包二次聚合。 */
@Composable
internal fun rememberEntryInstall(
    gatePackages: List<String>,
    availabilityPackages: List<String>,
    availabilityState: SystemAppState,
): PageEntryInstall {
    if (canReuseAvailabilityForEntry(gatePackages, availabilityPackages)) {
        return entryInstallFromAggregate(
            gatePackages = gatePackages,
            aggregate = AppInstallStatus(availabilityState.loading, availabilityState.installed),
        )
    }
    return rememberPageEntryInstall(gatePackages)
}

internal fun scopeRequestToastText(context: Context, result: ScopeRequestResult): String =
    when {
        result.ok -> context.getString(R.string.module_scope_request_success)
        result.errorMessage != null -> context.getString(
            R.string.module_scope_request_failed,
            result.errorMessage,
        )
        else -> context.getString(
            R.string.module_scope_request_partial,
            result.missingPackages.map { pkg -> scopeMissingDisplayName(context, pkg) }.joinToString("、"),
        )
    }

private fun scopeMissingDisplayName(context: Context, packageName: String): String {
    if (packageName == "system" || packageName == "android") {
        return context.getString(R.string.scope_system_framework_name)
    }
    shortPackageNameRes(packageName)?.let { return context.getString(it) }
    val cachedLabel = SystemAppPackages.state(packageName).label
    if (cachedLabel.isNotBlank() && cachedLabel != packageName) return cachedLabel
    val packageManager = context.packageManager
    val label = runCatching {
        packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString().trim()
    }.getOrDefault("")
    return label.ifBlank { packageName }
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

internal fun systemAppIconSizePx(density: Float): Int =
    (40f * density).toInt().coerceAtLeast(40)

@Composable
internal fun SystemAppIcon(state: SystemAppState, size: Dp) {
    val colors = MiuixTheme.colorScheme
    val iconModifier = Modifier.size(size).alpha(if (state.installed) 1f else 0.45f)
    if (state.icon != null) {
        Icon(
            bitmap = state.icon,
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = iconModifier,
        )
    } else {
        Icon(
            imageVector = AppIconPlaceholder,
            contentDescription = null,
            tint = if (state.installed) colors.onSurface else colors.disabledOnSecondaryVariant,
            modifier = iconModifier,
        )
    }
}
