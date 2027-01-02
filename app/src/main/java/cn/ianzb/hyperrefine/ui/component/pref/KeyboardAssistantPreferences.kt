/*
 * Adapted from HyperOSKeyboardFix 1.6.0 (https://github.com/HMQYHM/HyperOSKeyboardFix)
 * Copyright (C) 2026 HMQYHM
 * Modified for HyperRefine in 2027-01. See NOTICE.md and LICENSES/HyperOSKeyboardFix.txt.
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package cn.ianzb.hyperrefine.ui.component.pref

import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.keyboard.KeyboardRecommendedApps
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.util.LocalPreferenceBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference

/** 从已启用的输入法中选择进入白名单应用时自动切换的目标。 */
@Composable
fun KeyboardImePickerRow(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop? = LocalPreferenceBackdrop.current,
) {
    val enabled = rememberOptionEnabled(spec)
    val dependency = rememberCrossPageDependency(spec)
    val context = LocalContext.current
    val methods = remember(context) {
        context.getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            .orEmpty()
    }
    val ids = remember(methods) { listOf("") + methods.map { it.id } }
    val labels = listOf(stringResource(R.string.hook_text_not_set)) +
        methods.map { it.loadLabel(context.packageManager).toString() }
    val currentId = ConfigState.string(spec.key, spec.defaultString)
    val selectedIndex = ids.indexOf(currentId).takeIf { it >= 0 } ?: 0
    GlassDropdownPreference(
        items = labels,
        selectedIndex = selectedIndex,
        title = stringResource(spec.titleRes),
        summary = rememberOptionSummaryText(
            spec.summaryRes.takeIf { it != 0 }?.let { stringResource(it) },
        ),
        enabled = enabled,
        backdrop = backdrop,
        renderInRootScaffold = true,
        modifier = modifier,
        bottomAction = dependency?.let { { HookDependencyHint(it) } },
        onSelectedIndexChange = { index ->
            ConfigState.set(spec.key, ids.getOrElse(index) { "" })
            if (index != 0) ensureScopeFor(spec)
        },
    )
}

/** 在白名单卡片下方提供本机已安装的推荐远程控制 / 串流应用，一键加入白名单。 */
@Composable
fun KeyboardRecommendedAppsRow(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val enabled = rememberOptionEnabled(spec)
    val raw = ConfigState.string(spec.key, spec.defaultString)
    val selected = remember(raw) { parsePackageList(raw).toSet() }
    val installed by produceState(
        initialValue = emptySet<String>(),
        key1 = context.applicationContext,
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching { KeyboardRecommendedApps.installed(context.applicationContext) }
                .getOrDefault(emptySet())
        }
    }
    val extra = installed - selected
    if (extra.isEmpty()) return
    AppArrowPreference(
        title = stringResource(R.string.keyboard_assistant_recommend_apps, extra.size),
        modifier = modifier,
        enabled = enabled,
        onClick = {
            if (enabled) {
                ConfigState.set(spec.key, (selected + extra).joinToString("\n"))
            }
        },
    )
}
