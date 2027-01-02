/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: pure tile list contract shared by the SystemUI bridge and the in-app picker.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import java.util.Locale

/** 胶囊快捷磁贴选择器的受限广播契约与纯数据逻辑（可被 Hook 单测直接覆盖）。 */
object CapsuleTileContract {

    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"
    const val TARGET_PACKAGE = "com.android.systemui"

    const val ACTION_REQUEST_TILES = "cn.ianzb.hyperrefine.action.CAPSULE_REQUEST_TILES"
    const val ACTION_TILES_RESULT = "cn.ianzb.hyperrefine.action.CAPSULE_TILES_RESULT"

    const val EXTRA_TILE_SPECS = "tile_specs"
    const val EXTRA_TILE_LABELS = "tile_labels"
    const val EXTRA_TILE_CLASSES = "tile_classes"
    const val EXTRA_SOURCE_PACKAGE = "source_package"

    const val SYSUI_QS_TILES_SETTING = "sysui_qs_tiles"

    private const val MAX_TILE_SPEC_LENGTH = 256
    private const val MAX_TILE_ENTRIES = 512

    private val OFFICIAL_TILE_SPECS: Map<String, String> = mapOf(
        CapsuleBarKeys.ACTION_MOBILE_DATA to "cell",
        CapsuleBarKeys.ACTION_POWER_SAVE to "batterysaver",
        CapsuleBarKeys.ACTION_WIFI to "wifi",
        CapsuleBarKeys.ACTION_BLUETOOTH to "bt",
        CapsuleBarKeys.ACTION_FLASHLIGHT to "flashlight",
        CapsuleBarKeys.ACTION_AUTO_ROTATE to "rotation",
        CapsuleBarKeys.ACTION_DND to "quietmode",
        CapsuleBarKeys.ACTION_AIRPLANE to "airplane",
    )

    /** 固定开关动作对应的官方控制中心磁贴 Spec；无对应磁贴时返回 null。 */
    fun officialTileSpec(action: String?): String? = OFFICIAL_TILE_SPECS[action]

    /** 该动作是否应优先走控制中心活体磁贴的官方点击路径。 */
    fun usesOfficialTile(action: String?): Boolean =
        action == CapsuleBarKeys.ACTION_QS_TILE || OFFICIAL_TILE_SPECS.containsKey(action)

    /** 兼容旧签名：未包含双击手势。 */
    fun needsTileBridge(enabled: Boolean, tapAction: String?, longPressAction: String?): Boolean =
        needsTileBridge(enabled, tapAction, null, longPressAction)

    /** 启用胶囊且任一手势需要活体磁贴（固定开关官方路径或指定快捷磁贴）时缓存磁贴。 */
    fun needsTileBridge(
        enabled: Boolean,
        tapAction: String?,
        doubleTapAction: String?,
        longPressAction: String?,
    ): Boolean = enabled && (
        usesOfficialTile(tapAction) ||
            usesOfficialTile(doubleTapAction) ||
            usesOfficialTile(longPressAction)
        )

    /** 兼容旧签名：未包含双击手势。 */
    fun needsTilePicker(enabled: Boolean, tapAction: String?, longPressAction: String?): Boolean =
        needsTilePicker(enabled, tapAction, null, longPressAction)

    /** 只有配置了用户指定快捷磁贴手势时才需要列表选择器广播接收器。 */
    fun needsTilePicker(
        enabled: Boolean,
        tapAction: String?,
        doubleTapAction: String?,
        longPressAction: String?,
    ): Boolean = enabled && (
        tapAction == CapsuleBarKeys.ACTION_QS_TILE ||
            doubleTapAction == CapsuleBarKeys.ACTION_QS_TILE ||
            longPressAction == CapsuleBarKeys.ACTION_QS_TILE
        )

