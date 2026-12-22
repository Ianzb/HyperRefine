package cn.ianzb.hyperrefine.hook.fileexplorer

import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

class SelectFileNameHook(
    private val selectableEnabled: Boolean,
    private val singleLineEnabled: Boolean,
) : BaseHook() {

    override val key: String = FileExplorerKeys.NAME_SELECTABLE

    override val keys: List<String> = buildList {
        if (selectableEnabled) add(FileExplorerKeys.NAME_SELECTABLE)
        if (singleLineEnabled) add(FileExplorerKeys.NAME_SINGLE_LINE)
    }

    override fun init() {
        val itemClass = Reflect.findClass("com.android.fileexplorer.view.FileListItem", target.classLoader)
        val nameField = Reflect.findField(itemClass, "mFileNameTextView")
        check(TextView::class.java.isAssignableFrom(nameField.type)) {
            "$tag: unexpected mFileNameTextView type ${nameField.type}"
        }
        val onFinishInflate = Reflect.findMethod(itemClass, "onFinishInflate")
        HookHelper.hookAfter(onFinishInflate) { param ->
            val item = param.thisObject ?: return@hookAfter
            runCatching {
                val text = nameField.get(item) as? TextView ?: return@runCatching
                if (selectableEnabled) text.setTextIsSelectable(true)
                if (singleLineEnabled) text.isSingleLine = true
            }.onFailure { HookHelper.log("$tag: apply file name style failed", it) }
        }
    }
}
