/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.security.cert.X509Certificate

/** 包管理服务纯判定逻辑（无 Android 运行时依赖，供 JVM 单元测试）。 */
internal object CorePatchPolicy {
    const val PACKAGE_PARSER_ERROR_NO_SIGNATURE_SCHEME: Int = -103
    const val CAPABILITY_PERMISSION: Int = 4
    const val CAPABILITY_AUTHORIZATION: Int = 16
    const val MIN_SCHEME_FORCED_V1: Int = 1
    const val MIN_SCHEME_ALLOW_V1_OR_LOWER: Int = 0

    fun shouldInstallMinSchemeOverride(masterEnabled: Boolean, disableIntegrityAtLoad: Boolean): Boolean =
        masterEnabled && disableIntegrityAtLoad

    /** 返回非空表示替换 getMinimumSignatureSchemeVersionForTargetSdk 返回值；null 表示保持原值。 */
    fun resolveFrameworkMinScheme(disableIntegrityForced: Boolean, authCreakNow: Boolean): Int? =
        when {
            authCreakNow -> MIN_SCHEME_ALLOW_V1_OR_LOWER
            disableIntegrityForced -> MIN_SCHEME_FORCED_V1
            else -> null
        }

    fun isUsePreSignatureEnabled(digestCreak: Boolean, usePreSignature: Boolean): Boolean =
        digestCreak && usePreSignature

    fun isSharedUserEnabled(digestCreak: Boolean, sharedUser: Boolean): Boolean =
        digestCreak && sharedUser

    fun shouldBypassCapability(digestCreakEnabled: Boolean, capability: Int?): Boolean =
        digestCreakEnabled && capability != null && capability != CAPABILITY_PERMISSION && capability != CAPABILITY_AUTHORIZATION

    fun shouldBypassHiddenApis(digestCreakEnabled: Boolean, flags: Int, flagSystem: Int, flagUpdatedSystemApp: Int): Boolean =
        digestCreakEnabled && ((flags and flagSystem) != 0 || (flags and flagUpdatedSystemApp) != 0)

    private val preparePackageFrames = setOf(
        "preparePackage",
        "reconcileInstallPackages",
        "preparePackageLI",
        "installPackageLI",
    )

    fun isPreparePackageFrame(methodName: String): Boolean = methodName in preparePackageFrames

    fun shouldBypassUpgradeKeySetCheck(digestCreakEnabled: Boolean, inPreparePackage: Boolean): Boolean =
        digestCreakEnabled && inPreparePackage

    fun shouldClampMinSdkVersion(minVers: Int, minCode: String?, platformSdkVersion: Int): Boolean =
        minCode == null && minVers > platformSdkVersion

    fun isVerifySignaturesFrame(methodName: String): Boolean = methodName == "verifySignatures"

    fun isNoSignatureSchemeError(errorCode: Int?): Boolean = errorCode == PACKAGE_PARSER_ERROR_NO_SIGNATURE_SCHEME

    fun shouldOverridePermissionSignatureMatch(
        usePreSignatureEnabled: Boolean,
        currentResult: Boolean,
        targetPackageName: String?,
        parsedPackageName: String?,
    ): Boolean = usePreSignatureEnabled && !currentResult && targetPackageName != null && targetPackageName == parsedPackageName

    fun shouldKeepFingerprint(sdkInt: Int, enabled: Boolean): Boolean = sdkInt >= 36 && enabled

    fun verificationClassName(sdkInt: Int): String = when {
        sdkInt >= 34 -> "com.android.server.pm.VerifyingSession"
        sdkInt == 33 -> "com.android.server.pm.VerificationParams"
        else -> "com.android.server.pm.PackageManagerService"
    }

    fun downgradeSignatureMatches(paramTypeNames: List<String>): Boolean {
        if (paramTypeNames.size != 2) return false
        if (paramTypeNames[1] != "android.content.pm.PackageInfoLite") return false
        return paramTypeNames[0] in setOf(
            "com.android.server.pm.PackageSetting",
            "com.android.server.pm.pkg.AndroidPackage",
            "com.android.server.pm.parsing.pkg.AndroidPackage",
        )
    }

    /** Hook 短路或替换返回值前校验类型兼容：void 忽略返回值；基本类型拒绝 null 且要求装箱类型一致；引用类型要求 isInstance。 */
    fun isResultValueCompatible(returnType: Class<*>, value: Any?): Boolean {
        if (returnType == Void.TYPE) return true
        if (value == null) return !returnType.isPrimitive
        if (!returnType.isPrimitive) return returnType.isInstance(value)
        val boxed = when (returnType) {
            java.lang.Boolean.TYPE -> Boolean::class.javaObjectType
            java.lang.Byte.TYPE -> Byte::class.javaObjectType
            java.lang.Character.TYPE -> Char::class.javaObjectType
            java.lang.Short.TYPE -> Short::class.javaObjectType
            java.lang.Integer.TYPE -> Int::class.javaObjectType
            java.lang.Long.TYPE -> Long::class.javaObjectType
            java.lang.Float.TYPE -> Float::class.javaObjectType
            java.lang.Double.TYPE -> Double::class.javaObjectType
            else -> return false
        }
        return boxed.isInstance(value)
    }
}

private object CorePatchReflect {
    const val GOOGLE_TEST_CERT_HEX: String =
        "308203c6308202aea003020102021426d148b7c65944abcf3a683b4c3dd3b139c4ec85300d06092a864886f70d01010b05003074310b3009060355040613025553311330110603550408130a43616c69666f726e6961311630140603550407130d4d6f756e7461696e205669657731143012060355040a130b476f6f676c6520496e632e3110300e060355040b1307416e64726f69643110300e06035504031307416e64726f6964301e170d3139303130323138353233385a170d3439303130323138353233385a3074310b3009060355040613025553311330110603550408130a43616c69666f726e6961311630140603550407130d4d6f756e7461696e205669657731143012060355040a130b476f6f676c6520496e632e3110300e060355040b1307416e64726f69643110300e06035504031307416e64726f696430820122300d06092a864886f70d01010105000382010f003082010a028201010087fcde48d9beaeba37b733a397ae586fb42b6c3f4ce758dc3ef1327754a049b58f738664ece587994f1c6362f98c9be5fe82c72177260c390781f74a10a8a6f05a6b5ca0c7c5826e15526d8d7f0e74f2170064896b0cf32634a388e1a975ed6bab10744d9b371cba85069834bf098f1de0205cdee8e715759d302a64d248067a15b9beea11b61305e367ac71b1a898bf2eec7342109c9c5813a579d8a1b3e6a3fe290ea82e27fdba748a663f73cca5807cff1e4ad6f3ccca7c02945926a47279d1159599d4ecf01c9d0b62e385c6320a7a1e4ddc9833f237e814b34024b9ad108a5b00786ea15593a50ca7987cbbdc203c096eed5ff4bf8a63d27d33ecc963990203010001a350304e300c0603551d13040530030101ff301d0603551d0e04160414a361efb002034d596c3a60ad7b0332012a16aee3301f0603551d23041830168014a361efb002034d596c3a60ad7b0332012a16aee3300d06092a864886f70d01010b0500038201010022ccb684a7a8706f3ee7c81d6750fd662bf39f84805862040b625ddf378eeefae5a4f1f283deea61a3c7f8e7963fd745415153a531912b82b596e7409287ba26fb80cedba18f22ae3d987466e1fdd88e440402b2ea2819db5392cadee501350e81b8791675ea1a2ed7ef7696dff273f13fb742bb9625fa12ce9c2cb0b7b3d94b21792f1252b1d9e4f7012cb341b62ff556e6864b40927e942065d8f0f51273fcda979b8832dd5562c79acf719de6be5aee2a85f89265b071bf38339e2d31041bc501d5e0c034ab1cd9c64353b10ee70b49274093d13f733eb9d3543140814c72f8e003f301c7a00b1872cc008ad55e26df2e8f07441002c4bcb7dc746745f0db"

