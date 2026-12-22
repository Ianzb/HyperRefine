package cn.ianzb.hyperrefine.hook.packageinstaller

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class PackageInstallerMoreApkInfoHook : BaseHook() {
    override val key: String get() = PackageInstallerAdditionalKeys.MORE_APK_INFO

    override fun init() {
        val loader = target.classLoader
        val baseClass = PackageInstallerAdditionalReflection.requireClass(BASE_CLASS, loader)
        val holderClass = PackageInstallerAdditionalReflection.requireClass(HOLDER_CLASS, loader)
        val apkInfoClass = PackageInstallerAdditionalReflection.requireClass(APK_INFO_CLASS, loader)

        val apkField = resolveApkField(baseClass, apkInfoClass)
        val tvAppVersion = PackageInstallerAdditionalReflection.requireMethod(
            holderClass,
            "getTvAppVersion",
            TextView::class.java,
            emptyList(),
            static = false,
        )
        val getters = resolveGetters(apkInfoClass)
        val binds = listOf(SUBCLASS_ITEM, SUBCLASS_VERIFIED).map { name ->
            val subclass = PackageInstallerAdditionalReflection.requireClass("$BASE_PACKAGE.$name", loader)
            check(baseClass.isAssignableFrom(subclass)) {
                "unexpected AppInfoViewObject subclass: ${subclass.name}"
            }
            val candidates = subclass.declaredMethods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    !method.isBridge &&
                    !method.isSynthetic &&
                    method.returnType == Void.TYPE &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == holderClass
            }
            check(candidates.size == 1) {
                "unexpected bind methods in ${subclass.name}: ${candidates.map { it.name }}"
            }
            candidates.single().apply { isAccessible = true }
        }

        binds.forEach { bind ->
            HookHelper.hookAfter(bind) { param ->
                try {
                    if (param.args.size != 1) return@hookAfter
                    val holder = param.args[0] ?: return@hookAfter
                    val self = param.thisObject ?: return@hookAfter
                    val tv = tvAppVersion.invoke(holder) as? TextView ?: return@hookAfter
                    val apk = apkField.get(self) ?: return@hookAfter
                    val snapshot = readSnapshot(apk, getters)
                    val infoText = PackageInstallerAdditionalPolicy.formatMoreApkInfo(snapshot)
                    upsertInfoRow(tv, infoText)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: more apk info bind failed", t)
                }
            }
        }
    }

    private fun resolveApkField(baseClass: Class<*>, apkInfoClass: Class<*>): Field {
        val candidates = PackageInstallerAdditionalReflection.hierarchyFields(baseClass).filter { field ->
            !Modifier.isStatic(field.modifiers) && field.type == apkInfoClass
        }
        check(candidates.size == 1) {
            "unexpected ApkInfo fields: ${candidates.map { it.name }}"
        }
        return candidates.single().apply { isAccessible = true }
    }

    private fun resolveGetters(apkInfoClass: Class<*>): ApkGetters {
        val intType = Int::class.javaPrimitiveType!!
        val longType = Long::class.javaPrimitiveType!!
        val boolType = Boolean::class.javaPrimitiveType!!
        val stringType = String::class.java
        fun getter(name: String, returnType: Class<*>) = PackageInstallerAdditionalReflection.requireMethod(
            apkInfoClass,
            name,
            returnType,
            emptyList(),
            static = false,
        )
        return ApkGetters(
            packageName = getter("getPackageName", stringType),
            versionName = getter("getVersionName", stringType),
            versionCode = getter("getVersionCode", intType),
            installedVersionName = getter("getInstalledVersionName", stringType),
            installedVersionCode = getter("getInstalledVersionCode", intType),
            fileSize = getter("getFileSize", longType),
            fileSizeText = getter("getFileSizeString", stringType),
            targetSdk = getter("getTargetSdkVersion", intType),
            abi = getter("getApkAbi", stringType),
            signatureSha256 = getter("getApkSignatureSha256", stringType),
            splitCount = getter("getSplitCount", intType),
            is32Bit = getter("is32BitApp", boolType),
        )
    }

    private fun readSnapshot(apk: Any, getters: ApkGetters): InstallerApkInfoSnapshot =
        InstallerApkInfoSnapshot(
            packageName = getters.packageName.invoke(apk) as? String,
            versionName = getters.versionName.invoke(apk) as? String,
            versionCode = getters.versionCode.invoke(apk) as? Int,
            installedVersionName = getters.installedVersionName.invoke(apk) as? String,
            installedVersionCode = getters.installedVersionCode.invoke(apk) as? Int,
            fileSize = getters.fileSize.invoke(apk) as? Long,
            fileSizeText = getters.fileSizeText.invoke(apk) as? String,
            targetSdk = getters.targetSdk.invoke(apk) as? Int,
            abi = getters.abi.invoke(apk) as? String,
            signatureSha256 = getters.signatureSha256.invoke(apk) as? String,
            splitCount = getters.splitCount.invoke(apk) as? Int,
            is32Bit = getters.is32Bit.invoke(apk) as? Boolean,
        )

    private fun upsertInfoRow(anchor: TextView, infoText: String) {
        val parent = anchor.parent as? ViewGroup ?: return
        val existing = parent.findViewWithTag<TextView>(ROW_TAG)
        if (existing != null) {
            if (infoText.isBlank()) {
                existing.visibility = View.GONE
            } else {
                existing.text = infoText
                existing.visibility = View.VISIBLE
            }
            return
        }
        if (infoText.isBlank()) return
        val row = TextView(anchor.context)
        row.tag = ROW_TAG
        row.text = infoText
        if (anchor.textSize > 0f) {
            row.setTextSize(TypedValue.COMPLEX_UNIT_PX, anchor.textSize)
        }
        row.setTextColor(anchor.currentTextColor)
        anchor.typeface?.let { row.typeface = it }
        row.setLineSpacing(0f, 1.15f)
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        params.topMargin = (anchor.resources.displayMetrics.density * 4f).toInt()
        val anchorIndex = parent.indexOfChild(anchor)
        if (anchorIndex >= 0) {
            parent.addView(row, anchorIndex + 1, params)
        } else {
            parent.addView(row, params)
        }
    }

    private data class ApkGetters(
        val packageName: Method,
        val versionName: Method,
        val versionCode: Method,
        val installedVersionName: Method,
        val installedVersionCode: Method,
        val fileSize: Method,
        val fileSizeText: Method,
        val targetSdk: Method,
        val abi: Method,
        val signatureSha256: Method,
        val splitCount: Method,
        val is32Bit: Method,
    )

    private companion object {
        const val BASE_PACKAGE = "com.miui.packageInstaller.ui.listcomponets"
        const val BASE_CLASS = "$BASE_PACKAGE.AppInfoViewObject"
        const val HOLDER_CLASS = "$BASE_CLASS\$ViewHolder"
        const val APK_INFO_CLASS = "com.miui.packageInstaller.model.ApkInfo"
        const val SUBCLASS_ITEM = "i"
        const val SUBCLASS_VERIFIED = "z0"
        const val ROW_TAG = "hyperrefine_more_apk_info"
    }
}
