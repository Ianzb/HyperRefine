package cn.ianzb.hyperrefine.hook.mms

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁用短信应用内的推广入口（菜单推广模式与消息项隐藏按钮）。
 *
 * 只处理推广相关入口，不改动普通短信的收发与展示逻辑；锚点缺失或签名不符时
 * 在安装阶段抛出异常，由加载器标记失败并保持应用原样。
 */
class DisableAdHook : BaseHook() {

    override val key: String = MmsKeys.DISABLE_AD

    override fun useDexKit(): Boolean = true

    private var hideButtonMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        val found = requiredMemberList<Method>("mms_set_hide_button") { bridge ->
            bridge.findMethod {
                matcher {
                    name("setHideButton", StringMatchType.Equals)
                }
            }
        }
        val concrete = found.filterNot { Modifier.isAbstract(it.modifiers) }
        check(concrete.isNotEmpty()) { "$tag: no concrete setHideButton methods" }
        concrete.forEach { method ->
            check(
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == Boolean::class.javaPrimitiveType
            ) { "$tag: unexpected setHideButton signature" }
        }
        hideButtonMethods = concrete
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val bottomMenu = Reflect.findClass("com.miui.smsextra.ui.BottomMenu", loader)
        val allowMenuMode = Reflect.findMethod(bottomMenu, "allowMenuMode", Context::class.java)
        check(
            Modifier.isStatic(allowMenuMode.modifiers) &&
                allowMenuMode.returnType == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected allowMenuMode signature" }

        // 所有锚点与成员校验通过后再安装回调。
        HookHelper.hookBefore(allowMenuMode) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: allowMenuMode failed", t)
            }
        }
        hideButtonMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    if (param.args.isEmpty()) return@hookBefore
                    param.setArg(0, true)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: setHideButton failed", t)
                }
            }
        }
    }
}
