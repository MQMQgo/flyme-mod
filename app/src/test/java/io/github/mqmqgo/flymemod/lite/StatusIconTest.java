package io.github.mqmqgo.flymemod.lite;

import java.util.HashSet;
import java.util.Set;

public final class StatusIconTest {
    public static void main(String[] args) {
        var keys = new HashSet<String>();
        for (StatusIcon icon : StatusIcon.values()) assert keys.add(icon.key);
        assert keys.equals(Set.of("status_icon_hide_zen", "status_icon_hide_vpn", "status_icon_hide_location",
                "status_icon_hide_cast", "status_icon_hide_hotspot", "status_icon_hide_screen_record",
                "status_icon_hide_camera", "status_icon_hide_microphone", "status_icon_hide_bluetooth"));
        for (String slot : new String[]{"zen", "sleep"}) assert StatusIcon.forSlot(slot, null) == StatusIcon.SLEEP;
        for (String slot : new String[]{"cast", "connected_display"}) assert StatusIcon.forSlot(slot, null) == StatusIcon.CAST;

        for (String slot : new String[]{"bluetooth", "bluetooth_connected", "flyme_bt", "flyme_bt_1"})
            assert StatusIcon.forSlot(slot, "flyme_bt") == StatusIcon.BLUETOOTH;
        assert StatusIcon.forSlot("bluetooth", null) == StatusIcon.BLUETOOTH;
        assert StatusIcon.forSlot("flyme_bt", null) == null;
        for (String slot : new String[]{null, "", "flyme_btn", "wifi", "headset", "battery",
                "bluetoothspeaker", "mobile", "cast_bluetooth", "airplane"})
            assert StatusIcon.forSlot(slot, "flyme_bt") == null;
        for (String slot : new String[]{"hotspot", "vpn", "location", "screen_record", "camera", "microphone"})
            assert StatusIcon.forSlot(slot, "flyme_bt").key.equals("status_icon_hide_" + slot);
        System.out.println("PASS: Bluetooth slot aliases, independent system icons and stable preference keys");
    }
}
