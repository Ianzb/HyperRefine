package cn.ianzb.hyperrefine.hook.downloadsui

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

class AlwaysShowFullLinkHook : BaseHook() {

    override val key: String = DownloadsUiKeys.SHOW_FULL_LINK

    override fun init() {
        val loader = target.classLoader
        val downloadInfo = Reflect.findClass("O0.b", loader)
        val urlField = Reflect.findField(downloadInfo, "o")
        val descriptionField = Reflect.findField(downloadInfo, "r")
        listOf(urlField, descriptionField).forEach { field ->
            check(
                !Modifier.isStatic(field.modifiers) &&
                    !Modifier.isFinal(field.modifiers) &&
                    field.type == String::class.java
            ) { "$tag: unexpected download info field ${field.name}" }
        }

        val detailHolder = Reflect.findClass("N0.k", loader)
        val showTaskDetail = Reflect.findMethod(detailHolder, "p0", downloadInfo)
        check(
            !Modifier.isStatic(showTaskDetail.modifiers) &&
                showTaskDetail.returnType == Void.TYPE
        ) { "$tag: unexpected showTaskDetail signature" }

        HookHelper.hookBefore(showTaskDetail) { param ->
            val task = param.args.getOrNull(0) ?: return@hookBefore
            val url = runCatching { urlField.get(task) as? String }.getOrNull()
            HookHelper.log("$tag: show full download link: $url")
            runCatching { descriptionField.set(task, "") }
                .onFailure { error -> HookHelper.log("$tag: clear download description failed", error) }
        }
    }
}
