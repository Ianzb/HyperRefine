package cn.ianzb.hyperrefine.ui.component.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.ProvidableCompositionLocal

/**
 * 全局搜索的展开状态。
 *
 * 搜索界面（[AppSearchOverlay]）由主界面容器统一承载：底部玻璃底栏的搜索按钮、主页面顶栏的
 * 搜索按钮共用同一个状态。从搜索结果进入目标页后搜索会话保持展开，返回时原样恢复关键词与滚动位置。
 */
@Stable
class AppSearchState(initialExpanded: Boolean = false) {

    var expanded by mutableStateOf(initialExpanded)
        private set

    fun open() {
        expanded = true
    }

    fun close() {
        expanded = false
    }
}

@Composable
fun rememberAppSearchState(): AppSearchState = rememberSaveable(
    saver = Saver(
        save = { it.expanded },
        restore = { AppSearchState(it) },
    ),
) {
    AppSearchState()
}

/**
 * 当前页面是否处于「可唤起全局搜索」的容器内。
 *
 * `null` 表示该页面不提供搜索入口（例如未接入搜索的二级页面 Activity），
 * 此时 `AppPageScaffold` 不会在顶栏渲染搜索按钮。
 */
val LocalAppSearchState: ProvidableCompositionLocal<AppSearchState?> = staticCompositionLocalOf { null }

/** [LocalAppSearchState] 的便捷读取：返回唤起搜索的可调用对象，不可用时为 null。 */
@Composable
fun rememberAppSearchOpen(): (() -> Unit)? {
    val state = LocalAppSearchState.current ?: return null
    return state::open
}
