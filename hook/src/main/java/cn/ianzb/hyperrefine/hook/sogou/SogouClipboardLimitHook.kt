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

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 搜狗剪贴板数量裁剪绕过纯判定。 */
internal object ClipboardLimitPolicy {
    fun isValidTrimMethod(method: Method): Boolean =
        method.returnType == Void::class.javaPrimitiveType &&
            method.parameterCount == 1 &&
            !Modifier.isAbstract(method.modifiers)

    fun isValidListMethod(method: Method): Boolean =
        method.parameterCount == 0 &&
            !method.returnType.isPrimitive &&
            List::class.java.isAssignableFrom(method.returnType) &&
            !Modifier.isAbstract(method.modifiers)

    /** 仅当当前线程处于裁剪窗口、开关开启且目标方法返回非基本类型 List 时才返回空列表副本。 */
    fun shouldBypassTrimList(
        inWindow: Boolean,
        switchEnabled: Boolean,
        returnType: Class<*>,
    ): Boolean =
        inWindow &&
            switchEnabled &&
            !returnType.isPrimitive &&
            List::class.java.isAssignableFrom(returnType)
}

/**
 * 解除搜狗输入法剪贴板数量上限。
 *
 * 当前 `10.32.21.202609081832` DEX 字节码核实：
 * - 全 APK 只有 `com.sohu.inputmethod.clipboard.p` 使用 `"sogou_clipboard_tmp"`；
 * - 其中的超量裁剪方法为 `private static synthetic H(Lcom/sohu/inputmethod/clipboard/c;)V`：
 *   先 `where(Content.eq(...)).unique()` 查重更新、`AbstractDao.insertOrReplace` 写入新条目，
 *   再 `orderAsc(Time).list()` 得到按时间升序的全量列表（返回 `Ljava/util/List;`），
 *   依次执行 `if-eqz`（非 null 检查）与 `size() <= 150`（`if-le`）判断，超过时才 `list.get(0)` 并 `AbstractDao.delete`。
 *
 * 防空 NPE 与并发隔离设计（替代参考的实例共享 boolean + 返回 null）：
 * 1. 用 `HookHelper.intercept` + `ThreadLocal<Boolean>` 只标记当前线程执行裁剪方法 `H` 的时间窗口，
 *    `try { ... } finally { window.set(false) }` 保证异常时也恢复，多线程互不串扰；
 * 2. `QueryBuilder.unique()` 字节码已核实直接调用 `build()` 与 `Query.unique()`，不经过 `QueryBuilder.list()`，
 *    因此窗口内只影响 `H` 后续的裁剪 `list()` 查询，不影响查重；
 * 3. 在窗口内对返回 `List` 的 `QueryBuilder.list()` 返回**非 null 的空 `ArrayList` 副本**，绝不返回 null。
 *    `H` 收到空列表后 `list != null` 成立、`size() == 0 <= 150` 直接跳到 `return-void`，不会执行 `get(0)` 或 `delete`，
 *    且 `insertOrReplace` 已正常执行（新剪贴板条目照常保存、旧记录不再被删除）。
 */
class SogouClipboardLimitHook : BaseHook() {

    override val key: String = ImeExtraKeys.SOGOU_CLIPBOARD_LIMIT

    override fun useDexKit(): Boolean = true

    @Volatile
    private var trimMethod: Method? = null

    override fun initDexKit(): Boolean {
        val legacyCandidate = optionalMember<Method>("sogou_clipboard_trim_150") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass { usingStrings(SOGOU_TMP_TABLE_MARKER) }
                    usingNumbers(LEGACY_LIMIT_NUMBER)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: 150 trim method not unique")
        }

        val legacyValid = legacyCandidate?.takeIf { ClipboardLimitPolicy.isValidTrimMethod(it) }
        val resolved = legacyValid ?: optionalMember<Method>("sogou_clipboard_trim_invoke") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass { usingStrings(SOGOU_TMP_TABLE_MARKER) }
                    addInvoke(QUERY_BUILDER_LIST_INVOKE)
                    addInvoke(DAO_INSERT_OR_REPLACE_INVOKE)
                    returnType("void")
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: structural trim method not unique")
        }?.takeIf { ClipboardLimitPolicy.isValidTrimMethod(it) }

        trimMethod = resolved
        return resolved != null
    }

    override fun init() {
        val trim = trimMethod
            ?: throw IllegalStateException("$tag: clipboard trim method unresolved")
        check(ClipboardLimitPolicy.isValidTrimMethod(trim)) {
            "$tag: unexpected trim method signature: ${trim.name}"
        }

        val loader = target.classLoader ?: trim.declaringClass.classLoader
        val queryBuilderClass = findClassOrNull(QUERY_BUILDER_CLASS, loader)
            ?: throw IllegalStateException("$tag: QueryBuilder class not found")
        val listMethod = queryBuilderClass.methodOrNull("list")
            ?: throw IllegalStateException("$tag: QueryBuilder.list() not found")
        check(ClipboardLimitPolicy.isValidListMethod(listMethod)) {
            "$tag: unexpected QueryBuilder.list signature"
        }

        val inTrimWindow = ThreadLocal.withInitial<Boolean> { false }

        // 先挂 List 查询返回空列表的拦截：若随后窗口 hook 失败，window 恒为 false，该拦截完全惰性不生效。
        HookHelper.deoptimize(listMethod)
        HookHelper.intercept(listMethod) { chain ->
            val bypass = try {
                ClipboardLimitPolicy.shouldBypassTrimList(
                    inWindow = inTrimWindow.get() == true,
                    switchEnabled = HookPrefs.getBoolean(key, false),
                    returnType = listMethod.returnType,
                )
            } catch (_: Throwable) {
                false
            }
            if (bypass) {
                // 永远返回非 null 的独立空 ArrayList，调用方 size()==0 不会执行删除或 get(0)。
                ArrayList<Any>()
            } else {
                chain.proceed()
            }
        }

        HookHelper.deoptimize(trim)
        HookHelper.intercept(trim) { chain ->
            if (!HookPrefs.getBoolean(key, false)) {
                chain.proceed()
            } else {
                inTrimWindow.set(true)
                try {
                    chain.proceed()
                } finally {
                    inTrimWindow.set(false)
                }
            }
        }
    }

    private companion object {
        const val SOGOU_TMP_TABLE_MARKER = "sogou_clipboard_tmp"
        const val LEGACY_LIMIT_NUMBER = 150
        const val QUERY_BUILDER_CLASS = "org.greenrobot.greendao.query.QueryBuilder"
        const val QUERY_BUILDER_LIST_INVOKE =
            "Lorg/greenrobot/greendao/query/QueryBuilder;->list()Ljava/util/List;"
        const val DAO_INSERT_OR_REPLACE_INVOKE =
            "Lorg/greenrobot/greendao/AbstractDao;->insertOrReplace(Ljava/lang/Object;)J"
    }
}
