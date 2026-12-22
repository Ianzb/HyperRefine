package cn.ianzb.hyperrefine.hook.phone

import android.content.Context
import android.os.PersistableBundle
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 解锁通话辅助（跨 SIM 语音链路）能力。
 *
 * 先解析并校验全部锚点，再设置开关字段并安装回调；各回调内再次读取配置，
 * 出现异常或参数不符时只记录日志并保留系统原始行为。
 */
class VoiceLinkUnlockHook : BaseHook() {

    override val key: String = PhoneKeys.UNLOCK_VOICE_LINK

    override fun init() {
        val loader = target.classLoader

        val phoneUtils = Reflect.findClass("com.android.phone.MiuiPhoneUtils", loader)
        val supportMethod = Reflect.findMethod(phoneUtils, "isSupportVoiceLinkFeature")
        check(
            Modifier.isStatic(supportMethod.modifiers) &&
                supportMethod.returnType == Boolean::class.javaPrimitiveType &&
                supportMethod.parameterTypes.isEmpty()
        ) { "$tag: unexpected isSupportVoiceLinkFeature signature" }

        val cloudClass = Reflect.findClass(
            "com.android.phone.CloudController.TelephonyCloudController",
            loader,
        )
        val disabledField = Reflect.findField(
            cloudClass,
            PhonePolicy.CLOUD_VOICE_LINK_DISABLED_FIELD,
        )
        check(
            Modifier.isStatic(disabledField.modifiers) &&
                (disabledField.type == Boolean::class.javaPrimitiveType ||
                    disabledField.type == java.lang.Boolean::class.java)
        ) { "$tag: unexpected CLOUD_VOICE_LINK_FEATURE_DISABLED field" }

        val carrierLoader = Reflect.findClass("com.android.phone.CarrierConfigLoader", loader)
        val carrierMethod = Reflect.findMethod(
            carrierLoader,
            "getConfigForSubIdWithFeature",
            Int::class.javaPrimitiveType!!,
            String::class.java,
            String::class.java,
        )
        check(
            !Modifier.isStatic(carrierMethod.modifiers) &&
                carrierMethod.returnType == PersistableBundle::class.java
        ) { "$tag: unexpected getConfigForSubIdWithFeature signature" }

        val phoneAdapter = Reflect.findClass("com.android.phone.PhoneAdapter", loader)
        val crossSimMethod = Reflect.findMethod(
            phoneAdapter,
            "setCrossSimCallingEnabled",
            Context::class.java,
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(crossSimMethod.modifiers) &&
                crossSimMethod.returnType == Void.TYPE
        ) { "$tag: unexpected setCrossSimCallingEnabled signature" }

        val qcVoiceLink = Reflect.findClass("com.android.phone.QcVoiceLinkController", loader)
        val vodataMethod = Reflect.findMethod(
            qcVoiceLink,
            "setVodataFeature",
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(vodataMethod.modifiers) &&
                vodataMethod.returnType == Void.TYPE
        ) { "$tag: unexpected setVodataFeature signature" }

        if (HookPrefs.getBoolean(key, false)) {
            disabledField.set(null, false)
        }

        HookHelper.hookBefore(supportMethod) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: isSupportVoiceLinkFeature failed", t)
            }
        }

        HookHelper.hookAfter(carrierMethod) { param ->
            try {
                val enabled = HookPrefs.getBoolean(key, false)
                val result = param.result as? PersistableBundle ?: return@hookAfter
                if (PhonePolicy.shouldAddCrossSimConfig(enabled, result.isEmpty())) {
                    result.putBoolean(PhonePolicy.CROSS_SIM_AVAILABLE_BOOL, true)
                    result.putBoolean(PhonePolicy.CROSS_SIM_OPPORTUNISTIC_BOOL, true)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: getConfigForSubIdWithFeature failed", t)
            }
        }

        HookHelper.hookAfter(crossSimMethod) { param ->
            try {
                val enabled = HookPrefs.getBoolean(key, false)
                val args = param.args
                val requested = args.getOrNull(2) as? Boolean
                if (!PhonePolicy.shouldSyncCrossSimCalling(enabled, requested)) return@hookAfter
                val context = args.getOrNull(0) as? Context ?: return@hookAfter
                val phoneId = args.getOrNull(1) as? Int ?: return@hookAfter
                val imsManager = getImsManager(context, phoneId) ?: return@hookAfter
                Reflect.callMethod(imsManager, "setCrossSimCallingEnabled", true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: setCrossSimCallingEnabled failed", t)
            }
        }

        HookHelper.hookBefore(vodataMethod) { param ->
            try {
                val enabled = HookPrefs.getBoolean(key, false)
                if (!enabled) return@hookBefore
                val args = param.args
                val phoneId = args.getOrNull(0) as? Int ?: return@hookBefore
                val enableArg = args.getOrNull(1) as? Boolean
                if (enableArg != false) return@hookBefore
                val subId = resolveSubId(phoneId)
                if (subId < 0) return@hookBefore
                val context = currentApplication() ?: return@hookBefore
                val userSwitch = Settings.Global.getInt(
                    context.contentResolver,
                    PhonePolicy.CROSS_SIM_CALL_PREFIX + subId,
                    0,
                )
                if (PhonePolicy.shouldSkipQcVodata(enabled, enableArg, userSwitch)) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: setVodataFeature failed", t)
            }
        }
    }

    private fun getImsManager(context: Context, phoneId: Int): Any? {
        val clazz = Reflect.findClassIfExists("com.android.ims.ImsManager", target.classLoader)
            ?: Reflect.findClassIfExists("com.android.ims.ImsManager", null)
            ?: return null
        return Reflect.callStaticMethod(clazz, "getInstance", context, phoneId)
    }

    private fun resolveSubId(phoneId: Int): Int {
        val smClass = Reflect.findClassIfExists(
            "android.telephony.SubscriptionManager",
            target.classLoader,
        ) ?: Reflect.findClassIfExists("android.telephony.SubscriptionManager", null)
            ?: return -1
        val direct = runCatching {
            Reflect.callStaticMethod(smClass, "getSubscriptionId", phoneId) as? Int
        }.getOrNull()
        if (direct != null && direct >= 0) return direct
        val legacy = runCatching {
            Reflect.callStaticMethod(smClass, "getSubId", phoneId) as? IntArray
        }.getOrNull() ?: return -1
        val first = legacy.firstOrNull() ?: return -1
        return if (first >= 0) first else -1
    }

    private fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Context
    }.getOrNull()
}
