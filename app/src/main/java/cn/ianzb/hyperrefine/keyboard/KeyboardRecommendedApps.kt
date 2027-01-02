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
package cn.ianzb.hyperrefine.keyboard

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Locale

/** 推荐的远程控制、串流与云游戏应用目录，用于键盘助手白名单一键补全。 */
internal object KeyboardRecommendedApps {
    private val DEFAULT_PACKAGES = setOf(
        "com.valvesoftware.steamlink",
        "com.netease.uuremote",
        "com.microsoft.rdc.androidx",
        "com.microsoft.rdc.android",
        "com.microsoft.rdc.android.beta",
        "com.carriez.flutter_hbb",
        "com.limelight",
        "com.parsec.client",
        "tv.parsec.client",
        "com.anydesk.anydeskandroid",
        "com.teamviewer.teamviewer.market.mobile",
        "com.google.chromeremotedesktop",
        "com.splashtop.remote.pad.v2",
        "com.splashtop.remote",
        "com.p5sys.android.jump",
        "com.realvnc.viewer.android",
        "com.nomachine.nxplayer",
        "com.aomei.anyviewer",
        "com.prosoftnet.rpc",
        "com.citrixonline.gotomypc",
        "com.logmein.logmeinpro2",
        "com.zoho.assist",
        "com.islonline.isllight.mobile.android",
        "it.nanosystems.supremo",
        "com.oray.sunlogin",
        "youqu.android.todesk",
        "com.example.raylink_flutter",
        "com.zuler.deskin",
        "com.sand.airdroid",
        "com.sand.airmirror",
        "com.sand.aircast",
        "com.koushikdutta.vysor",
        "com.samsung.android.galaxycontinuity",
        "com.microsoft.appmanager",
        "org.kde.kdeconnect_tp",
        "com.playstation.remoteplay",
        "com.microsoft.xboxone.smartglass",
        "com.metallic.chiaki",
        "com.streetpea.chiaki4deck",
        "com.studio08.xbgamestream.xbox.game.stream",
        "com.nvidia.geforcenow",
        "com.gamepass",
        "com.amazon.spider",
        "com.boosteroid.streaming",
        "com.blacknut.app",
        "com.blade.shadowcloudgaming",
        "com.netboom.cloudgaming.vortex_stadia",
        "com.chikii.game",
        "cn.emagsoftware.gamehall",
        "com.tencent.start",
        "com.netease.cloudgame",
        "com.netease.android.cloudgame",
    )

    private val DEFAULT_LABEL_ALIASES: List<String> = listOf(
        "steamlink",
        "网易uu远程",
        "windowsapp",
        "moonlight",
        "moonlightgamestreaming",
        "parsec",
        "anydesk",
        "anydeskremotedesktop",
        "teamviewer",
        "teamviewerremotecontrol",
        "rustdesk",
        "chromeremotedesktop",
        "microsoftremotedesktop",
        "splashtop",
        "splashtoppersonal",
        "jumpdesktop",
        "realvncviewer",
        "vncviewer",
        "nomachine",
        "anyviewer",
        "anyviewerremotedesktop",
        "remotepc",
        "remotepcviewer",
        "gotomypc",
        "logmein",
        "zohoassist",
        "isllight",
        "supremo",
        "向日葵远程控制",
        "向日葵",
        "todesk",
        "raylink",
        "raylink远程控制",
        "deskin",
        "deskinremotedesktop",
        "gameviewer",
        "爱思远控",
        "airdroid",
        "airmirror",
        "airdroidcast",
        "vysor",
        "samsungflow",
        "linktowindows",
        "kdeconnect",
        "psremoteplay",
        "xbox",
        "chiaki",
        "chiaking",
        "xbplay",
        "xstreaming",
        "nvidiageforcenow",
        "geforcenow",
        "xboxcloudgaming",
        "amazonluna",
        "boosteroid",
        "blacknut",
        "shadowpc",
        "netboom",
        "chikii",
        "咪咕快游",
        "start云游戏",
        "网易云游戏",
        "腾讯先锋",
        "随乐游",
        "达龙云电脑",
        "极云普惠云电脑",
        "海马云电脑",
    ).mapTo(linkedSetOf()) { label ->
        normalizeLabel(label)
    }.filter { it.isNotEmpty() }

    internal fun normalizeLabel(label: String): String =
        label.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

    internal fun matchesLabel(label: String): Boolean {
        val normalized = normalizeLabel(label)
        if (normalized.isEmpty()) return false
        return DEFAULT_LABEL_ALIASES.any { alias ->
            normalized == alias || normalized.startsWith(alias) || normalized.endsWith(alias)
        }
    }

    internal fun recommendedPackages(): Set<String> = DEFAULT_PACKAGES

    fun installed(context: Context): Set<String> {
        val packageManager = context.packageManager
        val installedPackages = DEFAULT_PACKAGES.filterTo(linkedSetOf()) { packageName ->
            runCatching {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(0),
                )
            }.isSuccess
        }
        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(
            launcherIntent,
            PackageManager.ResolveInfoFlags.of(0),
        ).forEach { resolveInfo ->
            val packageName = resolveInfo.activityInfo?.packageName ?: return@forEach
            val label = runCatching { resolveInfo.loadLabel(packageManager).toString() }.getOrNull()
                ?: return@forEach
            if (matchesLabel(label)) {
                installedPackages += packageName
            }
        }
        return installedPackages
    }
}
