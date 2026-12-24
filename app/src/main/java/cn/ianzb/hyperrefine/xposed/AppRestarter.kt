package cn.ianzb.hyperrefine.xposed

import android.util.Log
import cn.ianzb.hyperrefine.hook.connect.BluetoothAudioLoad

/**
 * 应用重启 / 系统重启工具。
 *
 * - 普通应用：仅当应用在运行时，Root 下结束其进程，不主动拉起；未运行则不更改。
 * - 系统界面（`com.android.systemui`）：结束进程由系统自动拉起（`restartSystemUi`）。
 * - system_server（`system` / `android`）：只能通过重启系统恢复，执行 `reboot`。
 *
 * 所有包名 / 进程名先经 [RootCommandPolicy] 校验并转义，非法输入直接拒绝。
 */
object AppRestarter {

    private const val TAG = "HyperRefineRestart"

    private val SYSTEM_PACKAGES = setOf("system", "android", "system_server")

    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    private const val SECURITY_CENTER_PACKAGE = "com.miui.securitycenter"

    fun isSystemPackage(packageName: String): Boolean = packageName in SYSTEM_PACKAGES

    /**
     * 重启指定应用：仅结束正在运行的应用进程，不重新打开应用。
     *
     * @return true 表示操作已完成或无需操作；false 表示缺少 Root 权限或输入无效 / 命令失败。
     */
    fun restart(packageName: String): Boolean {
        if (!XposedServiceManager.isRootAvailable) return false
        if (!RootCommandPolicy.isValidRestartTarget(packageName)) {
            Log.w(TAG, "restart rejected invalid package name")
            return false
        }
        if (packageName == SYSTEM_UI_PACKAGE) return restartSystemUi()
        if (isSystemPackage(packageName)) {
            SafeModeReader.noteUserRestart("system")
            return RootHelper.exec(RootCommandPolicy.REBOOT_COMMAND)
        }
        when (queryProcess(packageName)) {
            ProcessProbe.ABSENT -> return true
            ProcessProbe.UNKNOWN -> return false
            ProcessProbe.RUNNING -> Unit
        }
        SafeModeReader.noteUserRestart(packageName)
        // BluetoothManagerService rebinds after the process exits. Force-stop can prevent that.
        if (packageName == BluetoothAudioLoad.TARGET) {
            val command = RootCommandPolicy.killAllCommand(packageName)
                ?: return false.also { Log.w(TAG, "killall rejected invalid process name") }
            return RootHelper.exec(command)
        }
        val command = RootCommandPolicy.forceStopCommand(packageName)
            ?: return false.also { Log.w(TAG, "force-stop rejected invalid package name") }
        return RootHelper.exec(command)
    }

    /** 安全服务的工具箱可以在主进程退出后继续留在 :ui 进程。 */
    private fun queryProcess(packageName: String): ProcessProbe {
        val processes = if (packageName == SECURITY_CENTER_PACKAGE) {
            listOf(
                packageName,
                "$packageName:ui",
                "$packageName.remote",
                "$packageName.cache",
                "$packageName.power",
                "$packageName:cache",
            )
        } else {
            listOf(packageName)
        }
        val command = RootCommandPolicy.pidOfCommand(processes) ?: return ProcessProbe.UNKNOWN
        val result = RootHelper.runCommand(command, logFailure = false)
        return ProcessProbe.from(result)
    }

    /** 重启系统（用于 system_server 目标）。 */
    @Suppress("unused")
    fun reboot(): Boolean {
        if (!XposedServiceManager.isRootAvailable) return false
        SafeModeReader.noteUserRestart("system")
        return RootHelper.exec(RootCommandPolicy.REBOOT_COMMAND)
    }

    /**
     * 重启系统界面（`com.android.systemui`）。
     *
     * 结束 SystemUI 进程触发系统自动重新拉起；`force-stop` 仅作兜底
     * （部分机型 force-stop 后不会自动恢复，故放在最后）。
     *
     * @return true 表示已执行重启命令；false 表示缺少 Root 权限、输入无效或命令失败。
     */
    fun restartSystemUi(processName: String = SYSTEM_UI_PACKAGE): Boolean {
        if (!XposedServiceManager.isRootAvailable) return false
        if (!RootCommandPolicy.isValidPackageName(processName)) {
            Log.w(TAG, "restartSystemUi rejected invalid process name")
            return false
        }
        val pkill = RootCommandPolicy.pkillFullCommand(processName) ?: return false
        val killall = RootCommandPolicy.killAllCommand(processName) ?: return false
        val forceStop = RootCommandPolicy.forceStopCommand(processName) ?: return false
        SafeModeReader.noteUserRestart(SYSTEM_UI_PACKAGE)
        if (RootHelper.exec(pkill, logFailure = false)) return true
        if (RootHelper.exec(killall, logFailure = false)) return true
        return RootHelper.exec(forceStop)
    }
}
