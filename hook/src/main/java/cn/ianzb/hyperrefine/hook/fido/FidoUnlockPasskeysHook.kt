package cn.ianzb.hyperrefine.hook.fido

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.passkey.UnsafeField
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.security.MessageDigest
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 解锁通行密钥（MiFido 220260918 适配）。
 *
 * 由四部分协同完成：
 * 1. 放行宿主供应商校验：按 DAL 语义核验 (rp, 包名, 签名指纹) 后短路校验调用；
 * 2. 伪造 assetlink 校验响应：拦截 URLConnection 的 `/pass/verify/assetlink` POST，
 *    通过时返回成功体，未通过时返回与真机一致的失败体；
 * 3. 规范化 clientDataJSON 来源：把 `android:apk-key-hash:` 编码归一为无 padding
 *    base64url，并同步更新载体中的 SHA-256；
 * 4. 保留登录断言的 userHandle：让 `isDiscoverCredential` 保持 true。
 *
 * 全部锚点与结构在安装前校验，缺失或字段不符时安装失败（fail-closed）；
 * 每个回调实时读取开关。
 */
class FidoUnlockPasskeysHook : BaseHook() {

    override val key: String = FidoKeys.UNLOCK_PASSKEYS

    override fun useDexKit(): Boolean = true

    private var validatorMethods: List<Method> = emptyList()
    private var userSelectedMethods: List<Method> = emptyList()
    private var clientDataCarrierMethods: List<Method> = emptyList()
    private var clientDataHashInputMethods: List<Method> = emptyList()

    private val gate = FidoAssetlinkGate()
    private val rpContext = ThreadLocal<String?>()
    private val prefetchExecutor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(4),
        { task -> Thread(task, "HyperRefine-FidoPrefetch").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    )
    private val hookedConnectionClasses: MutableSet<Class<*>> =
        Collections.synchronizedSet(HashSet())
    private val hookedConnectionMethods: MutableSet<Method> =
        Collections.synchronizedSet(HashSet())
    private val requestBodies: MutableMap<Any, ByteArrayOutputStream> =
        Collections.synchronizedMap(WeakHashMap())

    override fun initDexKit(): Boolean {
        val validatorClasses = requiredMemberList<Class<*>>("vendor_validator_classes") { bridge ->
            bridge.findClass {
                matcher { usingStrings(FidoPolicy.VALIDATOR_NEEDLE) }
            }
        }
        validatorMethods = validatorClasses
            .flatMap { declaredMethods(it).asIterable() }
            .filter { isValidatorMethod(it) }
            .distinctBy { methodKey(it) }
        check(validatorMethods.isNotEmpty()) { "$tag: vendor validator method not found" }

        val userCandidates = requiredMemberList<Method>("user_selected_methods") { bridge ->
            bridge.findMethod {
                matcher { usingStrings(FidoPolicy.USER_SELECTED_NEEDLE) }
            }
        }
        userSelectedMethods = userCandidates
            .filter { isUserSelectedMethod(it) }
            .distinctBy { methodKey(it) }
        check(userSelectedMethods.isNotEmpty()) { "$tag: userSelected method not found" }

        val clientDataClasses = requiredMemberList<Class<*>>("client_data_classes") { bridge ->
            bridge.findClass {
                matcher { usingStrings(FidoPolicy.CLIENT_DATA_NEEDLE) }
            }
        }
        val carriers = mutableListOf<Method>()
        val hashInputs = mutableListOf<Method>()
        for (cls in clientDataClasses) {
            for (method in declaredMethods(cls)) {
                when {
                    isCarrierMethod(method) -> carriers.add(method)
                    isHashInputMethod(method) -> hashInputs.add(method)
                }
            }
        }
        clientDataCarrierMethods = carriers.distinctBy { methodKey(it) }
        clientDataHashInputMethods = hashInputs.distinctBy { methodKey(it) }
        check(clientDataCarrierMethods.isNotEmpty() || clientDataHashInputMethods.isNotEmpty()) {
            "$tag: clientData methods not found"
        }

        check(URL::class.java.declaredMethods.any { it.name == "openConnection" }) {
            "$tag: URL.openConnection not found"
        }
        HookHelper.log(
            "$tag: resolved validators=${validatorMethods.size} " +
                "userSelected=${userSelectedMethods.size} " +
                "carriers=${clientDataCarrierMethods.size} hashInputs=${clientDataHashInputMethods.size}"
        )
        return true
    }

