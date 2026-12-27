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
package cn.ianzb.hyperrefine.hook.updater

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Modifier

/**
 * SOTA 过滤：从 `XmsUpdateInfo.pkgs` 中移除用户指定的应用包名，
 * 阻止系统通过软件 OTA 自动更新这些应用。
 */
class UpdaterSotaFilterHook : BaseHook() {

    override val key: String = UpdaterKeys.SOTA_FILTER

    override fun init() {
        check(target.packageName == UpdaterKeys.TARGET_PACKAGE) {
            "$tag: unsupported package ${target.packageName}"
        }
        val loader = target.classLoader
        val infoClass = UpdaterReflection.requireClass(
            "com.android.updater.xms.bean.XmsUpdateInfo",
            loader,
        )
        val pkgsField = runCatching { infoClass.getDeclaredField("pkgs") }.getOrElse {
            throw IllegalStateException("missing anchor field: XmsUpdateInfo.pkgs", it)
        }
        check(
            !Modifier.isStatic(pkgsField.modifiers) &&
                !Modifier.isFinal(pkgsField.modifiers) &&
                List::class.java.isAssignableFrom(pkgsField.type)
        ) {
            "$tag: unexpected XmsUpdateInfo.pkgs field"
        }
        pkgsField.isAccessible = true

        val getPkgs = UpdaterReflection.requireMethod(
            clazz = infoClass,
            name = "getPkgs",
            returnType = List::class.java,
            static = false,
        )

        safeAfter(getPkgs, label = "${tag}_getPkgs") { param ->
            if (!HookPrefs.getBoolean(UpdaterKeys.SOTA_FILTER, false)) return@safeAfter
            val blocked = UpdaterSotaFilterPolicy.parsePackages(
                HookPrefs.getString(UpdaterKeys.SOTA_FILTER_PACKAGES, ""),
            )
            if (blocked.isEmpty()) return@safeAfter
            val owner = param.thisObject ?: return@safeAfter
            val source = runCatching { pkgsField.get(owner) as? List<*> }.getOrNull()
                ?: (param.result as? List<*>)
                ?: return@safeAfter
            val filtered = UpdaterSotaFilterPolicy.filterPackages(source, blocked) ?: return@safeAfter
            pkgsField.set(owner, filtered)
            param.setResultValue(filtered)
        }
    }
}
