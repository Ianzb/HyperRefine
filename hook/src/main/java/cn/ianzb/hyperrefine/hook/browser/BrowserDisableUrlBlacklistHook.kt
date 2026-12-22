package cn.ianzb.hyperrefine.hook.browser

import android.content.ContentProvider
import android.net.Uri
import android.os.ParcelFileDescriptor
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 禁用浏览器网址黑名单规则下发。
 *
 * 浏览器通过 `AdBlockRuleProvider.openFile(Uri, String)` 向 WebView 提供广告/网址规则文件：
 * authority 为 `com.miui.browser.adblock`，路径 `black` 对应 `miui_blacklist.json`，
 * 路径 `white` 对应 `miui_whitelist.json`。
 *
 * 仅拦截路径为 `black` 的黑名单请求并返回 `null`，白名单及其他规则文件请求保持原行为。
 * 方法通过 DexKit 以方法名 `openFile`、精确字符串 `miui_blacklist.json`、返回
 * `ParcelFileDescriptor` 且 2 个参数锚定，并校验为非静态公开的 `ContentProvider#openFile`；
 * 锚点缺失或签名不符时抛出异常、不安装回调（fail-closed）。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserDisableUrlBlacklistHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.DISABLE_URL_BLACKLIST

    override fun useDexKit(): Boolean = true

    private var openFileMethod: Method? = null

    private val blockedLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("adblock_rule_open_file") { bridge ->
            bridge.findMethod {
                matcher {
                    name("openFile", StringMatchType.Equals)
                    addUsingString(BLACKLIST_FILE_NAME, StringMatchType.Equals)
                    returnType(ParcelFileDescriptor::class.java)
                    paramCount(2)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: AdBlockRuleProvider.openFile not found")
        }
        verifyOpenFileMethod(method)
        openFileMethod = method
        HookHelper.log("$tag: resolved ${method.declaringClass.name}.${method.name}(Uri, String)")
        return true
    }

    override fun init() {
        val method = openFileMethod ?: return
        try {
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    val uri = param.args.getOrNull(0) as? Uri ?: return@hookBefore
                    if (shouldBlockBlacklistUri(uri.authority, uri.pathSegments, true)) {
                        param.setResultValue(null)
                        if (blockedLogged.compareAndSet(false, true)) {
                            HookHelper.log("$tag: URL blacklist rule file hidden")
                        }
                    }
                } catch (t: Throwable) {
                    HookHelper.log("$tag: URL blacklist interception failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook ${method.declaringClass.name}.${method.name} failed", t)
        }
    }

    companion object {
        internal const val BLACKLIST_AUTHORITY = "com.miui.browser.adblock"
        internal const val BLACKLIST_PATH = "black"
        internal const val BLACKLIST_FILE_NAME = "miui_blacklist.json"

        internal fun isBlacklistUri(authority: String?, pathSegments: List<String>?): Boolean =
            authority == BLACKLIST_AUTHORITY && pathSegments == listOf(BLACKLIST_PATH)

        internal fun shouldBlockBlacklistUri(
            authority: String?,
            pathSegments: List<String>?,
            enabled: Boolean,
        ): Boolean = enabled && isBlacklistUri(authority, pathSegments)

        internal fun matchesOpenFileShape(
            parameterTypeNames: List<String>,
            returnTypeName: String,
            isStatic: Boolean,
            isPublic: Boolean,
        ): Boolean = parameterTypeNames == listOf("android.net.Uri", "java.lang.String") &&
            returnTypeName == "android.os.ParcelFileDescriptor" &&
            !isStatic &&
            isPublic

        internal fun verifyOpenFileMethod(method: Method) {
            require(
                matchesOpenFileShape(
                    method.parameterTypes.map { it.name },
                    method.returnType.name,
                    Modifier.isStatic(method.modifiers),
                    Modifier.isPublic(method.modifiers),
                )
            ) {
                "unexpected openFile signature ${method.parameterTypes.joinToString { it.name }} -> ${method.returnType.name}"
            }
            require(ContentProvider::class.java.isAssignableFrom(method.declaringClass)) {
                "unexpected declaring class ${method.declaringClass.name}"
            }
        }
    }
}
