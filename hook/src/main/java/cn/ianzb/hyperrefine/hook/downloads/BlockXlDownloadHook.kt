package cn.ianzb.hyperrefine.hook.downloads

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.IOException
import java.lang.reflect.Modifier

class BlockXlDownloadHook : BaseHook() {

    override val key: String = DownloadsKeys.BLOCK_XL_DOWNLOAD

    override fun init() {
        val loader = target.classLoader
        val config = Reflect.findClass("com.android.providers.downloads.config.XLConfig", loader)
        val setDebug = Reflect.findMethod(
            config,
            "setDebug",
            Context::class.java,
            Boolean::class.javaPrimitiveType!!,
            String::class.java,
        )
        val setSoDebug = Reflect.findMethod(
            config,
            "setSoDebug",
            Boolean::class.javaPrimitiveType!!,
            String::class.java,
        )
        listOf(setDebug, setSoDebug).forEach { method ->
            check(Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE) {
                "$tag: unexpected XLConfig.${method.name} signature"
            }
            HookHelper.hookBefore(method) { param -> param.setResultValue(null) }
        }

        val fileUtil = Reflect.findClass("com.android.providers.downloads.util.FileUtil", loader)
        val createFile = Reflect.findMethod(fileUtil, "createFile", String::class.java)
        check(
            Modifier.isStatic(createFile.modifiers) &&
                createFile.returnType == File::class.java
        ) { "$tag: unexpected FileUtil.createFile signature" }

        HookHelper.intercept(
            createFile,
            mode = XposedInterface.ExceptionMode.PASSTHROUGH,
        ) { chain ->
            val path = chain.args.getOrNull(0) as? String
            if (XlDownloadPolicy.shouldBlock(path)) {
                throw IOException("${XlDownloadPolicy.BLOCKED_SEGMENT} is blocked")
            }
            chain.proceed()
        }
    }
}
