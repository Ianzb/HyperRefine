package cn.ianzb.hyperrefine.hook.systemui

import android.os.Handler
import android.os.Looper
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.status.HookStatusReporter
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 侧边音量面板去除外部背景阴影。
 *
 * 逆向确认阴影由原生弹窗布局中独立的 `R.id.shadow` 视图绘制：
 * `MiuiVolumeDialogMotion.updateShadowState()` 会为它设置 `shadow_background*` 位图背景并同步尺寸 / 位置。
 * 这里仅在该方法返回后把 `mShadowView.background` 置空，不改 layoutParams、alpha、translationX、
 * elevation、内容背景或兄弟视图，因此面板布局、圆角、模糊 / 柔光玻璃、展开收起动画与触摸区域保持原样。
 *
 * 常驻挂载（不依赖其它音量 / 玻璃开关），由偏好实时门控：
 * - 关闭（默认）：完全不改背景，保持原生阴影；
 * - 开启：只处理侧边音量弹窗（`mNeedShowDialog=true` 且非控制中心面板），控制中心不受影响；
 * - 运行期切换开关时，仅对已捕获的 motion 重调原生 `updateShadowState()`，无轮询、逐帧遍历或固定延迟；
 * - 类 / 方法 / 字段形态校验失败时记录日志并跳过，不触碰任何视图。
 */
class VolumeShadowHook : BaseHook() {

    override val key: String = VolumeBarKeys.REMOVE_SHADOW

    @Volatile
    private var updateShadowState: Method? = null

    @Volatile
    private var shadowViewField: Field? = null

    @Volatile
    private var needShowDialogField: Field? = null

    @Volatile
    private var controlCenterField: Field? = null

    @Volatile
    private var hookReady = false

    @Volatile
    private var installFailed = false

    @Volatile
    private var lastEnabled: Boolean? = null

    /** 弱引用跟踪已调用过原生阴影更新的 motion，仅供偏好切换时刷新，不持有面板强引用。 */
    private val trackedMotions = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    override fun init() {
        val systemCl = target.classLoader
        if (systemCl == null) {
            reportUnavailable("system ClassLoader unavailable")
            return
        }
        runCatching {
            HookPrefs.registerListener { onPreferencesChanged() }
        }.onFailure { HookHelper.log("$tag: register preference listener failed", it) }
        onPreferencesChanged()
        PluginLoader.register(key, systemCl) { pluginCl -> install(pluginCl) }
    }

    @Synchronized
    private fun install(pluginCl: ClassLoader) {
        if (hookReady) return
        val cls = Reflect.findClassIfExists(MOTION_CLASS, pluginCl)
        if (cls == null) {
            reportUnavailable("$MOTION_CLASS not found")
            return
        }
        val method = cls.declaredMethods.singleOrNull {
            it.name == "updateShadowState" &&
                it.parameterCount == 0 &&
                it.returnType == Void.TYPE &&
                !Modifier.isStatic(it.modifiers)
        }
        if (method == null) {
            reportUnavailable("updateShadowState() not found or signature mismatch")
            return
        }
        val shadowField = findField(cls, "mShadowView")?.takeIf {
            View::class.java.isAssignableFrom(it.type) && !Modifier.isStatic(it.modifiers)
        }
        if (shadowField == null) {
            reportUnavailable("mShadowView field not found or not a View")
            return
        }
        val needShowField = findField(cls, "mNeedShowDialog")?.takeIf {
            it.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers)
        }
        if (needShowField == null) {
            reportUnavailable("mNeedShowDialog field not found or not boolean")
            return
        }
        val controlCenterFlag = findField(cls, "isControlCenterPanel")?.takeIf {
            it.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers)
        }
        if (controlCenterFlag == null) {
            reportUnavailable("isControlCenterPanel field not found or not boolean")
            return
        }
        updateShadowState = method
        shadowViewField = shadowField
        needShowDialogField = needShowField
        controlCenterField = controlCenterFlag
        try {
            method.isAccessible = true
            shadowField.isAccessible = true
            needShowField.isAccessible = true
            controlCenterFlag.isAccessible = true
            HookHelper.deoptimize(method)
            HookHelper.hookAfter(method) { param -> onShadowStateUpdated(param.thisObject) }
            hookReady = true
            installFailed = false
            HookHelper.log("$tag: hooked MiuiVolumeDialogMotion.updateShadowState")
            if (HookPrefs.getBoolean(key, false)) reportStatus(true)
        } catch (t: Throwable) {
            reportUnavailable("hook updateShadowState failed: ${t.message}")
        }
    }

    private fun onShadowStateUpdated(motion: Any?) {
        if (motion == null) return
        synchronized(trackedMotions) { trackedMotions[motion] = true }
        if (!HookPrefs.getBoolean(key, false)) return
        runCatching {
            val needShow = needShowDialogField?.getBoolean(motion) ?: return@runCatching
            val controlCenter = controlCenterField?.getBoolean(motion) ?: return@runCatching
            if (!VolumeShadowPolicy.shouldClearSidePanelShadow(true, needShow, controlCenter)) return@runCatching
            val shadow = shadowViewField?.get(motion) as? View ?: return@runCatching
            if (shadow.background != null) shadow.background = null
        }.onFailure { HookHelper.log("$tag: clear shadow failed", it) }
    }

    @Synchronized
    private fun onPreferencesChanged() {
        val enabled = HookPrefs.getBoolean(key, false)
        if (lastEnabled == enabled) return
        lastEnabled = enabled
        if (hookReady) {
            refreshTrackedMotions()
            if (enabled) reportStatus(true)
        } else if (installFailed && enabled) {
            reportStatus(false)
        }
    }

    /** 偏好切换后让已捕获面板重新走原生阴影更新：开启时随即清空，关闭时恢复原生背景。 */
    private fun refreshTrackedMotions() {
        val method = updateShadowState ?: return
        val shadowField = shadowViewField ?: return
        val motions = synchronized(trackedMotions) { trackedMotions.keys.toList() }
        for (motion in motions) {
            mainHandler.post {
                runCatching {
                    val shadow = shadowField.get(motion) as? View ?: return@runCatching
                    if (!shadow.isAttachedToWindow) return@runCatching
                    // 原生刷新也会重置位移和边距，执行前重新确认当前面板归属。
                    val needShow = needShowDialogField?.getBoolean(motion) ?: return@runCatching
                    val controlCenter = controlCenterField?.getBoolean(motion) ?: return@runCatching
                    if (!VolumeShadowPolicy.isSidePanelDialog(needShow, controlCenter)) return@runCatching
                    method.invoke(motion)
                }.onFailure { HookHelper.log("$tag: refresh shadow failed", it) }
            }
        }
    }

    private fun reportStatus(installed: Boolean) {
        runCatching {
            HookStatusReporter.publishUpdate(target.packageName, target.processName, key, installed)
        }.onFailure { HookHelper.log("$tag: report status failed", it) }
    }

    private fun reportUnavailable(reason: String) {
        HookHelper.log("$tag: skipped ($reason)")
        if (installFailed) return
        installFailed = true
        // BaseLoad 在 init() 返回后会标记已安装，延后到当前调用栈结束再覆盖为失败状态。
        runCatching {
            Handler(Looper.getMainLooper()).post { reportStatus(false) }
        }.onFailure { reportStatus(false) }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) return field
            current = current.superclass
        }
        return null
    }

    companion object {
        private const val MOTION_CLASS = "com.android.systemui.miui.volume.MiuiVolumeDialogMotion"
    }
}
