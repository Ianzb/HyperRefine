/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: pure Kotlin rules deciding which native status bar slot icons are covered by
 * the capsule, shared by the host coordinator and JVM tests.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import java.util.Locale

/** 原生状态栏图标槽位与胶囊显示项之间的覆盖关系。 */
object CapsuleSlotPolicy {

    /** 信号点阵与 VPN 在胶囊内固定呈现，原生图标始终由胶囊接管。 */
    fun isAlwaysCoveredSlot(slot: String?): Boolean {
        val lower = normalize(slot) ?: return false
        if (lower.contains('.') || lower.contains('/')) return false
        return lower == "vpn" ||
            lower == "nosim" ||
            lower == "no_sim" ||
            lower == "mobile" ||
            lower == "mobile2" ||
            lower == "mobile_2" ||
            lower.startsWith("mobile_") ||
            lower.endsWith("_mobile") ||
            lower == "stacked" ||
            lower.startsWith("stacked_")
    }

    /**
     * 原生槽位 [slot] 是否应被隐藏：
     * - 未启用胶囊时一律不隐藏；
     * - 信号 / VPN / 无 SIM 固定隐藏；
     * - 其余可选图标仅在当前样式已把对应槽位纳入胶囊（胶囊样式显示项或圆环中心项）时隐藏。
     */
    fun shouldHideSlot(slot: String?, cfg: CapsuleConfig): Boolean {
        if (!cfg.enabled) return false
        val lower = normalize(slot) ?: return false
        if (isAlwaysCoveredSlot(lower)) return true
        val targetSlot = when {
            lower == "wifi" || lower == "slave_wifi" || lower == "wifi_slave" ||
                lower == "dual_wifi" || lower.endsWith("_wifi") || lower.startsWith("wifi_") ->
                CapsuleBarKeys.SLOT_NET
            lower == "bluetooth" || lower == "bt" || lower == "bluetooth_handsfree_battery" ||
                lower == "headset" -> CapsuleBarKeys.SLOT_BLUETOOTH
            lower == "nfc" || lower == "nfc_on" || lower == "nfcs" -> CapsuleBarKeys.SLOT_NFC
            lower == "volume" || lower == "mute" || lower == "vibrate" || lower == "silent" ||
                lower == "ringer" -> CapsuleBarKeys.SLOT_RINGER
            lower == "alarm_clock" || lower == "alarm" -> CapsuleBarKeys.SLOT_ALARM
            lower == "location" || lower == "gps" || lower == "gnss" || lower == "lbs" ||
                lower == "location_active" || lower == "location_service" ||
                lower.startsWith("location_") || lower.endsWith("_location") ||
                lower.contains("gps") -> CapsuleBarKeys.SLOT_LOCATION
            lower == "zen" || lower == "dnd" || lower == "do_not_disturb" -> CapsuleBarKeys.SLOT_DND
            lower == "hotspot" || lower == "wifi_ap" -> CapsuleBarKeys.SLOT_HOTSPOT
            lower == "airplane" || lower == "flight" || lower == "flight_mode" ->
                CapsuleBarKeys.SLOT_AIRPLANE
            lower == "networkspeed" || lower == "network_speed" || lower == "netspeed" ||
                lower == "net_speed" || lower == "speed" || lower == "traffic" ->
                CapsuleBarKeys.SLOT_NET_SPEED
            else -> return false
        }
        return isSlotEnabledInCapsule(targetSlot, cfg)
    }

    fun isSlotEnabledInCapsule(slotId: String, cfg: CapsuleConfig): Boolean {
        if (cfg.style == CapsuleBarKeys.STYLE_RING) {
            return slotId == cfg.ringCenterItem
        }
        return CapsuleBarKeys.parseCapsuleItems(cfg.capsuleItems, cfg.capsuleMaxItems).contains(slotId)
    }

    private fun normalize(slot: String?): String? {
        val value = slot?.trim()?.lowercase(Locale.US) ?: return null
        return value.ifEmpty { null }
    }
}
