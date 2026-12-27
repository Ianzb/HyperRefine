package cn.ianzb.hyperrefine.ui.screen.features

import androidx.activity.compose.rememberLauncherForActivityResult
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerContract
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerRequest
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SEARCH_TARGET_FIRST_CARD
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.claimPagerSwipe
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import cn.ianzb.hyperrefine.xposed.XposedServiceManager
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text as MiuixText

@Composable
internal fun AppFontContent(contentPadding: PaddingValues) {
    val density = LocalDensity.current
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val raw = ConfigState.string(AppFontKeys.CONFIGS, "")
    val entries = remember(raw) { AppFontConfig.parse(raw) }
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

    val picker = rememberLauncherForActivityResult(remember { AppPickerContract() }) { packages ->
        if (packages.isNullOrEmpty()) return@rememberLauncherForActivityResult
        val current = AppFontConfig.parse(ConfigState.string(AppFontKeys.CONFIGS, ""))
        val added = packages.filterNot { it in current || it in AppFontKeys.EXCLUDED_PACKAGES }
        if (added.isNotEmpty()) {
            added.forEach { current[it] = AppFontEntry(it) }
            persist(current)
            XposedServiceManager.ensureScope(added)
        }
    }

    val addSection = remember { HookSection(specs = emptyList()) }
    val sections = remember(addSection) { listOf(addSection) }
    SearchLandingLazyColumn(
        sections = sections,
        state = listState,
        scrollBehavior = scrollBehavior,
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
        catalogPageHeaderItems(KEY_APP_FONT)
        searchSectionItem(addSection) { scope ->
            HookSectionCard(addSection, modifier = scope.sectionModifier, topSpace = 12.dp) {
                AppArrowPreference(
                    title = stringResource(R.string.app_font_add),
                    summary = stringResource(R.string.app_font_add_summary),
                    onClick = {
                        picker.launch(
                            AppPickerRequest(
                                launcherOnly = true,
                                excluded = AppFontKeys.EXCLUDED_PACKAGES.toSet(),
                                disabled = entries.keys.toSet(),
                                allowEmpty = false,
                            ),
                        )
                    },
                    // 本页没有配置项卡片：页面入口类搜索跳转以「添加」卡片作为首卡目标。
                    modifier = scope.cardModifier(SEARCH_TARGET_FIRST_CARD),
                )
            }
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
            Spacer(Modifier.weight(1f))
            TextButton(
                text = stringResource(R.string.app_font_restore_default),
                onClick = onReset,
                enabled = !isDefault,
                minWidth = 0.dp,
            )
        }
    }
}
