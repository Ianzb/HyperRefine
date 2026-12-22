package cn.ianzb.hyperrefine.hook.downloads

object XlDownloadPolicy {
    const val BLOCKED_SEGMENT = ".xlDownload"

    fun shouldBlock(path: String?): Boolean = path?.contains(BLOCKED_SEGMENT) == true
}
