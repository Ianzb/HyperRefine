package cn.ianzb.hyperrefine.hook.passwords

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 同步动态令牌（TOTP）云同步桥。
 *
 * 密码记录上传 / 下载时宿主只处理 `password` 字段，TOTP 四列会被丢弃。
 * 本 hook 在现有 E2EE blob 的 JSON 中附带 `"t"` 键，值为一个独立信封：
 * 用宿主自身的本地加解密与信封封装逻辑处理 TOTP JSON，模块不接触密钥。
 *
 * 三个主 hook（DexKit 字符串锚点 + 方法形态校验）：
 * - 上传包装入口：`static boolean(record, Cursor)`，after 生成 `"t"` 信封写回记录 blob；
 * - 下载解包出口：`static boolean(record)`，before 打开 `"t"` 信封，after 写回 TOTP 四列；
 * - 落库出口：`static ContentValues(record)`，after 把记录中的 TOTP 四列带进落库值。
 *
 * 任意核心锚点、记录结构或信封工具缺失时安装失败（fail-closed）；回调实时读取开关。
 * 目标进程：`com.miui.passwords`。
 */
class PasswordsTotpSyncHook : BaseHook() {

    override val key: String = PasswordsKeys.TOTP_SYNC

    override fun useDexKit(): Boolean = true

    private var writeMethod: Method? = null
    private var wrapMethod: Method? = null
    private var unwrapMethod: Method? = null
    private var localEncMethod: Method? = null
    private var localDecMethod: Method? = null
    private var passwordSetter: Method? = null
    private var recordClass: Class<*>? = null
    private var recordConstructor: Constructor<*>? = null

    private val wrapPayload = ThreadLocal<String?>()
    private val unwrapPayload = ThreadLocal<String?>()
    private val syntheticEnvelopeCall = ThreadLocal<Boolean>()

