package cn.ianzb.hyperrefine.hook.systemserver

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.parsePackageSet
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal data class FreeformJumpConfig(
    val masterEnabled: Boolean = false,
    val shareEnabled: Boolean = false,
    val defaultMode: String = SystemServerExtraKeys.FREEFORM_JUMP_MODE_SCENE,
    val defaultPackages: Set<String> = emptySet(),
)

/** 小窗打开的纯场景判定（不依赖 Android 类，供 JVM 单测）。 */
internal object FreeformJumpPolicy {
    const val WINDOWING_MODE_FREEFORM: Int = 5
    const val MIUI_CONFIG_FLAG_FREEFORM: Int = 2
    const val ACTION_VIEW: String = "android.intent.action.VIEW"
    const val ACTION_MAIN: String = "android.intent.action.MAIN"

    private const val ACTION_SEND = "android.intent.action.SEND"
    private const val CALLER_SCREENSHOT = "com.miui.screenshot"
    private const val WECHAT_PACKAGE = "com.tencent.mm"

    val HARD_TARGET_BLACKLIST: Set<String> = setOf(
        "com.miui.home",
        "com.android.camera",
        "com.android.systemui",
    )

    private val DEFAULT_ALL_CALLER_BLACKLIST: Set<String> = setOf("com.miui.home", "android")
    private val DEFAULT_ALL_TARGET_BLACKLIST: Set<String> = HARD_TARGET_BLACKLIST + setOf(
        "android",
        "com.miui.securitycenter",
        "com.android.settings",
        "com.android.incallui",
        "com.android.packageinstaller",
        "com.miui.packageinstaller",
    )

    fun shouldOpenForShare(
        action: String?,
        targetPkg: String?,
        className: String?,
        callingPackage: String?,
    ): Boolean {
        if (targetPkg.isNullOrBlank() || callingPackage == CALLER_SCREENSHOT) return false
        if ((targetPkg == "com.miui.packageinstaller" || targetPkg == "com.android.packageinstaller") &&
            className?.contains("NewPackageInstallerActivity", ignoreCase = true) == true
        ) {
            return true
        }
        if (action == ACTION_SEND && targetPkg != callingPackage) return true
        return targetPkg == WECHAT_PACKAGE && className?.contains(".plugin.base.stub.WXEntryActivity") == true
    }

    fun shouldOpenInFreeForm(
        action: String?,
        targetPkg: String?,
        className: String?,
        callingPackage: String?,
        hasMarker: Boolean,
        config: FreeformJumpConfig,
    ): Boolean {
        if (!config.masterEnabled || targetPkg.isNullOrBlank()) return false
        if (targetPkg in HARD_TARGET_BLACKLIST) return false
        if (hasMarker) return true
        if (config.shareEnabled && shouldOpenForShare(action, targetPkg, className, callingPackage)) return true
        return when (config.defaultMode) {
            SystemServerExtraKeys.FREEFORM_JUMP_MODE_SELECTED ->
                targetPkg != callingPackage && targetPkg in config.defaultPackages
            SystemServerExtraKeys.FREEFORM_JUMP_MODE_ALL ->
                targetPkg != callingPackage &&
                    callingPackage !in DEFAULT_ALL_CALLER_BLACKLIST &&
                    targetPkg !in DEFAULT_ALL_TARGET_BLACKLIST &&
                    (action == ACTION_VIEW || action == ACTION_MAIN)
            else -> false
        }
    }

    /** 原请求已带启动参数时必须成功复制后才替换；复制失败保持原请求不变。 */
    fun canApplyOptions(hasOriginalOptions: Boolean, cloned: Boolean): Boolean =
        !hasOriginalOptions || cloned
}

/**
 * 跨应用跳转使用小窗打开（system_server）。
 *
 * 常驻挂载 [ActivityStarter.executeRequest(Request)]，回调实时读取开关；满足条件时构造带
 * `windowingMode=5` 的新 `SafeActivityOptions` 一次性写回 `Request.activityOptions`。
 * 传送门等上游进程通过 Intent extra 传递一次性标记，命中即移除，不使用跨 UID 广播。
 */
class FreeformJumpHook : BaseHook() {

    override val key: String get() = SystemServerExtraKeys.FREEFORM_JUMP

    override val keys: List<String>
        get() = listOf(
            SystemServerExtraKeys.FREEFORM_JUMP,
            SystemServerExtraKeys.FREEFORM_JUMP_SHARE,
            SystemServerExtraKeys.FREEFORM_JUMP_DEFAULT_MODE,
            SystemServerExtraKeys.FREEFORM_JUMP_DEFAULT_PACKAGES,
        )

