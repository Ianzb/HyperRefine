package cn.ianzb.hyperrefine.hook.carlink

/**
 * 手机版地图包名映射与候选列表处理。
 */
object PhoneMapPolicy {

    private val PHONE_MAP_PACKAGES: Map<String, String> = mapOf(
        "com.autonavi.amapauto" to "com.autonavi.minimap",
        "com.baidu.mapauto" to "com.baidu.BaiduMap",
        "com.baidu.naviauto" to "com.baidu.BaiduMap",
        "com.tencent.wecarnavi" to "com.tencent.map",
    )

    fun toPhoneMapPackage(packageName: String): String =
        PHONE_MAP_PACKAGES[packageName] ?: packageName

    /**
     * 仅当手机版地图已安装时移除对应的车机版地图候选；
     * 未安装手机版地图时保留全部原始候选（返回原列表引用）。
     */
    fun filterCandidates(
        candidates: List<String>,
        isInstalled: (String) -> Boolean,
    ): List<String> {
        val filtered = candidates.filter { packageName ->
            val phonePackage = toPhoneMapPackage(packageName)
            phonePackage == packageName || !isInstalled(phonePackage)
        }
        return if (filtered.size == candidates.size) candidates else filtered
    }

    /** 当存在可用的手机版地图时返回重定向包名，否则返回 null。 */
    fun redirectPackage(
        packageName: String,
        isInstalled: (String) -> Boolean,
    ): String? {
        val phonePackage = toPhoneMapPackage(packageName)
        return if (phonePackage != packageName && isInstalled(phonePackage)) phonePackage else null
    }
}
