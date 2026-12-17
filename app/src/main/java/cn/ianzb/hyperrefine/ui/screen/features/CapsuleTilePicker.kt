package cn.ianzb.hyperrefine.ui.screen.features

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleTileBridge
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleTileContract
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import cn.ianzb.hyperrefine.ui.component.pref.rememberOptionEnabled
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

internal const val CAPSULE_TILE_REQUEST_TIMEOUT_MS = 1400L

/** 行摘要：已选标签 + Spec；旧版仅标签或仅 Spec 时平滑回退。 */
internal fun capsuleTileSummary(spec: String, label: String, notSelected: String): String {
    val s = spec.trim()
    val l = label.trim()
    return when {
        s.isEmpty() && l.isEmpty() -> notSelected
        s.isEmpty() -> l
        l.isEmpty() || l == s -> s
        else -> "$l · $s"
    }
}

/** 手动输入落库：保留用户输入作为 Spec/关键字，已加载列表中有精确项时顺带保存其标签用于展示。 */
internal fun resolveManualTileSelection(
    input: String,
    entries: List<CapsuleTileBridge.TileEntry>,
): Pair<String, String> {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return "" to ""
    val matched = entries.firstOrNull { it.spec == trimmed }
        ?: entries.firstOrNull { it.label.equals(trimmed, ignoreCase = true) }
        ?: entries.firstOrNull { it.spec.equals(trimmed, ignoreCase = true) }
    return trimmed to matched?.label.orEmpty()
}

@Composable
internal fun CapsuleTilePreference(
    spec: OptionSpec,
    labelKey: String,
    modifier: Modifier = Modifier,
) {
    val enabled = rememberOptionEnabled(spec)
    val specValue = ConfigState.string(spec.key, spec.defaultString)
    val labelValue = ConfigState.string(labelKey, "")
    val notSelected = stringResource(R.string.capsule_tile_not_selected)
    var showPicker by remember { mutableStateOf(false) }

    AppArrowPreference(
        title = stringResource(spec.titleRes),
        summary = capsuleTileSummary(specValue, labelValue, notSelected),
        onClick = { if (enabled) showPicker = true },
        enabled = enabled,
        modifier = modifier,
    )
    if (showPicker) {
        CapsuleTilePickerDialog(
            spec = spec,
            labelKey = labelKey,
            onDismiss = { showPicker = false },
        )
    }
}

private fun sendCapsuleTileRequest(context: Context) {
    val request = Intent(CapsuleTileContract.ACTION_REQUEST_TILES)
        .setPackage(CapsuleTileContract.TARGET_PACKAGE)
        .putExtra(CapsuleTileContract.EXTRA_SOURCE_PACKAGE, CapsuleTileContract.MODULE_PACKAGE)
        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val options = BroadcastOptions.makeBasic().apply { setShareIdentityEnabled(true) }
            context.sendBroadcast(request, null, options.toBundle())
        } else {
            context.sendBroadcast(request)
        }
    }
}

private fun saveTileSelection(specKey: String, labelKey: String, entry: CapsuleTileBridge.TileEntry?) {
    ConfigState.set(specKey, entry?.spec.orEmpty())
    ConfigState.set(labelKey, entry?.label.orEmpty())
}

