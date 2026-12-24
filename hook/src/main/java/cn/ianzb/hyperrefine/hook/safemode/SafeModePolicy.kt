package cn.ianzb.hyperrefine.hook.safemode

import cn.ianzb.hyperrefine.hook.status.HookStatusTargets

/**
 * 自动安全模式的目标范围与启动计数规则（hook 侧与 App 侧共用）。
 *
 * 系统框架在框架侧包名为 `android`、配置侧写作 `system`，统一归一化为 `system`。
 */
object SafeModePolicy {

    /** 存活窗口：启动后在该时长内再次启动，视为上一次未成功加载（疑似崩溃）。 */
    const val SURVIVE_WINDOW_MS = 15_000L

    /** 用户在应用内主动重启后的免计窗口。 */
    const val USER_RESTART_GRACE_MS = 30_000L

    /** 连续快速启动达到该次数后自动进入安全模式。 */
    const val CRASH_THRESHOLD = 3

    private val WHITELIST = setOf(
        "system",
        "com.android.systemui",
        "com.miui.home",
        "com.android.phone",
        "com.miui.securitycenter",
    )

    fun canonical(packageName: String): String = HookStatusTargets.canonical(packageName)

    fun isWhitelisted(packageName: String): Boolean = canonical(packageName) in WHITELIST

    fun shouldCountStart(packageName: String, processName: String): Boolean =
        when (val target = canonical(packageName)) {
            "system" -> processName == "system_server"
            // MIUI also uses globally named processes such as com.miui.securitycenter.power.
            else -> target in WHITELIST && processName == target
        }

    fun thresholdFor(packageName: String): Int = CRASH_THRESHOLD
}
