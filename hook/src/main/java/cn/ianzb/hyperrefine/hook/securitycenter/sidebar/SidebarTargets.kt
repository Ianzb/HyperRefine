/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package cn.ianzb.hyperrefine.hook.securitycenter.sidebar

/**
 * Names from one SecurityCenter build must stay together. Obfuscated classes change roles
 * between builds, so resolve the mapping by class shape instead of the version string.
 */
internal enum class SidebarTargets(
    val adapter: String,
    val adapterCreateHolder: String,
    val video: String,
    val videoMaterialMethod: String,
    val conversation: String,
    val conversationMaterialMethod: String,
    val gameMainView: String,
    val brightnessView: String,
    val material: String,
    val materialGlassCheck: String,
    val bloom: String,
    val displayUtils: String,
    val displayPortraitMethod: String,
    val applicationGetter: String,
    val blurPassWindowMethod: String,
    val item: String,
    val app: String,
    val shortcut: String,
    val turboInitMethod: String,
    val turboFixedParamsMethod: String,
    val turboIsLeftMethod: String,
    val turboMaterialRefreshMethod: String,
    val turboFinalBackgroundMethod: String?,
    val turboApplyGlassMethod: String?,
    val turboApplyShadowMethod: String?,
    val turboUtils: String,
    val utilsContentHeight: String,
    val utilsToolboxHeight: String?,
    val utilsLayoutHeight: String,
    val utilsLayoutHeightWithArg: String,
    val utilsAnimWidth: String,
    val utilsMaxHeight: String,
    val animHeightWithViewGroup: Boolean,
    val dockInitBottomMethod: String,
    val dockInitListMethod: String,
    val dockBottomMaterialMethod: String,
    val dockBottomIconMethod: String,
    val sidebarWrapper: String,
    val allAppsPanel: String,
    val allAppsUpdateSpecMethod: String,
    val allAppsSpecHelper: String,
    val allAppsSpecData: String,
    val allAppsMaterialHelper: String,
    val allAppsMaterialHasDockMode: Boolean,
    val allAppsViewModel: String,
    /** Sidebar dock manager class (pinned + recent app list); null when not verified for this build. */
    val dockManager: String?,
    /** Build-specific class that disambiguates entries sharing adapter and all-apps panel. */
    val probeClass: String? = null,
) {
    V13_6_3(
        adapter = "x7.e",
        adapterCreateHolder = "H",
        video = "gb.p",
        videoMaterialMethod = "t",
        conversation = "s8.i",
        conversationMaterialMethod = "E",
        gameMainView = "com.miui.gamebooster.windowmanager.newbox.z1",
        brightnessView = "com.miui.gamebooster.windowmanager.newbox.w1",
        material = "vq",
        materialGlassCheck = "u",
        bloom = "c",
        displayUtils = "q4",
        displayPortraitMethod = "M",
        applicationGetter = "B",
        blurPassWindowMethod = "k",
        item = "a8.i",
        app = "a8.c",
        shortcut = "c8.c",
        turboInitMethod = "C",
        turboFixedParamsMethod = "v",
        turboIsLeftMethod = "G",
        turboMaterialRefreshMethod = "S",
        turboFinalBackgroundMethod = null,
        turboApplyGlassMethod = null,
        turboApplyShadowMethod = null,
        turboUtils = "com.miui.gamebooster.windowmanager.newbox.y2",
        utilsContentHeight = "c",
        utilsToolboxHeight = null,
        utilsLayoutHeight = "e",
        utilsLayoutHeightWithArg = "f",
        utilsAnimWidth = "g",
        utilsMaxHeight = "i",
        animHeightWithViewGroup = false,
        dockInitBottomMethod = "s",
        dockInitListMethod = "t",
        dockBottomMaterialMethod = "L",
        dockBottomIconMethod = "M",
        sidebarWrapper = "com.miui.dock.sidebar.p",
        allAppsPanel = "com.miui.dock.allapps.w",
        allAppsUpdateSpecMethod = "v0",
        allAppsSpecHelper = "com.miui.dock.allapps.x",
        allAppsSpecData = "com.miui.dock.allapps.y",
        allAppsMaterialHelper = "com.miui.dock.allapps.f0",
        allAppsMaterialHasDockMode = false,
        allAppsViewModel = "com.miui.dock.allapps.g0",
        dockManager = null,
    ),
    V13_8_1(
        adapter = "w7.e",
        adapterCreateHolder = "H",
        video = "fb.p",
        videoMaterialMethod = "t",
        conversation = "r8.i",
        conversationMaterialMethod = "E",
        gameMainView = "com.miui.gamebooster.windowmanager.newbox.z1",
        brightnessView = "com.miui.gamebooster.windowmanager.newbox.w1",
        material = "qq",
        materialGlassCheck = "u",
        bloom = "a",
        displayUtils = "t4",
        displayPortraitMethod = "M",
        applicationGetter = "B",
        blurPassWindowMethod = "k",
        item = "z7.i",
        app = "z7.c",
        shortcut = "b8.c",
        turboInitMethod = "C",
        turboFixedParamsMethod = "v",
        turboIsLeftMethod = "G",
        turboMaterialRefreshMethod = "S",
        turboFinalBackgroundMethod = null,
        turboApplyGlassMethod = null,
        turboApplyShadowMethod = null,
        turboUtils = "com.miui.gamebooster.windowmanager.newbox.y2",
        utilsContentHeight = "c",
        utilsToolboxHeight = null,
        utilsLayoutHeight = "e",
        utilsLayoutHeightWithArg = "f",
        utilsAnimWidth = "g",
        utilsMaxHeight = "i",
        animHeightWithViewGroup = false,
        dockInitBottomMethod = "s",
        dockInitListMethod = "t",
        dockBottomMaterialMethod = "L",
        dockBottomIconMethod = "M",
        sidebarWrapper = "com.miui.dock.sidebar.p",
        allAppsPanel = "com.miui.dock.allapps.w",
        allAppsUpdateSpecMethod = "v0",
        allAppsSpecHelper = "com.miui.dock.allapps.x",
        allAppsSpecData = "com.miui.dock.allapps.y",
        allAppsMaterialHelper = "com.miui.dock.allapps.f0",
        allAppsMaterialHasDockMode = false,
        allAppsViewModel = "com.miui.dock.allapps.g0",
        dockManager = "y7.w",
        probeClass = "qq.j",
    ),
    V13_8_0_PAD(
        adapter = "w7.e",
        adapterCreateHolder = "H",
        video = "gb.p",
        videoMaterialMethod = "t",
        conversation = "r8.i",
        conversationMaterialMethod = "E",
        gameMainView = "com.miui.gamebooster.windowmanager.newbox.z1",
        brightnessView = "com.miui.gamebooster.windowmanager.newbox.w1",
        material = "rq",
        materialGlassCheck = "u",
        bloom = "a",
        displayUtils = "t4",
        displayPortraitMethod = "M",
        applicationGetter = "B",
        blurPassWindowMethod = "k",
        item = "z7.i",
        app = "z7.c",
        shortcut = "b8.c",
        turboInitMethod = "C",
        turboFixedParamsMethod = "v",
        turboIsLeftMethod = "G",
        turboMaterialRefreshMethod = "S",
        turboFinalBackgroundMethod = null,
        turboApplyGlassMethod = null,
        turboApplyShadowMethod = null,
        turboUtils = "com.miui.gamebooster.windowmanager.newbox.y2",
        utilsContentHeight = "c",
        utilsToolboxHeight = null,
        utilsLayoutHeight = "e",
        utilsLayoutHeightWithArg = "f",
        utilsAnimWidth = "g",
        utilsMaxHeight = "i",
        animHeightWithViewGroup = false,
        dockInitBottomMethod = "s",
        dockInitListMethod = "t",
        dockBottomMaterialMethod = "L",
        dockBottomIconMethod = "M",
        sidebarWrapper = "com.miui.dock.sidebar.p",
        allAppsPanel = "com.miui.dock.allapps.w",
        allAppsUpdateSpecMethod = "v0",
        allAppsSpecHelper = "com.miui.dock.allapps.x",
        allAppsSpecData = "com.miui.dock.allapps.y",
        allAppsMaterialHelper = "com.miui.dock.allapps.f0",
        allAppsMaterialHasDockMode = false,
        allAppsViewModel = "com.miui.dock.allapps.g0",
        dockManager = "y7.w",
        probeClass = "rq.g",
    ),
    V14_2_1(
        adapter = "w7.e",
        adapterCreateHolder = "J",
        video = "fb.p",
        videoMaterialMethod = "v",
        conversation = "r8.i",
        conversationMaterialMethod = "H",
        gameMainView = "com.miui.gamebooster.windowmanager.newbox.a2",
        brightnessView = "com.miui.gamebooster.windowmanager.newbox.x1",
        material = "oq",
        materialGlassCheck = "x",
        bloom = "a",
        displayUtils = "f5",
        displayPortraitMethod = "P",
        applicationGetter = "F",
        blurPassWindowMethod = "g",
        item = "z7.i",
        app = "z7.c",
        shortcut = "b8.c",
        turboInitMethod = "O",
        turboFixedParamsMethod = "G",
        turboIsLeftMethod = "U",
        turboMaterialRefreshMethod = "s0",
        turboFinalBackgroundMethod = "s0",
        turboApplyGlassMethod = "q0",
        turboApplyShadowMethod = "r0",
        turboUtils = "com.miui.gamebooster.windowmanager.newbox.c3",
        utilsContentHeight = "d",
        utilsToolboxHeight = "f",
        utilsLayoutHeight = "h",
        utilsLayoutHeightWithArg = "i",
        utilsAnimWidth = "j",
        utilsMaxHeight = "l",
        animHeightWithViewGroup = true,
        dockInitBottomMethod = "w",
        dockInitListMethod = "x",
        dockBottomMaterialMethod = "S",
        dockBottomIconMethod = "T",
        sidebarWrapper = "com.miui.dock.sidebar.q",
        allAppsPanel = "com.miui.dock.allapps.y",
        allAppsUpdateSpecMethod = "B0",
        allAppsSpecHelper = "com.miui.dock.allapps.z",
        allAppsSpecData = "com.miui.dock.allapps.a0",
        allAppsMaterialHelper = "com.miui.dock.allapps.h0",
        allAppsMaterialHasDockMode = true,
        allAppsViewModel = "com.miui.dock.allapps.i0",
        dockManager = null,
    );

    companion object {
        private const val TURBO_LAYOUT = "com.miui.gamebooster.windowmanager.newbox.TurboLayout"

        /**
         * Match both the DockLayout adapter and the AllApps panel class so builds sharing
         * `w7.e` stay distinct. Fails closed when no complete mapping is known.
         */
        fun resolve(loader: ClassLoader): SidebarTargets {
            val turbo = loader.loadClass(TURBO_LAYOUT)
            val dock = turbo.getDeclaredMethod("getDockLayout").returnType
            val adapterName = dock.getDeclaredField("d").type.name
            val appsPanelName = turbo.getDeclaredMethod("getAppsLayout").returnType.name
            val matches = entries.filter { entry ->
                entry.adapter == adapterName && entry.allAppsPanel == appsPanelName &&
                    (entry.probeClass == null ||
                        runCatching { loader.loadClass(entry.probeClass) }.isSuccess)
            }
            check(matches.size == 1) {
                "Unsupported sidebar target: adapter=$adapterName, allAppsPanel=$appsPanelName, matches=${matches.map { it.name }}"
            }
            return matches.single()
        }

        /**
         * Best-effort signature dump used when [resolve] fails on an unrecognized build
         * (e.g. a tablet whose gamebooster/dock component is a different obfuscated build).
         * The output is enough to map a new SidebarTargets entry without the APK.
         */
        fun diagnose(loader: ClassLoader): String = runCatching {
            val sb = StringBuilder()
            val turbo = runCatching { loader.loadClass(TURBO_LAYOUT) }.getOrNull()
            if (turbo == null) {
                return@runCatching "TurboLayout($TURBO_LAYOUT) not found in this classloader"
            }
            sb.append("TurboLayout=").append(turbo.name)
            val dock = runCatching { turbo.getDeclaredMethod("getDockLayout").returnType }.getOrNull()
            sb.append("; getDockLayout=").append(dock?.name)
            if (dock != null) {
                sb.append("; dockFields=[")
                dock.declaredFields.joinTo(sb, ",") { "${it.name}:${it.type.name}" }
                sb.append("]")
            }
            val apps = runCatching { turbo.getDeclaredMethod("getAppsLayout").returnType }.getOrNull()
            sb.append("; getAppsLayout=").append(apps?.name)
            val dockWindowType = runCatching { turbo.getDeclaredMethod("getDockWindowType").returnType }.getOrNull()
            sb.append("; getDockWindowType=").append(dockWindowType?.name)
            if (dockWindowType != null) {
                sb.append("; dockWindowMethods=[")
                dockWindowType.declaredMethods.joinTo(sb, ",") { m ->
                    "${m.name}(${m.parameterTypes.joinToString(",") { p -> p.simpleName }})"
                }
                sb.append("]")
            }
            sb.append("; turboDockMethods=[")
            turbo.declaredMethods
                .filter { m ->
                    val n = m.name
                    n.contains("Glass", true) || n.contains("Background", true) ||
                        n.contains("Shadow", true) || n.contains("Dock", true) || n.contains("Layout", true)
                }
                .joinTo(sb, ",") { m ->
                    "${m.name}(${m.parameterTypes.joinToString(",") { p -> p.simpleName }})"
                }
            sb.append("]")
            sb.toString()
        }.getOrElse { "diagnose failed: ${it.javaClass.simpleName}: ${it.message}" }
    }
}
