package cn.ianzb.hyperrefine.hook.packageinstaller

import android.content.Context
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

class PackageInstallerHideStoreReviewHook : BaseHook() {
    override val key: String get() = PackageInstallerAdditionalKeys.HIDE_STORE_REVIEW

    private val hiddenRoots: MutableMap<View, Boolean> =
        Collections.synchronizedMap(WeakHashMap<View, Boolean>())

    override fun init() {
        val loader = target.classLoader
        val viewClass = PackageInstallerAdditionalReflection.requireClass(VIEW_CLASS, loader)
        val holderClass = PackageInstallerAdditionalReflection.requireClass(HOLDER_CLASS, loader)
        val bind = PackageInstallerAdditionalReflection.requireMethod(
            viewClass,
            "s",
            Void.TYPE,
            listOf(holderClass),
            static = false,
        )
        val getRoot = PackageInstallerAdditionalReflection.requireMethod(
            holderClass,
            "getClRoot",
            View::class.java,
            emptyList(),
            static = false,
        )
        val (dataField, textFields) = resolveDataField(viewClass)

        HookHelper.hookAfter(bind) { param ->
            try {
                if (param.args.size != 1) return@hookAfter
                val holder = param.args[0] ?: return@hookAfter
                val root = getRoot.invoke(holder) as? View ?: return@hookAfter
                val self = param.thisObject ?: return@hookAfter
                val data = dataField.get(self)
                if (data == null) {
                    restoreRoot(root)
                    return@hookAfter
                }
                val targetText = loadReviewHint(root.context)
                val texts = textFields.map { it.get(data) as? CharSequence }
                if (PackageInstallerAdditionalPolicy.matchesReviewHint(texts, targetText)) {
                    hiddenRoots[root] = true
                    if (root.visibility != View.GONE) root.visibility = View.GONE
                } else {
                    restoreRoot(root)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: review hint bind failed", t)
            }
        }
    }

    private fun resolveDataField(viewClass: Class<*>): Pair<Field, List<Field>> {
        val candidates = PackageInstallerAdditionalReflection.hierarchyFields(viewClass).filter { field ->
            if (Modifier.isStatic(field.modifiers)) return@filter false
            if (!field.type.name.startsWith(viewClass.name + "$")) return@filter false
            textFields(field.type).size >= 3
        }
        check(candidates.size == 1) {
            "unexpected hint data fields: ${candidates.map { it.name }}"
        }
        val dataField = candidates.single().apply { isAccessible = true }
        val fields = textFields(dataField.type).onEach { it.isAccessible = true }
        check(fields.isNotEmpty()) { "hint data has no CharSequence fields" }
        return dataField to fields
    }

    private fun textFields(clazz: Class<*>): List<Field> =
        clazz.declaredFields.filter { field ->
            !Modifier.isStatic(field.modifiers) &&
                CharSequence::class.java.isAssignableFrom(field.type)
        }

    private fun loadReviewHint(context: Context): String? {
        val id = context.resources.getIdentifier(
            PackageInstallerAdditionalPolicy.REVIEW_HINT_RESOURCE,
            "string",
            PackageInstallerAdditionalKeys.TARGET_PACKAGE,
        )
        if (id == 0) return null
        return runCatching { context.getString(id) }.getOrNull()
    }

    private fun restoreRoot(root: View) {
        if (hiddenRoots.remove(root) != null && root.visibility == View.GONE) {
            root.visibility = View.VISIBLE
        }
    }

    private companion object {
        const val VIEW_CLASS =
            "com.miui.packageInstaller.ui.listcomponets.FullSafeInstallHintViewObject"
        const val HOLDER_CLASS =
            "com.miui.packageInstaller.ui.listcomponets.FullSafeInstallHintViewObject\$ViewHolder"
    }
}