    fun signingDetailsClass(loader: ClassLoader?): Class<*>? {
        return if (Build.VERSION.SDK_INT >= 33) {
            findClassOrNull("android.content.pm.SigningDetails", loader)
        } else {
            findClassOrNull("android.content.pm.PackageParser\$SigningDetails", loader)
        }
    }

    fun findFieldAny(clazz: Class<*>?, name: String): Field? {
        var current = clazz
        while (current != null) {
            val f = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (f != null) {
                try {
                    f.isAccessible = true
                } catch (_: Throwable) {
                }
                return f
            }
            current = current.superclass
        }
        return null
    }

    fun getField(instance: Any, name: String): Any? =
        findFieldAny(instance.javaClass, name)?.get(instance)
            ?: throw NoSuchFieldException("${instance.javaClass.name}#$name")

    fun setField(instance: Any, name: String, value: Any?) {
        val f = findFieldAny(instance.javaClass, name)
            ?: throw NoSuchFieldException("${instance.javaClass.name}#$name")
        f.set(instance, value)
    }

    fun signingDetailsOf(settingOrSharedUser: Any): Any {
        val signatures = getField(settingOrSharedUser, "signatures")
            ?: throw IllegalStateException("signatures is null")
        return getField(signatures, "mSigningDetails")
            ?: throw IllegalStateException("mSigningDetails is null")
    }

    fun setSigningDetailsOf(settingOrSharedUser: Any, signingDetails: Any) {
        val signatures = getField(settingOrSharedUser, "signatures")
            ?: throw IllegalStateException("signatures is null")
        setField(signatures, "mSigningDetails", signingDetails)
    }

    fun buildSigningDetails(loader: ClassLoader?, signatures: Array<Signature>): Any? {
        val clazz = signingDetailsClass(loader) ?: return null
        val exact = runCatching { clazz.getDeclaredConstructor(Array<Signature>::class.java, Int::class.javaPrimitiveType) }.getOrNull()
        if (exact != null) {
            exact.isAccessible = true
            return exact.newInstance(signatures, 1)
        }
        for (ctor in clazz.declaredConstructors) {
            val params = ctor.parameterTypes
            if (params.isNotEmpty() && params[0] == Array<Signature>::class.java) {
                ctor.isAccessible = true
                val args = arrayOfNulls<Any>(params.size)
                args[0] = signatures
                for (i in 1 until params.size) {
                    val t = params[i]
                    args[i] = when (t) {
                        Int::class.javaPrimitiveType, Int::class.javaObjectType -> if (i == 1) 1 else 0
                        Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> false
                        Long::class.javaPrimitiveType, Long::class.javaObjectType -> 0L
                        Byte::class.javaPrimitiveType, Byte::class.javaObjectType -> 0.toByte()
                        Short::class.javaPrimitiveType, Short::class.javaObjectType -> 0.toShort()
                        Float::class.javaPrimitiveType, Float::class.javaObjectType -> 0f
                        Double::class.javaPrimitiveType, Double::class.javaObjectType -> 0.0
                        Char::class.javaPrimitiveType, Char::class.javaObjectType -> ' '
                        else -> null
                    }
                }
                try {
                    return ctor.newInstance(*args)
                } catch (_: Throwable) {
                    // 尝试下一个候选构造器
                }
            }
        }
        return null
    }

    fun wrapSigningDetailsWithDigests(loader: ClassLoader?, signingDetails: Any?): Any? {
        if (signingDetails == null) return null
        val wrapperClass = findClassOrNull("android.util.apk.ApkSignatureVerifier\$SigningDetailsWithDigests", loader)
            ?: return signingDetails
        val ctor = runCatching {
            wrapperClass.getDeclaredConstructor(signingDetails.javaClass, Map::class.java)
        }.getOrNull() ?: runCatching {
            wrapperClass.declaredConstructors.firstOrNull { c ->
                c.parameterTypes.size == 2 && c.parameterTypes[1] == Map::class.java
            }
        }.getOrNull() ?: return signingDetails
        ctor.isAccessible = true
        return runCatching { ctor.newInstance(signingDetails, null) }.getOrDefault(signingDetails)
    }

    fun callBestMatch(obj: Any, name: String, vararg args: Any?): Any? =
        Reflect.callMethod(obj, name, *args)

    fun callStaticBestMatch(clazz: Class<*>, name: String, vararg args: Any?): Any? =
        Reflect.callStaticMethod(clazz, name, *args)

    fun findNoArgMethod(clazz: Class<*>, name: String): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val m = runCatching { current.getDeclaredMethod(name) }.getOrNull()
            if (m != null && !Modifier.isStatic(m.modifiers)) {
                try { m.isAccessible = true } catch (_: Throwable) {}
                return m
            }
            current = current.superclass
        }
        return null
    }

    fun findOneArgMethod(clazz: Class<*>, name: String, arg: Any): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val methods = runCatching { current.declaredMethods }.getOrNull().orEmpty()
            val m = methods.firstOrNull {
                it.name == name && !Modifier.isStatic(it.modifiers) &&
                    it.parameterTypes.size == 1 && it.parameterTypes[0].isInstance(arg)
            }
            if (m != null) {
                try { m.isAccessible = true } catch (_: Throwable) {}
                return m
            }
            current = current.superclass
        }
        return null
    }

    fun hexToByteArray(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(hex[i * 2], 16) shl 4) + Character.digit(hex[i * 2 + 1], 16)).toByte()
        }
        return out
    }

    private val fallbackCertBytes: ByteArray by lazy { hexToByteArray(GOOGLE_TEST_CERT_HEX) }

    fun fallbackSignature(): Signature = Signature(fallbackCertBytes)

    fun packageParserErrorCode(throwable: Throwable?, exceptionClass: Class<*>?, errorField: Field?): Int? {
        if (throwable == null || exceptionClass == null || errorField == null) return null
        fun read(t: Throwable?): Int? {
            if (t == null || !exceptionClass.isInstance(t)) return null
            return runCatching { errorField.getInt(t) }.getOrNull()
        }
        return read(throwable) ?: read(throwable.cause)
    }

    @Suppress("UNCHECKED_CAST")
    fun extractPkcs7CertChain(pkcs7Ctor: Constructor<*>, blockBytes: ByteArray): Array<X509Certificate>? {
        val block = pkcs7Ctor.newInstance(blockBytes) ?: return null
        val infosObj = callBestMatch(block, "getSignerInfos") ?: return null
        val firstInfo: Any? = when (infosObj) {
            is Array<*> -> infosObj.firstOrNull()
            is Collection<*> -> infosObj.firstOrNull()
            else -> null
        }
        if (firstInfo == null) return null
        val chainObj = callBestMatch(firstInfo, "getCertificateChain", block) as? List<*> ?: return null
        val result = ReflectArray.newInstance(X509Certificate::class.java, chainObj.size) as Array<X509Certificate>
        for (i in chainObj.indices) {
            result[i] = chainObj[i] as? X509Certificate ?: return null
        }
        return result
    }
}

