package cn.ianzb.hyperrefine.ui.screen.about

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import cn.ianzb.hyperrefine.ui.component.AppLazyPage
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/** 单个第三方库信息。 */
private data class LibraryInfo(
    val name: String,
    val version: String,
    val license: String,
    val website: String,
)

private val licenseDocuments = linkedMapOf(
    "HyperRefine · AGPL-3.0-only" to "LICENSE",
    "Apache-2.0" to "Apache-2.0.txt",
    "GNU GPL v3" to "GPL-3.0.txt",
    "GNU AGPL v3" to "AGPL-3.0-or-later.txt",
    "HyperOS 键盘助手 · GPL-3.0-only" to "HyperOSKeyboardFix.txt",
    "nativehook · LGPL-3.0-only" to "LGPL-3.0-only.txt",
    "DexKit Core · LGPL v3" to "DexKit-Core.txt",
    "HyperBackground · MIT" to "MIT-HyperBackground.txt",
    "CapsuleBar · MIT" to "MIT-CapsuleBar.txt",
    "Fxxk-MiBrowser · MIT" to "MIT-Fxxk-MiBrowser.txt",
    "commonmark-java · BSD-2-Clause" to "BSD-2-Clause-commonmark.txt",
)

/** 第三方库分组。 */
private data class LicenseSection(
    val titleRes: Int,
    val libraries: List<LibraryInfo>,
)

