package cn.ianzb.hyperrefine.hook.community

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 小米社区机型信息伪装。
 *
 * 不修改 `android.os.Build` 字段，只拦截社区进程内读取 / 组装设备信息的窄入口：
 * 社区 SystemProperties 包装、DeviceHelper 型号读取、H5 桥接设备代号、
 * 公共请求参数以及账号 SDK 的厂商 User-Agent 字段。
 */
class CommunitySpoofHook : BaseHook() {

    override val key: String = CommunityKeys.SPOOF_MODEL

    override val keys: List<String> = listOf(
        CommunityKeys.SPOOF_MODEL,
        CommunityKeys.SPOOF_DEVICE,
        CommunityKeys.SPOOF_MANUFACTURER,
    )

    override fun init() {
        val loader = target.classLoader

        val systemPropertiesClass = Reflect.findClass(
            "com.xiaomi.vipbase.utils.SystemProperties",
            loader,
        )
        val getPropertyMethod = Reflect.findMethod(
            systemPropertiesClass,
            "b",
            String::class.java,
            String::class.java,
        )
        check(
            Modifier.isStatic(getPropertyMethod.modifiers) &&
                getPropertyMethod.returnType == String::class.java &&
                getPropertyMethod.parameterCount == 2
        ) { "$tag: unexpected SystemProperties.b signature" }

        val deviceHelperClass = Reflect.findClass("com.xiaomi.vipbase.utils.DeviceHelper", loader)
        val getModelMethod = Reflect.findMethod(deviceHelperClass, "j")
        check(
            Modifier.isStatic(getModelMethod.modifiers) &&
                getModelMethod.returnType == String::class.java &&
                getModelMethod.parameterCount == 0
        ) { "$tag: unexpected DeviceHelper.j signature" }

        val bridgeClass = Reflect.findClass(
            "com.xiaomi.vipaccount.newbrowser.api.SyncJavaBridgeImpl",
            loader,
        )
        val getDeviceMethod = Reflect.findMethod(bridgeClass, "getDevice")
        check(
            !Modifier.isStatic(getDeviceMethod.modifiers) &&
                getDeviceMethod.returnType == String::class.java &&
                getDeviceMethod.parameterCount == 0
        ) { "$tag: unexpected SyncJavaBridgeImpl.getDevice signature" }

        val requestBuilderClass = Reflect.findClass("com.xiaomi.vipbase.comm.RequestBuilder", loader)
        val easyMapClass = Reflect.findClass("com.xiaomi.vipbase.utils.EasyMap", loader)
        val addCommonParamsMethod = Reflect.findMethod(requestBuilderClass, "a", easyMapClass)
        check(
            Modifier.isStatic(addCommonParamsMethod.modifiers) &&
                addCommonParamsMethod.parameterCount == 1 &&
                addCommonParamsMethod.parameterTypes[0] == easyMapClass &&
                Map::class.java.isAssignableFrom(addCommonParamsMethod.returnType)
        ) { "$tag: unexpected RequestBuilder.a signature" }

        val userAgentBuilderClass = Reflect.findClass(
            "com.xiaomi.accountsdk.account.XMPassportUserAgent\$UserAgentBuilder",
            loader,
        )
        val getDeviceBrandMethod = Reflect.findMethod(userAgentBuilderClass, "getDeviceBrand")
        check(
            !Modifier.isStatic(getDeviceBrandMethod.modifiers) &&
                getDeviceBrandMethod.returnType == String::class.java &&
                getDeviceBrandMethod.parameterCount == 0
        ) { "$tag: unexpected UserAgentBuilder.getDeviceBrand signature" }

        // 所有锚点校验通过后再安装回调，任一缺失或签名异常都不会产生部分挂载。
        installHooks(
            getPropertyMethod,
            getModelMethod,
            getDeviceMethod,
            addCommonParamsMethod,
            getDeviceBrandMethod,
        )
    }

    private fun installHooks(
        getPropertyMethod: Method,
        getModelMethod: Method,
        getDeviceMethod: Method,
        addCommonParamsMethod: Method,
        getDeviceBrandMethod: Method,
    ) {
        HookHelper.hookBefore(getPropertyMethod) { param ->
            try {
                val property = param.args.getOrNull(0) as? String ?: return@hookBefore
                val override = CommunitySpoofPolicy.overrideProperty(
                    property,
                    HookPrefs.getString(CommunityKeys.SPOOF_MODEL, ""),
                    HookPrefs.getString(CommunityKeys.SPOOF_DEVICE, ""),
                    HookPrefs.getString(CommunityKeys.SPOOF_MANUFACTURER, ""),
                )
                if (override != null) param.setResultValue(override)
            } catch (t: Throwable) {
                HookHelper.log("$tag: SystemProperties override failed", t)
            }
        }

        HookHelper.hookBefore(getModelMethod) { param ->
            try {
                val model = CommunitySpoofPolicy.sanitize(
                    HookPrefs.getString(CommunityKeys.SPOOF_MODEL, ""),
                )
                if (model != null) param.setResultValue(model)
            } catch (t: Throwable) {
                HookHelper.log("$tag: DeviceHelper model override failed", t)
            }
        }

        HookHelper.hookBefore(getDeviceMethod) { param ->
            try {
                val device = CommunitySpoofPolicy.sanitize(
                    HookPrefs.getString(CommunityKeys.SPOOF_DEVICE, ""),
                )
                if (device != null) param.setResultValue(device)
            } catch (t: Throwable) {
                HookHelper.log("$tag: bridge device override failed", t)
            }
        }

        HookHelper.hookAfter(addCommonParamsMethod) { param ->
            try {
                @Suppress("UNCHECKED_CAST")
                val params = param.result as? MutableMap<String, Any?> ?: return@hookAfter
                CommunitySpoofPolicy.applyRequestFields(
                    params,
                    HookPrefs.getString(CommunityKeys.SPOOF_MODEL, ""),
                    HookPrefs.getString(CommunityKeys.SPOOF_DEVICE, ""),
                )
            } catch (t: Throwable) {
                HookHelper.log("$tag: request common params override failed", t)
            }
        }

        HookHelper.hookBefore(getDeviceBrandMethod) { param ->
            try {
                val manufacturer = CommunitySpoofPolicy.sanitize(
                    HookPrefs.getString(CommunityKeys.SPOOF_MANUFACTURER, ""),
                )
                if (manufacturer != null) param.setResultValue(manufacturer)
            } catch (t: Throwable) {
                HookHelper.log("$tag: user agent manufacturer override failed", t)
            }
        }
    }
}
