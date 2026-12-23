package cn.ianzb.hyperrefine.xposed

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.ianzb.hyperrefine.hook.status.HookStatusTargets
import cn.ianzb.hyperrefine.prefs.HomeNativeConfigMirror
import cn.ianzb.hyperrefine.prefs.PrefsStore
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/**
 * LSPosed 服务绑定：作用域查询 / 主动申请。
 */
object XposedServiceManager {

    private var service: XposedService? = null

    var isActivated by mutableStateOf(false)
        private set

    /** 是否已获得 Root 权限（异步检测）。 */
    var isRootAvailable by mutableStateOf(false)
        private set

    /** Root 是否已检测完成。 */
    var rootChecked by mutableStateOf(false)
        private set

    var scope by mutableStateOf<List<String>>(emptyList())
        private set

    @Volatile
    private var rootChecking = false

    private val listener = object : XposedServiceHelper.OnServiceListener {
        override fun onServiceBind(service: XposedService) {
            this@XposedServiceManager.service = service
            isActivated = true
            PrefsStore.attachRemote(service.getRemotePreferences(PrefsStore.REMOTE_GROUP))
            HomeNativeConfigMirror.onServiceBound(service)
            SafeModeReader.attach(service)
            refreshScope()
        }

        override fun onServiceDied(service: XposedService) {
            this@XposedServiceManager.service = null
            isActivated = false
            scope = emptyList()
            PrefsStore.attachRemote(null)
            HomeNativeConfigMirror.onServiceDied()
            SafeModeReader.attach(null)
        }
    }

    fun init() {
        XposedServiceHelper.registerListener(listener)
        checkRoot()
    }

    /**
     * 异步检测 Root 权限，避免阻塞主线程；进行中的检测会被合并。
     *
     * 检测会真正拉起一次 `su`，在部分 Root 管理器上会弹出授权 / 使用提示，
     * 因此只在两个时机调用：
     * 1. 应用启动时（[init]）；
     * 2. 用户在主页手动点按状态卡片。
     * 其余场景（回到前台、定时轮询等）一律复用上一次结果。
     */
    fun checkRoot() {
        if (rootChecking) return
        rootChecking = true
        Thread {
            val root = RootHelper.isRootAvailable()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                isRootAvailable = root
                rootChecked = true
                rootChecking = false
            }
        }.apply {
            isDaemon = true
            name = "MiuixRootCheck"
        }.start()
    }

    fun getService(): XposedService? = service

    fun refreshScope() {
        val current = service
        scope = if (current == null) {
            emptyList()
        } else {
            runCatching { current.scope }.getOrDefault(scope)
        }
    }

    @Suppress("unused")
    fun isInScope(packageName: String): Boolean = scope.contains(packageName)

    /**
     * 主动申请作用域：先刷新实际已授权作用域，仅对尚未授权的包发起请求；
     * 回调后再次核对实际授权结果，只有全部确认授权才返回 [ScopeRequestResult.ok] 为 true。
     */
    fun ensureScope(packages: List<String>, onResult: ((ScopeRequestResult) -> Unit)? = null) {
        val current = service
        if (current == null) {
            scope = emptyList()
            onResult?.invoke(ScopeRequestResult(ok = false, errorMessage = "service unavailable"))
            return
        }
        refreshScope()
        val missing = HookStatusTargets.missingScopePackages(packages, scope)
        if (missing.isEmpty()) {
            onResult?.invoke(ScopeRequestResult(ok = true))
            return
        }
        current.requestScope(missing, object : XposedService.OnScopeEventListener {
            override fun onScopeRequestApproved(approved: List<String>) {
                refreshScope()
                onResult?.invoke(evaluateScopeRequest(missing, scope, approved))
            }

            override fun onScopeRequestFailed(message: String) {
                refreshScope()
                onResult?.invoke(ScopeRequestResult(ok = false, errorMessage = message))
            }
        })
    }

    @Suppress("unused")
    fun removeScope(packages: List<String>) {
        service?.removeScope(packages)
        refreshScope()
    }
}
