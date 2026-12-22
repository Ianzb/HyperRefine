package cn.ianzb.hyperrefine.hook.fido

/** 通行密钥服务（`com.fido.asm`）B3 扩展功能的配置键与目标包名。 */
object FidoKeys {

    const val TARGET_PACKAGE = "com.fido.asm"

    /** 解锁通行密钥：放行非白名单应用的通行密钥创建与登录流程。 */
    const val UNLOCK_PASSKEYS = "b3_fido_unlock_passkeys"
}
