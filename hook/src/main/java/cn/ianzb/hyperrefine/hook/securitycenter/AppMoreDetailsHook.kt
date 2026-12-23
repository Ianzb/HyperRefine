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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

internal data class AppExtraItem(
    val key: String,
    val title: String,
    val summary: String,
    val action: Int,
)

/** 应用详情额外信息条目构建与 URI 纯逻辑。 */
internal object AppMoreDetailsPolicy {
    const val ACTION_NONE = 0
    const val ACTION_COPY = 1
    const val ACTION_MARKET = 2
    const val ACTION_LAUNCH = 3

    const val KEY_PREFIX = "hr_extra_app_"
    const val KEY_VERSION_CODE = "hr_extra_app_version_code"
    const val KEY_UID = "hr_extra_app_uid"
    const val KEY_DATA_DIR = "hr_extra_app_data_dir"
    const val KEY_APK_PATH = "hr_extra_app_apk_path"
    const val KEY_MIN_SDK = "hr_extra_app_min_sdk"
    const val KEY_TARGET_SDK = "hr_extra_app_target_sdk"
    const val KEY_OPEN_MARKET = "hr_extra_app_open_market"
    const val KEY_LAUNCH_APP = "hr_extra_app_launch"

    private const val UNKNOWN_TEXT = "未知"

    fun pathOrUnknown(path: String?): String =
        path?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN_TEXT

    fun buildInfoItems(
        versionCode: Long,
        uid: Int,
        dataDir: String?,
        apkPath: String?,
        minSdk: Int,
        targetSdk: Int,
    ): List<AppExtraItem> {
        val dataDirText = pathOrUnknown(dataDir)
        val apkPathText = pathOrUnknown(apkPath)
        return listOf(
            AppExtraItem(KEY_VERSION_CODE, "版本代码", versionCode.toString(), ACTION_COPY),
            AppExtraItem(KEY_UID, "用户标识符 (UID)", uid.toString(), ACTION_COPY),
            AppExtraItem(
                KEY_DATA_DIR,
                "数据目录",
                dataDirText,
                if (dataDir.isNullOrBlank()) ACTION_NONE else ACTION_COPY,
            ),
            AppExtraItem(
                KEY_APK_PATH,
                "APK 目录",
                apkPathText,
                if (apkPath.isNullOrBlank()) ACTION_NONE else ACTION_COPY,
            ),
            AppExtraItem(KEY_MIN_SDK, "最低 SDK 版本", minSdk.toString(), ACTION_COPY),
            AppExtraItem(KEY_TARGET_SDK, "目标 SDK 版本", targetSdk.toString(), ACTION_COPY),
        )
    }

    fun buildShortcutItems(): List<AppExtraItem> = listOf(
        AppExtraItem(KEY_OPEN_MARKET, "使用应用商店打开", "链接到商店页面", ACTION_MARKET),
        AppExtraItem(KEY_LAUNCH_APP, "启动应用", "打开该应用默认入口", ACTION_LAUNCH),
    )

    fun allItems(
        versionCode: Long,
        uid: Int,
        dataDir: String?,
        apkPath: String?,
        minSdk: Int,
        targetSdk: Int,
    ): List<AppExtraItem> =
        buildInfoItems(versionCode, uid, dataDir, apkPath, minSdk, targetSdk) + buildShortcutItems()

    fun isOurKey(key: String?): Boolean = key != null && key.startsWith(KEY_PREFIX)

    fun marketUri(packageName: String): String = "market://details?id=$packageName"

    fun playStoreWebUri(packageName: String): String =
        "https://play.google.com/store/apps/details?id=$packageName"
}

/**
 * 手机管家应用信息详情页补充 6 项包信息与「商店 / 启动」快捷条目。
 *
 * 当前 13.8.0 DEX 核实：`AMAppInfomationActivity.onCreate` 创建
 * `com.miui.appmanager.fragment.AMAppInformationFragment`；该 Fragment 声明
 * `onViewCreated(View, Bundle)`，字段 `e: PackageInfo` 与 `a: PreferenceCategory`
 * 在其 `onCreatePreferences` 中已填充。此处 hook 精确 Fragment 的 `onViewCreated` after，
 * 走官方 `PreferenceCategory.addPreference` 与 `Preference` 公共接口反射，不猜私有方法名。
 */
class AppMoreDetailsHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.APP_MORE_DETAILS

    private lateinit var preferenceClass: Class<*>
    private lateinit var preferenceCategoryClass: Class<*>
    private lateinit var listenerClass: Class<*>
    private lateinit var prefConstructor: Constructor<*>
    private lateinit var setKeyMethod: Method
    private lateinit var setTitleMethod: Method
    private lateinit var setSummaryMethod: Method
    private lateinit var setClickListenerMethod: Method
    private lateinit var addPreferenceMethod: Method
    private lateinit var findPreferenceMethod: Method
    private lateinit var getContextMethod: Method
    private lateinit var packageInfoField: Field
    private lateinit var categoryField: Field
    private lateinit var fragmentLoader: ClassLoader

    override fun init() {
        val loader = target.classLoader
        val fragmentClass = Class.forName(FRAGMENT_CLASS, false, loader)
        val fragmentLoader: ClassLoader = fragmentClass.classLoader ?: javaClass.classLoader

        val onViewCreated = fragmentClass.getDeclaredMethod(
            "onViewCreated",
            View::class.java,
            Bundle::class.java,
        )
        check(onViewCreated.returnType == Void.TYPE && !Modifier.isAbstract(onViewCreated.modifiers)) {
            "$tag: unexpected onViewCreated signature"
        }

        packageInfoField = fragmentClass.declaredFields
            .filter { it.type == PackageInfo::class.java && !Modifier.isStatic(it.modifiers) }
            .singleOrNull()
            ?.apply { isAccessible = true }
            ?: throw IllegalStateException("$tag: PackageInfo field not found uniquely")

        preferenceClass = Class.forName("androidx.preference.Preference", false, fragmentLoader)
        preferenceCategoryClass = Class.forName(
            "androidx.preference.PreferenceCategory",
            false,
            fragmentLoader,
        )
        val preferenceGroupClass = Class.forName(
            "androidx.preference.PreferenceGroup",
            false,
            fragmentLoader,
        )
        categoryField = fragmentClass.declaredFields
            .filter {
                !Modifier.isStatic(it.modifiers) &&
                    preferenceCategoryClass.isAssignableFrom(it.type)
            }
            .singleOrNull()
            ?.apply { isAccessible = true }
            ?: throw IllegalStateException("$tag: PreferenceCategory field not unique")

        prefConstructor = preferenceClass.getConstructor(Context::class.java)
        setKeyMethod = requireVoidMethod(preferenceClass, "setKey", String::class.java)
        setTitleMethod = requireVoidMethod(preferenceClass, "setTitle", CharSequence::class.java)
        setSummaryMethod = requireVoidMethod(
            preferenceClass,
            "setSummary",
            CharSequence::class.java,
        )
        getContextMethod = preferenceClass.methodOrNull("getContext")?.also {
            check(Context::class.java.isAssignableFrom(it.returnType)) { "$tag: getContext return type" }
        } ?: throw IllegalStateException("$tag: Preference.getContext missing")

        addPreferenceMethod = preferenceGroupClass.methodOrNull(
            "addPreference",
            preferenceClass,
        )?.also {
            check(it.returnType == Boolean::class.javaPrimitiveType) { "$tag: addPreference return" }
        } ?: throw IllegalStateException("$tag: addPreference missing")

        findPreferenceMethod = preferenceGroupClass.methodOrNull(
            "findPreference",
            CharSequence::class.java,
        ) ?: throw IllegalStateException("$tag: findPreference missing")

        val getClickListener = preferenceClass.methodOrNull("getOnPreferenceClickListener")
            ?: throw IllegalStateException("$tag: getOnPreferenceClickListener missing")
        val resolvedListenerClass = getClickListener.returnType
        check(resolvedListenerClass.isInterface) { "$tag: listener return type is not interface" }
        val clickMethod = resolvedListenerClass.methods
            .filter { Modifier.isAbstract(it.modifiers) }
            .singleOrNull()
        check(
            clickMethod != null &&
                clickMethod.name == "onPreferenceClick" &&
                clickMethod.returnType == Boolean::class.javaPrimitiveType,
        ) { "$tag: unexpected click listener interface method" }
        listenerClass = resolvedListenerClass
        setClickListenerMethod = requireVoidMethod(
            preferenceClass,
            "setOnPreferenceClickListener",
            listenerClass,
        )

        this.fragmentLoader = fragmentLoader
        safeAfter(onViewCreated, label = "app_more_details_view_created") { param ->
            param.thisObject?.let { insertItems(it) }
        }
    }

    private fun requireVoidMethod(cls: Class<*>, name: String, vararg params: Class<*>): Method =
        cls.methodOrNull(name, *params)?.also {
            check(it.returnType == Void.TYPE) { "$tag: $name return type must be void" }
        } ?: throw IllegalStateException("$tag: method $name not found")

    private fun insertItems(fragment: Any) {
        val info = packageInfoField.get(fragment) as? PackageInfo ?: return
        val pkg = info.packageName
        if (pkg.isEmpty()) return
        val appInfo: ApplicationInfo = info.applicationInfo ?: return
        val categoryObj = categoryField.get(fragment)
            ?.takeIf { preferenceCategoryClass.isInstance(it) } ?: return
        val context = getContextMethod.invoke(categoryObj) as? Context ?: return
        val contextRef = WeakReference(context)

        val items = AppMoreDetailsPolicy.allItems(
            info.longVersionCode,
            appInfo.uid,
            appInfo.dataDir,
            appInfo.sourceDir,
            appInfo.minSdkVersion,
            appInfo.targetSdkVersion,
        )

        for (item in items) {
            val existing = findPreferenceMethod.invoke(categoryObj, item.key)
            val pref = existing ?: createPreference(context, item, pkg, contextRef)
            if (existing != null) {
                setSummaryMethod.invoke(pref, item.summary)
            }
            if (existing == null) {
                addPreferenceMethod.invoke(categoryObj, pref)
            }
        }
    }

    private fun createPreference(
        context: Context,
        item: AppExtraItem,
        pkg: String,
        contextRef: WeakReference<Context>,
    ): Any {
        val pref = prefConstructor.newInstance(context)
        setKeyMethod.invoke(pref, item.key)
        setTitleMethod.invoke(pref, item.title)
        setSummaryMethod.invoke(pref, item.summary)
        if (item.action != AppMoreDetailsPolicy.ACTION_NONE) {
            val title = item.title
            val summary = item.summary
            val action = item.action
            val listener = Proxy.newProxyInstance(
                fragmentLoader,
                arrayOf(listenerClass),
            ) { proxy, method, args ->
                when (method.name) {
                    "onPreferenceClick" -> {
                        onItemClick(action, title, summary, pkg, contextRef)
                        true
                    }
                    "toString" -> "HyperRefineAppInfoClickListener"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    else -> null
                }
            }
            setClickListenerMethod.invoke(pref, listener)
        }
        return pref
    }

    private fun onItemClick(
        action: Int,
        title: String,
        summary: String,
        pkg: String,
        contextRef: WeakReference<Context>,
    ) {
        try {
            val context = contextRef.get() ?: return
            when (action) {
                AppMoreDetailsPolicy.ACTION_COPY -> {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                        as? ClipboardManager ?: return
                    clipboard.setPrimaryClip(ClipData.newPlainText(title, summary))
                    Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                }
                AppMoreDetailsPolicy.ACTION_MARKET -> {
                    val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    val marketIntent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(AppMoreDetailsPolicy.marketUri(pkg)),
                    ).addFlags(flags)
                    try {
                        context.startActivity(marketIntent)
                    } catch (_: Throwable) {
                        val webIntent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(AppMoreDetailsPolicy.playStoreWebUri(pkg)),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(webIntent)
                    }
                }
                AppMoreDetailsPolicy.ACTION_LAUNCH -> {
                    val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                    if (launch == null) {
                        Toast.makeText(context, "应用没有默认可启动的活动", Toast.LENGTH_SHORT).show()
                    } else {
                        launch.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                        )
                        context.startActivity(launch)
                    }
                }
            }
        } catch (_: Throwable) {
            // 宿主异常忽略，不影响原页面点击与列表。
        }
    }

    private companion object {
        const val FRAGMENT_CLASS = "com.miui.appmanager.fragment.AMAppInformationFragment"
    }
}
