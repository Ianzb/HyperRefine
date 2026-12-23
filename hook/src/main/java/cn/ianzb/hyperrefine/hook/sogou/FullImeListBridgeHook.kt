/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.sogou

import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.ListView
import android.view.inputmethod.InputMethodManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/** 完整输入法列表与弹窗高度纯函数。 */
internal object ImeFullListPolicy {
    fun extractClassLoader(result: Any?, args: List<Any?>): ClassLoader? {
        if (result is ClassLoader) return result
        return args.firstOrNull { it is ClassLoader } as? ClassLoader
    }

    fun capImeItemCount(count: Int, maxCount: Int = 10): Int {
        if (maxCount <= 0 || count <= 0) return 0
        return minOf(count, maxCount)
    }

    /** 按参考累加前 count 项测量高度与分隔线高度；空列表返回 null 表示保持原逻辑。 */
    fun computePopupListHeight(itemHeights: List<Int>, dividerHeight: Int): Int? {
        if (itemHeights.isEmpty()) return null
        val dividerTotal = dividerHeight * (itemHeights.size - 1)
        return itemHeights.sum() + dividerTotal
    }
}

/**
 * 输入法侧完整输入法列表（`IME_SIDE_LIST`）与切换列表高度解锁（`IME_HEIGHT_UNLOCK`）的 loadDex 桥。
 *
 * 两个目标类（`com.miui.inputmethod.InputMethodBottomManager`、
 * `com.miui.inputmethod.InputMethodSwitchPopupView`）均不在静态搜狗/框架 DEX 中，属在线热更新插件。
 * 已核对 `miui-framework` 的 `android.inputmethodservice.InputMethodModuleManager.loadDex(ClassLoader, String)V`：
 * 该方法内部对参数 ClassLoader 反射调用 `addDexPath(String)`，返回 void（ClassLoader 在 `args[0]`）。
 *
 * 桥监听器常驻（两键均 `showStatus=false`），捕获插件 ClassLoader 后按子逻辑各自去重挂载一次，
 * 并在目标方法回调第一行实时读取各自开关键，实现运行中开关即时生效且互不干扰。
 */
class FullImeListBridgeHook : BaseHook() {

    override val key: String = FullImeListKeys.IME_SIDE_LIST

