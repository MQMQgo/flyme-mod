package io.github.mqmqgo.flymemod.lite;

/** Color of the card fill. Flyme animates the opacity of the whole card separately. */
final class NotificationBackgroundOpacity {
    static int clamp(int value) { return Math.max(0, Math.min(100, value)); }

    static int glassColor(int white, int black, boolean night) {
        int alpha = (clamp(night ? black : white) * 255 + 50) / 100;
        // A zero ARGB word can request the native tint. Use transparent white at
        // either zero endpoint, without changing the opacity of the whole card.
        return (alpha << 24) | (night && alpha > 0 ? 0 : 0x00FFFFFF);
    }

    static int color(int light, int dark, boolean night, boolean blur) {
        if (!night) return glassColor(light, 0, false);
        // The dark-mode slider still controls brightness at Flyme's normal opacity.
        int channel = 0x1A + Math.round((0xFF - 0x1A) * clamp(dark) / 100f);
        return (blur ? 0xB2000000 : 0xFF000000) | (channel * 0x010101);
    }

    private NotificationBackgroundOpacity() {}
}
