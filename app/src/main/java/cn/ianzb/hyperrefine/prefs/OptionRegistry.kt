package cn.ianzb.hyperrefine.prefs

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue

/**
 * 全局配置项注册表。用于全局搜索、依赖解析与状态展示。
 */
object OptionRegistry {

    private val options = mutableStateMapOf<String, OptionSpec>()
    private var versionState by mutableIntStateOf(0)

    /** 注册内容变化版本：供搜索候选缓存判断是否需要重建。 */
    val version: Int get() = versionState

    fun register(spec: OptionSpec) {
        var changed = false
        flatten(spec).forEach { item ->
            if (options[item.key] != item) {
                options[item.key] = item
                changed = true
            }
        }
        if (changed) versionState++
    }

    fun registerAll(specs: List<OptionSpec>) {
        var changed = false
        specs.forEach { spec ->
            flatten(spec).forEach { item ->
                if (options[item.key] != item) {
                    options[item.key] = item
                    changed = true
                }
            }
        }
        if (changed) versionState++
    }

    private fun flatten(spec: OptionSpec): List<OptionSpec> =
        listOf(spec) + spec.groupSpecs.flatMap(::flatten)

    fun all(): List<OptionSpec> = options.values.toList()

    fun find(key: String): OptionSpec? = options[key]

    fun search(context: Context, query: String): List<OptionSpec> {
        val keyword = query.trim().lowercase()
        if (keyword.isEmpty()) return emptyList()
        return all().filter { spec ->
            val title = context.getString(spec.titleRes).lowercase()
            val summary = if (spec.summaryRes != 0) context.getString(spec.summaryRes).lowercase() else ""
            title.contains(keyword) || summary.contains(keyword)
        }
    }
}