private val licenseSections: List<LicenseSection> = listOf(
    LicenseSection(
        titleRes = R.string.licenses_section_core,
        libraries = listOf(
            LibraryInfo("Kotlin", "2.5.0", "Apache-2.0", "https://kotlinlang.org/"),
            LibraryInfo(
                "Kotlin Coroutines",
                "-",
                "Apache-2.0",
                "https://github.com/Kotlin/kotlinx.coroutines",
            ),
        ),
    ),
    LicenseSection(
        titleRes = R.string.licenses_section_ui,
        libraries = listOf(
            LibraryInfo(
                "Miuix (compose-miuix-ui)",
                "0.9.5-rc06",
                "Apache-2.0",
                "https://github.com/compose-miuix-ui/miuix",
            ),
            LibraryInfo(
                "Jetpack Compose",
                "BOM 2026.12.00",
                "Apache-2.0",
                "https://developer.android.com/jetpack/compose",
            ),
            LibraryInfo(
                "Compose Material3",
                "BOM 2026.12.00",
                "Apache-2.0",
                "https://developer.android.com/jetpack/androidx/releases/compose-material3",
            ),
            LibraryInfo(
                "Compose Material Icons Core",
                "1.7.8",
                "Apache-2.0",
                "https://developer.android.com/jetpack/androidx/releases/compose-material",
            ),
            LibraryInfo(
                "commonmark-java",
                "0.33.0",
                "BSD-2-Clause",
                "https://github.com/commonmark/commonmark-java",
            ),
        ),
    ),
    LicenseSection(
        titleRes = R.string.licenses_section_androidx,
        libraries = listOf(
            LibraryInfo(
                "AndroidX Core KTX",
                "1.20.0",
                "Apache-2.0",
                "https://developer.android.com/jetpack/androidx/releases/core",
            ),
            LibraryInfo(
                "AndroidX Activity Compose",
                "1.13.1",
                "Apache-2.0",
                "https://developer.android.com/jetpack/androidx/releases/activity",
            ),
            LibraryInfo(
                "AndroidX Lifecycle Runtime KTX",
                "2.11.1",
                "Apache-2.0",
                "https://developer.android.com/jetpack/androidx/releases/lifecycle",
            ),
            LibraryInfo(
                "AndroidX NavigationEvent",
                "1.2.0",
                "Apache-2.0",
                "https://developer.android.com/jetpack/androidx/releases/navigationevent",
            ),
            LibraryInfo(
                "AndroidX RecyclerView",
                "1.4.0",
                "Apache-2.0 · compileOnly",
                "https://developer.android.com/jetpack/androidx/releases/recyclerview",
            ),
        ),
    ),
    LicenseSection(
        titleRes = R.string.licenses_section_hook,
        libraries = listOf(
            LibraryInfo(
                "libxposed API",
                "102.0.0",
                "Apache-2.0 · compileOnly",
                "https://github.com/libxposed/api",
            ),
            LibraryInfo(
                "libxposed Service",
                "102.0.0",
                "Apache-2.0",
                "https://github.com/libxposed/service",
            ),
            LibraryInfo(
                "DexKit",
                "2.3.1",
                "Core: LGPL v3 · Java/Android: Apache-2.0",
                "https://github.com/LuckyPray/DexKit/tree/2.3.1",
            ),
        ),
    ),
    LicenseSection(
        titleRes = R.string.licenses_section_refs,
        libraries = listOf(
            LibraryInfo(
                "SukiSU-Ultra",
                "-",
                "GPL-3.0，液态玻璃底栏交互思路参考（未复用其代码）",
                "https://github.com/SukiSU-Ultra/SukiSU-Ultra",
            ),
            LibraryInfo(
                "Pengeek（米客）",
                "OS4-26.10.13-test",
                "GPL-3.0，通知与状态栏功能思路参考（独立实现，未复用其代码或资源）",
                "https://github.com/MonwF/customiuizer",
            ),
            LibraryInfo(
                "HyperPasskey",
                "-",
                "GPL-3.0，通行密钥修复思路参考（未复用其代码）",
                "https://github.com/Howard20181/HyperPasskey",
            ),
            LibraryInfo(
                "Fxxk-MiBrowser",
                "v1.3.2",
                "MIT，浏览器跳转修复思路参考（独立实现）",
                "https://github.com/DuhMatt/Fxxk-MiBrowser",
            ),
            LibraryInfo(
                "HyperConnectToolkit",
                "-",
                "Apache-2.0，设备互联功能移植",
                "https://github.com/silverpoetry/HyperConnectToolkit",
            ),
            LibraryInfo(
                "Hyper5GSwitch",
                "-",
                "Apache-2.0，移动网络面板 5G 开关思路参考（未复用其代码）",
                "https://github.com/buffcow/Hyper5GSwitch",
            ),
            LibraryInfo(
                "妙享桌面增强（酷安 @ayyya）",
                "1.10.4",
                "非开源，经酷安评论区作者授权移植（自由浮窗 / 下拉最小化 / 投屏刷新率）",
                "",
            ),
            LibraryInfo(
                "HyperBackground",
                "-",
                "MIT，顶栏渐变（MIUIX 顶栏模糊）功能移植",
                "https://github.com/Solomonstery/HyperBackground",
            ),
            LibraryInfo(
                "CapsuleBar",
                "7b8a0b8",
                "MIT，状态栏胶囊功能移植与修改",
                "https://github.com/MOUAJMD/CapsuleBar",
            ),
            LibraryInfo(
                "AndroidLiquidGlass",
                "-",
                "Apache-2.0，液态玻璃底栏组件适配；适用文件保留版权与 SPDX 声明",
                "https://github.com/Kyant0/AndroidLiquidGlass",
            ),
            LibraryInfo(
                "HyperCeiler",
                "-",
                "AGPL-3.0，部分功能逻辑复刻与适配；适用文件保留上游版权与许可声明",
                "https://github.com/ReChronoRain/HyperCeiler",
            ),
            LibraryInfo(
                "XiaomiHelper / HyperHelper",
                "-",
                "GPL-3.0-or-later（状态栏图标预览资源按 GPL-3.0），状态栏图标视觉资源（ic_stat_sys_*）、手机管家与权限管理净化、音乐、浏览器、应用商店、安装器、系统应用增强、分享面板、状态栏动作、通知增强、锁屏与运营商标签、融合设备中心及超级岛等部分功能逻辑适配；资源与适用文件保留原始版权与许可声明",
                "https://github.com/HowieHChen/XiaomiHelper",
            ),
            LibraryInfo(
                "HyperChanger",
                "-",
                "AGPL-3.0-or-later，电源菜单滑条与手机管家侧边栏扩展功能移植；适用文件保留上游版权与许可声明",
                "https://github.com/ColdP/HyperChanger",
            ),
            LibraryInfo(
                "HyperOS Keyboard Fix",
                "1.6.0",
                "GPL-3.0-only，物理键盘快捷键接管、输入法自动切换与恢复、提示通知及推荐应用目录适配；适用文件保留上游版权与 GPL v3 声明",
                "https://github.com/HMQYHM/HyperOSKeyboardFix",
            ),
            LibraryInfo(
                "HyperMax",
                "1.0.0-20261230",
                "AGPL-3.0，相机与相册编辑功能适配及传奇一瞬预览资源复用；适用文件与资源保留来源声明",
                "https://github.com/LDS-XiaoYe/HyperMax",
            ),
            LibraryInfo(
                "HyperLight",
                "-",
                "未声明开源许可，SFG API v1 公开接口兼容（未复用其代码）",
                "https://github.com/KiminonawaResa/HyperLight/blob/main/HyperLight%20SFG%20API/SOFT_GLASS_API.md",
            ),
            LibraryInfo(
                "HyperAssistant",
                "-",
                "非开源，负一屏过渡动画思路参考（未复用其代码）",
                "",
            ),
            LibraryInfo(
                "HyperVolume",
                "-",
                "未声明开源许可，仅思路参考（未复用其代码）",
                "https://github.com/Mo-SeTian/HyperVolume",
            ),
            LibraryInfo(
                "SoundMan",
                "-",
                "GPL-3.0，系统界面多应用音量面板思路参考（未复用其代码）",
                "https://github.com/killerprojecte/SoundMan",
            ),
        ),
    ),
)

