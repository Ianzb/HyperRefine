package cn.ianzb.hyperrefine.hook.camera

import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.MethodDataList

/**
 * 相机模式编辑解锁：
 * - 编辑列表把拍照、录像、拍立得等标记为 viewType 10，该类型在「固定到首屏」「更多」
 *   两个适配器中都禁止长按拖动并显示为禁用样式。将两个 `getItemViewType` 返回的 10 改为 0 后，
 *   这些模式可正常调整顺序、在首屏与折叠区之间移动，原有保存逻辑会自动持久化新顺序；
 * - 首屏最多 10 个模式下，原拖拽方法会直接拒绝从折叠区移入。这里仅在该满额跨区拖动时接管，
 *   复用原目标位置计算与适配器插入/移除逻辑完成移动，其他拖动仍走原实现。
 */
internal object CameraModeEditDexKit {
    private fun viewTypeMethod(bridge: DexKitBridge, anchor: String): List<MethodData> {
        val anchors = bridge.findMethod(
            FindMethod().apply {
                matcher { usingStrings(anchor) }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
        val classNames = anchors.map { it.declaredClassName }.distinct()
        return classNames.flatMap { className ->
            bridge.findMethod(
                FindMethod().apply {
                    matcher {
                        declaredClass(className)
                        name("getItemViewType")
                        paramCount(1)
                        returnType("int")
                    }
                },
            ).distinctBy { CameraGateDexKit.identity(it) }
        }.filter { it.methodSign == "(I)I" }.distinctBy { CameraGateDexKit.identity(it) }
    }

    val viewTypes: IDexKitList = IDexKitList { bridge ->
        val common = viewTypeMethod(bridge, "BaseEditCommonModeAdapter")
        val more = viewTypeMethod(bridge, "BaseModeAdapter")
        val selected = (common + more).distinctBy { CameraGateDexKit.identity(it) }
        HookHelper.log(
            "${M3Contract.TAG}: mode edit viewTypes common=" +
                common.map { "${it.declaredClassName}#${it.name}${it.methodSign}" } +
                " more=" + more.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (selected.size == 2) MethodDataList(selected) else MethodDataList()
    }

    val dragMove: IDexKitList = IDexKitList { bridge ->
        val matches = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings("isItemCanChangeRecycler: false . favorite mode full!")
                    paramCount(2)
                    returnType("boolean")
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter { it.methodSign == "(FF)Z" }
        HookHelper.log(
            "${M3Contract.TAG}: mode edit dragMove=" +
                matches.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (matches.size == 1) MethodDataList(matches) else MethodDataList()
    }
}

class CameraModeEditorHook : BaseHook() {
    override val tag = "CameraModeEditor"
    override val key = CameraKeys.CAMERA_MODE_EDIT_UNLOCK

    private var commonViewType: Method? = null
    private var moreViewType: Method? = null
    private var dragMove: Method? = null

    private var layoutField: Field? = null
    private var sourceTagField: Field? = null
    private var sourceRecyclerField: Field? = null
    private var sourcePosField: Field? = null
    private var dragStateField: Field? = null
    private var qField: Field? = null
    private var draggedItemField: Field? = null
    private var commonRecyclerField: Field? = null
    private val itemCodeFields = ConcurrentHashMap<Class<*>, Field>()

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        val viewTypes = optionalMemberList<Method>("ViewTypes", CameraModeEditDexKit.viewTypes)
        val drag = optionalMemberList<Method>("DragMove", CameraModeEditDexKit.dragMove).singleOrNull()
        commonViewType = viewTypes.firstOrNull { it.declaringClass.name.contains("V4.a") }
            ?: viewTypes.getOrNull(0)
        moreViewType = viewTypes.firstOrNull { it !== commonViewType } ?: viewTypes.getOrNull(1)
        dragMove = drag
        HookHelper.log(
            "${M3Contract.TAG}: mode edit resolved viewTypes=" +
                viewTypes.map { "${it.declaringClass.name}#${it.name}" } +
                " drag=" + drag?.let { "${it.declaringClass.name}#${it.name}" },
        )
        return viewTypes.isNotEmpty() && drag != null
    }

    override fun init() {
        var installed = 0
        for ((label, method) in listOf("common" to commonViewType, "more" to moreViewType)) {
            if (method == null) continue
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    if ((param.result as? Int) == 10) {
                        param.setResultValue(0)
                        if (logged.compareAndSet(false, true)) {
                            HookHelper.log("${M3Contract.TAG}: mode edit unlocked locked item in $label adapter")
                        }
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook mode edit $label viewType failed", it)
            }
        }

        val drag = dragMove
        if (drag != null && resolveDragFields(drag.declaringClass)) {
            runCatching {
                HookHelper.intercept(drag) { chain ->
                    val x = (chain.args.getOrNull(0) as? Number)?.toFloat()
                    val y = (chain.args.getOrNull(1) as? Number)?.toFloat()
                    if (x == null || y == null) {
                        return@intercept chain.proceed()
                    }
                    val handled = runCatching { tryMoveIntoFullCommon(chain.thisObject, x, y) }
                        .onFailure { HookHelper.log("${M3Contract.TAG}: full common move failed", it) }
                        .getOrNull()
                    when (handled) {
                        true -> true
                        false -> false
                        null -> chain.proceed()
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook mode edit drag move failed", it)
            }
        } else {
            HookHelper.log("${M3Contract.TAG}: mode edit drag fields unavailable, keep original capacity limit")
        }

        HookHelper.log("${M3Contract.TAG}: mode edit hooks installed=$installed")
        check(installed > 0) { "mode edit hooks not installed" }
    }

    private fun resolveDragFields(kClass: Class<*>): Boolean {
        // 运行时字段名取自 DEX（smali）：V4.k 的 e/f/g/d/a；JADX 输出的 f1754xx 是重命名别名。
        val layout = findFieldInHierarchy(kClass, "b")
        val srcTag = findFieldInHierarchy(kClass, "e")
        val srcRecycler = findFieldInHierarchy(kClass, "f")
        val srcPos = findFieldInHierarchy(kClass, "g")
        val dragState = findFieldInHierarchy(kClass, "d")
        val qField = findFieldInHierarchy(kClass, "a")
        if (layout == null || srcTag == null || srcRecycler == null || srcPos == null ||
            dragState == null || qField == null
        ) {
            return false
        }
        val editLayoutClass = layout.type
        val commonRecycler = editLayoutClass.declaredFields.firstOrNull { field ->
            field.type.name.endsWith("DragCommonModeRecycleView")
        }?.apply { isAccessible = true } ?: findFieldInHierarchy(editLayoutClass, "d")
        val draggedItem = qField.type.declaredFields.firstOrNull { field ->
            !Modifier.isStatic(field.modifiers) && field.type.name.startsWith("com.android.camera.data.data.")
        }?.apply { isAccessible = true } ?: findFieldInHierarchy(qField.type, "a")
        if (commonRecycler == null || draggedItem == null) return false
        layoutField = layout
        sourceTagField = srcTag
        sourceRecyclerField = srcRecycler
        sourcePosField = srcPos
        dragStateField = dragState
        this.qField = qField
        draggedItemField = draggedItem
        commonRecyclerField = commonRecycler
        return true
    }

    private fun tryMoveIntoFullCommon(kObject: Any?, x: Float, y: Float): Boolean? {
        if (kObject == null) return null
        val dragState = dragStateField?.getBoolean(kObject) ?: false
        if (!dragState) return null
        val sourceTag = sourceTagField?.get(kObject) as? String
        if (sourceTag != "edit_more_mode_tag") return null
        val layout = layoutField?.get(kObject) as? ViewGroup ?: return null
        val commonRecycler = commonRecyclerField?.get(layout) as? View ?: return null
        if (commonRecycler.visibility != View.VISIBLE || !containsScreenPoint(commonRecycler, x, y)) {
            return null
        }
        val adapter = getAdapter(commonRecycler) ?: return null
        val count = getAdapterCount(adapter)
        if (count - 2 < 10) return null
        val child = findTouchedChild(commonRecycler, x, y) ?: return null
        val targetRaw = getChildAdapterPosition(commonRecycler, child)
        if (targetRaw < 0) return null
        var targetPos = targetRaw
        // 与原跨区路径一致：首屏位置 0 是标题栏，落到 1；页脚位置允许直接插入末尾。
        if (targetPos == 0) {
            targetPos = 1
        }
        if (targetPos >= count) return null
        if (targetPos != count - 1 && getAdapterItem(adapter, targetPos) == null) return null

        val sourceRecycler = sourceRecyclerField?.get(kObject) as? View ?: return null
        val sourceAdapter = getAdapter(sourceRecycler) ?: return null
        val sourcePos = sourcePosField?.getInt(kObject) ?: return null
        val q = qField?.get(kObject) ?: return null
        val dragged = draggedItemField?.get(q) ?: return null
        val code = codeOf(dragged) ?: return null

        callAdapterSetSelected(adapter, code)
        callAdapterInsert(adapter, targetPos, dragged)
        callAdapterRemove(sourceAdapter, sourcePos)
        sourceTagField?.set(kObject, "edit_common_mode_tag")
        sourceRecyclerField?.set(kObject, commonRecycler)
        sourcePosField?.setInt(kObject, targetPos)
        HookHelper.log(
            "${M3Contract.TAG}: mode edit full-common move pos=$sourcePos->$targetPos code=$code",
        )
        return true
    }

    private fun codeOf(item: Any): String? {
        val field = itemCodeFields.getOrPut(item.javaClass) {
            findFieldInHierarchy(item.javaClass, "r")
                ?: error("mode item code field not found")
        }
        return field.get(item) as? String
    }

    private fun containsScreenPoint(view: View, x: Float, y: Float): Boolean {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return x >= location[0] && x <= location[0] + view.width &&
            y >= location[1] && y <= location[1] + view.height
    }

    private fun findTouchedChild(recycler: View, x: Float, y: Float): View? {
        val location = IntArray(2)
        recycler.getLocationOnScreen(location)
        val localX = x - location[0]
        val localY = y - location[1]
        val method = recycler.javaClass.methods.firstOrNull { candidate ->
            candidate.name == "b" &&
                candidate.parameterCount == 2 &&
                candidate.parameterTypes[0] == Float::class.javaPrimitiveType &&
                candidate.parameterTypes[1] == Float::class.javaPrimitiveType &&
                View::class.java.isAssignableFrom(candidate.returnType)
        } ?: runCatching {
            recycler.javaClass.getMethod(
                "findChildViewUnder",
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
            )
        }.getOrNull() ?: return null
        method.isAccessible = true
        return runCatching { method.invoke(recycler, localX, localY) as? View }.getOrNull()
    }

    private fun getAdapter(recycler: View): Any? = runCatching {
        recycler.javaClass.getMethod("getAdapter").invoke(recycler)
    }.getOrNull()

    private fun getAdapterCount(adapter: Any): Int =
        runCatching {
            adapter.javaClass.methods.first { it.name == "getItemCount" && it.parameterCount == 0 }
                .invoke(adapter) as Int
        }.getOrDefault(-1)

    private fun getAdapterItem(adapter: Any, position: Int): Any? = runCatching {
        adapter.javaClass.methods.first {
            it.name == "getItem" && it.parameterCount == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        }.invoke(adapter, position)
    }.getOrNull()

    private fun getChildAdapterPosition(recycler: View, child: View): Int {
        val direct = runCatching {
            recycler.javaClass.getMethod("getChildAdapterPosition", View::class.java)
                .invoke(recycler, child) as Int
        }.getOrNull()
        if (direct != null) return direct
        return runCatching {
            recycler.javaClass.getMethod("getChildLayoutPosition", View::class.java)
                .invoke(recycler, child) as Int
        }.getOrDefault(-1)
    }

    private fun callAdapterSetSelected(adapter: Any, code: String) {
        adapter.javaClass.methods.first {
            it.name == "q" && it.parameterCount == 1 &&
                it.parameterTypes[0] == String::class.java
        }.apply { isAccessible = true }.invoke(adapter, code)
    }

    private fun callAdapterInsert(adapter: Any, position: Int, item: Any) {
        adapter.javaClass.methods.first { candidate ->
            candidate.name == "b" && candidate.parameterCount == 2 &&
                candidate.parameterTypes[0] == Int::class.javaPrimitiveType &&
                candidate.parameterTypes[1].isAssignableFrom(item.javaClass)
        }.apply { isAccessible = true }.invoke(adapter, position, item)
    }

    private fun callAdapterRemove(adapter: Any, position: Int) {
        adapter.javaClass.methods.first {
            it.name == "d" && it.parameterCount == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        }.apply { isAccessible = true }.invoke(adapter, position)
    }

    private fun findFieldInHierarchy(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                return field
            }
            current = current.superclass
        }
        return null
    }
}
