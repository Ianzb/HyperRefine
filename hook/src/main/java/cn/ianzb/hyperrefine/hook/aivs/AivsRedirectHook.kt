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
package cn.ianzb.hyperrefine.hook.aivs

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.io.File
import java.lang.reflect.Modifier

/** 将 AIVS 蓝牙 SDK 在外部存储根目录创建的目录重定向到 `MIUI/AIVS/` 下。 */
class AivsRedirectHook : BaseHook() {

    override val key: String = VoiceAssistKeys.AIVS_REDIRECT

    override fun init() {
        val loader = target.classLoader
        val fileUtilClass = findClassOrNull("com.xiaomi.aivsbluetoothsdk.utils.FileUtil", loader)
            ?: throw ClassNotFoundException("com.xiaomi.aivsbluetoothsdk.utils.FileUtil")
        val splicingFilePath = fileUtilClass.methodOrNull(
            "splicingFilePath",
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
        ) ?: throw NoSuchMethodException("FileUtil.splicingFilePath(String, String, String, String)")
        check(
            Modifier.isStatic(splicingFilePath.modifiers) &&
                splicingFilePath.returnType == String::class.java &&
                !Modifier.isAbstract(splicingFilePath.modifiers) &&
                !Modifier.isNative(splicingFilePath.modifiers) &&
                !splicingFilePath.isBridge &&
                !splicingFilePath.isSynthetic
        ) { "$tag: unexpected FileUtil.splicingFilePath signature" }

        val separator = File.separator
        safeBefore(splicingFilePath, label = "${tag}_splicingFilePath") { param ->
            if (!HookPrefs.getBoolean(key, false)) return@safeBefore
            val path = param.args.getOrNull(0) as? String ?: return@safeBefore
            val redirected = AivsPathPolicy.redirectSplicingPath(path, separator) ?: return@safeBefore
            param.setArg(0, redirected)
        }
    }
}
