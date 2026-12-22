package cn.ianzb.hyperrefine.hook.market

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.passkey.UnsafeField
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Modifier

class B3SpoofDeviceHook(private val activeKeys: List<String>) : BaseHook() {
    override val key: String = activeKeys.firstOrNull() ?: MarketKeys.SPOOF_DEVICE
    override val keys: List<String> = activeKeys.ifEmpty { listOf(key) }

    override fun init() {
        val loader = target.classLoader
        val buildClass = B3MarketReflection.requireClass("android.os.Build", loader)
        val fields = LinkedHashMap<Field, String>()
        MarketDeviceSpoofPolicy.FIELDS.forEach { binding ->
            val field = B3MarketReflection.requireStaticStringField(buildClass, binding.buildField)
            fields[field] = binding.prefKey
        }

        val marketApp = B3MarketReflection.requireClass("com.xiaomi.market.MarketApp", loader)
        val constructor = B3MarketReflection.requireConstructor(marketApp)
        val buildSpoofer = BuildFieldSpoofer(tag, fields)

        HookHelper.hookBefore(constructor) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                buildSpoofer.sync()
            } catch (t: Throwable) {
                HookHelper.log("$tag: MarketApp constructor spoof failed", t)
            }
        }

        buildSpoofer.sync()
    }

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
            val desired = MarketDeviceSpoofPolicy.sanitize(HookPrefs.getString(prefKey, ""))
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
