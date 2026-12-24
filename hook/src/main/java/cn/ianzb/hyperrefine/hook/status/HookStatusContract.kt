package cn.ianzb.hyperrefine.hook.status

/**
 * Hook 生效状态上报协议（hook 进程 → App）。
 *
 * 采用**定向广播**而非「hook 侧写远程偏好」：
 * libxposed 远程文件在多数框架上对 hook 侧为只读，hook 侧无法写入；
 * 而广播由被注入的目标进程以自身 UID 发出，App 侧可通过发送者身份校验，
 * 得到「该进程确实装了哪些 hook」的正向证据。
 *
 * 触发时机：目标进程在 [cn.ianzb.hyperrefine.hook.base.BaseLoad] 中完成一组 hook
 * 注册后，合并本进程已成功安装的配置键，一次性上报。
 */
object HookStatusContract {

    /** 模块包名。 */
    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"

    /** App 侧接收器完整类名（与清单注册一致）。 */
    const val RECEIVER_CLASS = "cn.ianzb.hyperrefine.xposed.HookStatusReceiver"

    /** 上报动作。 */
    const val ACTION_HOOKS_ACTIVE = "cn.ianzb.hyperrefine.action.HOOKS_ACTIVE"

    /** 来源目标包名。 */
    const val EXTRA_SOURCE_PACKAGE = "source_package"

    /** 来源进程名。 */
    const val EXTRA_SOURCE_PROCESS = "source_process"

    /** 模块 versionCode；0 表示未能解析（App 侧按未知处理）。 */
    const val EXTRA_MODULE_VERSION = "module_version"

    /** 本进程已成功安装的配置键集合（`ArrayList<String>`）。 */
    const val EXTRA_INSTALLED_KEYS = "installed_keys"

    /**
     * 本进程实际尝试安装的配置键集合（`ArrayList<String>`，含成功与失败）。
     *
     * App 侧用它区分「目标进程已启动但该功能未生效」与「目标进程尚未回报」。
     */
    const val EXTRA_EVALUATED_KEYS = "evaluated_keys"

    /** 本进程安装失败的配置键集合（`ArrayList<String>`）。 */
    const val EXTRA_FAILED_KEYS = "failed_keys"

    /** 运行期状态更新（非进程启动）；App 侧据此跳过进程启动计数，避免误触发安全模式。 */
    const val EXTRA_STATUS_UPDATE = "status_update"

    /**
     * 进程启动早期信号（此时 Hook 尚未初始化，不携带配置键）。
     * App 侧仅记录一次进程启动，用于自动安全模式的崩溃循环计数。
     */
    const val EXTRA_STARTUP_ONLY = "startup_only"

    /** 同一次进程启动的唯一标记：早期信号与后续生效状态上报共用，App 侧据此避免重复计数。 */
    const val EXTRA_START_TOKEN = "start_token"
}
