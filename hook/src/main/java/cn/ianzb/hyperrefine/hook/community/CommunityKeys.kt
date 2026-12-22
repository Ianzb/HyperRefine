package cn.ianzb.hyperrefine.hook.community

/**
 * 小米社区（`com.xiaomi.vipaccount`）机型伪装的配置键。
 */
object CommunityKeys {

    /** 目标应用包名。 */
    const val TARGET_PACKAGE = "com.xiaomi.vipaccount"

    /** 认证型号（`ro.product.model` / Build.MODEL）。 */
    const val SPOOF_MODEL = "b3_community_spoof_model"

    /** 设备代号（Build.DEVICE / `ro.product.mod_device` / `ro.product.device`）。 */
    const val SPOOF_DEVICE = "b3_community_spoof_device"

    /** 厂商（`ro.product.manufacturer` / Build.MANUFACTURER）。 */
    const val SPOOF_MANUFACTURER = "b3_community_spoof_manufacturer"
}
