package io.github.mqmqgo.flymemod.lite;

import java.util.HashMap;
import java.util.Map;

/** Stable preference keys and the SystemUI slots they control, shared by settings and hooks. */
enum StatusIcon {
    SLEEP("status_icon_hide_zen", "zen", "sleep"),
    VPN("status_icon_hide_vpn", "vpn"),
    LOCATION("status_icon_hide_location", "location"),
    CAST("status_icon_hide_cast", "cast", "connected_display"),
    HOTSPOT("status_icon_hide_hotspot", "hotspot"),
    SCREEN_RECORD("status_icon_hide_screen_record", "screen_record"),
    CAMERA("status_icon_hide_camera", "camera"),
    MICROPHONE("status_icon_hide_microphone", "microphone"),
    BLUETOOTH("status_icon_hide_bluetooth", "bluetooth");

    private static final Map<String, StatusIcon> SLOTS = new HashMap<>();
    static {
        for (StatusIcon icon : values()) {
            for (String slot : icon.slots) SLOTS.put(slot, icon);
        }
    }

    final String key;
    private final String[] slots;

    StatusIcon(String key, String... slots) {
        this.key = key;
        this.slots = slots;
    }

    static StatusIcon forSlot(String slot, String bluetoothSlot) {
        if (slot == null || slot.isEmpty()) return null;
        StatusIcon known = SLOTS.get(slot);
        if (known != null) return known;
        if (slot.startsWith("bluetooth_")) return BLUETOOTH;
        // Flyme may resolve the Bluetooth slot from a ROM-specific string resource.
        if (bluetoothSlot != null && !bluetoothSlot.isEmpty() && slot.startsWith(bluetoothSlot)
                && (slot.length() == bluetoothSlot.length() || slot.charAt(bluetoothSlot.length()) == '_'))
            return BLUETOOTH;
        return null;
    }
}