private val corePatchHookWarned = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

private fun logCorePatchHookError(label: String, t: Throwable) {
    if (corePatchHookWarned.add(label)) {
        try { HookHelper.log("$label callback failed, keep original behavior", t) } catch (_: Throwable) {}
    }
}

private fun Executable.corePatchReturnType(): Class<*> = (this as? Method)?.returnType ?: Void.TYPE

/**
 * CorePatch 专用安全 before Hook：显式 PROTECTIVE，回调异常全部兜底；短路返回值须通过返回类型守卫，否则回退执行原方法。
 */
private fun safeCoreHookBefore(
    executable: Executable,
    label: String,
    deoptimize: Boolean = true,
    callback: (HookParam) -> Unit,
) {
    if (deoptimize) HookHelper.deoptimize(executable)
    HookHelper.intercept(executable, mode = ExceptionMode.PROTECTIVE) { chain ->
        val param = HookParam(executable, chain.thisObject, chain.args)
        runCatching { callback(param) }.onFailure { logCorePatchHookError(label, it) }
        when {
            param.hasResult && CorePatchPolicy.isResultValueCompatible(executable.corePatchReturnType(), param.result) -> param.result
            param.argsModified -> chain.proceed(param.args.toTypedArray())
            else -> chain.proceed()
        }
    }
}

/**
 * CorePatch 专用安全 after Hook：[captureThrowable] 为 false 时仅原方法正常返回后回调；
 * 为 true 时原方法返回或抛异常都会进入回调，由回调决定是否改写结果/异常。
 * 回调自身异常时恢复原结果与异常，改写后的结果仍经返回类型守卫。
 */
private fun safeCoreHookAfter(
    executable: Executable,
    label: String,
    deoptimize: Boolean = true,
    captureThrowable: Boolean = false,
    callback: (HookParam) -> Unit,
) {
    if (deoptimize) HookHelper.deoptimize(executable)
    if (!captureThrowable) {
        HookHelper.intercept(executable, mode = ExceptionMode.PROTECTIVE) { chain ->
            val origResult = chain.proceed()
            val param = HookParam(executable, chain.thisObject, chain.args)
            param.result = origResult
            param.hasResult = true
            runCatching { callback(param) }.onFailure { logCorePatchHookError(label, it) }
            if (CorePatchPolicy.isResultValueCompatible(executable.corePatchReturnType(), param.result)) param.result else origResult
        }
        return
    }
    HookHelper.intercept(executable, mode = ExceptionMode.PROTECTIVE) { chain ->
        var origResult: Any? = null
        var origThrowable: Throwable? = null
        try {
            origResult = chain.proceed()
        } catch (t: Throwable) {
            origThrowable = t
        }
        val param = HookParam(executable, chain.thisObject, chain.args)
        param.throwable = origThrowable
        param.result = origResult
        param.hasResult = true
        val beforeResult = param.result
        val beforeHasResult = param.hasResult
        val beforeThrowable = param.throwable
        runCatching { callback(param) }.onFailure {
            logCorePatchHookError(label, it)
            param.result = beforeResult
            param.hasResult = beforeHasResult
            param.throwable = beforeThrowable
        }
        val finalThrowable = param.throwable
        if (finalThrowable != null) throw finalThrowable
        val returnType = executable.corePatchReturnType()
        if (param.hasResult && CorePatchPolicy.isResultValueCompatible(returnType, param.result)) {
            return@intercept param.result
        }
        if (origThrowable != null) throw origThrowable
        origResult
    }
}

/**
 * 包管理服务总 Load：仅在总开关（core_patch_enable）开启时挂载核心 Patch 组，
 * 子开关在回调内实时读取实现「除总开关外即时生效」；
 * 低 API、持久性、隔离检查、允许安装系统应用沿用各自 Load 的启动时读取（重启生效）；
 * 指纹保护仅在 Android 16（SDK 36）及以上于启动时按开关挂载（重启生效）。
 */
class CorePatchLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        val masterEnabled = HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_ENABLE, false)
        if (masterEnabled) {
            val minSchemeForced = CorePatchPolicy.shouldInstallMinSchemeOverride(
                masterEnabled = true,
                disableIntegrityAtLoad = HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DISABLE_INTEGRITY, false),
            )
            initHook(CorePatchDowngradeHook(), true)
            initHook(CorePatchAuthCreakHook(minSchemeForced), true)
            initHook(CorePatchDigestCreakHook(), true)
            initHook(CorePatchExactSignCheckHook(), true)
            initHook(CorePatchSharedUserHook(), true)
            initHook(CorePatchVerificationAgentHook(), true)
        }
        if (CorePatchPolicy.shouldKeepFingerprint(
                Build.VERSION.SDK_INT,
                HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT, false),
            )
        ) {
            initHook(CorePatchFingerprintKeepHook(), true)
        }
    }
}

/** 允许降级安装应用：checkDowngrade 开启时跳过原检查。 */
class CorePatchDowngradeHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_DOWNGR

    override fun init() {
        val loader = target.classLoader
        val utilClass = findClassOrNull("com.android.server.pm.PackageManagerServiceUtils", loader)
            ?: throw HookSkippedException("PackageManagerServiceUtils not found")
        val methods = utilClass.methodsNamed("checkDowngrade") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Void.TYPE &&
                CorePatchPolicy.downgradeSignatureMatches(m.parameterTypes.map { it.name })
        }
        if (methods.isEmpty()) throw HookSkippedException("checkDowngrade matching overloads not found")
        for (m in methods) {
            safeCoreHookBefore(m, label = "${key}_checkDowngrade") { param ->
                if (HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DOWNGR, false)) {
                    param.setResultValue(null)
                }
            }
        }
    }
}

/** 禁用软件包管理器签名验证 / 禁用系统完整性校验 / 分包签名等协同逻辑。 */
class CorePatchAuthCreakHook(private val disableIntegrityForced: Boolean) : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        try {
            val scanUtils = findClassOrNull("com.android.server.pm.ScanPackageUtils", loader)
            val methods = scanUtils?.methodsNamed("assertMinSignatureSchemeIsValid") { m ->
                !Modifier.isAbstract(m.modifiers) && m.returnType == Void.TYPE
            }.orEmpty()
            for (m in methods) {
                safeCoreHookBefore(m, label = "${key}_assertMinSignatureSchemeIsValid") { param ->
                    if (isAuthCreakOn()) param.setResultValue(null)
                }
                mounted++
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: assertMinSignatureSchemeIsValid failed", t)
        }