    /** `custom(pkg/.Class)` 形态的规格生成占位文案；其他形态原样返回。 */
    fun fallbackLabel(spec: String): String {
        if (spec.startsWith("custom(") && spec.endsWith(")")) {
            val inner = spec.substring(7, spec.length - 1)
            val slash = inner.lastIndexOf('/')
            if (slash >= 0 && slash + 1 < inner.length) {
                return inner.substring(slash + 1).replace(".", "")
            }
        }
        return spec
    }

    /**
     * 合并 SystemUI 活体磁贴与 `sysui_qs_tiles` 兜底列表：活体在前，规格去重，标签缺失时用占位文案。
     */
    fun buildTileReplyEntries(
        liveEntries: List<CapsuleTileBridge.TileEntry>,
        rawSysuiTiles: String?,
    ): List<CapsuleTileBridge.TileEntry> {
        val out = ArrayList<CapsuleTileBridge.TileEntry>()
        val seen = HashSet<String>()

        fun add(rawSpec: String?, rawLabel: String?, rawClass: String?) {
            val spec = rawSpec?.trim().orEmpty()
            if (spec.isEmpty() || spec.length > MAX_TILE_SPEC_LENGTH || !seen.add(spec)) return
            val label = rawLabel?.trim().orEmpty().ifEmpty { fallbackLabel(spec) }
            out.add(CapsuleTileBridge.TileEntry(spec, label, rawClass?.trim().orEmpty()))
        }

        for (entry in liveEntries) add(entry.spec, entry.label, entry.className)
        rawSysuiTiles?.split(',')?.forEach { add(it, null, null) }
        return out
    }

    /** 从广播数组还原磁贴列表（保持索引对应并按规格去重）。 */
    fun buildEntriesFromExtras(
        specs: List<String>?,
        labels: List<String>?,
        classes: List<String>?,
    ): List<CapsuleTileBridge.TileEntry> {
        val out = ArrayList<CapsuleTileBridge.TileEntry>()
        if (specs == null || specs.size > MAX_TILE_ENTRIES) return out
        val seen = HashSet<String>()
        specs?.forEachIndexed { index, rawSpec ->
            val spec = rawSpec.trim()
            if (spec.isEmpty() || spec.length > MAX_TILE_SPEC_LENGTH || !seen.add(spec)) {
                return@forEachIndexed
            }
            val label = labels?.getOrNull(index)?.trim().orEmpty().ifEmpty { fallbackLabel(spec) }
            val cls = classes?.getOrNull(index)?.trim().orEmpty()
            out.add(CapsuleTileBridge.TileEntry(spec, label, cls))
        }
        return out
    }

    /** 选择器搜索：忽略大小写匹配名称、Spec 或类名；空查询返回全部。 */
    fun filterTileEntries(
        entries: List<CapsuleTileBridge.TileEntry>,
        query: String,
    ): List<CapsuleTileBridge.TileEntry> {
        val lowerQuery = query.trim().lowercase(Locale.US)
        if (lowerQuery.isEmpty()) return entries
        return entries.filter { entry ->
            entry.spec.lowercase(Locale.US).contains(lowerQuery) ||
                entry.label.lowercase(Locale.US).contains(lowerQuery) ||
                entry.className.lowercase(Locale.US).contains(lowerQuery)
        }
    }

    /**
     * 校验跨进程广播来源：必须由系统解析出的 UID 拥有 [expectedPackage]；
     * UID / 包名不可用时直接拒绝，不采信广播自带的来源声明。
     * 若发送方附带 [declaredSource]，其值也必须与 [expectedPackage] 一致。
     */
    fun isTrustedSender(
        senderUid: Int,
        senderPackages: List<String>?,
        expectedPackage: String,
        declaredSource: String?,
    ): Boolean {
        if (senderUid < 0 || senderPackages == null) return false
        val packages = senderPackages
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (packages.isEmpty() || expectedPackage !in packages) return false
        val declared = declaredSource?.trim()
        if (!declared.isNullOrEmpty() && declared != expectedPackage) return false
        return true
    }
}
