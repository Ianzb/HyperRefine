package cn.ianzb.hyperrefine.hook.contacts

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

class BlockBusinessHallAdsHook : BaseHook() {

    override val key: String = ContactsKeys.BLOCK_BUSINESS_HALL_ADS

    private var layer4Resolved = false
    private var layer4AdText: String? = null
    private var layer4TvId = 0
    private var layer4DotId = 0

    override fun init() {
        val loader = target.classLoader
        val commonProduct = Reflect.findClass("com.mobile.businesshall.bean.CommonProduct", loader)

        val recommendData = Reflect.findClass(
            "com.mobile.businesshall.bean.RecommendResponse\$Data",
            loader,
        )
        AD_GETTER_NAMES.forEach { name ->
            val getter = Reflect.findMethod(recommendData, name)
            check(!Modifier.isStatic(getter.modifiers)) { "$tag: unexpected $name signature" }
            HookHelper.hookBefore(getter) { param -> param.setResultValue(null) }
        }

        val activityData = Reflect.findMethod(commonProduct, "getActivityData")
        check(!Modifier.isStatic(activityData.modifiers)) {
            "$tag: unexpected getActivityData signature"
        }
        HookHelper.hookBefore(activityData) { param -> param.setResultValue(null) }

        val adapter = Reflect.findClass("t4.b", loader)
        val blockProductSetter = Reflect.findMethod(
            adapter,
            "c0",
            commonProduct,
            String::class.java,
            String::class.java,
            commonProduct,
            String::class.java,
        )
        val blockSimpleSetter = Reflect.findMethod(
            adapter,
            "g0",
            commonProduct,
            String::class.java,
        )
        listOf(blockProductSetter, blockSimpleSetter).forEach { method ->
            check(!Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE) {
                "$tag: unexpected adapter setter ${method.name}"
            }
            HookHelper.hookBefore(method) { param -> param.setResultValue(null) }
        }

        val itemCount = Reflect.findMethod(adapter, "o")
        check(
            !Modifier.isStatic(itemCount.modifiers) &&
                itemCount.returnType == Int::class.javaPrimitiveType
        ) { "$tag: unexpected adapter itemCount signature" }
        val typeListField = Reflect.findField(adapter, "q")
        check(ArrayList::class.java.isAssignableFrom(typeListField.type)) {
            "$tag: unexpected adapter viewType list field"
        }
        HookHelper.hookAfter(itemCount) { param ->
            val instance = param.thisObject ?: return@hookAfter
            val list = runCatching { typeListField.get(instance) as? MutableList<*> }.getOrNull()
                ?: return@hookAfter
            param.setResultValue(BlockedViewTypePolicy.filterBlocked(list))
        }

        val popup = Reflect.findClass(
            "com.mobile.businesshall.ui.common.RecommendPopupActivity",
            loader,
        )
        val popupOnCreate = Reflect.findMethod(popup, "onCreate", Bundle::class.java)
        check(
            !Modifier.isStatic(popupOnCreate.modifiers) &&
                popupOnCreate.returnType == Void.TYPE
        ) { "$tag: unexpected RecommendPopupActivity.onCreate signature" }
        HookHelper.hookAfter(popupOnCreate) { param ->
            val activity = param.thisObject ?: return@hookAfter
            runCatching { Reflect.callMethod(activity, "finish") }
                .onFailure { error -> HookHelper.log("$tag: close popup failed", error) }
        }

        val dialog = Reflect.findClassIfExists(
            "com.mobile.businesshall.ui.main.home.RecommendDialogFragment",
            loader,
        )
        val dialogOnCreate = dialog?.let { Reflect.findMethodIfExists(it, "onCreate", Bundle::class.java) }
        if (dialogOnCreate != null &&
            !Modifier.isStatic(dialogOnCreate.modifiers) &&
            dialogOnCreate.returnType == Void.TYPE
        ) {
            HookHelper.hookAfter(dialogOnCreate) { param ->
                val fragment = param.thisObject ?: return@hookAfter
                for (name in DISMISS_NAMES) {
                    if (runCatching { Reflect.callMethod(fragment, name) }.isSuccess) return@hookAfter
                }
            }
        }

        val simContainer = Reflect.findClass(
            "com.mobile.businesshall.widget.SimContainerView",
            loader,
        )
        val fixHook: (cn.ianzb.hyperrefine.hook.xposed.HookParam) -> Unit = { param ->
            runCatching { fixSimTabTexts(param.thisObject) }
                .onFailure { error -> HookHelper.log("$tag: fix sim tab texts failed", error) }
        }
        val simMethods = listOf(
            Reflect.findMethod(simContainer, "setItems", ArrayList::class.java),
            Reflect.findMethod(simContainer, "setSimInfoList", ArrayList::class.java),
            Reflect.findMethod(simContainer, "X0"),
            Reflect.findMethod(simContainer, "a1"),
        )
        simMethods.forEach { method ->
            check(!Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE) {
                "$tag: unexpected SimContainerView method ${method.name}"
            }
            HookHelper.hookAfter(method) { param -> fixHook(param) }
        }
    }

    private fun fixSimTabTexts(viewObject: Any?) {
        val view = viewObject as? View ?: return
        if (!layer4Resolved) {
            val context = view.context
            val packageName = context.packageName
            val adStringId = context.resources.getIdentifier("bh_receive_zero_card", "string", packageName)
            if (adStringId != 0) {
                layer4AdText = context.getString(adStringId)
            }
            layer4TvId = context.resources.getIdentifier("textview1", "id", packageName)
            layer4DotId = context.resources.getIdentifier("iv_red_dot", "id", packageName)
            layer4Resolved = true
        }
        val adText = layer4AdText ?: return
        if (adText.isEmpty() || layer4TvId == 0) return
        val root = view as? ViewGroup ?: return
        scanAndFixTabs(root, adText, layer4TvId, layer4DotId)
    }

    private fun scanAndFixTabs(root: ViewGroup, adText: String, tvId: Int, dotId: Int) {
        val count = root.childCount
        var matchCount = 0
        for (index in 0 until count) {
            val childView: View? = root.getChildAt(index).findViewById(tvId)
            if (childView != null) matchCount++
        }
        if (count > 1 && matchCount == count) {
            for (index in 0 until count) {
                val child = root.getChildAt(index)
                val tvView: View? = child.findViewById(tvId)
                val textView = tvView as? TextView ?: continue
                val text = textView.text
                if (text != null && text.toString() == adText) {
                    textView.text = "SIM ${index + 1}"
                    if (dotId != 0) {
                        val dotView: View? = child.findViewById(dotId)
                        if (dotView != null) dotView.visibility = View.GONE
                    }
                }
            }
            return
        }
        for (index in 0 until count) {
            val child = root.getChildAt(index)
            if (child is ViewGroup) scanAndFixTabs(child, adText, tvId, dotId)
        }
    }

    private companion object {
        val AD_GETTER_NAMES = listOf(
            "getPopUpWindowRec",
            "getContactRec",
            "getContactDualCard",
            "getContactNoCard",
            "getContactOneCard",
            "getPayResultRec",
            "getContactIndexTrafficQuery",
            "getContactIndexVirtualCard",
        )
        val DISMISS_NAMES = listOf("dismiss", "I1", "dismissAllowingStateLoss")
    }
}
