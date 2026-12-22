package cn.ianzb.hyperrefine.hook.barrage

import android.graphics.drawable.Drawable
import android.service.notification.StatusBarNotification
import android.text.SpannableStringBuilder
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

class CustomBarrageLengthHook(private val limit: Int) : BaseHook() {

    override val key: String = BarrageKeys.CUSTOM_LENGTH

    private class Frame(
        val receiver: Any?,
        val notification: Boolean,
        val enabled: Boolean,
        val input: Any?,
    ) {
        var wechatInput: String? = null
        var wechatOutput: String? = null
        var rendered: SpannableStringBuilder? = null
        var oemText: String? = null
        var desiredText: String? = null
        var consumed = false
    }

    override fun init() {
        check(BarragePolicy.isCustomLengthEnabled(limit)) {
            "$tag: limit $limit is not a custom length"
        }
        val loader = target.classLoader
        val window = Reflect.findClass("com.xiaomi.barrage.utils.BarrageWindowUtils", loader)
        val manager = Reflect.findClass("com.xiaomi.barrage.manager.BarrageShowManager", loader)
        val barrage = Reflect.findClass("com.xiaomi.barrage.danmu.model.BaseBarrage", loader)

        val notify = Reflect.findMethod(
            window,
            "addBarrageNotification",
            StatusBarNotification::class.java,
            Boolean::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(notify.modifiers) && notify.returnType == Void.TYPE
        ) { "$tag: unexpected addBarrageNotification signature" }

        val send = Reflect.findMethod(
            window,
            "sendBarrage",
            String::class.java,
            Boolean::class.javaPrimitiveType!!,
        )
        check(!Modifier.isStatic(send.modifiers) && send.returnType == Void.TYPE) {
            "$tag: unexpected sendBarrage signature"
        }

        val cut = Reflect.findMethod(window, "cutWeChatMsg", String::class.java)
        check(!Modifier.isStatic(cut.modifiers) && cut.returnType == String::class.java) {
            "$tag: unexpected cutWeChatMsg signature"
        }

        val span = Reflect.findMethod(
            window,
            "createSpannable",
            Drawable::class.java,
            String::class.java,
        )
        check(
            !Modifier.isStatic(span.modifiers) && span.returnType == SpannableStringBuilder::class.java
        ) { "$tag: unexpected createSpannable signature" }

        val publish = Reflect.findMethod(manager, "addDanmu", barrage)
        check(!Modifier.isStatic(publish.modifiers) && publish.returnType == Void.TYPE) {
            "$tag: unexpected addDanmu signature"
        }

        val managerField = Reflect.findField(window, "mBarrageShowManager")
        check(!Modifier.isStatic(managerField.modifiers) && managerField.type == manager) {
            "$tag: unexpected mBarrageShowManager field"
        }
        val orientationField = Reflect.findField(window, "currentOrientation")
        check(
            !Modifier.isStatic(orientationField.modifiers) &&
                orientationField.type == Int::class.javaPrimitiveType
        ) { "$tag: unexpected currentOrientation field" }

        val textField = Reflect.findField(barrage, "text")
        check(
            !Modifier.isStatic(textField.modifiers) &&
                !Modifier.isFinal(textField.modifiers) &&
                textField.type == CharSequence::class.java
        ) { "$tag: unexpected BaseBarrage.text field" }
        val messageField = Reflect.findField(barrage, "barrageMsg")
        check(
            !Modifier.isStatic(messageField.modifiers) &&
                !Modifier.isFinal(messageField.modifiers) &&
                messageField.type == String::class.java
        ) { "$tag: unexpected BaseBarrage.barrageMsg field" }

        val active = AtomicBoolean(false)
        val frameStack = ThreadLocal.withInitial { ArrayDeque<Frame>() }
        fun stack(): ArrayDeque<Frame> =
            frameStack.get() ?: ArrayDeque<Frame>().also(frameStack::set)
        fun currentFrame(): Frame? = stack().peekLast()

        val installers = listOf<() -> HookHandle>(
            {
                HookHelper.intercept(notify) { chain ->
                    val stack = stack()
                    stack.addLast(
                        Frame(
                            receiver = chain.thisObject,
                            notification = true,
                            enabled = active.get() && chain.thisObject?.javaClass == window,
                            input = chain.args.getOrNull(0),
                        )
                    )
                    try {
                        chain.proceed()
                    } finally {
                        val frame = stack.peekLast()
                        if (frame != null && frame.receiver === chain.thisObject) {
                            stack.removeLast()
                        } else {
                            stack.clear()
                        }
                    }
                }
            },
            {
                HookHelper.intercept(send) { chain ->
                    val stack = stack()
                    stack.addLast(
                        Frame(
                            receiver = chain.thisObject,
                            notification = false,
                            enabled = active.get() && chain.thisObject?.javaClass == window,
                            input = chain.args.getOrNull(0),
                        )
                    )
                    try {
                        chain.proceed()
                    } finally {
                        val frame = stack.peekLast()
                        if (frame != null && frame.receiver === chain.thisObject) {
                            stack.removeLast()
                        } else {
                            stack.clear()
                        }
                    }
                }
            },
            {
                HookHelper.hookAfter(cut) { param ->
                    val frame = currentFrame() ?: return@hookAfter
                    if (!active.get() || !frame.enabled || !frame.notification) return@hookAfter
                    if (frame.receiver !== param.thisObject) return@hookAfter
                    val input = param.args.getOrNull(0) as? String ?: return@hookAfter
                    val output = param.result as? String ?: return@hookAfter
                    frame.wechatInput = input
                    frame.wechatOutput = output
                }
            },
            {
                HookHelper.hookAfter(span) { param ->
                    val frame = currentFrame() ?: return@hookAfter
                    if (!active.get() || !frame.enabled || !frame.notification) return@hookAfter
                    if (frame.consumed || frame.receiver !== param.thisObject) return@hookAfter
                    try {
                        val notice = frame.input as? StatusBarNotification ?: return@hookAfter
                        val extras = notice.notification.extras ?: return@hookAfter
                        val title = java.lang.String.valueOf(extras.getCharSequence("android.title"))
                        val raw = java.lang.String.valueOf(extras.getCharSequence("android.text"))
                        val body = if (notice.packageName == WECHAT_PACKAGE) {
                            if (frame.wechatInput != raw || frame.wechatOutput == null) return@hookAfter
                            frame.wechatOutput!!
                        } else {
                            raw
                        }
                        val normalized = BarragePolicy.notificationText(title, body)
                        val expected = BarragePolicy.oemClip(
                            normalized,
                            if (orientationField.getInt(frame.receiver) == 2) 31 else 11,
                        )
                        if (param.args.getOrNull(1) != expected) return@hookAfter
                        val rendered = param.result as? SpannableStringBuilder ?: return@hookAfter
                        if (rendered.toString() != "icon$expected") return@hookAfter
                        frame.rendered = rendered
                        frame.oemText = expected
                        frame.desiredText = BarragePolicy.selectedClip(normalized, limit)
                    } catch (error: Exception) {
                        HookHelper.log("$tag: capture barrage text failed", error)
                    }
                }
            },
            {
                HookHelper.hookBefore(publish) { param ->
                    val frame = currentFrame() ?: return@hookBefore
                    if (!active.get() || !frame.enabled || frame.consumed) return@hookBefore
                    if (param.thisObject?.javaClass != manager) return@hookBefore
                    try {
                        if (managerField.get(frame.receiver) !== param.thisObject) return@hookBefore
                        val item = param.args.getOrNull(0) ?: return@hookBefore
                        if (!barrage.isInstance(item)) return@hookBefore
                        val oldText = textField.get(item)
                        if (frame.notification) {
                            val oldMessage = messageField.get(item)
                            val rendered = frame.rendered ?: return@hookBefore
                            val desired = frame.desiredText ?: return@hookBefore
                            if (oldText !== rendered || oldMessage != frame.oemText ||
                                rendered.toString() != "icon${frame.oemText}"
                            ) return@hookBefore
                            val replacement = SpannableStringBuilder(rendered)
                            replacement.replace(4, replacement.length, desired)
                            messageField.set(item, desired)
                            try {
                                textField.set(item, replacement)
                            } catch (error: Exception) {
                                if (messageField.get(item) === desired) {
                                    messageField.set(item, oldMessage)
                                }
                                throw error
                            }
                        } else {
                            val input = frame.input as? String ?: return@hookBefore
                            val normalized = BarragePolicy.normalizeNewlines(input)
                            if (oldText !is String || oldText != BarragePolicy.oemClip(normalized, 31)) {
                                return@hookBefore
                            }
                            textField.set(item, BarragePolicy.selectedClip(normalized, limit))
                        }
                        frame.consumed = true
                    } catch (error: Exception) {
                        HookHelper.log("$tag: replace barrage text failed", error)
                    }
                }
            },
        )

        val handles = ArrayList<HookHandle>()
        try {
            installers.forEach { installer -> handles.add(installer()) }
            active.set(true)
        } catch (error: Exception) {
            active.set(false)
            handles.asReversed().forEach { handle ->
                runCatching { handle.unhook() }.onFailure { rollback ->
                    error.addSuppressed(rollback)
                }
            }
            throw IllegalStateException("$tag: barrage pipeline unavailable", error)
        }
    }

    private companion object {
        const val WECHAT_PACKAGE = "com.tencent.mm"
    }
}
