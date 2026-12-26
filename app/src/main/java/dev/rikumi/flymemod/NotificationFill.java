package dev.rikumi.flymemod;

/** One snapshot for the notification backgrounds, stack previews and contour button. */
final class NotificationFill {
    static final NotificationFill NATIVE = new NotificationFill(false, false, false,
            ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT_DEFAULT,
            ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT);

    final boolean glass;
    // Keep the user's existing foreground preference independent of the glass tint.
    final boolean lightEnabled;
    private final boolean darkEnabled;
    private final int dayColor, nightBlurColor, nightSolidColor;

    private NotificationFill(boolean glass, boolean lightEnabled, boolean darkEnabled, int light, int dark) {
        this.glass = glass;
        this.lightEnabled = lightEnabled;
        this.darkEnabled = darkEnabled;
        dayColor = glass ? NotificationBackgroundOpacity.glassColor(light, dark, false)
                : NotificationBackgroundOpacity.color(light, dark, false, true);
        nightBlurColor = glass ? NotificationBackgroundOpacity.glassColor(light, dark, true)
                : NotificationBackgroundOpacity.color(light, dark, true, true);
        nightSolidColor = glass ? nightBlurColor : NotificationBackgroundOpacity.color(light, dark, true, false);
    }

    static NotificationFill from(SettingsSnapshot settings) {
        boolean glass = settings.enabled(ModuleSettings.NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS);
        boolean legacy = settings.enabled(ModuleSettings.NOTIFICATION_LIGHT);
        int opacity = settings.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY, ModuleSettings.LIGHT_OPACITY_DEFAULT);
        return new NotificationFill(glass,
                settings.enabled(ModuleSettings.NOTIFICATION_LIGHT_MODE_ENABLED, legacy),
                settings.enabled(ModuleSettings.NOTIFICATION_DARK_MODE_ENABLED, legacy),
                glass ? settings.get(ModuleSettings.NOTIFICATION_GLASS_WHITE, LiquidGlass.WHITE_DEFAULT)
                        : settings.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT,
                                LightBackgroundOpacity.effective(opacity, false)),
                glass ? settings.get(ModuleSettings.NOTIFICATION_GLASS_BLACK, LiquidGlass.BLACK_DEFAULT)
                        : settings.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK,
                                LightBackgroundOpacity.effective(opacity, true)));
    }

    boolean enabled(boolean night) {
        return glass || (night ? darkEnabled : lightEnabled);
    }

    int color(boolean night, boolean blur) {
        if (!night) return dayColor;
        return blur ? nightBlurColor : nightSolidColor;
    }
}
