/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.voiceassist

import android.app.Service
import android.content.Intent
import android.net.Uri
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.contentextension.ContentExtensionKeys
import cn.ianzb.hyperrefine.hook.contentextension.RearScreenPinProtocol
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 接收传送门发来的「贴背屏」请求，调用超级小爱官方背屏助手贴文字/图片。
 *
 * 8.4.30 中背屏助手类被混淆（`qt0.z`），按特征字符串定位后通过方法签名和调用关系解析
 * 贴文字、贴图片与贴图前准备动画三个方法；任一锚点解析失败整体不安装。
 */
class VoiceAssistRearScreenPinHook : BaseHook() {

    override val key: String = ContentExtensionKeys.XIAOAI_INTEGRATION

    override fun useDexKit(): Boolean = true

    private var helperClass: Class<*>? = null
    private var helperCtor: Constructor<*>? = null
    private var pinTextMethod: Method? = null
    private var pinPrepareMethod: Method? = null
    private var pinImageMethod: Method? = null

    override fun initDexKit(): Boolean {
        val clazz = requiredMember<Class<*>>("rear_helper_class") { bridge ->
            bridge.findClass {
                matcher {
                    usingEqStrings(
                        "RearSmartAssistantHelper",
                        "com.xiaomi.subscreencenter.service.SubScreenService",
                    )
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: rear helper class not found")
        }
        val textMethod = requiredMember<Method>("rear_pin_text") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(clazz)
                    usingStrings("Service not connected, bindService to pin text")
                    paramTypes(String::class.java)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: pinText method not found")
        }
        val imageMethod = requiredMember<Method>("rear_pin_image") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(clazz)
                    usingStrings("Service not connected, bindService to pin image")
                    paramTypes(Uri::class.java)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: pinImage method not found")
        }
        val prepareWindow = requiredMember<Method>("rear_prepare_window") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(clazz)
                    addInvoke(
                        "Lcom/xiaomi/subscreencenter/service/ISubScreen;->preparePinAnimationWindow(Ljava/lang/String;I)V",
                    )
                    paramCount(0)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: prepare window method not found")
        }
        val prepareDescriptor = "L${clazz.name.replace('.', '/')};->${prepareWindow.name}()V"
        val prepareMethod = requiredMember<Method>("rear_pin_prepare") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(clazz)
                    addInvoke(prepareDescriptor)
                    paramCount(0)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: pinPrepare method not found")
        }
        val ctor = runCatching {
            clazz.getDeclaredConstructor().apply { isAccessible = true }
        }.getOrElse { throw IllegalStateException("$tag: rear helper constructor not found", it) }

        listOf(textMethod, imageMethod, prepareMethod).forEach { method ->
            check(
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    !Modifier.isAbstract(method.modifiers) &&
                    !Modifier.isNative(method.modifiers) &&
                    !method.isBridge &&
                    !method.isSynthetic
            ) { "$tag: unexpected rear helper method: $method" }
            method.isAccessible = true
        }
        helperClass = clazz
        helperCtor = ctor
        pinTextMethod = textMethod
        pinPrepareMethod = prepareMethod
        pinImageMethod = imageMethod
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val serviceClass = Reflect.findClassIfExists(
            RearScreenPinProtocol.VOICE_SERVICE_CLASS,
            loader,
        ) ?: throw ClassNotFoundException(RearScreenPinProtocol.VOICE_SERVICE_CLASS)
        val onStartCommand = serviceClass.methodOrNull(
            "onStartCommand",
            Intent::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        ) ?: throw NoSuchMethodException("VoiceService.onStartCommand(Intent, int, int)")
        check(
            onStartCommand.returnType == Int::class.javaPrimitiveType &&
                !Modifier.isStatic(onStartCommand.modifiers) &&
                !Modifier.isAbstract(onStartCommand.modifiers) &&
                !Modifier.isNative(onStartCommand.modifiers)
        ) { "$tag: unexpected VoiceService.onStartCommand signature" }

        safeBefore(onStartCommand, label = "${tag}_onStartCommand") { param ->
            val intent = param.args.getOrNull(0) as? Intent ?: return@safeBefore
            if (intent.action != RearScreenPinProtocol.ACTION) return@safeBefore
            if (HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                when (intent.getStringExtra(RearScreenPinProtocol.EXTRA_TYPE)) {
                    RearScreenPinProtocol.TYPE_TEXT -> handlePinText(intent)
                    RearScreenPinProtocol.TYPE_IMAGE -> handlePinImage(intent)
                }
            }
            param.setResultValue(Service.START_NOT_STICKY)
        }
    }

    private fun handlePinText(intent: Intent) {
        val text = intent.getStringExtra(RearScreenPinProtocol.EXTRA_TEXT)
            ?.takeIf {
                it.isNotBlank() && it.length <= RearScreenPinProtocol.MAX_TEXT_LENGTH
            } ?: return
        runCatching {
            val helper = helperCtor?.newInstance()
                ?: error("rear helper constructor unavailable")
            val method = pinTextMethod ?: error("pinText method unavailable")
            method.invoke(helper, text)
        }.onFailure { HookHelper.log("$tag: pin text failed", it) }
    }

    private fun handlePinImage(intent: Intent) {
        val uri = intent.getParcelableExtra(RearScreenPinProtocol.EXTRA_IMAGE_URI, Uri::class.java)
            ?: return
        runCatching {
            val helper = helperCtor?.newInstance()
                ?: error("rear helper constructor unavailable")
            pinPrepareMethod?.invoke(helper)
            pinImageMethod?.invoke(helper, uri)
        }.onFailure { HookHelper.log("$tag: pin image failed", it) }
    }
}