@Composable
fun LicensePageContent(
    onBack: () -> Unit,
    isBlurEnabled: Boolean = true,
) {
    val uriHandler = LocalUriHandler.current
    val noticeTitle = stringResource(R.string.licenses_notice)
    var selectedDocument by rememberSaveable { mutableStateOf<String?>(null) }
    AppLazyPage(
        title = stringResource(R.string.third_party_licenses_title),
        isBlurEnabled = isBlurEnabled,
        onBack = onBack,
    ) {
        item {
            MiuixText(
                text = stringResource(R.string.licenses_header),
                color = colorScheme.onSurfaceVariantSummary,
                style = top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles.footnote2,
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 12.dp),
            )
        }

        item(key = "license_documents_title") {
            SmallTitle(text = stringResource(R.string.licenses_documents))
        }
        item(key = "license_documents") {
            AppSectionCard {
                AppArrowPreference(
                    title = noticeTitle,
                    onClick = { selectedDocument = "NOTICE.md" },
                )
                AppArrowPreference(
                    title = stringResource(R.string.licenses_corresponding_source),
                    onClick = { uriHandler.openUri("https://github.com/Ianzb/HyperRefine/releases") },
                )
                licenseDocuments.forEach { (title, filename) ->
                    AppArrowPreference(title = title, onClick = { selectedDocument = filename })
                }
            }
        }

        licenseSections.forEach { section ->
            item(key = "section_${section.titleRes}") {
                SmallTitle(text = stringResource(section.titleRes))
            }
            items(
                items = section.libraries,
                key = { "${section.titleRes}_${it.name}" },
            ) { library ->
                AppSectionCard {
                    val summary = buildString {
                        if (library.version.isNotBlank() && library.version != "-") {
                            append("v").append(library.version).append(" · ")
                        }
                        append(library.license)
                    }
                    if (library.website.isBlank()) {
                        BasicComponent(title = library.name, summary = summary)
                    } else {
                        AppArrowPreference(title = library.name, summary = summary, onClick = {
                            uriHandler.openUri(library.website)
                        })
                    }
                }
            }
        }
    }
    selectedDocument?.let { filename ->
        val title = licenseDocuments.entries.firstOrNull { it.value == filename }?.key ?: noticeTitle
        key(filename) {
            LicenseDocumentDialog(title, filename) { selectedDocument = null }
        }
    }
}

@Composable
private fun LicenseDocumentDialog(title: String, filename: String, onDismiss: () -> Unit) {
    val assets = LocalContext.current.assets
    val errorMessage = stringResource(R.string.licenses_read_failed)
    val text by produceState(initialValue = "", filename, errorMessage) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("licenses/$filename").bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                errorMessage
            }
        }
    }
    AppDialog(show = true, title = title, onDismissRequest = onDismiss) {
        SelectionContainer(
            modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
        ) {
            MiuixText(text = text)
        }
        AppDialogButtonRow {
            AppDialogButton(
                text = stringResource(android.R.string.ok),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                primary = true,
            )
        }
    }
}
