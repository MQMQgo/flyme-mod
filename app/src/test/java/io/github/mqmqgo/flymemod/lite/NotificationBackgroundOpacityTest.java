package io.github.mqmqgo.flymemod.lite;

public final class NotificationBackgroundOpacityTest {
    public static void main(String[] args) {
        for (boolean blur : new boolean[]{false, true}) {
            for (int p = -5; p <= 105; p++) {
                int expected = Math.max(0, Math.min(100, p));
                int glassLight = NotificationBackgroundOpacity.glassColor(p, 100 - p, false);
                int glassDark = NotificationBackgroundOpacity.glassColor(100 - p, p, true);
                assert (glassLight >>> 24) == Math.round(255f * expected / 100f);
                assert (glassDark >>> 24) == (glassLight >>> 24);
                assert (glassLight & 0x00FFFFFF) == 0x00FFFFFF;
                if (expected > 0) assert (glassDark & 0x00FFFFFF) == 0;
                else assert glassLight == glassDark && glassDark != 0;
                int fill = NotificationBackgroundOpacity.color(p, 15, false, blur);
                assert (fill & 0x00FFFFFF) == 0x00FFFFFF : "gray underlay at " + p;
                assert (fill >>> 24) == Math.round(255f * expected / 100f);
                int dark = NotificationBackgroundOpacity.color(70, p, true, blur);
                int gray = 26 + Math.round(229 * expected / 100f);
                assert (dark & 0x00FFFFFF) == (gray << 16 | gray << 8 | gray);
                assert (dark >>> 24) == (blur ? 178 : 255) : "dark theme changed at " + p;
            }
            assert NotificationBackgroundOpacity.color(0, 70, false, blur) == 0x00FFFFFF;
            assert NotificationBackgroundOpacity.color(50, 70, false, blur) == 0x80FFFFFF;
            assert NotificationBackgroundOpacity.color(100, 70, false, blur) == 0xFFFFFFFF;
        }
        System.out.println("PASS: transparent-to-white notification fill and unchanged dark colors");
    }
}
