package dev.rikumi.flymemod;

/** Color of the card fill. Flyme animates the opacity of the whole card separately. */
final class NotificationBackgroundOpacity {
    static int clamp(int value) { return Math.max(0, Math.min(100, value)); }

    static int color(int light, int dark, boolean night, boolean blur) {
        if (!night) {
            // Keep the white RGB even at 0%, so a transparent tint isn't a "no tint" sentinel.
            int alpha = (clamp(light) * 255 + 50) / 100;
            return (alpha << 24) | 0x00FFFFFF;
        }
        // The dark-mode slider still controls brightness at Flyme's normal opacity.
        int channel = 0x1A + Math.round((0xFF - 0x1A) * clamp(dark) / 100f);
        return (blur ? 0xB2000000 : 0xFF000000) | (channel * 0x010101);
    }

    private NotificationBackgroundOpacity() {}
}
