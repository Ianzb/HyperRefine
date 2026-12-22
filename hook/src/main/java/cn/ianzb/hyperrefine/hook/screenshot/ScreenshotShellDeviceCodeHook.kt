package cn.ianzb.hyperrefine.hook.screenshot

import android.os.Build
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 自定义截图外壳机型代码。
 *
 * 不改写 `Build.DEVICE` 全局字段，而是在三个解析入口按自定义代码查表：
 * - 旧链路 `ShellResourceFetcher.getResId(String)`：仅当自定义机型存在于内置资源表时改写参数；
 * - 云端数据 `ShellResourceCloudData.getResourceIdByDeviceAndColor(String, String)`：
 *   仅当云端数据设备名等于自定义机型时改写参数；
 * - 新链路 `ShellCatalog.resolveResourceId()`：仅当内置资源表命中自定义机型时直接返回资源 ID，
 *   云端偏好优先与未知机型回退原逻辑均保持不变。
 * 配置为空或非法时所有回调均不干预。
 */
class ScreenshotShellDeviceCodeHook : BaseHook() {

    override val key: String = ScreenshotKeys.SHELL_DEVICE_CODE

    private lateinit var getResIdMethod: Method
    private lateinit var resIdMapField: Field
    private lateinit var cloudLookupMethod: Method
    private lateinit var cloudDeviceNameField: Field
    private lateinit var catalogResolveMethod: Method
    private lateinit var catalogCloudConfigField: Field
    private lateinit var catalogDeviceColorField: Field
    private lateinit var cloudResourceIdMethod: Method
    private lateinit var colorInvokeMethod: Method
    private lateinit var builtInMapField: Field

    override fun init() {
        val loader = target.classLoader
        val fetcher = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.shell.res.ShellResourceFetcher",
            loader,
        )
        val getResId = ScreenshotReflection.requireMethod(
            fetcher,
            "getResId",
            Long::class.javaPrimitiveType!!,
            listOf(String::class.java),
            static = true,
        )
        val resIdMap = ScreenshotReflection.requireField(fetcher, "sResIdMap", static = true)
        check(Map::class.java.isAssignableFrom(resIdMap.type)) {
            "$tag: unexpected ShellResourceFetcher.sResIdMap type: ${resIdMap.type.name}"
        }

