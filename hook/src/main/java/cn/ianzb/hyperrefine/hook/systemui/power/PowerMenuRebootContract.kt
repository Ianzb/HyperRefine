package cn.ianzb.hyperrefine.hook.systemui.power

/**
 * 电源菜单特殊重启桥接协议（SystemUI hook 进程 → HyperRefine App 进程）。
 *
 * 系统界面进程没有 `android.permission.REBOOT`，`PowerManager.reboot(reason)` 会抛出
 * `SecurityException`；因此由 HyperRefine App 进程（已授权 Root）执行白名单内的底层重启命令。
 * App 侧接收器仅接受 `com.android.systemui` UID / 包名发出的定向有序广播，并校验 reason。
 */
object PowerMenuRebootContract {
    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"
    const val RECEIVER_CLASS = "cn.ianzb.hyperrefine.xposed.PowerMenuRebootReceiver"
    const val ACTION_REBOOT_REQUEST = "cn.ianzb.hyperrefine.action.REBOOT_REQUEST"
    const val SOURCE_PACKAGE = "com.android.systemui"
    const val EXTRA_SOURCE_PACKAGE = "source_package"
    const val EXTRA_REASON = "reason"

    const val RESULT_OK = 1
    const val RESULT_REJECTED = 2
    const val RESULT_ROOT_UNAVAILABLE = 3
    const val RESULT_EXEC_FAILED = 4

    /** 等待 App 侧 Root 桥接结果的超时时间。 */
    const val RESULT_TIMEOUT_MS = 12_000L
}
