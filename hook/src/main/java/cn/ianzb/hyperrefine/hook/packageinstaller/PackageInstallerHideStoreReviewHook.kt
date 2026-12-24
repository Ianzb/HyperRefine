package cn.ianzb.hyperrefine.hook.packageinstaller

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 隐藏安装页「未经小米安全审核」提示。
 *
 * 通过 DexKit 定位实际创建提示项的工厂方法；命中审核提示文案时让工厂返回 null，
 * 由列表构建流程跳过该项，避免保留 View 后再设 GONE 造成的布局空位与复用残留。
 */
class PackageInstallerHideStoreReviewHook : BaseHook() {
    override val key: String get() = PackageInstallerAdditionalKeys.HIDE_STORE_REVIEW

    private val filterFailureLogged = AtomicBoolean(false)
    private val filteredLogged = AtomicBoolean(false)

    override fun init() {
        val loader = target.classLoader
        val viewClass = PackageInstallerAdditionalReflection.requireClass(VIEW_CLASS, loader)
        val (dataField, textFields) = resolveDataField(viewClass)
        val contextAccessor = resolveContextAccessor(viewClass)
        val source = target.applicationInfo?.sourceDir
            ?: throw HookSkippedException("installer source unavailable")

        val builders: List<Method>
        val proof = InstallerReviewHintProof(source)
        val index = InstallerDexKitIndex.open(source)
        try {
            val resolved = resolveBuilders(viewClass, index, proof, loader)
            val deoptimize = resolved.flatMap { (data, _) ->
                listOf(data) + InstallerDeoptimization.callers(
                    index,
                    InstallerResolvedPoint("hide_review", data),
                )
            }.distinctBy { it.descriptor }
            InstallerDeoptimization.prepare("hide_review", deoptimize, loader)
            builders = resolved.map { it.second }
        } finally {
            runCatching { index.close() }
                .onFailure { HookHelper.log("$tag: dex index close failed", it) }
        }
        HookHelper.log("$tag: resolved ${builders.size} null-safe review hint builders")

        InstallerContract.installAtomically(builders.map { method ->
            {
                val handle = HookHelper.hookAfter(method) { param ->
                    try {
                        val result = param.result ?: return@hookAfter
                        if (!viewClass.isInstance(result)) return@hookAfter
                        val data = dataField.get(result) ?: return@hookAfter
                        val texts = textFields.map { it.get(data) as? CharSequence }
                        val context = contextAccessor.invoke(result) as? Context ?: return@hookAfter
                        val targetText = loadReviewHint(context) ?: return@hookAfter
                        if (PackageInstallerAdditionalPolicy.matchesReviewHint(texts, targetText)) {
                            // 返回 null 让宿主列表跳过该项，不保留隐藏 View。
                            param.setResultValue(null)
                            if (filteredLogged.compareAndSet(false, true)) {
                                HookHelper.log("$tag: review hint item filtered")
                            }
                        }
                    } catch (t: Throwable) {
                        if (filterFailureLogged.compareAndSet(false, true)) {
                            HookHelper.log("$tag: review hint filter failed", t)
                        }
                    }
                }
                val remove: () -> Unit = { handle.unhook() }
                remove
            }
        })
    }

    private fun resolveBuilders(
        viewClass: Class<*>,
        index: InstallerDexIndex,
        proof: InstallerReviewHintProof,
        loader: ClassLoader?,
    ): List<Pair<InstallerMethod, Method>> {
        val constructors = index.findMethods(
            InstallerMethodQuery(owner = viewClass.name, isStatic = false)
        ).filter { it.name == "<init>" && it.owner == viewClass.name }
        check(constructors.isNotEmpty()) {
            "missing constructors for ${viewClass.name}"
        }

        val candidates = constructors.asSequence()
            .flatMap { index.callers(it.descriptor).asSequence() }
            .filter { it.name != "<init>" && it.name != "<clinit>" }
            .distinctBy { it.descriptor }
            .mapNotNull { data ->
                val returnType = InstallerReflection.type(data.returnType, loader)
                if (!PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                        data.name,
                        returnType,
                        0,
                        viewClass,
                    )
                ) {
                    return@mapNotNull null
                }
                val method = InstallerReflection.method(data, loader)
                if (!PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                        data.name,
                        method.returnType,
                        method.modifiers,
                        viewClass,
                    )
                ) {
                    return@mapNotNull null
                }
                data to method
            }
            .toList()

        check(candidates.isNotEmpty()) {
            "no eligible review hint builders for ${viewClass.name}; native prompt preserved"
        }
        val selection = InstallerReviewHintRules(index, proof).select(candidates.map { it.first })
        selection.rejected.take(MAX_REJECTED_LOGS).forEach { rejected ->
            HookHelper.log(
                "$tag: skipped review hint builder ${rejected.method.owner}#${rejected.method.name}: ${rejected.reason}"
            )
        }
        if (selection.rejected.size > MAX_REJECTED_LOGS) {
            HookHelper.log("$tag: skipped ${selection.rejected.size - MAX_REJECTED_LOGS} more unsafe review hint builder(s)")
        }
        val byDescriptor = candidates.associateBy { it.first.descriptor }
        val accepted = selection.accepted.mapNotNull { byDescriptor[it.descriptor] }
        check(accepted.isNotEmpty()) {
            "no null-safe review hint builders for ${viewClass.name}; native prompt preserved"
        }
        return accepted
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

    private fun resolveContextAccessor(viewClass: Class<*>): Method {
        val candidates = PackageInstallerAdditionalReflection.hierarchyMethods(viewClass).filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !method.isSynthetic &&
                !method.isBridge &&
                method.returnType == Context::class.java &&
                method.parameterCount == 0
        }
        check(candidates.size == 1) {
            "unexpected context accessors in ${viewClass.name}: ${candidates.map { it.name }}"
        }
        return candidates.single().apply { isAccessible = true }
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

    private companion object {
        const val VIEW_CLASS =
            "com.miui.packageInstaller.ui.listcomponets.FullSafeInstallHintViewObject"
        const val MAX_REJECTED_LOGS = 8
    }
}