        val cloudData = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.shell.res.ShellResourceCloudData",
            loader,
        )
        val cloudLookup = ScreenshotReflection.requireMethod(
            cloudData,
            "getResourceIdByDeviceAndColor",
            Long::class.javaPrimitiveType!!,
            listOf(String::class.java, String::class.java),
            static = false,
            public = true,
        )
        val cloudDeviceName = ScreenshotReflection.requireField(
            cloudData,
            "deviceName",
            String::class.java,
            static = false,
        )

        val catalog = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.shell.backscreen.ShellCatalog",
            loader,
        )
        val catalogResolve = ScreenshotReflection.requireMethod(
            catalog,
            "resolveResourceId",
            Long::class.javaPrimitiveType!!,
            static = false,
            public = true,
        )
        val cloudConfigField = ScreenshotReflection.requireField(
            catalog,
            "cloudConfig",
            static = false,
        )
        val cloudConfigClass = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.shell.backscreen.ShellCloudConfig",
            loader,
        )
        check(cloudConfigField.type == cloudConfigClass) {
            "$tag: unexpected ShellCatalog.cloudConfig type: ${cloudConfigField.type.name}"
        }
        val cloudResourceId = ScreenshotReflection.requireMethod(
            cloudConfigClass,
            "getResourceId",
            Long::class.javaPrimitiveType!!,
            static = false,
            public = true,
        )
        val deviceColorField = ScreenshotReflection.requireField(
            catalog,
            "deviceColor",
            static = false,
        )
        val colorInvoke = runCatching {
            deviceColorField.type.getMethod("invoke")
        }.getOrElse {
            throw IllegalStateException("$tag: missing ShellCatalog.deviceColor#invoke", it)
        }
        check(
            !Modifier.isStatic(colorInvoke.modifiers) &&
                colorInvoke.parameterCount == 0 &&
                colorInvoke.returnType == Any::class.java,
        ) {
            "$tag: unexpected ShellCatalog.deviceColor#invoke signature"
        }
        colorInvoke.isAccessible = true
        val builtInMap = ScreenshotReflection.requireField(
            catalog,
            "BUILT_IN_RESOURCE_IDS",
            static = true,
        )
        check(Map::class.java.isAssignableFrom(builtInMap.type)) {
            "$tag: unexpected ShellCatalog.BUILT_IN_RESOURCE_IDS type: ${builtInMap.type.name}"
        }

        getResIdMethod = getResId
        resIdMapField = resIdMap
        cloudLookupMethod = cloudLookup
        cloudDeviceNameField = cloudDeviceName
        catalogResolveMethod = catalogResolve
        catalogCloudConfigField = cloudConfigField
        catalogDeviceColorField = deviceColorField
        cloudResourceIdMethod = cloudResourceId
        colorInvokeMethod = colorInvoke
        builtInMapField = builtInMap

        HookHelper.hookBefore(getResIdMethod) { param ->
            try {
                val argument = param.args.singleOrNull() as? String ?: return@hookBefore
                val custom = currentCustomCode() ?: return@hookBefore
                val map = resIdMapField.get(null) as? Map<*, *> ?: return@hookBefore
                val rewritten = ScreenshotShellDeviceCodePolicy.rewriteKnownDeviceArgument(
                    originalDevice = Build.DEVICE.orEmpty(),
                    argument = argument,
                    customCode = custom,
                    builtInResourceIds = map,
                ) ?: return@hookBefore
                if (rewritten != argument) param.setArg(0, rewritten)
            } catch (t: Throwable) {
                HookHelper.log("$tag: getResId hook failed", t)
            }
        }
        HookHelper.hookBefore(cloudLookupMethod) { param ->
            try {
                val args = param.args
                if (args.size != 2) return@hookBefore
                val requestedDevice = args[0] as? String ?: return@hookBefore
                if (args[1] !is String) return@hookBefore
                val custom = currentCustomCode() ?: return@hookBefore
                val owner = param.thisObject ?: return@hookBefore
                val cloudDeviceName = cloudDeviceNameField.get(owner) as? String
                val rewritten = ScreenshotShellDeviceCodePolicy.shouldRewriteCloudDevice(
                    argument = requestedDevice,
                    originalDevice = Build.DEVICE.orEmpty(),
                    customCode = custom,
                    cloudDeviceName = cloudDeviceName,
                ) ?: return@hookBefore
                if (rewritten != requestedDevice) param.setArg(0, rewritten)
            } catch (t: Throwable) {
                HookHelper.log("$tag: cloud device lookup hook failed", t)
            }
        }
        HookHelper.intercept(catalogResolveMethod) { chain ->
            val override = try {
                val custom = currentCustomCode()
                if (custom == null) null else resolveCatalogOverride(chain.thisObject, custom)
            } catch (t: Throwable) {
                HookHelper.log("$tag: ShellCatalog resolve hook failed", t)
                null
            }
            if (override != null) override else chain.proceed()
        }
    }

    private fun currentCustomCode(): String? =
        ScreenshotShellDeviceCodePolicy.sanitize(HookPrefs.getString(key, ""))

    private fun resolveCatalogOverride(owner: Any?, customCode: String): Long? {
        val instance = owner ?: return null
        val cloudConfig = catalogCloudConfigField.get(instance) ?: return null
        val cloudId = (cloudResourceIdMethod.invoke(cloudConfig) as? Number)?.toLong() ?: return null
        if (cloudId != Long.MIN_VALUE) return null
        val deviceColor = catalogDeviceColorField.get(instance) ?: return null
        val color = colorInvokeMethod.invoke(deviceColor) as? String
        val builtIn = builtInMapField.get(null) as? Map<*, *> ?: return null
        return ScreenshotShellDeviceCodePolicy.lookupBuiltIn(customCode, color, builtIn)
    }
}
