/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: tile clicks are reported from the real reflection invocation result (direct call on
 * the main thread, bounded wait when called from a background thread) instead of returning true after posting.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 反射触发快捷磁贴点击并返回真实执行结果。
 *
 * - 在主线程调用时同步 invoke，异常/方法缺失返回 false；
 * - 在非主线程调用时投递到主线程并用有限等待取回真实结果，超时或无法调度返回 false。
 */
internal class CapsuleTileInvoker(
    private val isMainThread: () -> Boolean,
    private val postToMain: (Runnable) -> Unit,
    private val timeoutMs: Long = 1200L,
    private val onError: (String, Throwable) -> Unit = { _, _ -> },
) {
    fun invoke(tile: Any): Boolean {
        val click = findClick(tile) ?: return false
        return try {
            dispatch(click)
        } catch (t: Throwable) {
            onError("schedule tile click failed", t)
            false
        }
    }

    private fun findClick(tile: Any): (() -> Unit)? {
        var clickOne: Method? = null
        var clickZero: Method? = null
        for (method in tile.javaClass.methods) {
            if (method.name != "click") continue
            if (method.parameterTypes.size == 1) {
                clickOne = method
                break
            } else if (method.parameterTypes.isEmpty()) {
                clickZero = method
            }
        }
        clickOne?.let { method ->
            val arg = defaultArg(method.parameterTypes[0])
            return { method.invoke(tile, arg) }
        }
        clickZero?.let { method ->
            return { method.invoke(tile) }
        }
        var cls: Class<*>? = tile.javaClass
        while (cls != null && cls != Any::class.java) {
            for (method in cls.declaredMethods) {
                if (method.name != "handleClick" || method.parameterTypes.size > 1) continue
                method.isAccessible = true
                if (method.parameterTypes.size == 1) {
                    val arg = defaultArg(method.parameterTypes[0])
                    return { method.invoke(tile, arg) }
                }
                return { method.invoke(tile) }
            }
            cls = cls.superclass
        }
        return null
    }

    /** 基本类型参数不能传 null，按类型提供安全默认值。 */
    private fun defaultArg(type: Class<*>): Any? = when (type) {
        Int::class.javaPrimitiveType, Int::class.javaObjectType -> 0
        Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> false
        Long::class.javaPrimitiveType, Long::class.javaObjectType -> 0L
        else -> null
    }

    private fun dispatch(click: () -> Unit): Boolean {
        val action: () -> Boolean = {
            try {
                click()
                true
            } catch (t: Throwable) {
                onError("tile click error", t)
                false
            }
        }
        if (isMainThread()) return action()

        val latch = CountDownLatch(1)
        val result = AtomicBoolean(false)
        postToMain(Runnable {
            result.set(action())
            latch.countDown()
        })
        return try {
            if (latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                result.get()
            } else {
                onError("tile click timeout", RuntimeException("main thread did not run click in ${timeoutMs}ms"))
                false
            }
        } catch (t: InterruptedException) {
            Thread.currentThread().interrupt()
            onError("tile click interrupted", t)
            false
        }
    }
}