    private val listMountedLoaders: MutableSet<ClassLoader> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>()))

    private val heightMountedLoaders: MutableSet<ClassLoader> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>()))

    @Volatile
    private var injectorClassLoaderField: Field? = null

    override fun init() {
        val moduleManagerClass = loadFrameworkClass(MODULE_MANAGER_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: InputMethodModuleManager not found")
        val loadDexMethods = moduleManagerClass.methodsNamed("loadDex").filter { method ->
            method.parameterCount >= 1 &&
                method.parameterTypes[0] == ClassLoader::class.java &&
                method.returnType == Void::class.javaPrimitiveType &&
                !Modifier.isAbstract(method.modifiers)
        }
        check(loadDexMethods.isNotEmpty()) { "$tag: loadDex(ClassLoader, ...) method not found" }

        // 预先解析可能已存在的插件 ClassLoader 静态字段（晚挂载/已加载场景兜底）。
        injectorClassLoaderField = loadFrameworkClass(IMS_INJECTOR_CLASS, target.classLoader)
            ?.fieldOrNull("sClassLoader")

        loadDexMethods.forEach { method ->
            safeAfter(method, label = "ime_module_load_dex") { param ->
                val fromArgs = ImeFullListPolicy.extractClassLoader(param.result, param.args)
                if (fromArgs != null) dispatchToPluginClassLoader(fromArgs)
                val fromStatic = readStaticClassLoader()
                if (fromStatic != null && fromStatic !== fromArgs) {
                    dispatchToPluginClassLoader(fromStatic)
                }
            }
        }

        // 若插件在本桥安装前已经加载完成，立即补挂一次。
        readStaticClassLoader()?.let { existing -> dispatchToPluginClassLoader(existing) }
    }

    private fun readStaticClassLoader(): ClassLoader? {
        val field = injectorClassLoaderField ?: return null
        if (!Modifier.isStatic(field.modifiers)) return null
        return runCatching { field.get(null) as? ClassLoader }.getOrNull()
    }

    private fun dispatchToPluginClassLoader(loader: ClassLoader) {
        // 子逻辑 A：独立 try/catch、独立 ClassLoader 去重集合。
        runCatching {
            synchronized(listMountedLoaders) {
                if (loader !in listMountedLoaders && tryAttachFullListHook(loader)) {
                    listMountedLoaders.add(loader)
                    HookHelper.log("$tag: attached IME list hook on $loader")
                }
            }
        }.onFailure { HookHelper.log("$tag: IME list attach failed on $loader", it) }

        // 子逻辑 B：独立 try/catch、独立 ClassLoader 去重集合。
        runCatching {
            synchronized(heightMountedLoaders) {
                if (loader !in heightMountedLoaders && tryAttachHeightHook(loader)) {
                    heightMountedLoaders.add(loader)
                    HookHelper.log("$tag: attached IME list height hook on $loader")
                }
            }
        }.onFailure { HookHelper.log("$tag: IME height attach failed on $loader", it) }
    }

    /**
     * 参考 `UnlockIme.hookGetSupportIme` 与 `InputMethodBottomManagerHelper.getEnabledInputMethodList`：
     * 把 `getSupportIme()` 返回值改为 `sBottomViewHelper.mImm.getEnabledInputMethodList()` 的新列表副本。
     */
    private fun tryAttachFullListHook(loader: ClassLoader): Boolean {
        val managerClass = try {
            Class.forName(BOTTOM_MANAGER_CLASS, false, loader)
        } catch (_: Throwable) {
            return false
        }
        val method = managerClass.methodsNamed("getSupportIme").singleOrNull { m ->
            m.parameterCount == 0 &&
                !m.returnType.isPrimitive &&
                List::class.java.isAssignableFrom(m.returnType) &&
                m.returnType.isAssignableFrom(ArrayList::class.java) &&
                !Modifier.isAbstract(m.modifiers)
        } ?: return false

        // 参考读取 sBottomViewHelper -> mImm -> getEnabledInputMethodList；字段缺失时在回调内放行原逻辑。
        val bottomHelperField = managerClass.fieldOrNull("sBottomViewHelper")
        val immField = bottomHelperField?.type?.fieldOrNull("mImm")

        safeBefore(method, label = "ime_get_support_list") { param ->
            // 第一行实时读取主开关与子开关（isImeListEnabled = MASTER && IME_SIDE_LIST）。
            if (!FullImeListKeys.isImeListEnabled()) return@safeBefore
            val helper = bottomHelperField?.let { readFieldSafely(it, param.thisObject) }
            val immObj = if (helper != null && immField != null) {
                readFieldSafely(immField, helper)
            } else {
                null
            }
            val enabledList: List<*>? = when (immObj) {
                is InputMethodManager -> runCatching { immObj.enabledInputMethodList }.getOrNull()
                null -> null
                else -> runCatching {
                    immObj.javaClass.methodsNamed("getEnabledInputMethodList").firstOrNull { m ->
                        m.parameterCount == 0 && List::class.java.isAssignableFrom(m.returnType)
                    }?.invoke(immObj) as? List<*>
                }.getOrNull()
            }
            // 仅在拿到非 null 列表时替换为非 null 的 ArrayList 副本，否则放行原返回值。
            if (enabledList != null) {
                param.setResultValue(ArrayList(enabledList))
            }
        }
        return true
    }

    /**
     * 参考 `UnlockIme.hookUnlockImeListUiCount`：替换 `setListViewHeight` 的高度计算（上限 4 项放宽到 10 项）。
     * 只在字段与方法签名全部核对通过后才挂载；任一视图/适配器状态异常则放行原方法。
     */
    private fun tryAttachHeightHook(loader: ClassLoader): Boolean {
        val popupClass = try {
            Class.forName(SWITCH_POPUP_CLASS, false, loader)
        } catch (_: Throwable) {
            return false
        }
        val method = popupClass.methodsNamed("setListViewHeight").singleOrNull { m ->
            m.parameterCount == 0 &&
                m.returnType == Void::class.javaPrimitiveType &&
                !Modifier.isAbstract(m.modifiers)
        } ?: return false

        val listViewField = popupClass.fieldOrNull("mListView") ?: return false
        if (!ListView::class.java.isAssignableFrom(listViewField.type)) return false
        val adapterField = popupClass.fieldOrNull("mInputMethodSwitchAdapter") ?: return false

        safeBefore(method, label = "ime_set_listview_height") { param ->
            // 第一行实时读取独立高度开关（不依赖 master）。
            if (!HookPrefs.getBoolean(FullImeListKeys.IME_HEIGHT_UNLOCK, false)) {
                return@safeBefore
            }
            val thiz = param.thisObject ?: return@safeBefore
            val applied = runCatching {
                val listView = listViewField.get(thiz) as? ListView ?: return@safeBefore
                val adapterObj = adapterField.get(thiz) as? Adapter ?: return@safeBefore
                val count = ImeFullListPolicy.capImeItemCount(adapterObj.count, MAX_POPUP_ITEMS)
                if (count <= 0) return@safeBefore

                val itemHeights = ArrayList<Int>(count)
                for (i in 0 until count) {
                    val view: View = adapterObj.getView(i, null, listView) ?: return@safeBefore
                    view.measure(0, 0)
                    itemHeights.add(view.measuredHeight)
                }
                val measuredHeight =
                    ImeFullListPolicy.computePopupListHeight(itemHeights, listView.dividerHeight)
                        ?: return@safeBefore
                val lp: ViewGroup.LayoutParams = listView.layoutParams ?: return@safeBefore
                lp.height = measuredHeight
                listView.layoutParams = lp
                true
            }.getOrDefault(false)

            // 仅在完整计算并设置 LayoutParams 成功后跳过原 void 方法，其余一律放行原逻辑。
            if (applied) {
                param.setResultValue(null)
            }
        }
        return true
    }

    private fun readFieldSafely(field: Field, thisObject: Any?): Any? {
        val targetObj = if (Modifier.isStatic(field.modifiers)) null else (thisObject ?: return null)
        return runCatching { field.get(targetObj) }.getOrNull()
    }

    private fun loadFrameworkClass(name: String, loader: ClassLoader?): Class<*>? =
        findClassOrNull(name, loader)
            ?: runCatching { Class.forName(name, false, null) }.getOrNull()
            ?: findClassOrNull(name, ClassLoader.getSystemClassLoader())

    private companion object {
        const val MODULE_MANAGER_CLASS = "android.inputmethodservice.InputMethodModuleManager"
        const val IMS_INJECTOR_CLASS = "android.inputmethodservice.InputMethodServiceInjector"
        const val BOTTOM_MANAGER_CLASS = "com.miui.inputmethod.InputMethodBottomManager"
        const val SWITCH_POPUP_CLASS = "com.miui.inputmethod.InputMethodSwitchPopupView"
        const val MAX_POPUP_ITEMS = 10
    }
}
