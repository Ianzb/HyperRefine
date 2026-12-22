package cn.ianzb.hyperrefine.hook.securityadd

import org.json.JSONObject

/**
 * 游戏服务广告相关开关的纯 JVM 决策，便于单元测试。
 */
object SecurityAddAdPolicy {

    const val KEY_IS_INTERNATIONAL = "is_international"

    fun shouldSuppressXunyouNewUserDialog(enabled: Boolean): Boolean = enabled

    /**
     * 仅当 JSON 中已有布尔型 `is_international` 且当前为 false 时改为 true；
     * 格式异常、字段缺失或类型不符时返回 null，保持宿主原结果。
     */
    fun forceInternationalConfig(json: String?, enabled: Boolean): String? {
        if (!enabled || json.isNullOrBlank()) return null
        return try {
            val config = JSONObject(json)
            if (!config.has(KEY_IS_INTERNATIONAL)) return null
            val current = config.opt(KEY_IS_INTERNATIONAL)
            if (current !is Boolean) return null
            if (current) return null
            config.put(KEY_IS_INTERNATIONAL, true)
            config.toString()
        } catch (_: Throwable) {
            null
        }
    }
}