    private lateinit var intentField: Field
    private lateinit var activityOptionsField: Field
    private lateinit var callingPackageField: Field
    private lateinit var activityInfoField: Field
    private var callingPidField: Field? = null
    private var callingUidField: Field? = null
    private lateinit var originalOptionsField: Field
    private var originalPidField: Field? = null
    private var originalUidField: Field? = null
    private lateinit var mServiceField: Field
    private lateinit var mContextField: Field
    private var supportsFreeformField: Field? = null
    private lateinit var windowingModeField: Field
    private lateinit var launchBoundsField: Field
    private lateinit var miuiConfigFlagField: Field
    private lateinit var safeOptionsCtor: Constructor<*>
    private var getActivityOptionsMethod: Method? = null
    private var getFreeformRectMethod: Method? = null
    private var fromBundleMethod: Method? = null
    private var toBundleMethod: Method? = null

    override fun init() {
        val loader = target.classLoader
        val starterClass = findClassOrNull("com.android.server.wm.ActivityStarter", loader)
            ?: throw ClassNotFoundException("com.android.server.wm.ActivityStarter")
        val requestClass = findClassOrNull("com.android.server.wm.ActivityStarter\$Request", loader)
            ?: throw ClassNotFoundException("com.android.server.wm.ActivityStarter\$Request")
        val safeClass = findClassOrNull("com.android.server.wm.SafeActivityOptions", loader)
            ?: throw ClassNotFoundException("com.android.server.wm.SafeActivityOptions")

        val executeMethod = starterClass.methodOrNull("executeRequest", requestClass)
            ?: throw NoSuchMethodException("ActivityStarter.executeRequest(Request)")

        intentField = requestClass.fieldOrNull("intent") ?: throw NoSuchFieldException("Request.intent")
        activityOptionsField = (requestClass.fieldOrNull("activityOptions")
            ?: throw NoSuchFieldException("Request.activityOptions")).also {
            check(!Modifier.isFinal(it.modifiers)) { "Request.activityOptions is final" }
        }
        callingPackageField = requestClass.fieldOrNull("callingPackage")
            ?: throw NoSuchFieldException("Request.callingPackage")
        activityInfoField = requestClass.fieldOrNull("activityInfo")
            ?: throw NoSuchFieldException("Request.activityInfo")
        callingPidField = requestClass.fieldOrNull("callingPid")
        callingUidField = requestClass.fieldOrNull("callingUid")

        originalOptionsField = safeClass.fieldOrNull("mOriginalOptions")
            ?: throw NoSuchFieldException("SafeActivityOptions.mOriginalOptions")
        originalPidField = safeClass.fieldOrNull("mOriginalCallingPid")
        originalUidField = safeClass.fieldOrNull("mOriginalCallingUid")

        mServiceField = starterClass.fieldOrNull("mService")
            ?: throw NoSuchFieldException("ActivityStarter.mService")
        val atmClass = mServiceField.type
        mContextField = atmClass.fieldOrNull("mContext")
            ?: throw NoSuchFieldException("ActivityTaskManagerService.mContext")
        supportsFreeformField = atmClass.fieldOrNull("mSupportsFreeformWindowManagement")

        windowingModeField = ActivityOptions::class.java.fieldOrNull("mLaunchWindowingMode")
            ?: throw NoSuchFieldException("ActivityOptions.mLaunchWindowingMode")
        launchBoundsField = ActivityOptions::class.java.fieldOrNull("mLaunchBounds")
            ?: throw NoSuchFieldException("ActivityOptions.mLaunchBounds")
        miuiConfigFlagField = ActivityOptions::class.java.fieldOrNull("mMiuiConfigFlag")
            ?: throw NoSuchFieldException("ActivityOptions.mMiuiConfigFlag")

        safeOptionsCtor = safeClass.getConstructor(
            ActivityOptions::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )

        val utilsClass = findClassOrNull("android.util.MiuiMultiWindowUtils", loader)
        getActivityOptionsMethod = utilsClass?.methodOrNull(
            "getActivityOptions",
            Context::class.java,
            String::class.java,
            java.lang.Boolean.TYPE,
            java.lang.Boolean.TYPE,
        )?.takeIf { Modifier.isStatic(it.modifiers) }
        getFreeformRectMethod = utilsClass?.methodsNamed(
            "getFreeformRect",
        ) { m ->
            Modifier.isStatic(m.modifiers) &&
                m.parameterTypes.contentEquals(arrayOf(Context::class.java)) &&
                Rect::class.java.isAssignableFrom(m.returnType)
        }?.firstOrNull()

        fromBundleMethod = ActivityOptions::class.java.methodOrNull("fromBundle", Bundle::class.java)
            ?.takeIf { Modifier.isStatic(it.modifiers) }
        toBundleMethod = ActivityOptions::class.java.methodOrNull("toBundle")

        safeBefore(executeMethod, label = "${tag}_executeRequest") { param -> handleBefore(param) }
    }

    private fun handleBefore(param: cn.ianzb.hyperrefine.hook.xposed.HookParam) {
        val request = param.args.firstOrNull() ?: return
        val intent = runCatching { intentField.get(request) as? Intent }.getOrNull() ?: return

        val hasMarker = runCatching {
            intent.getBooleanExtra(SystemServerExtraKeys.EXTRA_OPEN_IN_FREEFORM, false)
        }.getOrDefault(false)
        if (hasMarker) {
            try {
                intent.removeExtra(SystemServerExtraKeys.EXTRA_OPEN_IN_FREEFORM)
            } catch (_: Throwable) {
            }
        }

        if (!HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_JUMP, false)) return

