package cn.ianzb.hyperrefine.hook.creation

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.passkey.UnsafeField
import java.lang.reflect.Modifier

/**
 * 解除小米创作手机端限制：将 `miui.os.Build.IS_TABLET` 置为 `true`，让应用按平板形态运行。
 *
 * 字段缺失、类型不符或写入失败时安装失败，保持应用原有判定。
 */
class CreationUnlockPhoneHook : BaseHook() {

    override val key: String = CreationKeys.UNLOCK_PHONE

    override fun init() {
        val loader = target.classLoader ?: Thread.currentThread().contextClassLoader
            ?: ClassLoader.getSystemClassLoader()
        val buildClass = Class.forName(BUILD_CLASS, true, loader)
        val tabletField = buildClass.getDeclaredField(TABLET_FIELD)
        check(
            CreationTabletPolicy.isValidTabletField(
                isStatic = Modifier.isStatic(tabletField.modifiers),
                isPublic = Modifier.isPublic(tabletField.modifiers),
                isBoolean = tabletField.type == Boolean::class.javaPrimitiveType,
            )
        ) { "$tag: unexpected $BUILD_CLASS.$TABLET_FIELD field" }

        check(UnsafeField.setBoolean(tabletField, null, true)) {
            "$tag: failed to set $BUILD_CLASS.$TABLET_FIELD"
        }
    }

    private companion object {
        const val BUILD_CLASS = "miui.os.Build"
        const val TABLET_FIELD = "IS_TABLET"
    }
}
