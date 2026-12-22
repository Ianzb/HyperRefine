package cn.ianzb.hyperrefine.hook.milink

/**
 * 投屏文件路径判定。
 *
 * 仅精确匹配 `com.milink.service` 目录或其子路径，避免波及名称前缀相同的其它目录。
 */
object HpplayPathPolicy {

    private const val TARGET_DIR = "com.milink.service"
    private const val REDIRECT_DIR = "MIUI"

    /** `makeDir` 的目标路径是否位于外部存储的互传目录内。 */
    fun shouldBlockMakeDir(path: String?, targetRoot: String): Boolean {
        if (path == null) return false
        val root = targetRoot.trimEnd('/', '\\')
        if (root.isEmpty()) return false
        return path == root || path.startsWith("$root/") || path.startsWith("$root\\")
    }

    /** 将指向互传目录的相对路径重定向到 `MIUI/` 下；不匹配时返回 null。 */
    fun redirectSplicingPath(path: String?, separator: String = "/"): String? {
        if (path == null) return null
        val isTarget = path == TARGET_DIR ||
            path.startsWith("$TARGET_DIR/") ||
            path.startsWith("$TARGET_DIR\\")
        return if (isTarget) "$REDIRECT_DIR$separator$path" else null
    }
}
