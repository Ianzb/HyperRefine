package cn.ianzb.hyperrefine.ui.util

internal fun <T : Any> loadIconOrNull(load: () -> T?): T? = runCatching(load).getOrNull()