@Composable
private fun CapsuleTilePickerDialog(
    spec: OptionSpec,
    labelKey: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf<List<CapsuleTileBridge.TileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var timedOut by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var manualMode by remember { mutableStateOf(false) }

    val searchState = rememberTextFieldState()
    val query = searchState.text.toString()
    val filtered = remember(entries, query) {
        CapsuleTileContract.filterTileEntries(entries, query)
    }
    val selectedSpec = ConfigState.string(spec.key, spec.defaultString).trim()
    val selectedLabel = ConfigState.string(labelKey, "").trim()

    DisposableEffect(context, attempt) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != CapsuleTileContract.ACTION_TILES_RESULT) return
                val ctx = ctx ?: context
                val uid = runCatching { sentFromUid }.getOrDefault(-1)
                val packages = if (uid >= 0) {
                    runCatching { ctx.packageManager.getPackagesForUid(uid)?.toList() }.getOrNull()
                } else {
                    null
                }
                val source = intent.getStringExtra(CapsuleTileContract.EXTRA_SOURCE_PACKAGE)
                if (!CapsuleTileContract.isTrustedSender(
                        senderUid = uid,
                        senderPackages = packages,
                        expectedPackage = CapsuleTileContract.TARGET_PACKAGE,
                        declaredSource = source,
                    )
                ) {
                    return
                }
                val parsed = CapsuleTileContract.buildEntriesFromExtras(
                    intent.getStringArrayListExtra(CapsuleTileContract.EXTRA_TILE_SPECS),
                    intent.getStringArrayListExtra(CapsuleTileContract.EXTRA_TILE_LABELS),
                    intent.getStringArrayListExtra(CapsuleTileContract.EXTRA_TILE_CLASSES),
                )
                entries = parsed
                loading = false
                timedOut = false
            }
        }
        val registered = runCatching {
            context.registerReceiver(
                receiver,
                IntentFilter(CapsuleTileContract.ACTION_TILES_RESULT),
                Context.RECEIVER_EXPORTED,
            )
        }.isSuccess
        if (registered) {
            sendCapsuleTileRequest(context)
        } else {
            loading = false
            timedOut = true
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(attempt) {
        delay(CAPSULE_TILE_REQUEST_TIMEOUT_MS)
        if (loading) {
            loading = false
            timedOut = true
        }
    }

    fun selectEntry(entry: CapsuleTileBridge.TileEntry) {
        saveTileSelection(spec.key, labelKey, entry)
    }

    AppDialog(
        show = true,
        title = stringResource(R.string.capsule_tile_picker_title),
        summary = stringResource(spec.titleRes),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
            GlassTextField(
                state = searchState,
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.capsule_tile_search_hint),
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
                        GlassIconButton(onClick = searchState::clearText, surfaceAlpha = 0f, size = 36.dp) {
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
            when {
                loading && entries.isEmpty() -> {
                    PickerMessage(stringResource(R.string.capsule_tile_loading))
                }
                entries.isEmpty() -> {
                    PickerMessage(
                        stringResource(
                            if (timedOut) R.string.capsule_tile_timeout else R.string.capsule_tile_empty,
                        ),
                    )
                }
                filtered.isEmpty() -> {
                    PickerMessage(stringResource(R.string.capsule_tile_no_match))
                }
                else -> {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).weight(1f, fill = false),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        ) {
                            filtered.forEach { entry ->
                                val title = entry.label.ifBlank { entry.spec }
                                val selected = entry.spec == selectedSpec ||
                                    (selectedSpec.isEmpty() && selectedLabel.isNotEmpty() &&
                                        entry.label.equals(selectedLabel, ignoreCase = true))
                                CheckboxPreference(
                                    title = title,
                                    summary = entry.spec.takeIf { it != title },
                                    checked = selected,
                                    onCheckedChange = { selectEntry(entry) },
                                    checkboxLocation = CheckboxLocation.End,
                                )
                            }
                        }
                    }
                }
            }
            if (timedOut && entries.isNotEmpty()) {
                MiuixText(
                    text = stringResource(R.string.capsule_tile_stale),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.capsule_tile_manual),
                    onClick = { manualMode = true },
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.capsule_tile_retry),
                    onClick = {
                        loading = true
                        timedOut = false
                        attempt++
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !loading,
                )
                AppDialogButton(
                    text = stringResource(R.string.capsule_tile_done),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }

    if (manualMode) {
        CapsuleTileManualDialog(
            spec = spec,
            labelKey = labelKey,
            entries = entries,
            onDismiss = { manualMode = false },
            onSaved = {
                manualMode = false
                onDismiss()
            },
        )
    }
}

@Composable
private fun PickerMessage(text: String) {
    MiuixText(
        text = text,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        style = MiuixTheme.textStyles.footnote2,
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
    )
}

@Composable
private fun CapsuleTileManualDialog(
    spec: OptionSpec,
    labelKey: String,
    entries: List<CapsuleTileBridge.TileEntry>,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val current = ConfigState.string(spec.key, spec.defaultString).trim()
    val input = rememberTextFieldState(current)
    val text = input.text.toString()

    AppDialog(
        show = true,
        title = stringResource(R.string.capsule_tile_manual_title),
        summary = stringResource(R.string.capsule_tile_manual_summary),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            GlassTextField(
                state = input,
                label = stringResource(R.string.capsule_tile_manual_placeholder),
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.hook_slider_restore_default),
                    onClick = {
                        saveTileSelection(spec.key, labelKey, null)
                        onSaved()
                    },
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.action_confirm),
                    onClick = {
                        val (specValue, labelValue) = resolveManualTileSelection(text, entries)
                        ConfigState.set(spec.key, specValue)
                        ConfigState.set(labelKey, labelValue)
                        onSaved()
                    },
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}
