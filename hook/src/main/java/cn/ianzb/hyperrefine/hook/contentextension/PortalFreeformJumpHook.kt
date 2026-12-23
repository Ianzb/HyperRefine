package cn.ianzb.hyperrefine.hook.contentextension

import android.content.Context
import android.content.Intent
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Modifier

/**
 * 传送门链接小窗打开：只给 `AppsUtils.generateOpenIntent(Context, TextRecommendationInfo)` 的返回 Intent
 * 打上一次性小窗标记，由 system_server 侧启动时改写窗口模式并移除标记。
 *
 * 不自行 `startActivity`、不返回 null（保证原生调用方正常关闭传送门浮窗与清理状态），也不改链接地址与浏览器选择。
 */
class PortalFreeformJumpHook : BaseHook() {

    override val key: String = ContentExtensionKeys.PORTAL_FREEFORM_JUMP

    override fun init() {
        val loader = target.classLoader
        val appsUtils = findClassOrNull("com.miui.contentextension.utils.AppsUtils", loader)
            ?: throw ClassNotFoundException("com.miui.contentextension.utils.AppsUtils")
        val infoClass = findClassOrNull(
            "com.miui.contentextension.data.recognition.TextRecommendationInfo",
            loader,
        ) ?: throw ClassNotFoundException("TextRecommendationInfo")

        val method = appsUtils.methodOrNull("generateOpenIntent", Context::class.java, infoClass)
            ?: throw NoSuchMethodException("AppsUtils.generateOpenIntent(Context, TextRecommendationInfo)")
        check(Modifier.isStatic(method.modifiers) && method.returnType == Intent::class.java) {
            "Unexpected generateOpenIntent signature: $method"
        }

        safeAfter(method, label = "${tag}_generateOpenIntent") { param ->
            if (!HookPrefs.getBoolean(ContentExtensionKeys.PORTAL_FREEFORM_JUMP, false)) return@safeAfter
            if (!HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_JUMP, false)) return@safeAfter
            val result = param.result as? Intent ?: return@safeAfter
            result.putExtra(SystemServerExtraKeys.EXTRA_OPEN_IN_FREEFORM, true)
            param.setResultValue(result)
        }
    }
}
