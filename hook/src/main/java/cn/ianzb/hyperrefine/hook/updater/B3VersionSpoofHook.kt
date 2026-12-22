package cn.ianzb.hyperrefine.hook.updater

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.passkey.UnsafeField
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class B3VersionSpoofHook(private val activeKeys: List<String>) : BaseHook() {
    override val key: String = activeKeys.firstOrNull() ?: UpdaterKeys.BIG_VERSION
    override val keys: List<String> = activeKeys.ifEmpty { listOf(key) }

    override fun init() {
        val loader = target.classLoader

        val buildVersion = B3UpdaterReflection.requireClass("android.os.Build\$VERSION", loader)
        val incrementalField = B3UpdaterReflection.requireStaticStringField(buildVersion, "INCREMENTAL")
        val releaseField = B3UpdaterReflection.requireStaticStringField(buildVersion, "RELEASE")

        val androidProperties = B3UpdaterReflection.requireClass("android.os.SystemProperties", loader)
        val androidGet = B3UpdaterReflection.requireMethod(
            androidProperties,
            "get",
            String::class.java,
            listOf(String::class.java),
            static = true,
        )
        val androidGetDefault = B3UpdaterReflection.requireMethod(
            androidProperties,
            "get",
            String::class.java,
            listOf(String::class.java, String::class.java),
            static = true,
        )

        val miuixProperties = B3UpdaterReflection.requireClass("miuix.core.util.SystemProperties", loader)
        val miuixGet = B3UpdaterReflection.requireMethod(
            miuixProperties,
            "get",
            String::class.java,
            listOf(String::class.java),
            static = true,
        )
        val miuixGetDefault = B3UpdaterReflection.requireMethod(
            miuixProperties,
            "get",
            String::class.java,
            listOf(String::class.java, String::class.java),
            static = true,
        )

        val bigVersionOwner = B3UpdaterReflection.requireClass("f0.l", loader)
        val bigVersion = B3UpdaterReflection.requireMethod(
            bigVersionOwner,
            "U",
            String::class.java,
            emptyList(),
            static = true,
        )
        val altVersionOwner = B3UpdaterReflection.requireClass("B2.l4", loader)
        val altBigVersion = B3UpdaterReflection.requireMethod(
            altVersionOwner,
            "y",
            String::class.java,
            emptyList(),
            static = true,
        )

        val application = B3UpdaterReflection.requireClass("com.android.updater.Application", loader)
        val onCreate = B3UpdaterReflection.requireMethod(
            application,
            "onCreate",
            Void.TYPE,
            emptyList(),
            static = false,
        )

        val buildSpoofer = BuildFieldSpoofer(
            tag = tag,
            fields = linkedMapOf(
                incrementalField to UpdaterKeys.MIUI_VERSION,
                releaseField to UpdaterKeys.ANDROID_VERSION,
            ),
        )

        listOf(androidGet, androidGetDefault, miuixGet, miuixGetDefault).forEach { method ->
            hookProperty(method)
        }
        listOf(bigVersion, altBigVersion).forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (param.args.isNotEmpty()) return@hookBefore
                    val value = currentValues().bigVersion ?: return@hookBefore
                    param.setResultValue(value)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: big version hook failed", t)
                }
            }
        }
        HookHelper.hookBefore(onCreate) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                buildSpoofer.sync()
            } catch (t: Throwable) {
                HookHelper.log("$tag: Application.onCreate spoof sync failed", t)
            }
        }

        buildSpoofer.sync()
    }

    private fun hookProperty(method: Method) {
        HookHelper.hookBefore(method) { param ->
            try {
                if (param.args.size !in 1..2) return@hookBefore
                val property = param.args[0] as? String ?: return@hookBefore
                if (param.args.size == 2 && param.args[1] != null && param.args[1] !is String) {
                    return@hookBefore
                }
                val override = UpdaterSpoofPolicy.propertyOverride(property, currentValues())
                    ?: return@hookBefore
                param.setResultValue(override)
            } catch (t: Throwable) {
                HookHelper.log("$tag: property hook failed", t)
            }
        }
    }

    private fun currentValues(): UpdaterSpoofValues = UpdaterSpoofPolicy.parse(
        bigVersion = HookPrefs.getString(UpdaterKeys.BIG_VERSION, ""),
        xmsVersion = HookPrefs.getString(UpdaterKeys.XMS_VERSION, ""),
        miuiVersion = HookPrefs.getString(UpdaterKeys.MIUI_VERSION, ""),
        androidVersion = HookPrefs.getString(UpdaterKeys.ANDROID_VERSION, ""),
        device = HookPrefs.getString(UpdaterKeys.DEVICE, ""),
    )

    private class BuildFieldSpoofer(
        private val tag: String,
        fields: Map<Field, String>,
    ) {
        private val fields: List<Pair<Field, String>> = fields.entries.map { it.key to it.value }
        private val originals = HashMap<Field, String?>()
        private val applied = HashMap<Field, String?>()
        private val lock = Any()

        init {
            this.fields.forEach { (field, _) ->
                check(Modifier.isStatic(field.modifiers) && field.type == String::class.java) {
                    "unexpected Build field: ${field.name}"
                }
                field.isAccessible = true
                originals[field] = read(field)
            }
        }

        fun sync() {
            synchronized(lock) {
                fields.forEach { (field, prefKey) ->
                    try {
                        apply(field, prefKey)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: Build field ${field.name} sync failed", t)
                    }
                }
            }
        }

        private fun apply(field: Field, prefKey: String) {
            val original = originals[field]
            val desired = UpdaterSpoofPolicy.sanitize(HookPrefs.getString(prefKey, ""))
            val current = read(field)

            if (desired == null) {
                val last = applied[field] ?: return
                if (current == last) {
                    if (current != original) {
                        write(field, original)
                    }
                    applied.remove(field)
                } else {
                    applied.remove(field)
                }
                return
            }

            if (current == desired) return
            val previous = current
            try {
                write(field, desired)
                applied[field] = desired
            } catch (t: Throwable) {
                val after = runCatching { read(field) }.getOrNull()
                if (after == desired && previous != desired) {
                    runCatching { write(field, previous) }
                    if (runCatching { read(field) }.getOrNull() == previous) {
                        applied.remove(field)
                    }
                }
                HookHelper.log("$tag: Build field ${field.name} write failed", t)
            }
        }

        private fun read(field: Field): String? = field.get(null) as? String

        private fun write(field: Field, value: String?) {
            UnsafeField.setObject(field, null, value)
            if (read(field) != value) {
                throw IllegalStateException("Build field write not persisted: ${field.name}")
            }
        }
    }
}
