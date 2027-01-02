/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: Java-friendly view spec mapping to CapsuleBarKeys and CapsuleColorUtils.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule;

import java.util.List;

/** 供 Java 绘制视图使用的常量与配置归一化入口，单一来源仍是 {@link CapsuleBarKeys}。 */
final class CapsuleViewSpec {

    private CapsuleViewSpec() {}

    static final String STYLE_CAPSULE = CapsuleBarKeys.STYLE_CAPSULE;
    static final String STYLE_RING = CapsuleBarKeys.STYLE_RING;
    static final String COLOR_MODE_MONET = CapsuleBarKeys.COLOR_MODE_MONET;
    static final String COLOR_MODE_PIXEL_MONET = CapsuleBarKeys.COLOR_MODE_PIXEL_MONET;
    static final String COLOR_MODE_CUSTOM = CapsuleBarKeys.COLOR_MODE_CUSTOM;
    static final String COLOR_MODE_OFF = CapsuleBarKeys.COLOR_MODE_OFF;
    static final String CELL_DISPLAY_ICON = CapsuleBarKeys.CELL_DISPLAY_ICON;
    static final String CELL_DISPLAY_GEN = CapsuleBarKeys.CELL_DISPLAY_GEN;
    static final String RING_SHAPE_OPEN = CapsuleBarKeys.RING_SHAPE_OPEN;
    static final String RING_SHAPE_ROUND = CapsuleBarKeys.RING_SHAPE_ROUND;
    static final String RING_BOLT_TOP = CapsuleBarKeys.RING_BOLT_TOP;
    static final String RING_BOLT_LEFT = CapsuleBarKeys.RING_BOLT_LEFT;
    static final String RING_BOLT_RIGHT = CapsuleBarKeys.RING_BOLT_RIGHT;
    static final String RING_OUTER_INFO_NONE = CapsuleBarKeys.RING_OUTER_INFO_NONE;
    static final String RING_OUTER_INFO_POWER_TEMP = CapsuleBarKeys.RING_OUTER_INFO_POWER_TEMP;
    static final String RING_OUTER_INFO_BATT_POWER = CapsuleBarKeys.RING_OUTER_INFO_BATT_POWER;
    static final String RING_OUTER_INFO_POWER = CapsuleBarKeys.RING_OUTER_INFO_POWER;
    static final String RING_OUTER_INFO_TEMP = CapsuleBarKeys.RING_OUTER_INFO_TEMP;
    static final String RING_OUTER_SIDE_LEFT = CapsuleBarKeys.RING_OUTER_SIDE_LEFT;
    static final String RING_OUTER_SIDE_RIGHT = CapsuleBarKeys.RING_OUTER_SIDE_RIGHT;

    static final String SLOT_NET = CapsuleBarKeys.SLOT_NET;
    static final String SLOT_BATTERY = CapsuleBarKeys.SLOT_BATTERY;
    static final String SLOT_BLUETOOTH = CapsuleBarKeys.SLOT_BLUETOOTH;
    static final String SLOT_NFC = CapsuleBarKeys.SLOT_NFC;
    static final String SLOT_WATTAGE = CapsuleBarKeys.SLOT_WATTAGE;
    static final String SLOT_RINGER = CapsuleBarKeys.SLOT_RINGER;
    static final String SLOT_ALARM = CapsuleBarKeys.SLOT_ALARM;
    static final String SLOT_LOCATION = CapsuleBarKeys.SLOT_LOCATION;
    static final String SLOT_DND = CapsuleBarKeys.SLOT_DND;
    static final String SLOT_HOTSPOT = CapsuleBarKeys.SLOT_HOTSPOT;
    static final String SLOT_TEMP = CapsuleBarKeys.SLOT_TEMP;
    static final String SLOT_AIRPLANE = CapsuleBarKeys.SLOT_AIRPLANE;
    static final String SLOT_NET_SPEED = CapsuleBarKeys.SLOT_NET_SPEED;
    static final String SLOT_NONE = CapsuleBarKeys.SLOT_NONE;

    static final String DEFAULT_CAPSULE_ITEMS = CapsuleBarKeys.DEFAULT_CAPSULE_ITEMS;
    static final int DEFAULT_CAPSULE_MAX_ITEMS = CapsuleBarKeys.DEFAULT_CAPSULE_MAX_ITEMS;
    static final String DEFAULT_RING_CENTER_ITEM = CapsuleBarKeys.DEFAULT_RING_CENTER_ITEM;
    static final int DEFAULT_LOW_BATT_THRESHOLD = CapsuleBarKeys.DEFAULT_LOW_BATT_THRESHOLD;
    static final int DEFAULT_FONT_WEIGHT = CapsuleBarKeys.DEFAULT_FONT_WEIGHT;
    static final int DEFAULT_CAPSULE_FILL_ALPHA = CapsuleBarKeys.DEFAULT_FILL_ALPHA;
    static final int DEFAULT_CAPSULE_FILL_COLOR = parseColor(CapsuleBarKeys.DEFAULT_FILL_COLOR);

    static final int DEFAULT_CUSTOM_CHARGE_COLOR = parseColor(CapsuleBarKeys.DEFAULT_CUSTOM_CHARGE_COLOR);
    static final int DEFAULT_CUSTOM_FAST_CHARGE_COLOR = parseColor(CapsuleBarKeys.DEFAULT_CUSTOM_FAST_CHARGE_COLOR);
    static final int DEFAULT_CUSTOM_LOW_BATT_COLOR = parseColor(CapsuleBarKeys.DEFAULT_CUSTOM_LOW_BATT_COLOR);
    static final int DEFAULT_CUSTOM_POWER_SAVE_COLOR = parseColor(CapsuleBarKeys.DEFAULT_CUSTOM_POWER_SAVE_COLOR);
    static final int DEFAULT_CUSTOM_VPN_COLOR = parseColor(CapsuleBarKeys.DEFAULT_CUSTOM_VPN_COLOR);

    private static int parseColor(String hex) {
        Integer parsed = CapsuleColorUtils.INSTANCE.parse(hex);
        return parsed != null ? parsed : 0;
    }

    static int clampScale(int value) {
        return CapsuleBarKeys.INSTANCE.clampScale(value);
    }

    static int clampContentScale(int value) {
        return CapsuleBarKeys.INSTANCE.clampContentScale(value);
    }

    static int clampFontWeight(int value) {
        return CapsuleBarKeys.INSTANCE.clampFontWeight(value);
    }

    static int clampOffsetX(int value) {
        return CapsuleBarKeys.INSTANCE.clampOffsetX(value);
    }

    static int clampOffsetY(int value) {
        return CapsuleBarKeys.INSTANCE.clampOffsetY(value);
    }

    static int clampInnerGap(int value) {
        return CapsuleBarKeys.INSTANCE.clampInnerGap(value);
    }

    static int effectiveInnerGapDp(int value) {
        return CapsuleBarKeys.INSTANCE.effectiveInnerGapDp(value);
    }

    static int clampFillAlpha(int value) {
        return CapsuleBarKeys.INSTANCE.clampFillAlpha(value);
    }

    static int clampMaxItems(int value) {
        return CapsuleBarKeys.INSTANCE.clampMaxItems(value);
    }

    static List<String> parseCapsuleItems(String raw, int maxItems) {
        return CapsuleBarKeys.INSTANCE.parseCapsuleItems(raw, maxItems);
    }

    static String joinCapsuleItems(List<String> items) {
        return CapsuleBarKeys.INSTANCE.joinCapsuleItems(items);
    }
}
