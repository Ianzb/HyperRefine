package cn.ianzb.hyperrefine.hook.milink

import android.os.Environment
import cn.ianzb.hyperrefine.hook.aivs.AivsPathPolicy
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.FileNotFoundException
import java.lang.reflect.Modifier

/**
 * 阻止投屏 SDK 在外部存储生成互传目录文件。
 *
 * - 拦截在 `com.milink.service` 目录内创建目录的调用；
 * - 将指向该目录的相对路径重定向到 `MIUI/` 下。
 */
class BlockHpplayFilesHook : BaseHook() {

    override val key: String = MiLinkKeys.BLOCK_HPPLAY_FILES

    override fun init() {
        check(target.packageName == MiLinkKeys.TARGET_PACKAGE) {
            "$tag: unsupported package ${target.packageName}"
        }
        val loader = target.classLoader
        val contextPathClass = Reflect.findClass("com.hpplay.common.utils.ContextPath", loader)
        // ROM 实测 makeDir 为私有实例方法 (keys: String[], baseDir: String)，基础目录路径在 args[1]。
        val makeDir = Reflect.findMethod(
            contextPathClass,
            "makeDir",
            Array<String>::class.java,
            String::class.java,
        )
        check(!Modifier.isStatic(makeDir.modifiers) && makeDir.returnType == Void.TYPE) {
            "$tag: unexpected ContextPath.makeDir signature"
        }
        val fileUtilClass = Reflect.findClass("com.xiaomi.aivsbluetoothsdk.utils.FileUtil", loader)
        val splicingFilePath = Reflect.findMethod(
            fileUtilClass,
            "splicingFilePath",
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
        )
        check(
            Modifier.isStatic(splicingFilePath.modifiers) &&
                splicingFilePath.returnType == String::class.java
        ) {
            "$tag: unexpected FileUtil.splicingFilePath signature"
        }

        val targetRoot = File(Environment.getExternalStorageDirectory(), MiLinkKeys.TARGET_PACKAGE).absolutePath
        val separator = File.separator

        HookHelper.intercept(
            makeDir,
            mode = XposedInterface.ExceptionMode.PASSTHROUGH,
        ) { chain ->
            val blocked = runCatching {
                val path = chain.args.getOrNull(1) as? String
                path != null && HpplayPathPolicy.shouldBlockMakeDir(path, targetRoot)
            }.onFailure { HookHelper.log("$tag: evaluate makeDir path failed", it) }
                .getOrDefault(false)
            if (blocked) throw FileNotFoundException("blocked")
            chain.proceed()
        }

        HookHelper.hookBefore(splicingFilePath) { param ->
            runCatching {
                val path = param.args.getOrNull(0) as? String ?: return@runCatching
                val redirected = HpplayPathPolicy.redirectSplicingPath(path, separator)
                    ?: AivsPathPolicy.redirectSplicingPath(path, separator)
                    ?: return@runCatching
                param.setArg(0, redirected)
            }.onFailure { HookHelper.log("$tag: redirect splicing path failed", it) }
        }
    }
}