    override fun init() {
        installVendorValidatorBypass()
        installAssetlinkForge()
        installClientDataOriginFix()
        installUserHandleFix()
    }

    // ---------------- 供应商校验旁路 ----------------

    private fun installVendorValidatorBypass() {
        for (method in validatorMethods) {
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    val rp = param.args.getOrNull(0) as? String ?: return@hookBefore
                    val pkg = param.args.getOrNull(1) as? String ?: return@hookBefore
                    val fingerprint = param.args.getOrNull(2) as? String
                    val isBrowser = param.args.getOrNull(3) == true
                    val verdict = if (isMainThread()) {
                        prefetchCheck(rp, pkg, fingerprint, isBrowser)
                        gate.check(rp, pkg, fingerprint, null, isBrowser, allowNetwork = false)
                    } else {
                        gate.check(rp, pkg, fingerprint, null, isBrowser)
                    }
                    if (verdict == FidoAssetlinkGate.PASS) {
                        param.setResultValue(null)
                        HookHelper.log("$tag: vendor validation bypassed rp=$rp pkg=$pkg")
                    }
                } catch (t: Throwable) {
                    HookHelper.log("$tag: vendor validation hook failed", t)
                }
            }
        }
    }

    // ---------------- assetlink 响应伪造 ----------------

    private fun installAssetlinkForge() {
        val openConnectionMethods = URL::class.java.declaredMethods
            .filter { it.name == "openConnection" && !Modifier.isStatic(it.modifiers) }
        check(openConnectionMethods.isNotEmpty()) { "$tag: URL.openConnection not found" }
        for (method in openConnectionMethods) {
            HookHelper.hookAfter(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                    val connection = param.result
                    if (connection is URLConnection) hookConnectionClass(connection.javaClass)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: openConnection hook failed", t)
                }
            }
        }
    }

    private fun hookConnectionClass(clazz: Class<*>) {
        if (!hookedConnectionClasses.add(clazz)) return
        val isHttp = HttpURLConnection::class.java.isAssignableFrom(clazz)
        hookConnectionMethod(clazz, "connect", Void.TYPE) { method ->
            HookHelper.hookBefore(method) { param ->
                if (isForgedConnection(param.thisObject)) param.setResultValue(null)
            }
        }
        if (isHttp) {
            hookConnectionMethod(clazz, "getResponseCode", Int::class.javaPrimitiveType!!) { method ->
                HookHelper.hookBefore(method) { param ->
                    if (isForgedConnection(param.thisObject)) param.setResultValue(200)
                }
            }
        }
        hookConnectionMethod(clazz, "getOutputStream", OutputStream::class.java) { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    val connection = param.thisObject
                    if (!isForgedConnection(connection)) return@hookBefore
                    val output = ByteArrayOutputStream()
                    requestBodies[connection!!] = output
                    param.setResultValue(output)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: getOutputStream hook failed", t)
                }
            }
        }
        hookConnectionMethod(clazz, "getHeaderFields", Map::class.java) { method ->
            HookHelper.hookBefore(method) { param ->
                if (isForgedConnection(param.thisObject)) {
                    param.setResultValue(HashMap<String, List<String>>())
                }
            }
        }
        hookConnectionMethod(clazz, "getInputStream", InputStream::class.java) { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    val connection = param.thisObject
                    if (!isForgedConnection(connection)) return@hookBefore
                    val requestBody = takeRequestBody(connection!!)
                    val mainThread = isMainThread()
                    if (mainThread) prefetchForm(requestBody)
                    val response = runCatching {
                        gate.forgeResponse(requestBody, allowNetwork = !mainThread)
                    }.getOrElse { FidoAssetlinkGate.denyBody(FidoAssetlinkGate.DENY_UNLISTED, null) }
                    param.setResultValue(ByteArrayInputStream(response.toByteArray(Charsets.UTF_8)))
                    HookHelper.log(
                        "$tag: forged assetlink response for ${safeUrl(connection)}" +
                            if (mainThread) " (cache-only on main thread)" else ""
                    )
                } catch (t: Throwable) {
                    HookHelper.log("$tag: getInputStream hook failed", t)
                }
            }
        }
        HookHelper.log("$tag: hooked URLConnection ${clazz.name}")
    }

    private fun hookConnectionMethod(
        clazz: Class<*>,
        name: String,
        expectedReturn: Class<*>,
        install: (Method) -> Unit,
    ) {
        val method = findHookableNoArg(clazz, name) ?: return
        if (method.returnType != expectedReturn) return
        if (!hookedConnectionMethods.add(method)) return
        runCatching { install(method) }
            .onFailure { HookHelper.log("$tag: hook $name on ${clazz.name} failed", it) }
    }

    private fun findHookableNoArg(clazz: Class<*>, name: String): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val methods = runCatching { current.declaredMethods }.getOrDefault(emptyArray())
            for (method in methods) {
                if (method.name == name &&
                    method.parameterCount == 0 &&
                    !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    !Modifier.isNative(method.modifiers)
                ) {
                    return method
                }
            }
            current = current.superclass
        }
        return null
    }

    private fun isForgedConnection(connection: Any?): Boolean {
        if (!HookPrefs.getBoolean(key, false)) return false
        return FidoPolicy.isAssetlinkVerifyUrl(safeUrl(connection))
    }

    private fun isMainThread(): Boolean = runCatching {
        android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
    }.getOrDefault(true)

    private fun prefetchCheck(rp: String, pkg: String, fingerprint: String?, isBrowser: Boolean) {
        runCatching {
            prefetchExecutor.execute {
                runCatching { gate.check(rp, pkg, fingerprint, null, isBrowser, allowNetwork = true) }
                    .onFailure { HookHelper.log("$tag: assetlink prefetch failed", it) }
            }
        }.onFailure { HookHelper.log("$tag: assetlink prefetch rejected", it) }
    }

    private fun prefetchForm(formBody: String?) {
        if (formBody == null) return
        runCatching {
            prefetchExecutor.execute {
                runCatching { gate.warmFromForm(formBody) }
                    .onFailure { HookHelper.log("$tag: assetlink prefetch failed", it) }
            }
        }.onFailure { HookHelper.log("$tag: assetlink prefetch rejected", it) }
    }

    private fun safeUrl(connection: Any?): String? = runCatching {
        (connection as? URLConnection)?.url?.toString()
    }.getOrNull()

    private fun takeRequestBody(connection: Any): String? {
        val output = synchronized(requestBodies) { requestBodies.remove(connection) } ?: return null
        return String(output.toByteArray(), Charsets.UTF_8)
    }

    // ---------------- clientDataJSON 来源修正 ----------------

    private fun installClientDataOriginFix() {
        for (method in clientDataCarrierMethods) {
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    rpContext.set(FidoPolicy.findWebRpInObject(param.args.getOrNull(0), 3))
                } catch (t: Throwable) {
                    HookHelper.log("$tag: clientData carrier before hook failed", t)
                }
            }
            HookHelper.hookAfter(method) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) fixCarrier(param.result)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: clientData carrier fix failed", t)
                } finally {
                    rpContext.remove()
                }
            }
        }
        for (method in clientDataHashInputMethods) {
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    val bytes = param.args.getOrNull(0) as? ByteArray ?: return@hookBefore
                    val fixed = FidoPolicy.fixClientData(String(bytes, Charsets.UTF_8), rpContext.get())
                        ?: return@hookBefore
                    param.setArg(0, fixed.toByteArray(Charsets.UTF_8))
                } catch (t: Throwable) {
                    HookHelper.log("$tag: clientData hash-input hook failed", t)
                }
            }
        }
    }

    private fun fixCarrier(carrier: Any?) {
        if (carrier == null) return
        var jsonField: java.lang.reflect.Field? = null
        var hashField: java.lang.reflect.Field? = null
        var jsonBytes: ByteArray? = null
        for (field in carrier.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val value = runCatching { field.get(carrier) as? ByteArray }.getOrNull() ?: continue
            val text = String(value, Charsets.UTF_8)
            if (text.contains("\"origin\"")) {
                jsonBytes = value
                jsonField = field
            } else if (value.size == 32) {
                hashField = field
            }
        }
        val current = jsonBytes ?: return
        val fixed = FidoPolicy.fixClientData(String(current, Charsets.UTF_8), rpContext.get()) ?: return
        val fixedBytes = fixed.toByteArray(Charsets.UTF_8)
        jsonField?.let { field ->
            if (!UnsafeField.setObject(field, carrier, fixedBytes)) {
                HookHelper.log("$tag: failed to update clientData field ${field.name}")
                return
            }
        }
        hashField?.let { field ->
            val digest = MessageDigest.getInstance("SHA-256").digest(fixedBytes)
            if (!UnsafeField.setObject(field, carrier, digest)) {
                HookHelper.log("$tag: failed to update clientData hash field ${field.name}")
            }
        }
    }

    private fun isCarrierMethod(method: Method): Boolean {
        if (method.isSynthetic || method.isBridge) return false
        val returnType = method.returnType
        if (method.parameterCount > 1 || returnType == Void.TYPE || returnType.isPrimitive || returnType.isArray) {
            return false
        }
        return hasOnlyByteArrayFields(returnType)
    }

    private fun isHashInputMethod(method: Method): Boolean {
        if (method.isSynthetic || method.isBridge) return false
        val parameters = method.parameterTypes
        return method.returnType == ByteArray::class.java &&
            parameters.size == 1 &&
            parameters[0] == ByteArray::class.java
    }

    private fun hasOnlyByteArrayFields(clazz: Class<*>): Boolean {
        val fields = clazz.declaredFields
        if (fields.isEmpty()) return false
        return fields.all { it.type == ByteArray::class.java }
    }

    // ---------------- userHandle 保留 ----------------

    private fun installUserHandleFix() {
        for (method in userSelectedMethods) {
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    if (param.args.getOrNull(1) == false) param.setArg(1, true)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: userHandle hook failed", t)
                }
            }
        }
    }

    // ---------------- 结构校验 ----------------

    private fun isValidatorMethod(method: Method): Boolean {
        if (method.isSynthetic || method.isBridge) return false
        val parameters = method.parameterTypes
        return method.returnType == Void.TYPE &&
            parameters.size == 5 &&
            parameters[0] == String::class.java &&
            parameters[1] == String::class.java &&
            parameters[2] == String::class.java &&
            parameters[3] == Boolean::class.javaPrimitiveType
    }

    private fun isUserSelectedMethod(method: Method): Boolean {
        if (method.isSynthetic || method.isBridge) return false
        val parameters = method.parameterTypes
        return method.returnType == ByteArray::class.java &&
            parameters.size == 2 &&
            parameters[0] == ByteArray::class.java &&
            parameters[1] == Boolean::class.javaPrimitiveType
    }

    private fun declaredMethods(clazz: Class<*>): Array<Method> =
        runCatching { clazz.declaredMethods }
            .onFailure { HookHelper.log("$tag: read ${clazz.name} methods failed", it) }
            .getOrDefault(emptyArray())

    private fun methodKey(method: Method): String =
        "${method.declaringClass.name}#${method.name}(${method.parameterTypes.joinToString { it.name }})"
}
