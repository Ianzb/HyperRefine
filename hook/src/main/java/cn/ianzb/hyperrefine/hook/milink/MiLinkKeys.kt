package cn.ianzb.hyperrefine.hook.milink

/**
 * MiLink 相关功能配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object MiLinkKeys {

    const val TARGET_PACKAGE = "com.milink.service"

    /** 解锁应用流转能力时同时需要的镜像端包名。 */
    const val MIRROR_PACKAGE = "com.xiaomi.mirror"

    /** 解锁全部应用流转。 */
    const val UNLOCK_SEND_APP = "b3_milink_unlock_send_app"

    /** 关闭电脑管家剪贴板地区校验。 */
    const val DISABLE_PC_MANAGER_CLIPBOARD_REGION_CHECK =
        "b3_milink_disable_pc_manager_clipboard_region_check"

    /** 强制支持摄像头流转。 */
    const val ALLOW_CAMERA_DEVICES = "b3_milink_allow_camera_devices"

    /** 阻止生成投屏相关文件。 */
    const val BLOCK_HPPLAY_FILES = "b3_milink_block_hpplay_files"
}