        try {
            val strictJarVerifier = findClassOrNull("android.util.jar.StrictJarVerifier", loader)
            if (strictJarVerifier != null) {
                for (ctor in strictJarVerifier.declaredConstructors) {
                    safeCoreHookAfter(ctor, label = "${key}_strictJarCtor") { param ->
                        if (!isAuthCreakOn()) return@safeCoreHookAfter
                        param.thisObject?.let { obj ->
                            try { CorePatchReflect.setField(obj, "signatureSchemeRollbackProtectionsEnforced", false) } catch (_: Throwable) {}
                        }
                    }
                    mounted++
                }
                for (name in listOf("verifyMessageDigest", "verify")) {
                    val methods = strictJarVerifier.methodsNamed(name) { m ->
                        m.returnType == Boolean::class.javaPrimitiveType
                    }
                    for (m in methods) {
                        hookReturnTrueWhen(m) { isAuthCreakOn() }
                        mounted++
                    }
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: StrictJarVerifier hooks failed", t)
        }

        try {
            val digestClass = findClassOrNull("java.security.MessageDigest", loader)
            val methods = digestClass?.methodsNamed("isEqual") { m ->
                m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.size == 2
            }.orEmpty()
            for (m in methods) {
                safeCoreHookBefore(m, label = "${key}_MessageDigest_isEqual", deoptimize = false) { param ->
                    if (isAuthCreakOn()) param.setResultValue(true)
                }
                mounted++
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: MessageDigest.isEqual failed", t)
        }

        try {
            val amClass = findClassOrNull("android.content.res.AssetManager", loader)
            val methods = amClass?.methodsNamed("containsAllocatedTable") { m ->
                m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.isEmpty()
            }.orEmpty()
            for (m in methods) {
                safeCoreHookBefore(m, label = "${key}_containsAllocatedTable", deoptimize = false) { param ->
                    if (isAuthCreakOn()) param.setResultValue(false)
                }
                mounted++
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: containsAllocatedTable failed", t)
        }

        try {
            val utils = findClassOrNull("com.android.server.pm.PackageManagerServiceUtils", loader)
            utils?.methodsNamed("canJoinSharedUserId")?.forEach { HookHelper.deoptimize(it) }
        } catch (_: Throwable) {
        }

        try {
            val asbClass = findClassOrNull("android.util.apk.ApkSigningBlockUtils", loader)
            if (asbClass != null) {
                val parseVerityMethods = asbClass.methodsNamed("parseVerityDigestAndVerifySourceLength") { m ->
                    !Modifier.isAbstract(m.modifiers) && m.returnType == ByteArray::class.java
                }
                for (m in parseVerityMethods) {
                    safeCoreHookBefore(m, label = "${key}_parseVerityDigest") { param ->
                        if (isAuthCreakOn()) {
                            val bytes = param.args.getOrNull(0) as? ByteArray
                            if (bytes != null && bytes.size >= 32) {
                                param.setResultValue(bytes.copyOfRange(0, 32))
                            }
                        }
                    }
                    mounted++
                }
                val verifyVerityMethods = asbClass.methodsNamed("verifyIntegrityForVerityBasedAlgorithm") { m ->
                    !Modifier.isAbstract(m.modifiers)
                }
                for (m in verifyVerityMethods) {
                    safeCoreHookBefore(m, label = "${key}_verifyIntegrityVerity") { param ->
                        if (isAuthCreakOn()) param.setResultValue(null)
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: ApkSigningBlockUtils verity hooks failed", t)
        }

        try {
            val asvClass = findClassOrNull("android.util.apk.ApkSignatureVerifier", loader)
            val minSchemeMethods = asvClass?.methodsNamed("getMinimumSignatureSchemeVersionForTargetSdk") { m ->
                m.returnType == Int::class.javaPrimitiveType &&
                    m.parameterTypes.size == 1 && m.parameterTypes[0] == Int::class.javaPrimitiveType
            }.orEmpty()
            for (m in minSchemeMethods) {
                safeCoreHookBefore(m, label = "${key}_minSchemeAsv") { param ->
                    val scheme = CorePatchPolicy.resolveFrameworkMinScheme(disableIntegrityForced, isAuthCreakOn())
                    if (scheme != null) param.setResultValue(scheme)
                }
                mounted++
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: getMinimumSignatureSchemeVersionForTargetSdk failed", t)
        }

        try {
            if (installVerifyV1Hooks(loader)) mounted++
        } catch (t: Throwable) {
            HookHelper.log("$tag: verifyV1Signature failed", t)
        }

        if (mounted == 0) throw HookSkippedException("no AuthCreak hook points resolved")
    }

    private fun isAuthCreakOn(): Boolean = HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK, false)

    private fun isDigestCreakOn(): Boolean = HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK, false)

    private fun isUsePreviousSignaturesOn(): Boolean =
        HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE, false)

    private fun hookReturnTrueWhen(method: Method, condition: () -> Boolean) {
        safeCoreHookBefore(method, label = "${key}_${method.name}", deoptimize = false) { param ->
            if (condition()) param.setResultValue(true)
        }
    }

    /**
     * 原 verifyV1Signature 抛出 -103 异常或返回 -103 ParseResult 时替换为成功的签名详情：
     * 优先取已安装应用签名（独立于 digest 开关），其次从待安装 APK 提取证书，最后使用内置证书。
     * 回调内仅在目标异常/错误码匹配时改写，返回值仍经类型守卫。
     */
    private fun installVerifyV1Hooks(loader: ClassLoader?): Boolean {
        val sJarClass = findClassOrNull("android.util.jar.StrictJarFile", loader)
        val sJarCtor = sJarClass?.let {
            runCatching { it.getConstructor(String::class.java, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType) }.getOrNull()
        }?.apply {
            try { isAccessible = true } catch (_: Throwable) {}
        }
        val asvClass = findClassOrNull("android.util.apk.ApkSignatureVerifier", loader) ?: return false
        CorePatchReflect.signingDetailsClass(loader) ?: return false
        val parseResultClass = findClassOrNull("android.content.pm.parsing.result.ParseResult", loader)
        val packageParserExceptionClass = findClassOrNull("android.content.pm.PackageParser\$PackageParserException", loader)
        val errorField = packageParserExceptionClass?.let {
            runCatching { it.getDeclaredField("error").apply { isAccessible = true } }.getOrNull()
        }

        val methods = asvClass.methodsNamed("verifyV1Signature") { m ->
            !Modifier.isAbstract(m.modifiers)
        }
        if (methods.isEmpty()) return false
        for (m in methods) {
            val returnType = m.returnType
            val parseResultReturn = parseResultClass != null && returnType == parseResultClass
            val apkPathIndex = m.parameterTypes.indexOfFirst { it == String::class.java }
            safeCoreHookAfter(m, label = "${key}_verifyV1Signature", captureThrowable = true) { param ->
                if (!isAuthCreakOn()) return@safeCoreHookAfter
                val throwable = param.throwable
                var parseError: Int? = null
                if (parseResultReturn) {
                    val origResult = if (param.hasResult) param.result else null
                    if (origResult != null && parseResultClass.isInstance(origResult)) {
                        val isError = runCatching {
                            CorePatchReflect.findNoArgMethod(origResult.javaClass, "isError")?.invoke(origResult) as? Boolean
                        }.getOrNull() ?: false
                        if (isError) {
                            parseError = runCatching {
                                (CorePatchReflect.findNoArgMethod(origResult.javaClass, "getErrorCode")?.invoke(origResult) as? Number)?.toInt()
                            }.getOrNull()
                        }
                    }
                }
                val noSigThrowable = CorePatchReflect.packageParserErrorCode(
                    throwable,
                    packageParserExceptionClass,
                    errorField,
                ) == CorePatchPolicy.PACKAGE_PARSER_ERROR_NO_SIGNATURE_SCHEME
                val noSigParseError = CorePatchPolicy.isNoSignatureSchemeError(parseError)
                if (throwable != null && !noSigThrowable) return@safeCoreHookAfter
                if (throwable == null && parseError != null && !noSigParseError) return@safeCoreHookAfter
                if (throwable == null && parseError == null) return@safeCoreHookAfter

                val apkPath = if (apkPathIndex >= 0) param.args.getOrNull(apkPathIndex) as? String else null
                var lastSigs: Array<Signature>? = null
                if (isUsePreviousSignaturesOn()) {
                    lastSigs = runCatching { queryInstalledSignatures(loader, apkPath) }.getOrNull()
                }
                if (lastSigs.isNullOrEmpty() && isDigestCreakOn() && sJarCtor != null && apkPath != null) {
                    lastSigs = runCatching {
                        loadArchiveSignatures(asvClass, sJarCtor, apkPath, param.args, noSigParseError)
                    }.getOrNull()
                }
                val sigs = if (lastSigs.isNullOrEmpty()) arrayOf(CorePatchReflect.fallbackSignature()) else lastSigs
                val rawDetails = CorePatchReflect.buildSigningDetails(loader, sigs) ?: return@safeCoreHookAfter
                val newDetails = CorePatchReflect.wrapSigningDetailsWithDigests(loader, rawDetails) ?: return@safeCoreHookAfter

                if (throwable != null) {
                    if (noSigThrowable && CorePatchPolicy.isResultValueCompatible(returnType, newDetails)) {
                        param.result = newDetails
                        param.throwable = null
                    }
                } else if (noSigParseError) {
                    val input = findParseInput(param.args, newDetails) ?: return@safeCoreHookAfter
                    val resetMethod = CorePatchReflect.findNoArgMethod(input.javaClass, "reset")
                        ?: return@safeCoreHookAfter
                    val successMethod = CorePatchReflect.findOneArgMethod(input.javaClass, "success", newDetails)
                        ?: return@safeCoreHookAfter
                    if (!returnType.isAssignableFrom(successMethod.returnType)) return@safeCoreHookAfter
                    val inputIsErrorMethod = CorePatchReflect.findNoArgMethod(input.javaClass, "isError")
                    val replaced = runCatching {
                        resetMethod.invoke(input)
                        successMethod.invoke(input, newDetails)
                    }.getOrNull() ?: return@safeCoreHookAfter
                    val replacedOk = returnType.isInstance(replaced) &&
                        (inputIsErrorMethod == null ||
                            runCatching { inputIsErrorMethod.invoke(replaced) as? Boolean }.getOrNull() == false)
                    if (replacedOk) {
                        param.result = replaced
                    }
                }
            }
        }
        return true
    }

    private fun findParseInput(args: List<Any?>, newDetails: Any): Any? {
        return args.firstOrNull { arg ->
            arg != null &&
                CorePatchReflect.findNoArgMethod(arg.javaClass, "reset") != null &&
                CorePatchReflect.findOneArgMethod(arg.javaClass, "success", newDetails) != null
        }
    }

    @Suppress("DEPRECATION")
    private fun queryInstalledSignatures(loader: ClassLoader?, apkPath: String?): Array<Signature>? {
        if (apkPath == null) return null
        val atClass = findClassOrNull("android.app.ActivityThread", loader) ?: return null
        val currentAppMethod = runCatching {
            atClass.getDeclaredMethod("currentApplication").apply { isAccessible = true }
        }.getOrNull() ?: return null
        val app = currentAppMethod.invoke(null) as? Application ?: return null
        val pm: PackageManager = app.packageManager ?: return null
        val archiveInfo: PackageInfo = pm.getPackageArchiveInfo(apkPath, 0) ?: return null
        val installed: PackageInfo = pm.getPackageInfo(archiveInfo.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val history = installed.signingInfo?.signingCertificateHistory
        return if (!history.isNullOrEmpty()) history else installed.signatures
    }

    @Suppress("UNCHECKED_CAST")
    private fun loadArchiveSignatures(
        asvClass: Class<*>,
        sJarCtor: Constructor<*>,
        apkPath: String,
        args: List<Any?>,
        useParseInput: Boolean,
    ): Array<Signature>? {
        val origJar = sJarCtor.newInstance(apkPath, true, false) ?: return null
        try {
            val manifestEntry = CorePatchReflect.callBestMatch(origJar, "findEntry", "AndroidManifest.xml")
                ?: return null
            val certs: Any? = if (useParseInput) {
                val input = args.firstOrNull { arg ->
                    arg != null && CorePatchReflect.findNoArgMethod(arg.javaClass, "reset") != null
                } ?: return null
                val result = CorePatchReflect.callStaticBestMatch(asvClass, "loadCertificates", input, origJar, manifestEntry)
                    ?: return null
                CorePatchReflect.callBestMatch(result, "getResult")
            } else {
                CorePatchReflect.callStaticBestMatch(asvClass, "loadCertificates", origJar, manifestEntry)
            }
            if (certs == null) return null
            val sigs = CorePatchReflect.callStaticBestMatch(asvClass, "convertToSignatures", certs) as? Array<Signature>
            return if (!sigs.isNullOrEmpty()) sigs else null
        } finally {
            try { CorePatchReflect.callBestMatch(origJar, "close") } catch (_: Throwable) {}
        }
    }
}

/** 禁用 APK 签名验证 / 安装时始终使用已安装应用的签名。 */
class CorePatchDigestCreakHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        try {
            val helperClass = findClassOrNull("com.android.server.pm.InstallPackageHelper", loader)
            val methods = helperClass?.methodsNamed("doesSignatureMatchForPermissions") { m ->
                m.returnType == Boolean::class.javaPrimitiveType &&
                    m.parameterTypes.size == 3 &&
                    m.parameterTypes[0] == String::class.java &&
                    m.parameterTypes[2] == Int::class.javaPrimitiveType
            }.orEmpty()
            if (helperClass != null && methods.isNotEmpty()) {
                val installedLookup = createInstalledPackageLookup(helperClass)
                for (m in methods) {
                    val parsedPackageClass = m.parameterTypes[1]
                    val getPackageNameMethod = parsedPackageClass.methods.firstOrNull { method ->
                        method.name == "getPackageName" && method.parameterTypes.isEmpty()
                    }?.apply {
                        try { isAccessible = true } catch (_: Throwable) {}
                    }
                    safeCoreHookAfter(m, label = "${key}_doesSignatureMatchForPermissions") { param ->
                        if (param.throwable != null) return@safeCoreHookAfter
                        val usePreSig = isUsePreSigOn()
                        val current = param.result as? Boolean ?: return@safeCoreHookAfter
                        if (!usePreSig || current) return@safeCoreHookAfter
                        val sourcePkg = param.args.getOrNull(0) as? String ?: return@safeCoreHookAfter
                        val parsedPkg = param.args.getOrNull(1) ?: return@safeCoreHookAfter
                        val parsedName = runCatching { getPackageNameMethod?.invoke(parsedPkg) as? String }.getOrNull()
                            ?: return@safeCoreHookAfter
                        if (CorePatchPolicy.shouldOverridePermissionSignatureMatch(usePreSig, current, sourcePkg, parsedName)) {
                            param.result = true
                            return@safeCoreHookAfter
                        }
                        val helper = param.thisObject ?: return@safeCoreHookAfter
                        val oldPackage = installedLookup?.invoke(helper, parsedName) ?: return@safeCoreHookAfter
                        if (!parsedPackageClass.isInstance(oldPackage)) return@safeCoreHookAfter
                        val matches = runCatching {
                            HookHelper.invokeOrigin(
                                m,
                                helper,
                                sourcePkg,
                                oldPackage,
                                param.args.getOrNull(2),
                            ) as? Boolean == true
                        }.getOrElse { t ->
                            logCorePatchHookError("${key}_doesSignatureMatchForPermissions_lookup", t)
                            false
                        }
                        if (matches) param.result = true
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: doesSignatureMatchForPermissions failed", t)
        }

        try {
            val signingDetails = CorePatchReflect.signingDetailsClass(loader)
            for (name in listOf("checkCapability", "checkCapabilityRecover")) {
                val methods = signingDetails?.methodsNamed(name) { m ->
                    m.returnType == Boolean::class.javaPrimitiveType &&
                        m.parameterTypes.size >= 2 && m.parameterTypes[1] == Int::class.javaPrimitiveType
                }.orEmpty()
                for (m in methods) {
                    safeCoreHookBefore(m, label = "${key}_$name") { param ->
                        val cap = param.args.getOrNull(1) as? Int
                        if (CorePatchPolicy.shouldBypassCapability(isDigestCreakOn(), cap)) {
                            param.setResultValue(true)
                        }
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: checkCapability failed", t)
        }

        try {
            val pkcs7Class = findClassOrNull("sun.security.pkcs.PKCS7", loader)
            val pkcs7Ctor = pkcs7Class?.let {
                runCatching { it.getConstructor(ByteArray::class.java).apply { isAccessible = true } }.getOrNull()
            }
            val strictJarVerifier = findClassOrNull("android.util.jar.StrictJarVerifier", loader)
            val methods = strictJarVerifier?.methodsNamed("verifyBytes") { m ->
                java.lang.reflect.Array.newInstance(java.security.cert.Certificate::class.java, 0).javaClass.isAssignableFrom(m.returnType)
            }.orEmpty()
            if (pkcs7Ctor != null) {
                for (m in methods) {
                    safeCoreHookAfter(m, label = "${key}_verifyBytes", captureThrowable = true) { param ->
                        if (!isDigestCreakOn() || isUsePreSigOn()) return@safeCoreHookAfter
                        val blockBytes = param.args.getOrNull(0) as? ByteArray ?: return@safeCoreHookAfter
                        val certs = CorePatchReflect.extractPkcs7CertChain(pkcs7Ctor, blockBytes)
                        if (certs != null && certs.isNotEmpty() && CorePatchPolicy.isResultValueCompatible(m.returnType, certs)) {
                            param.result = certs
                            param.throwable = null
                        }
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: verifyBytes failed", t)
        }

        try {
            val m = ApplicationInfo::class.java.methodOrNull("isPackageWhitelistedForHiddenApis")
                ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            if (m != null) {
                safeCoreHookBefore(m, label = "${key}_isPackageWhitelistedForHiddenApis") { param ->
                    val info = param.thisObject as? ApplicationInfo
                    if (info != null && CorePatchPolicy.shouldBypassHiddenApis(
                            isDigestCreakOn(),
                            info.flags,
                            ApplicationInfo.FLAG_SYSTEM,
                            ApplicationInfo.FLAG_UPDATED_SYSTEM_APP,
                        )
                    ) {
                        param.setResultValue(true)
                    }
                }
                mounted++
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: isPackageWhitelistedForHiddenApis failed", t)
        }

        try {
            val ksClass = findClassOrNull("com.android.server.pm.KeySetManagerService", loader)
            if (ksClass != null) {
                val shouldBypass = ThreadLocal<Boolean>()
                for (m in ksClass.methodsNamed("shouldCheckUpgradeKeySetLocked") { it.returnType == Boolean::class.javaPrimitiveType }) {
                    safeCoreHookBefore(m, label = "${key}_shouldCheckUpgradeKeySet") { param ->
                        val inInstall = Thread.currentThread().stackTrace.take(100)
                            .any { CorePatchPolicy.isPreparePackageFrame(it.methodName) }
                        if (CorePatchPolicy.shouldBypassUpgradeKeySetCheck(isDigestCreakOn(), inInstall)) {
                            shouldBypass.set(true)
                            param.setResultValue(true)
                        } else {
                            shouldBypass.remove()
                        }
                    }
                    mounted++
                }
                for (m in ksClass.methodsNamed("checkUpgradeKeySetLocked") { it.returnType == Boolean::class.javaPrimitiveType }) {
                    safeCoreHookBefore(m, label = "${key}_checkUpgradeKeySet") { param ->
                        if (CorePatchPolicy.shouldBypassUpgradeKeySetCheck(isDigestCreakOn(), shouldBypass.get() == true)) {
                            param.setResultValue(true)
                        }
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: KeySetManagerService failed", t)
        }

        if (mounted == 0) throw HookSkippedException("no DigestCreak hook points resolved")
    }

    private fun createInstalledPackageLookup(helperClass: Class<*>): ((Any, String) -> Any?)? {
        return try {
            val packageManagerField = CorePatchReflect.findFieldAny(helperClass, "mPm") ?: return null
            val packageManagerClass = packageManagerField.type
            val snapshotComputerMethod = packageManagerClass.declaredMethods.firstOrNull { method ->
                method.name == "snapshotComputer" && method.parameterTypes.isEmpty()
            } ?: return null
            snapshotComputerMethod.isAccessible = true
            val getPackageStateMethod = snapshotComputerMethod.returnType.declaredMethods.firstOrNull { method ->
                method.name == "getPackageStateInternal" &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == String::class.java
            } ?: return null
            getPackageStateMethod.isAccessible = true
            val getAndroidPackageMethod = getPackageStateMethod.returnType.methods.firstOrNull { method ->
                method.name == "getAndroidPackage" && method.parameterTypes.isEmpty()
            } ?: return null
            getAndroidPackageMethod.isAccessible = true
            val lookup: (Any, String) -> Any? = { helper, packageName ->
                runCatching {
                    val packageManager = packageManagerField.get(helper)
                    val computer = snapshotComputerMethod.invoke(packageManager)
                    val packageState = getPackageStateMethod.invoke(computer, packageName)
                    packageState?.let { getAndroidPackageMethod.invoke(it) }
                }.getOrElse { t ->
                    logCorePatchHookError("${key}_installedPackageLookup", t)
                    null
                }
            }
            lookup
        } catch (t: Throwable) {
            logCorePatchHookError("${key}_installedPackageLookup_init", t)
            null
        }
    }

    private fun isDigestCreakOn(): Boolean = HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK, false)

    private fun isUsePreSigOn(): Boolean = CorePatchPolicy.isUsePreSignatureEnabled(
        isDigestCreakOn(),
        HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE, false),
    )
}

/** 禁用分包签名匹配。 */
class CorePatchExactSignCheckHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK

    override fun init() {
        val signingDetails = CorePatchReflect.signingDetailsClass(target.classLoader)
            ?: throw HookSkippedException("SigningDetails class not found")
        val methods = signingDetails.methodsNamed("signaturesMatchExactly") { m ->
            m.returnType == Boolean::class.javaPrimitiveType
        }
        if (methods.isEmpty()) throw HookSkippedException("signaturesMatchExactly not found")
        for (m in methods) {
            safeCoreHookBefore(m, label = "${key}_signaturesMatchExactly") { param ->
                if (HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK, false)) {
                    param.setResultValue(true)
                }
            }
        }
    }
}

/** 绕过共享用户签名验证（需「禁用 APK 签名验证」同步开启，UI 上依赖「禁用软件包管理器签名验证」）。 */
class CorePatchSharedUserHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_SHARED_USER

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        try {
            val reconcileClass = findClassOrNull("com.android.server.pm.ReconcilePackageUtils", loader)
            if (reconcileClass != null) {
                reconcileClass.methodsNamed("reconcilePackages").forEach { HookHelper.deoptimize(it) }
                if (isSharedUserEnabled()) {
                    writeSharedUidFlagField(reconcileClass)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: ReconcilePackageUtils init failed", t)
        }

        try {
            val signingDetails = CorePatchReflect.signingDetailsClass(loader)
            val methods = signingDetails?.methodsNamed("hasCommonAncestor") { m ->
                m.returnType == Boolean::class.javaPrimitiveType
            }.orEmpty()
            for (m in methods) {
                safeCoreHookBefore(m, label = "${key}_hasCommonAncestor") { param ->
                    if (isSharedUserEnabled()) {
                        val inVerify = Thread.currentThread().stackTrace.take(100).any {
                            CorePatchPolicy.isVerifySignaturesFrame(it.methodName)
                        }
                        if (inVerify) param.setResultValue(true)
                    }
                }
                mounted++
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hasCommonAncestor failed", t)
        }

        try {
            val utils = findClassOrNull("com.android.server.pm.PackageManagerServiceUtils", loader)
            if (utils != null) {
                val allVerify = utils.methodsNamed("verifySignatures")
                allVerify.forEach { HookHelper.deoptimize(it) }
                for (m in allVerify) {
                    if (m.returnType != Boolean::class.javaPrimitiveType) continue
                    safeCoreHookBefore(m, label = "${key}_verifySignatures", deoptimize = false) { param ->
                        if (HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK, false)) {
                            param.setResultValue(false)
                        }
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: verifySignatures failed", t)
        }

        try {
            val susClass = findClassOrNull("com.android.server.pm.SharedUserSetting", loader)
            if (susClass != null) {
                for (m in susClass.methodsNamed("removePackage")) {
                    safeCoreHookBefore(m, label = "${key}_removePackage") { param ->
                        handleRemovePackage(param.thisObject, param.args.getOrNull(0))
                    }
                    mounted++
                }
                for (m in susClass.methodsNamed("addPackage")) {
                    safeCoreHookAfter(m, label = "${key}_addPackage") { param ->
                        if (param.throwable == null) handleAddPackage(param.thisObject)
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: SharedUserSetting failed", t)
        }

        if (mounted == 0) throw HookSkippedException("no SharedUser hook points resolved")
    }

    private fun isSharedUserEnabled(): Boolean = CorePatchPolicy.isSharedUserEnabled(
        HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK, false),
        HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_SHARED_USER, false),
    )

    private fun writeSharedUidFlagField(reconcileClass: Class<*>) {
        try {
            val field = CorePatchReflect.findFieldAny(reconcileClass, "ALLOW_NON_PRELOADS_SYSTEM_SHAREDUIDS") ?: return
            val accessFlagsField = Field::class.java.getDeclaredField("accessFlags")
            accessFlagsField.isAccessible = true
            val flags = accessFlagsField.getInt(field)
            accessFlagsField.setInt(field, flags and Modifier.FINAL.inv())
            field.set(null, true)
        } catch (t: Throwable) {
            HookHelper.log("$tag: ALLOW_NON_PRELOADS_SYSTEM_SHAREDUIDS write failed", t)
        }
    }

    private fun isSystemSharedUser(sharedUser: Any): Boolean {
        val flags = CorePatchReflect.getField(sharedUser, "uidFlags") as? Int ?: 0
        return (flags and ApplicationInfo.FLAG_SYSTEM) != 0
    }

    private fun sharedUserPackages(sharedUser: Any): List<Any?> {
        val fieldName = if (Build.VERSION.SDK_INT >= 33) "mPackages" else "packages"
        val collection = CorePatchReflect.getField(sharedUser, fieldName) ?: return emptyList()
        return when (collection) {
            is List<*> -> collection
            is Set<*> -> collection.toList()
            is Collection<*> -> collection.toList()
            is Iterable<*> -> collection.toList()
            else -> {
                val size = (CorePatchReflect.callBestMatch(collection, "size") as? Number)?.toInt() ?: 0
                List(size) { i -> CorePatchReflect.callBestMatch(collection, "valueAt", i) }
            }
        }
    }

    private fun capabilityCompatible(a: Any, b: Any): Boolean {
        val method = a.javaClass.methodsNamed("checkCapability").firstOrNull { m ->
            m.parameterTypes.size >= 2 && m.parameterTypes[1] == Int::class.javaPrimitiveType
        } ?: return false
        val r1 = try {
            HookHelper.invokeOrigin(method, a, b, 0) as? Boolean
        } catch (_: Throwable) {
            false
        }
        if (r1 == true) return true
        val methodB = b.javaClass.methodsNamed("checkCapability").firstOrNull { m ->
            m.parameterTypes.size >= 2 && m.parameterTypes[1] == Int::class.javaPrimitiveType
        } ?: return false
        return try {
            HookHelper.invokeOrigin(methodB, b, a, 0) as? Boolean == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun mergeLineage(self: Any, other: Any): Any? {
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                CorePatchReflect.callBestMatch(self, "mergeLineageWith", other, 2)
            } else {
                CorePatchReflect.callBestMatch(self, "mergeLineageWith", other)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun handleRemovePackage(sharedUser: Any?, toRemove: Any?) {
        if (sharedUser == null || toRemove == null) return
        if (!isSharedUserEnabled()) return
        if (isSystemSharedUser(sharedUser)) return
        var removed = false
        val sharedUserSig = runCatching { CorePatchReflect.signingDetailsOf(sharedUser) }.getOrNull() ?: return
        var newSig: Any? = null
        for (p in sharedUserPackages(sharedUser)) {
            if (p == null) continue
            if (toRemove == p) {
                removed = true
                continue
            }
            val packageSig = runCatching { CorePatchReflect.signingDetailsOf(p) }.getOrNull() ?: continue
            if (capabilityCompatible(packageSig, sharedUserSig)) {
                return
            }
            newSig = if (newSig == null) packageSig else mergeLineage(newSig, packageSig)
        }
        if (removed && newSig != null) {
            CorePatchReflect.setSigningDetailsOf(sharedUser, newSig)
        }
    }

    private fun handleAddPackage(sharedUser: Any?) {
        if (sharedUser == null) return
        if (!isSharedUserEnabled()) return
        if (isSystemSharedUser(sharedUser)) return
        val sharedUserSig = runCatching { CorePatchReflect.signingDetailsOf(sharedUser) }.getOrNull() ?: return
        var newSig: Any? = null
        for (entry in sharedUserPackages(sharedUser)) {
            val p = entry ?: continue
            val packageSig = runCatching { CorePatchReflect.signingDetailsOf(p) }.getOrNull() ?: continue
            if (capabilityCompatible(packageSig, sharedUserSig)) {
                return
            }
            newSig = if (newSig == null) packageSig else mergeLineage(newSig, packageSig)
        }
        if (newSig != null) {
            CorePatchReflect.setSigningDetailsOf(sharedUser, newSig)
        }
    }
}

/** 禁用安装包验证代理：isVerificationEnabled / isAdbVerificationEnabled 返回 false，handleStartVerify 禁用校验位。 */
class CorePatchVerificationAgentHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_DISABLE_VERIFICATION_AGENT

    override fun init() {
        val loader = target.classLoader
        var mounted = 0
        val primary = CorePatchPolicy.verificationClassName(Build.VERSION.SDK_INT)
        val candidates = listOf(
            primary,
            "com.android.server.pm.VerifyingSession",
            "com.android.server.pm.VerificationParams",
            "com.android.server.pm.PackageManagerService",
        ).distinct()
        for (name in candidates) {
            val clazz = findClassOrNull(name, loader) ?: continue
            val methods = clazz.methodsNamed("isVerificationEnabled") { m ->
                m.returnType == Boolean::class.javaPrimitiveType
            }
            for (m in methods) {
                safeCoreHookBefore(m, label = "${key}_isVerificationEnabled") { param ->
                    if (isVerificationAgentDisabled()) param.setResultValue(false)
                }
                mounted++
            }
        }

        try {
            val verifyingSession = findClassOrNull("com.android.server.pm.VerifyingSession", loader)
            if (verifyingSession != null) {
                val installFlagsField = CorePatchReflect.findFieldAny(verifyingSession, "mInstallFlags")
                val startVerifyMethods = verifyingSession.methodsNamed("handleStartVerify") { m ->
                    !Modifier.isAbstract(m.modifiers)
                }
                for (m in startVerifyMethods) {
                    safeCoreHookBefore(m, label = "${key}_handleStartVerify") { param ->
                        if (!isVerificationAgentDisabled()) return@safeCoreHookBefore
                        val session = param.thisObject ?: return@safeCoreHookBefore
                        val field = installFlagsField ?: return@safeCoreHookBefore
                        runCatching {
                            field.setInt(session, field.getInt(session) or INSTALL_DISABLE_VERIFICATION)
                        }.onFailure { logCorePatchHookError("${key}_handleStartVerify_flags", it) }
                    }
                    mounted++
                }
                val adbVerifyMethods = verifyingSession.methodsNamed("isAdbVerificationEnabled") { m ->
                    m.returnType == Boolean::class.javaPrimitiveType
                }
                for (m in adbVerifyMethods) {
                    safeCoreHookBefore(m, label = "${key}_isAdbVerificationEnabled") { param ->
                        if (isVerificationAgentDisabled()) param.setResultValue(false)
                    }
                    mounted++
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: VerifyingSession hooks failed", t)
        }

        if (mounted == 0) throw HookSkippedException("isVerificationEnabled not found on known classes")
    }

    private fun isVerificationAgentDisabled(): Boolean =
        HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DISABLE_VERIFICATION_AGENT, false)

    private companion object {
        const val INSTALL_DISABLE_VERIFICATION: Int = 0x00080000
    }
}

/** 绕过最低 SDK 版本限制：将高于当前系统版本的 minSdkVersion 降到平台版本。 */
class CorePatchMinSdkHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_BYPASS_MIN_SDK

    override fun init() {
        val loader = target.classLoader
        var mounted = 0
        val classNames = listOf(
            "android.content.pm.PackageParser",
            "android.content.pm.parsing.ParsingPackageUtils",
            "android.content.pm.parsing.FrameworkParsingPackageUtils",
        )
        for (className in classNames) {
            val clazz = findClassOrNull(className, loader) ?: continue
            val methods = clazz.methodsNamed("computeMinSdkVersion", declaredOnly = true) { m ->
                !Modifier.isAbstract(m.modifiers) &&
                    m.parameterTypes.size >= 3 &&
                    m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    m.parameterTypes[1] == String::class.java &&
                    m.parameterTypes[2] == Int::class.javaPrimitiveType
            }
            for (m in methods) {
                safeCoreHookBefore(m, label = "${key}_computeMinSdkVersion") { param ->
                    val minVers = param.args.getOrNull(0) as? Int ?: return@safeCoreHookBefore
                    val minCode = param.args.getOrNull(1) as? String
                    val platformSdkVersion = param.args.getOrNull(2) as? Int ?: return@safeCoreHookBefore
                    if (CorePatchPolicy.shouldClampMinSdkVersion(minVers, minCode, platformSdkVersion)) {
                        param.setArg(0, platformSdkVersion)
                    }
                }
                mounted++
            }
        }
        if (mounted == 0) throw HookSkippedException("computeMinSdkVersion not found")
    }
}

/** 禁用 Android 开发者验证：跳过安装会话中的开发者验证服务。 */
class CorePatchDeveloperVerificationHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION

    override fun init() {
        val loader = target.classLoader
        val clazz = findClassOrNull("com.android.server.pm.PackageInstallerSession", loader)
            ?: throw HookSkippedException("PackageInstallerSession not found")
        val methods = clazz.methodsNamed("shouldUseVerificationService", declaredOnly = true) { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.isEmpty()
        }
        if (methods.isEmpty()) throw HookSkippedException("shouldUseVerificationService not found")
        for (m in clazz.methodsNamed("startDeveloperVerificationSession", declaredOnly = true)) {
            if (!HookHelper.deoptimize(m)) {
                HookHelper.log("$tag: deoptimize startDeveloperVerificationSession failed")
            }
        }
        for (m in methods) {
            safeCoreHookBefore(m, label = "${key}_shouldUseVerificationService") { param ->
                param.setResultValue(false)
            }
        }
    }
}

/** 禁用 HyperOS ADB 安装限制：跳过 PackageManagerServiceImpl 的 shell 安装检查。 */
class CorePatchHyperOsAdbInstallHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL

    override fun init() {
        val loader = target.classLoader
        val clazz = findClassOrNull("com.android.server.pm.PackageManagerServiceImpl", loader)
            ?: throw HookSkippedException("PackageManagerServiceImpl not found")
        val method = clazz.methodOrNull(
            "verifyInstallFromShell",
            Context::class.java,
            Int::class.javaPrimitiveType!!,
            String::class.java,
        ) ?: throw HookSkippedException("verifyInstallFromShell not found")
        if (method.returnType != Void.TYPE) {
            throw HookSkippedException("verifyInstallFromShell signature mismatch")
        }
        safeCoreHookBefore(method, label = "${key}_verifyInstallFromShell") { param ->
            param.setResultValue(null)
        }
    }
}

/** 禁用重置指纹：拦截 FingerprintProvider.copyFingerprintXml（仅 Android 16 / SDK 36 及以上挂载）。 */
class CorePatchFingerprintKeepHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT

    override fun init() {
        val clazz = findClassOrNull("com.android.server.biometrics.sensors.fingerprint.aidl.FingerprintProvider", target.classLoader)
            ?: throw HookSkippedException("FingerprintProvider not found")
        val methods = clazz.methodsNamed("copyFingerprintXml") { m ->
            m.returnType == Void.TYPE
        }
        if (methods.isEmpty()) throw HookSkippedException("copyFingerprintXml not found")
        for (m in methods) {
            safeCoreHookBefore(m, label = "${key}_copyFingerprintXml") { param ->
                if (HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT, false)) {
                    param.setResultValue(null)
                }
            }
        }
    }
}
