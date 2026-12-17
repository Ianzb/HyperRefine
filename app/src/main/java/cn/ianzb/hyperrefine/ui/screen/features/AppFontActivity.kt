package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.appfont.AppFontConfig
import cn.ianzb.hyperrefine.hook.appfont.AppFontEntry
import cn.ianzb.hyperrefine.hook.appfont.AppFontKeys
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.screen.subpage.BaseSubPageActivity
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.claimPagerSwipe
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import cn.ianzb.hyperrefine.xposed.XposedServiceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/** 「应用字体」二级页：按应用设置字体大小与字重。 */
class AppFontActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.feature_app_font

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        AppFontContent(isBlurEnabled, contentPadding)
    }
}

private data class InstalledApp(
    val packageName: String,
    val label: String,
    val info: ApplicationInfo,
)

@Composable
internal fun AppFontContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val raw = ConfigState.string(AppFontKeys.CONFIGS, "")
    val entries = remember(raw) { AppFontConfig.parse(raw) }
    var showPicker by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    val searchField = rememberTextFieldState()
    val query = searchField.text.toString().trim()
    val filteredApps = remember(installedApps, query) {
        val apps = installedApps.orEmpty()
        if (query.isEmpty()) {
            apps
        } else {
            apps.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
        }
    }

    fun persist(map: Map<String, AppFontEntry>) {
        ConfigState.set(AppFontKeys.CONFIGS, AppFontConfig.encode(map.values))
    }

    fun mutateEntry(packageName: String, transform: (AppFontEntry) -> AppFontEntry) {
        val current = AppFontConfig.parse(ConfigState.string(AppFontKeys.CONFIGS, ""))
        val existing = current[packageName] ?: AppFontEntry(packageName)
        // 覆盖已有键不会改变 LinkedHashMap 顺序，拖动滑条时列表不会跳到末尾。
        current[packageName] = AppFontConfig.sanitize(transform(existing))
        persist(current)
    }

    fun addApp(packageName: String) {
        val current = AppFontConfig.parse(ConfigState.string(AppFontKeys.CONFIGS, ""))
        if (!current.containsKey(packageName)) {
            current[packageName] = AppFontEntry(packageName)
            persist(current)
        }
        XposedServiceManager.ensureScope(listOf(packageName))
    }

    LaunchedEffect(showPicker) {
        if (!showPicker || installedApps != null) return@LaunchedEffect
        installedApps = withContext(Dispatchers.IO) { loadLaunchableApps(context.packageManager) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (scrollBehavior != null) {
                    Modifier.pageScrollModifiers(
                        showTopAppBar = true,
                        topAppBarScrollBehavior = scrollBehavior,
                        contentState = listState,
                    )
                } else {
                    Modifier
                }
            ),
        contentPadding = contentPadding,
    ) {
        item(key = "app_font_add") {
            AppSectionCard(topSpace = 12.dp) {
                AppArrowPreference(
                    title = stringResource(R.string.app_font_add),
                    summary = stringResource(R.string.app_font_add_summary),
                    onClick = { showPicker = true },
                )
            }
        }
        item(key = "app_font_hint") {
            MiuixText(
                text = stringResource(R.string.app_font_hint),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                modifier = Modifier.padding(horizontal = 28.dp).padding(bottom = 12.dp),
            )
        }
        if (entries.isEmpty()) {
            item(key = "app_font_empty") {
                MiuixText(
                    text = stringResource(R.string.app_font_empty),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                )
            }
        } else {
            itemsIndexed(entries.values.toList(), key = { _, entry -> entry.packageName }) { index, entry ->
                AppFontEntryCard(
                    entry = entry,
                    title = if (index == 0) stringResource(R.string.app_font_configured) else null,
                    density = density,
                    onScaleChange = { value ->
                        val rounded = ((value * 20f).roundToInt() / 20f)
                            .coerceIn(AppFontKeys.MIN_SCALE, AppFontKeys.MAX_SCALE)
                        mutateEntry(entry.packageName) { it.copy(scale = rounded) }
                    },
                    onWeightChange = { value ->
                        val rounded = ((value / AppFontKeys.WEIGHT_STEP.toFloat()).roundToInt() *
                            AppFontKeys.WEIGHT_STEP)
                            .coerceIn(AppFontKeys.MIN_WEIGHT, AppFontKeys.MAX_WEIGHT)
                        mutateEntry(entry.packageName) { it.copy(weight = rounded) }
                    },
                    onReset = {
                        mutateEntry(entry.packageName) {
                            AppFontEntry(entry.packageName, AppFontKeys.DEFAULT_SCALE, AppFontKeys.DEFAULT_WEIGHT)
                        }
                    },
                    onRemove = {
                        val current = AppFontConfig.parse(ConfigState.string(AppFontKeys.CONFIGS, ""))
                        current.remove(entry.packageName)
                        persist(current)
                    },
                )
            }
        }
    }

    if (showPicker) {
        AppDialog(
            show = true,
            title = stringResource(R.string.app_font_pick_app),
            summary = stringResource(R.string.app_font_pick_summary),
            onDismissRequest = { showPicker = false },
        ) {
            GlassTextField(
                state = searchField,
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.app_font_search_hint),
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                leadingIcon = {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Search.toImageVector(),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceContainerHigh,
                        modifier = Modifier.size(28.dp),
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        GlassIconButton(onClick = searchField::clearText, surfaceAlpha = 0f, size = 36.dp) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                                contentDescription = stringResource(R.string.search_clear),
                                modifier = Modifier.size(28.dp),
                                tint = MiuixTheme.colorScheme.onSurfaceContainerHighest,
                            )
                        }
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            when {
                installedApps == null -> MiuixText(
                    text = stringResource(R.string.app_font_loading),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                filteredApps.isEmpty() -> MiuixText(
                    text = stringResource(R.string.app_font_no_match),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                else -> {
                    val iconSizePx = with(density) { 36.dp.roundToPx() }
                    LazyColumn(modifier = Modifier.fillMaxWidth().height(360.dp)) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            val alreadyAdded = app.packageName in entries
                            val icon = remember(app.packageName, app.info, iconSizePx) {
                                runCatching {
                                    context.packageManager.getApplicationIcon(app.info)
                                        .toBitmap(iconSizePx, iconSizePx)
                                        .asImageBitmap()
                                }.getOrNull()
                            }
                            AppArrowPreference(
                                title = app.label,
                                summary = app.packageName,
                                enabled = !alreadyAdded,
                                startAction = icon?.let { bitmap ->
                                    {
                                        Icon(
                                            bitmap = bitmap,
                                            contentDescription = null,
                                            tint = Color.Unspecified,
                                            modifier = Modifier.size(36.dp),
                                        )
                                    }
                                },
                                onClick = {
                                    addApp(app.packageName)
                                    showPicker = false
                                    searchField.clearText()
                                },
                            )
                        }
                    }
                }
            }
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { showPicker = false },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AppFontEntryCard(
    entry: AppFontEntry,
    title: String?,
    density: androidx.compose.ui.unit.Density,
    onScaleChange: (Float) -> Unit,
    onWeightChange: (Float) -> Unit,
    onReset: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val packageName = entry.packageName
    val appInfo = remember(packageName) {
        runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
    }
    val appLabel = remember(packageName, appInfo) {
        appInfo?.let {
            runCatching { context.packageManager.getApplicationLabel(it).toString() }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: packageName
    }
    val iconSizePx = with(density) { 40.dp.roundToPx() }
    val icon = remember(packageName, appInfo, iconSizePx) {
        appInfo?.let {
            runCatching {
                context.packageManager.getApplicationIcon(it)
                    .toBitmap(iconSizePx, iconSizePx)
                    .asImageBitmap()
            }.getOrNull()
        }
    }
    val isDefault = AppFontConfig.isDefault(entry)
    val scalePercent = (entry.scale * 100f).roundToInt()
    val summary = if (isDefault) {
        stringResource(R.string.app_font_status_default, packageName)
    } else {
        stringResource(R.string.app_font_status, packageName, scalePercent, entry.weight)
    }

    AppSectionCard(title = title) {
        BasicComponent(
            title = appLabel,
            summary = summary,
            startAction = icon?.let { bitmap ->
                {
                    Icon(
                        bitmap = bitmap,
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(40.dp),
                    )
                }
            },
            endActions = {
                TextButton(
                    text = stringResource(R.string.app_font_remove),
                    onClick = onRemove,
                    colors = ButtonDefaults.textButtonColors(textColor = Color(0xFFDC3545)),
                    minWidth = 0.dp,
                )
            },
        )
        SliderPreference(
            value = entry.scale,
            onValueChange = onScaleChange,
            modifier = Modifier.claimPagerSwipe(),
            valueRange = AppFontKeys.MIN_SCALE..AppFontKeys.MAX_SCALE,
            steps = AppFontKeys.SCALE_STEPS,
            title = stringResource(R.string.app_font_size),
            valueText = "$scalePercent%",
        )
        SliderPreference(
            value = entry.weight.toFloat(),
            onValueChange = onWeightChange,
            modifier = Modifier.claimPagerSwipe(),
            valueRange = AppFontKeys.MIN_WEIGHT.toFloat()..AppFontKeys.MAX_WEIGHT.toFloat(),
            steps = AppFontKeys.WEIGHT_STEPS,
            title = stringResource(R.string.app_font_weight),
            valueText = entry.weight.toString(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiuixText(
                text = stringResource(R.string.app_font_restart_hint),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = stringResource(R.string.app_font_restore_default),
                onClick = onReset,
                enabled = !isDefault,
                minWidth = 0.dp,
            )
        }
    }
}

private fun loadLaunchableApps(packageManager: PackageManager): List<InstalledApp> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = runCatching {
        packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
    }.getOrDefault(emptyList())
    val byPackage = LinkedHashMap<String, InstalledApp>()
    resolved.forEach { resolveInfo ->
        val info = resolveInfo.activityInfo?.applicationInfo ?: return@forEach
        val packageName = info.packageName
        if (packageName.isBlank() || packageName in AppFontKeys.EXCLUDED_PACKAGES) return@forEach
        if (byPackage.containsKey(packageName)) return@forEach
        val label = runCatching { packageManager.getApplicationLabel(info).toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: packageName
        byPackage[packageName] = InstalledApp(packageName, label, info)
    }
    return byPackage.values.sortedWith(
        Comparator { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.label, b.label) }
    )
}
