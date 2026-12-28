package cn.ianzb.hyperrefine.hook.health

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 解除运动健康表盘市场的 10 分钟试用时间限制。
 *
 * 锚点：`WatchFaceModule.getEnterFaceMarketTime(String, Promise)`；仅替换客户端计时返回值，
 * 不修改账号或服务端权益。方法或 Promise 解析失败时保留原行为。
 */
class HealthWatchFaceTrialHook : BaseHook() {

    override val key: String = HealthKeys.REMOVE_WATCH_FACE_TRIAL

    override fun init() {
        val loader = target.classLoader
        val moduleClass = Reflect.findClass(
            HealthWatchFaceTrialPolicy.WATCH_FACE_MODULE_CLASS,
            loader,
        )
        val promiseClass = Reflect.findClass(HealthWatchFaceTrialPolicy.PROMISE_CLASS, loader)
        val method = moduleClass.getDeclaredMethod(
            HealthWatchFaceTrialPolicy.WATCH_FACE_METHOD,
            String::class.java,
            promiseClass,
        ).apply { isAccessible = true }
        check(
            HealthWatchFaceTrialPolicy.isSupportedMethod(
                isStatic = Modifier.isStatic(method.modifiers),
                returnTypeIsVoid = method.returnType == Void.TYPE,
                firstParameterIsString = method.parameterTypes[0] == String::class.java,
                secondParameterIsPromise = method.parameterTypes[1] == promiseClass,
                parameterCount = method.parameterCount,
            )
        ) { "$tag: unexpected getEnterFaceMarketTime signature" }

        val resolve = promiseClass.getMethod("resolve", Any::class.java).apply { isAccessible = true }
        check(resolve.returnType == Void.TYPE) { "$tag: unexpected Promise.resolve signature" }

        HookHelper.deoptimize(method)
        HookHelper.hookBefore(method) { param ->
            try {
                val promise = param.args.getOrNull(1) ?: return@hookBefore
                resolve.invoke(
                    promise,
                    HealthWatchFaceTrialPolicy.resolveTimestamp(System.currentTimeMillis()),
                )
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: resolve watch-face trial timestamp failed", t)
            }
        }
    }
}