        val defaultMode = HookPrefs.getString(
            SystemServerExtraKeys.FREEFORM_JUMP_DEFAULT_MODE,
            SystemServerExtraKeys.FREEFORM_JUMP_MODE_SCENE,
        ) ?: SystemServerExtraKeys.FREEFORM_JUMP_MODE_SCENE
        val defaultPackages = if (defaultMode == SystemServerExtraKeys.FREEFORM_JUMP_MODE_SELECTED) {
            parsePackageSet(HookPrefs.getString(SystemServerExtraKeys.FREEFORM_JUMP_DEFAULT_PACKAGES, ""))
        } else {
            emptySet()
        }
        val config = FreeformJumpConfig(
            masterEnabled = true,
            shareEnabled = HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_JUMP_SHARE, false),
            defaultMode = defaultMode,
            defaultPackages = defaultPackages,
        )
        val forceFreeform = HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_BLACKLIST_BYPASS, false)

        val activityInfo = runCatching { activityInfoField.get(request) as? ActivityInfo }.getOrNull()
        val targetPkg = intent.component?.packageName
            ?: activityInfo?.packageName
            ?: intent.`package`
        val callingPackage = runCatching { callingPackageField.get(request) as? String }.getOrNull()
        val className = intent.component?.className ?: activityInfo?.name

        if (!FreeformJumpPolicy.shouldOpenInFreeForm(
                action = intent.action,
                targetPkg = targetPkg,
                className = className,
                callingPackage = callingPackage,
                hasMarker = hasMarker,
                config = config,
            )
        ) {
            return
        }

        val targetPackage = targetPkg ?: return
        try {
            injectFreeformOptions(param.thisObject, request, targetPackage, forceFreeform)
        } catch (_: Throwable) {
        }
    }

    private fun injectFreeformOptions(owner: Any?, request: Any, targetPkg: String, forceFreeform: Boolean) {
        val origSafe = activityOptionsField.get(request)
        val origAo = if (origSafe != null) {
            val raw = try {
                originalOptionsField.get(origSafe)
            } catch (_: Throwable) {
                return
            }
            if (raw == null) null else raw as? ActivityOptions ?: return
        } else {
            null
        }
        if (origAo != null && windowingModeField.getInt(origAo) == FreeformJumpPolicy.WINDOWING_MODE_FREEFORM) {
            return
        }

        val hasOriginalOptions = origAo != null
        val clonedOptions = if (hasOriginalOptions) {
            cloneOptions(origAo).also { cloned ->
                if (!FreeformJumpPolicy.canApplyOptions(hasOriginalOptions, cloned != null)) return
            }
        } else {
            null
        }

        val service = owner?.let { runCatching { mServiceField.get(it) }.getOrNull() } ?: return
        if (supportsFreeformField?.getBoolean(service) == false) return
        val context = runCatching { mContextField.get(service) as? Context }.getOrNull() ?: return

        val opt = getActivityOptionsMethod?.let { m ->
            runCatching { m.invoke(null, context, targetPkg, true, false) as? ActivityOptions }.getOrNull()
        }
        if (opt == null && !forceFreeform) return

        val base = clonedOptions ?: ActivityOptions.makeBasic()
        windowingModeField.setInt(base, FreeformJumpPolicy.WINDOWING_MODE_FREEFORM)
        val bounds = opt?.let { runCatching { launchBoundsField.get(it) as? Rect }.getOrNull() }
            ?: getFreeformRectMethod?.let { m -> runCatching { m.invoke(null, context) as? Rect }.getOrNull() }
        if (bounds != null) {
            launchBoundsField.set(base, Rect(bounds))
        }
        val optFlag = opt?.let { runCatching { miuiConfigFlagField.getInt(it) }.getOrDefault(0) } ?: 0
        miuiConfigFlagField.setInt(
            base,
            miuiConfigFlagField.getInt(base) or optFlag or FreeformJumpPolicy.MIUI_CONFIG_FLAG_FREEFORM,
        )

        val origPid = readIntField(originalPidField, origSafe)
            ?: readIntField(callingPidField, request)
            ?: 0
        val origUid = readIntField(originalUidField, origSafe)
            ?: readIntField(callingUidField, request)
            ?: 0
        val newSafe = safeOptionsCtor.newInstance(base, origPid, origUid)
        activityOptionsField.set(request, newSafe)
    }

    private fun cloneOptions(orig: ActivityOptions?): ActivityOptions? {
        if (orig == null) return null
        val from = fromBundleMethod ?: return null
        val to = toBundleMethod ?: return null
        return runCatching {
            val bundle = to.invoke(orig) as? Bundle ?: return@runCatching null
            from.invoke(null, bundle) as? ActivityOptions
        }.getOrNull()
    }

    private fun readIntField(field: Field?, obj: Any?): Int? {
        if (field == null || obj == null) return null
        return runCatching { field.getInt(obj) }.getOrNull()
    }
}
