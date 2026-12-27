/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.browser

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData

/**
 * 浏览器偏好读取方法定位。
 *
 * 优先在 `miui.browser.util.prefs.KvPrefs` 中查找；该类的包名在新版浏览器会被 R8 混淆，
 * 因此在类名锚点无结果时退回到按精确偏好键 + `()Z` 签名全局定位唯一方法。
 */
internal object BrowserPrefLookup {

    private const val KV_PREFS_CLASS = "miui.browser.util.prefs.KvPrefs"

    fun findBooleanGetter(bridge: DexKitBridge, prefKey: String): MethodData? {
        val inKvPrefs: List<MethodData> = runCatching {
            bridge.findMethod {
                matcher {
                    declaredClass(KV_PREFS_CLASS)
                    usingEqStrings(prefKey)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.getOrNull() ?: emptyList()
        val candidates: List<MethodData> = if (inKvPrefs.isNotEmpty()) {
            inKvPrefs
        } else {
            bridge.findMethod {
                matcher {
                    usingEqStrings(prefKey)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }
        return candidates.singleOrNull()
    }
}
