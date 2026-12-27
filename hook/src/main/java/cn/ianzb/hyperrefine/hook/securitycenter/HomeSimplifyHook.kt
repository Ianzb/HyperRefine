/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/** 首页推荐卡片过滤纯逻辑。 */
internal object HomeSimplifyPolicy {
    fun isTargetAdapterMethod(name: String, returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        name == "addAll" &&
            returnType == Void.TYPE &&
            paramTypes.contentEquals(arrayOf(List::class.java))

    fun filterItems(items: List<Any?>?, isPromo: (Any?) -> Boolean): List<Any?>? =
        items?.filterNot(isPromo)
}

/**
 * 精简手机管家首页的运营推荐卡片（功能推荐横幅与热门功能推广）。
 *
 * 当前 13.8.0 DEX 核实：`com.miui.common.card.CardViewRvAdapter.addAll(List)` 返回 `void`，
 * 内部直接向内部列表追加数据并回调刷新，因此按参考 before 参数替换方式传入过滤后的新列表。
 */
class HomeSimplifyHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.HOME_SIMPLIFY

    override fun init() {
        val loader = target.classLoader
        val adapterClass = Class.forName(ADAPTER_CLASS, false, loader)
        val promoClasses = listOf(BANNER_MODEL_CLASS, POPULAR_MODEL_CLASS)
            .map { Class.forName(it, false, loader) }
        val addAll = adapterClass.declaredMethods
            .filter {
                HomeSimplifyPolicy.isTargetAdapterMethod(it.name, it.returnType, it.parameterTypes) &&
                    !Modifier.isAbstract(it.modifiers)
            }
            .singleOrNull()
            ?: throw IllegalStateException("$tag: CardViewRvAdapter.addAll(List) not unique")
        val setModelList = adapterClass.declaredMethods
            .filter {
                it.name == "setModelList" &&
                    it.returnType == Void.TYPE &&
                    it.parameterTypes.contentEquals(arrayOf(ArrayList::class.java)) &&
                    !Modifier.isAbstract(it.modifiers)
            }
            .singleOrNull()

        fun filter(raw: Any?): ArrayList<Any?>? {
            val list = raw as? List<*> ?: return null
            val filtered = HomeSimplifyPolicy.filterItems(list) { item ->
                item != null && promoClasses.any { modelClass -> modelClass.isInstance(item) }
            } ?: return null
            return ArrayList(filtered)
        }
        safeBefore(addAll, label = "home_simplify_add_all") { param ->
            filter(param.args.getOrNull(0))?.let { param.setArg(0, it) }
        }
        setModelList?.let { method ->
            safeBefore(method, label = "home_simplify_set_model_list") { param ->
                filter(param.args.getOrNull(0))?.let { param.setArg(0, it) }
            }
        }
    }

    private companion object {
        const val ADAPTER_CLASS = "com.miui.common.card.CardViewRvAdapter"
        const val BANNER_MODEL_CLASS = "com.miui.common.card.models.FuncListBannerCardModel"
        const val POPULAR_MODEL_CLASS = "com.miui.common.card.models.PopularActionCardModel"
    }
}
