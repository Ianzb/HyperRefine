package cn.ianzb.hyperrefine.hook.passwords

/** 密码管理（`com.miui.passwords`）B3 扩展功能的配置键与目标包名。 */
object PasswordsKeys {

    const val TARGET_PACKAGE = "com.miui.passwords"

    /** 同步动态令牌（TOTP）：把密码本里的 TOTP 四列纳入云同步。 */
    const val TOTP_SYNC = "b3_passwords_totp_sync"
}
