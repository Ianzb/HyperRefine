package cn.ianzb.hyperrefine.hook.community

/**
 * 社区机型伪装的纯 JVM 决策，便于单元测试。
 *
 * 空值、空白值以及包含控制字符的值都视为未设置，保持宿主原值。
 */
object CommunitySpoofPolicy {

    const val PROP_MODEL = "ro.product.model"
    const val PROP_MOD_DEVICE = "ro.product.mod_device"
    const val PROP_DEVICE = "ro.product.device"
    const val PROP_MANUFACTURER = "ro.product.manufacturer"

    const val FIELD_MODEL = "model"
    const val FIELD_DEVICE = "device"

    fun sanitize(raw: String?): String? = raw?.trim()?.takeIf { value ->
        value.isNotEmpty() && value.none { Character.isISOControl(it) }
    }

    fun hasAnyOverride(model: String?, device: String?, manufacturer: String?): Boolean =
        sanitize(model) != null || sanitize(device) != null || sanitize(manufacturer) != null

    fun overrideProperty(
        property: String?,
        model: String?,
        device: String?,
        manufacturer: String?,
    ): String? = when (property) {
        PROP_MODEL -> sanitize(model)
        PROP_MOD_DEVICE, PROP_DEVICE -> sanitize(device)
        PROP_MANUFACTURER -> sanitize(manufacturer)
        else -> null
    }

    fun applyRequestFields(
        params: MutableMap<String, Any?>,
        model: String?,
        device: String?,
    ) {
        sanitize(model)?.let { replaceExistingString(params, FIELD_MODEL, it) }
        sanitize(device)?.let { replaceExistingString(params, FIELD_DEVICE, it) }
    }

    private fun replaceExistingString(params: MutableMap<String, Any?>, key: String, value: String) {
        if (params[key] is String) {
            params[key] = value
        }
    }
}