    override fun initDexKit(): Boolean {
        val writeCandidates = requiredMemberList<Method>("record_write_methods") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString(PasswordsTotpPolicy.EXT_STR_NEEDLE, StringMatchType.Contains)
                    modifiers(Modifier.STATIC)
                    returnType(ContentValues::class.java)
                    paramCount(1)
                }
            }
        }
        val write = writeCandidates
            .filter { method ->
                isPlainMethod(method) &&
                    Modifier.isStatic(method.modifiers) &&
                    method.returnType == ContentValues::class.java &&
                    method.parameterCount == 1 &&
                    !method.parameterTypes[0].isPrimitive &&
                    hasContentValuesField(method.parameterTypes[0])
            }
            .distinctBy(::methodKey)
            .singleOrNull()
            ?: error("$tag: record write method not uniquely resolved")
        val record = write.parameterTypes[0]
        val ctor = runCatching {
            record.getDeclaredConstructor().apply { isAccessible = true }
        }.getOrNull() ?: error("$tag: record no-arg constructor not found")

        val wrapCandidates = requiredMemberList<Method>("record_wrap_methods") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString(
                        "decrypted password error by local key",
                        StringMatchType.Contains,
                    )
                    modifiers(Modifier.STATIC)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(2)
                }
            }
        }
        val wrap = wrapCandidates
            .filter { method ->
                isPlainMethod(method) &&
                    Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[0] == record &&
                    method.parameterTypes[1] == Cursor::class.java
            }
            .distinctBy(::methodKey)
            .singleOrNull()
            ?: error("$tag: upload wrap method not uniquely resolved")

        val unwrapCandidates = requiredMemberList<Method>("record_unwrap_methods") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString(
                        "decrypted password is null",
                        StringMatchType.Contains,
                    )
                    modifiers(Modifier.STATIC)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(1)
                }
            }
        }
        val unwrap = unwrapCandidates
            .filter { method ->
                isPlainMethod(method) &&
                    Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == record
            }
            .distinctBy(::methodKey)
            .singleOrNull()
            ?: error("$tag: download unwrap method not uniquely resolved")

        val cryptoClasses = requiredMemberList<Class<*>>("local_crypto_classes") { bridge ->
            bridge.findClass {
                matcher { usingStrings("base6AesDecode") }
            }
        }
        val cryptoPairs = cryptoClasses.mapNotNull { cls ->
            val methods = runCatching { cls.declaredMethods }.getOrNull() ?: return@mapNotNull null
            val enc = methods.firstOrNull { isLocalEncode(it) }
            val dec = methods.firstOrNull { isLocalDecode(it) }
            if (enc != null && dec != null) enc to dec else null
        }.distinctBy { (enc, dec) -> "${enc.declaringClass.name}#${enc.name}/${dec.name}" }
        val (enc, dec) = cryptoPairs.singleOrNull()
            ?: error("$tag: local crypto pair not uniquely resolved (${cryptoPairs.size})")

        val setter = locatePasswordSetter(record, ctor)

        enc.isAccessible = true
        dec.isAccessible = true
        setter.isAccessible = true
        writeMethod = write
        wrapMethod = wrap
        unwrapMethod = unwrap
        localEncMethod = enc
        localDecMethod = dec
        passwordSetter = setter
        recordClass = record
        recordConstructor = ctor
        HookHelper.log(
            "$tag: resolved write=${write.declaringClass.name}.${write.name} " +
                "wrap=${wrap.declaringClass.name}.${wrap.name} " +
                "unwrap=${unwrap.declaringClass.name}.${unwrap.name} " +
                "crypto=${enc.declaringClass.name}.${enc.name}/${dec.name}",
        )
        return true
    }

    override fun init() {
        val wrap = wrapMethod ?: error("$tag: wrap method unavailable")
        val unwrap = unwrapMethod ?: error("$tag: unwrap method unavailable")
        val write = writeMethod ?: error("$tag: write method unavailable")

        HookHelper.hookBefore(wrap) { param ->
            try {
                wrapPayload.remove()
                if (syntheticEnvelopeCall.get() == true) return@hookBefore
                if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                val cv = findContentValues(param.args.getOrNull(0)) ?: return@hookBefore
                val secret = cv.getAsString(PasswordsTotpPolicy.COL_SECRET)
                if (secret.isNullOrEmpty()) return@hookBefore
                val payload = PasswordsTotpPolicy.buildPayload(
                    secret = secret,
                    algorithm = cv.getAsString(PasswordsTotpPolicy.COL_ALGORITHM),
                    issuer = cv.getAsString(PasswordsTotpPolicy.COL_ISSUER),
                    digits = cv.getAsInteger(PasswordsTotpPolicy.COL_DIGITS),
                ) ?: return@hookBefore
                wrapPayload.set(payload)
            } catch (t: Throwable) {
                HookHelper.log("$tag: upload prepare failed", t)
            }
        }
        HookHelper.hookAfter(wrap) { param ->
            try {
                if (syntheticEnvelopeCall.get() == true) return@hookAfter
                val payload = wrapPayload.get()
                wrapPayload.remove()
                if (!HookPrefs.getBoolean(key, false) || payload == null) return@hookAfter
                val envelope = buildEnvelope(payload) ?: return@hookAfter
                val record = param.args.getOrNull(0)
                val blob = getRecordBlob(record)
                if (blob.isNullOrEmpty()) return@hookAfter
                val updated = PasswordsTotpPolicy.putEnvelope(blob, envelope) ?: return@hookAfter
                setRecordCipher(record, updated)
                HookHelper.log("$tag: upload injected totp envelope")
            } catch (t: Throwable) {
                wrapPayload.remove()
                HookHelper.log("$tag: upload inject failed", t)
            }
        }

        HookHelper.hookBefore(unwrap) { param ->
            try {
                unwrapPayload.remove()
                if (syntheticEnvelopeCall.get() == true) return@hookBefore
                if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                val blob = getRecordBlob(param.args.getOrNull(0))
                if (blob.isNullOrEmpty()) return@hookBefore
                if (!PasswordsTotpPolicy.hasTotpEnvelope(blob)) return@hookBefore
                val envelope = runCatching {
                    org.json.JSONObject(blob).optString(PasswordsTotpPolicy.BLOB_TOTP_KEY)
                }.getOrNull() ?: return@hookBefore
                if (envelope.isEmpty()) return@hookBefore
                val payload = openEnvelope(envelope) ?: return@hookBefore
                unwrapPayload.set(payload)
            } catch (t: Throwable) {
                HookHelper.log("$tag: download prepare failed", t)
            }
        }
        HookHelper.hookAfter(unwrap) { param ->
            try {
                if (syntheticEnvelopeCall.get() == true) return@hookAfter
                val payload = unwrapPayload.get()
                unwrapPayload.remove()
                if (!HookPrefs.getBoolean(key, false) || payload == null) return@hookAfter
                val cv = findContentValues(param.args.getOrNull(0)) ?: return@hookAfter
                val parsed = PasswordsTotpPolicy.extractPayload(payload) ?: return@hookAfter
                cv.put(PasswordsTotpPolicy.COL_SECRET, parsed.secret)
                parsed.algorithm?.let { cv.put(PasswordsTotpPolicy.COL_ALGORITHM, it) }
                parsed.issuer?.let { cv.put(PasswordsTotpPolicy.COL_ISSUER, it) }
                cv.put(PasswordsTotpPolicy.COL_DIGITS, parsed.digits)
                HookHelper.log("$tag: download restored totp columns")
            } catch (t: Throwable) {
                unwrapPayload.remove()
                HookHelper.log("$tag: download restore failed", t)
            }
        }

        HookHelper.hookAfter(write) { param ->
            try {
                if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                val result = param.result as? ContentValues ?: return@hookAfter
                val source = findContentValues(param.args.getOrNull(0)) ?: return@hookAfter
                if (!source.containsKey(PasswordsTotpPolicy.COL_SECRET)) return@hookAfter
                val secret = source.getAsString(PasswordsTotpPolicy.COL_SECRET)
                if (!secret.isNullOrEmpty()) {
                    result.put(PasswordsTotpPolicy.COL_SECRET, secret)
                    result.put(
                        PasswordsTotpPolicy.COL_ALGORITHM,
                        source.getAsString(PasswordsTotpPolicy.COL_ALGORITHM),
                    )
                    result.put(
                        PasswordsTotpPolicy.COL_ISSUER,
                        source.getAsString(PasswordsTotpPolicy.COL_ISSUER),
                    )
                    result.put(
                        PasswordsTotpPolicy.COL_DIGITS,
                        source.getAsInteger(PasswordsTotpPolicy.COL_DIGITS)
                            ?: PasswordsTotpPolicy.DEFAULT_DIGITS,
                    )
                } else {
                    result.putNull(PasswordsTotpPolicy.COL_SECRET)
                    result.putNull(PasswordsTotpPolicy.COL_ALGORITHM)
                    result.putNull(PasswordsTotpPolicy.COL_ISSUER)
                    result.put(PasswordsTotpPolicy.COL_DIGITS, PasswordsTotpPolicy.DEFAULT_DIGITS)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: database write hook failed", t)
            }
        }

        HookHelper.log("$tag: installed totp sync hooks")
        scheduleResyncOnce()
    }

    // ---------------- 信封工具 ----------------

    private fun buildEnvelope(totpJson: String): String? {
        val wrap = wrapMethod ?: return null
        val enc = localEncMethod ?: return null
        return try {
            val ivOut = arrayOfNulls<String>(1)
            val cipher = enc.invoke(null, totpJson, ivOut) as? String
            if (cipher == null || ivOut[0] == null) {
                HookHelper.log("$tag: local encrypt unavailable for totp envelope")
                return null
            }
            val fake = newRecord() ?: return null
            setRecordCipher(fake, cipher, strict = true)
            val cursor = MatrixCursor(arrayOf(COL_STRING_IV))
            cursor.addRow(arrayOf<Any?>(ivOut[0]))
            cursor.moveToFirst()
            val wrapped = invokeSynthetic(wrap, fake, cursor)
            if (wrapped != true) {
                HookHelper.log("$tag: envelope wrap returned $wrapped")
                return null
            }
            getRecordBlob(fake)?.takeIf { it.isNotEmpty() }
        } catch (t: Throwable) {
            HookHelper.log("$tag: build envelope failed", t)
            null
        }
    }

    private fun openEnvelope(envelope: String): String? {
        val unwrap = unwrapMethod ?: return null
        val dec = localDecMethod ?: return null
        return try {
            val fake = newRecord() ?: return null
            setRecordCipher(fake, envelope, strict = true)
            val unwrapped = invokeSynthetic(unwrap, fake)
            if (unwrapped != true) {
                HookHelper.log("$tag: envelope unwrap returned $unwrapped")
                return null
            }
            val cv = findContentValues(fake)
            val cipher = getRecordBlob(fake)
            val iv = cv?.getAsString(COL_STRING_IV)
            if (cipher.isNullOrEmpty() || iv.isNullOrEmpty()) {
                HookHelper.log("$tag: unwrap missing cipher or iv")
                return null
            }
            dec.invoke(null, cipher, iv) as? String
        } catch (t: Throwable) {
            HookHelper.log("$tag: open envelope failed", t)
            null
        }
    }

    private fun invokeSynthetic(method: Method, vararg args: Any?): Any? {
        syntheticEnvelopeCall.set(true)
        return try {
            method.invoke(null, *args)
        } finally {
            syntheticEnvelopeCall.remove()
        }
    }

    private fun newRecord(): Any? {
        val ctor = recordConstructor ?: return null
        return runCatching { ctor.newInstance() }
            .onFailure { HookHelper.log("$tag: create synthetic record failed", it) }
            .getOrNull()
    }

    private fun setRecordCipher(record: Any?, cipher: String, strict: Boolean = false) {
        val setter = passwordSetter ?: return
        if (record == null) return
        try {
            setter.invoke(record, cipher)
        } catch (t: Throwable) {
            if (strict) throw t
            HookHelper.log("$tag: update record cipher failed", t)
        }
    }

    private fun getRecordBlob(record: Any?): String? =
        findContentValues(record)?.getAsString(COL_PASSWORD)

    private fun findContentValues(record: Any?): ContentValues? {
        if (record == null) return null
        var current: Class<*>? = record.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (field.type != ContentValues::class.java) continue
                val value = runCatching {
                    if (!field.isAccessible) field.isAccessible = true
                    field.get(record)
                }.getOrNull()
                if (value is ContentValues) return value
            }
            current = current.superclass
        }
        return null
    }

    private fun hasContentValuesField(clazz: Class<*>): Boolean {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            if (current.declaredFields.any { it.type == ContentValues::class.java }) return true
            current = current.superclass
        }
        return false
    }

    private fun locatePasswordSetter(record: Class<*>, ctor: Constructor<*>): Method {
        val candidates = record.declaredMethods.filter { method ->
            isPlainMethod(method) &&
                !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterCount == 1 &&
                method.parameterTypes[0] == String::class.java
        }
        for (method in candidates) {
            val matched = runCatching {
                val probe = ctor.newInstance()
                method.isAccessible = true
                method.invoke(probe, SETTER_SENTINEL)
                findContentValues(probe)?.getAsString(COL_PASSWORD) == SETTER_SENTINEL
            }.getOrDefault(false)
            if (matched) return method
        }
        return candidates.firstOrNull { it.name == "s" }
            ?: error("$tag: password setter not found")
    }

    // ---------------- 一次性回灌 ----------------

    private fun scheduleResyncOnce() {
        Thread(Runnable { resyncOnce() }, "hyperrefine-totp-resync").apply {
            isDaemon = true
            start()
        }
    }

    private fun resyncOnce() {
        try {
            if (!HookPrefs.getBoolean(key, false)) return
            val context = awaitContext() ?: return
            if (!HookPrefs.getBoolean(key, false)) return
            val prefs = context.getSharedPreferences(
                PasswordsTotpPolicy.RESYNC_PREFS,
                Context.MODE_PRIVATE,
            )
            if (prefs.getBoolean(PasswordsTotpPolicy.RESYNC_KEY, false)) return
            val values = ContentValues().apply { put("localStatus", 1) }
            val rows = context.contentResolver.update(
                Uri.parse(PasswordsTotpPolicy.PASSWORD_RECORD_URI),
                values,
                "totpSecret IS NOT NULL AND localStatus = ?",
                arrayOf("-1"),
            )
            prefs.edit().putBoolean(PasswordsTotpPolicy.RESYNC_KEY, true).apply()
            HookHelper.log("$tag: resync marked rows=$rows")
        } catch (t: Throwable) {
            HookHelper.log("$tag: resync failed", t)
        }
    }

    private fun awaitContext(): Context? {
        repeat(CONTEXT_WAIT_ATTEMPTS) {
            if (!HookPrefs.getBoolean(key, false)) return null
            val app = runCatching {
                Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null)
            }.getOrNull()
            if (app is Context) return app
            try {
                Thread.sleep(CONTEXT_WAIT_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
        HookHelper.log("$tag: resync skipped, application context unavailable")
        return null
    }

    // ---------------- 结构校验 ----------------

    private fun isPlainMethod(method: Method): Boolean =
        !method.isSynthetic &&
            !method.isBridge &&
            !Modifier.isAbstract(method.modifiers) &&
            !Modifier.isNative(method.modifiers)

    private fun isLocalEncode(method: Method): Boolean {
        if (!isPlainMethod(method) || !Modifier.isStatic(method.modifiers)) return false
        val params = method.parameterTypes
        return method.returnType == String::class.java &&
            params.size == 2 &&
            params[0] == String::class.java &&
            params[1] == Array<String>::class.java
    }

    private fun isLocalDecode(method: Method): Boolean {
        if (!isPlainMethod(method) || !Modifier.isStatic(method.modifiers)) return false
        val params = method.parameterTypes
        return method.returnType == String::class.java &&
            params.size == 2 &&
            params[0] == String::class.java &&
            params[1] == String::class.java
    }

    private fun methodKey(method: Method): String =
        "${method.declaringClass.name}#${method.name}(${method.parameterTypes.joinToString { it.name }})"

    companion object {
        private const val COL_PASSWORD = "password"
        private const val COL_STRING_IV = "stringIv"
        private const val SETTER_SENTINEL = "__hyperrefine_setter_probe__"
        private const val CONTEXT_WAIT_ATTEMPTS = 20
        private const val CONTEXT_WAIT_MS = 500L
    }
}
