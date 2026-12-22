package cn.ianzb.hyperrefine.hook.milink

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * MiLink 目标 Load。
 *
 * `com.milink.service` 安装应用流转、剪贴板地区、摄像头流转与投屏文件相关 Hook；
 * `com.xiaomi.mirror` 安装镜像侧的流转限制解除 Hook。
 */
class MiLinkFeaturesLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(
        MiLinkKeys.TARGET_PACKAGE,
        MiLinkKeys.MIRROR_PACKAGE,
    )

    override fun onPackageLoaded(target: PackageTarget) {
        when (target.packageName) {
            MiLinkKeys.TARGET_PACKAGE -> {
                initHook(
                    UnlockSendAppHook(),
                    HookPrefs.getBoolean(MiLinkKeys.UNLOCK_SEND_APP, false),
                )
                initHook(
                    DisablePcManagerClipboardRegionCheckHook(),
                    HookPrefs.getBoolean(MiLinkKeys.DISABLE_PC_MANAGER_CLIPBOARD_REGION_CHECK, false),
                )
                initHook(
                    AllowCameraDevicesHook(),
                    HookPrefs.getBoolean(MiLinkKeys.ALLOW_CAMERA_DEVICES, false),
                )
                initHook(
                    BlockHpplayFilesHook(),
                    HookPrefs.getBoolean(MiLinkKeys.BLOCK_HPPLAY_FILES, false),
                )
            }

            MiLinkKeys.MIRROR_PACKAGE -> {
                initHook(
                    UnlockSendAppMirrorHook(),
                    HookPrefs.getBoolean(MiLinkKeys.UNLOCK_SEND_APP, false),
                )
            }
        }
    }
}
