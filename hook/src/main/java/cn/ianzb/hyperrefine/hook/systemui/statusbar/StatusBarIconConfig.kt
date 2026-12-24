package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 单个状态栏组件的持久化配置；字段均带缺省值，旧安装无需迁移。 */
data class StatusBarIconComponentConfig(
    /** 统一显示条件；空串表示旧配置，用 mode/condition/logic 迁移。 */
    val display: String = "",
    val mode: StatusBarIconMode = StatusBarIconMode.SYSTEM,
    val condition: StatusBarIconCondition = StatusBarIconCondition.NONE,
    val logic: StatusBarIconLogic = StatusBarIconLogic.DEFAULT,
    val alarmWithin: Int = 24,
    val fontWeightEnabled: Boolean = false,
    val fontSizeEnabled: Boolean = false,
    val offsetY: Float = 0f,
    val gapStart: Float = 0f,
    val gapEnd: Float = 0f,
    val scale: Float = 1f,
    val alpha: Float = 1f,
    val align: String = "system",
    val fontWeight: Int = 0,
    val fontSize: Float = 0f,
    val speedStyle: String = "system",
    val speedFontSize: Float = 0f,
    val speedRowGap: Float = 0f,
    val speedDualArrowStyle: String = "arrow",
    val speedDualArrowPosition: String = "left",
    val speedDualUploadFirst: Boolean = true,
    val speedUnitStyle: String = "kb_s",
    val speedSlowHide: Boolean = false,
    val speedSlowThreshold: Int = 10,
    val maxNotifications: Int = 3,
    val notificationMultiDot: Boolean = false,
    val standalone: Boolean = false,
    val subscriptSize: Float = MobileTypePolicy.DEFAULT_SUBSCRIPT_SIZE,
    val subscriptDrop: Float = MobileTypePolicy.DEFAULT_SUBSCRIPT_DROP,
    val gaRightMargin: Float = MobileTypePolicy.DEFAULT_GA_RIGHT_MARGIN,
)

data class StatusBarIconSnapshot(
    val enabled: Boolean,
    val order: List<String>,
    private val configs: Map<String, StatusBarIconComponentConfig>,
) {
    fun config(id: String): StatusBarIconComponentConfig =
        configs[id] ?: StatusBarIconComponentConfig()

    /** 统一显示条件，兼容旧版 mode/condition/logic。 */
    fun display(id: String): String = StatusBarIconDisplayPolicy.effectiveDisplay(config(id))
}

/** display 是唯一显示入口；旧 mode 只在 display 为空时生效。 */
internal fun normalizedMode(display: String, storedMode: StatusBarIconMode): StatusBarIconMode =
    when (display) {
        StatusBarIconMode.SYSTEM.value,
        StatusBarIconMode.ALWAYS.value,
        StatusBarIconMode.HIDDEN.value,
        StatusBarIconMode.CC_ONLY_SHOW.value,
        StatusBarIconMode.CC_ONLY_HIDE.value,
        -> StatusBarIconMode.from(display)
        // 条件模式由 evaluator 决定显隐，不再沿用旧的 mode，避免切换条件时残留 always/hidden。
        else -> if (display.startsWith("condition:")) {
            StatusBarIconMode.SYSTEM
        } else {
            storedMode
        }
    }

object StatusBarIconDefaults {
    val rightOrder: List<String> = StatusBarIconRegistry.right.map { it.id }
    val leftOrder: List<String> = StatusBarIconRegistry.left.map { it.id }
}

object StatusBarIconConfigReader {

    /** 只随状态栏图标配置键推进，不受其它功能或移动网络布局偏好变化影响。 */
    private val revisionScope = HookPrefs.revisionScope(prefixes = StatusBarIconKeys.CONFIG_PREFIXES)

    /** 最近一次成功解析所用的作用域代号与快照。 */
    private data class CachedSnapshot(val revision: Long, val snapshot: StatusBarIconSnapshot)

    private var cached: CachedSnapshot? = null

    /** 测试或宿主重载偏好后清空快照缓存。 */
    @Synchronized
    internal fun clearCache() {
        cached = null
    }

    @Synchronized
    fun load(): StatusBarIconSnapshot {
        val revision = revisionScope.get()
        cached?.takeIf { it.revision == revision }?.let { return it.snapshot }
        val source = ValuesSource(HookPrefs.getAll())
        val enabled = source.getBoolean(StatusBarIconKeys.ENABLED, false)
        val order = StatusBarIconConfigParser.parseOrder(source)
        val configs = StatusBarIconRegistry.components.associate { component ->
            component.id to StatusBarIconConfigParser.parseComponent(component.id, source)
        }
        return StatusBarIconSnapshot(enabled, order, configs).also {
            cached = CachedSnapshot(revision, it)
        }
    }

    /** 只读单个组件的显示模式，供隐私指示这类高频同步回调使用。 */
    fun display(id: String): String = load().display(id)

    /** 只读排序，不展开 48 个组件的全部配置；用于每个图标插入时快速求目标位置。 */
    fun loadOrderedIds(): List<String> {
        val snapshot = load()
        if (snapshot.order.isEmpty()) return emptyList()
        return snapshot.reorderableOrder()
    }

    fun loadComponent(id: String): StatusBarIconComponentConfig = load().config(id)

    private class ValuesSource(private val values: Map<String, *>) : StatusBarIconPrefsSource {
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            HookPrefs.getBoolean(values, key, defaultValue)

        override fun getString(key: String, defaultValue: String?): String? =
            HookPrefs.getString(values, key, defaultValue)

        override fun getFloat(key: String, defaultValue: Float): Float =
            HookPrefs.getFloat(values, key, defaultValue)

        override fun getIntFlexible(key: String, defaultValue: Int): Int =
            HookPrefs.getIntFlexible(values, key, defaultValue)
    }
}

/** 顺序配置只对 slot 型系统图标生效；独立 View 组件由 SystemUI 固定位置。 */
fun StatusBarIconSnapshot.reorderableOrder(): List<String> {
    val seen = HashSet<String>()
    val result = ArrayList<String>()
    order.forEach { id ->
        val component = StatusBarIconRegistry.byId(id) ?: return@forEach
        if (component.reorderable && seen.add(id)) result += id
    }
    if (result.isNotEmpty()) {
        val mobileType = StatusBarIconRegistry.MOBILE_TYPE
        val component = StatusBarIconRegistry.byId(mobileType)
        if (component?.reorderable == true && seen.add(mobileType)) {
            // 旧顺序没有独立类型项：默认放在移动网络之后，避免升级后被丢到列表末尾。
            val mobileIndex = result.indexOf(StatusBarIconRegistry.MOBILE)
            result.add(if (mobileIndex >= 0) mobileIndex + 1 else result.size, mobileType)
        }
    }
    StatusBarIconDefaults.rightOrder.forEach { id ->
        val component = StatusBarIconRegistry.byId(id) ?: return@forEach
        if (component.reorderable && seen.add(id)) result += id
    }
    return result
}
