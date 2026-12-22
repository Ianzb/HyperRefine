package cn.ianzb.hyperrefine.hook.creation

object CreationTabletPolicy {

    /** 仅接受 `miui.os.Build` 上公开的静态 boolean 字段。 */
    fun isValidTabletField(isStatic: Boolean, isPublic: Boolean, isBoolean: Boolean): Boolean =
        isStatic && isPublic && isBoolean
}
