package cn.ianzb.hyperrefine.hook.thememanager

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.io.File
import java.lang.reflect.Modifier

/**
 * 主题壁纸广告清理：关闭 DRM 广告支持、屏蔽广告有效性判定，并折叠广告 ViewHolder。
 *
 * 只处理广告相关类与视图，不影响普通主题资源列表；锚点缺失或签名不符时安装失败并保持原行为。
 */
class DisableThemeAdsHook : BaseHook() {

    override val key: String = ThemeManagerKeys.DISABLE_ADS

    override fun init() {
        val loader = target.classLoader
        val drmManager = Reflect.findClass("miui.drm.DrmManager", loader)
        val isSupportAdContext = Reflect.findMethod(drmManager, "isSupportAd", Context::class.java)
        val isSupportAdFile = Reflect.findMethod(drmManager, "isSupportAd", File::class.java)
        val setSupportAd = Reflect.findMethod(
            drmManager,
            "setSupportAd",
            Context::class.java,
            Boolean::class.javaPrimitiveType!!,
        )
        listOf(isSupportAdContext, isSupportAdFile).forEach { method ->
            check(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 1
            ) { "$tag: unexpected ${method.name} signature" }
        }
        check(
            Modifier.isStatic(setSupportAd.modifiers) &&
                setSupportAd.returnType == Void.TYPE &&
                setSupportAd.parameterCount == 2 &&
                setSupportAd.parameterTypes[0] == Context::class.java &&
                setSupportAd.parameterTypes[1] == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected setSupportAd signature" }

        val adInfoClass = Reflect.findClass(
            "com.android.thememanager.basemodule.ad.model.AdInfo",
            loader,
        )
        val adInfoResponseClass = Reflect.findClass(
            "com.android.thememanager.basemodule.ad.model.AdInfoResponse",
            loader,
        )
        val isAdValid = Reflect.findMethod(adInfoResponseClass, "isAdValid", adInfoClass)
        check(
            Modifier.isStatic(isAdValid.modifiers) &&
                isAdValid.returnType == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected isAdValid signature" }

        val adapterClass = Reflect.findClass(
            "com.android.thememanager.recommend.view.listview.RecommendListViewAdapter",
            loader,
        )
        val adViewHolderConstructors = AD_VIEW_HOLDER_CLASSES.map { className ->
            val holderClass = Reflect.findClass(className, loader)
            val constructor = holderClass.getDeclaredConstructor(View::class.java, adapterClass)
            constructor.isAccessible = true
            constructor
        }

        listOf(isSupportAdContext, isSupportAdFile).forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: ${method.name} failed", t)
                }
            }
        }
        HookHelper.hookBefore(setSupportAd) { param ->
            try {
                if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                if (param.args.getOrNull(1) == true) param.setArg(1, false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: setSupportAd failed", t)
            }
        }
        HookHelper.hookBefore(isAdValid) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: isAdValid failed", t)
            }
        }
        adViewHolderConstructors.forEach { constructor ->
            HookHelper.hookAfter(constructor) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                    val view = param.args.firstOrNull() as? View ?: return@hookAfter
                    view.layoutParams = FrameLayout.LayoutParams(0, 0)
                    view.visibility = View.GONE
                } catch (t: Throwable) {
                    HookHelper.log("$tag: hide ad view holder failed", t)
                }
            }
        }
    }

    private companion object {
        val AD_VIEW_HOLDER_CLASSES = listOf(
            "com.android.thememanager.recommend.view.listview.viewholder.SelfFontItemAdViewHolder",
            "com.android.thememanager.recommend.view.listview.viewholder.SelfRingtoneItemAdViewHolder",
        )
    }
}
