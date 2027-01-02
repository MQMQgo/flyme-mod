package io.github.mqmqgo.flymemod.lite;

/** Keep both sets of optics and tints in the same snapshot for a heads-up to shade transition. */
final class NotificationFill {
    static final NotificationFill NATIVE = new NotificationFill(false, false,
            ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT_DEFAULT,
            ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT);

    final boolean glass;
    final int shadeFlags, popupFlags;
    // Keep the user's existing foreground preference independent of the glass tint.
    final boolean lightEnabled;
    private final boolean darkEnabled;
    private final int dayColor, nightBlurColor, nightSolidColor, popupDayColor, popupNightColor;

    private NotificationFill(boolean lightEnabled, boolean darkEnabled, int light, int dark) {
        glass = false;
        shadeFlags = popupFlags = LiquidGlass.OFF;
        this.lightEnabled = lightEnabled;
        this.darkEnabled = darkEnabled;
        dayColor = NotificationBackgroundOpacity.color(light, dark, false, true);
        nightBlurColor = NotificationBackgroundOpacity.color(light, dark, true, true);
        nightSolidColor = NotificationBackgroundOpacity.color(light, dark, true, false);
        popupDayColor = dayColor;
        popupNightColor = nightBlurColor;
    }

    private NotificationFill(boolean lightEnabled, boolean darkEnabled, SettingsSnapshot settings) {
        glass = true;
        this.lightEnabled = lightEnabled;
        this.darkEnabled = darkEnabled;
        shadeFlags = NotificationGlassProfile.SHADE.flags(settings);
        popupFlags = NotificationGlassProfile.POPUP.flags(settings);
        dayColor = NotificationGlassProfile.SHADE.color(settings, false);
        nightBlurColor = nightSolidColor = NotificationGlassProfile.SHADE.color(settings, true);
        popupDayColor = NotificationGlassProfile.POPUP.color(settings, false);
        popupNightColor = NotificationGlassProfile.POPUP.color(settings, true);
    }

    static NotificationFill from(SettingsSnapshot settings) {
        boolean legacy = settings.enabled(ModuleSettings.NOTIFICATION_LIGHT);
        boolean light = settings.enabled(ModuleSettings.NOTIFICATION_LIGHT_MODE_ENABLED, legacy);
        boolean dark = settings.enabled(ModuleSettings.NOTIFICATION_DARK_MODE_ENABLED, legacy);
        if (settings.enabled(ModuleSettings.NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS)) {
            return new NotificationFill(light, dark, settings);
        }
        int opacity = settings.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY, ModuleSettings.LIGHT_OPACITY_DEFAULT);
        return new NotificationFill(light, dark,
                settings.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT, LightBackgroundOpacity.effective(opacity, false)),
                settings.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK, LightBackgroundOpacity.effective(opacity, true)));
    }

    boolean enabled(boolean night) {
        return glass || (night ? darkEnabled : lightEnabled);
    }

    int color(boolean night, boolean blur) {
        return color(night, blur, false);
    }

    int color(boolean night, boolean blur, boolean popup) {
        if (glass && popup) return night ? popupNightColor : popupDayColor;
        if (!night) return dayColor;
        return blur ? nightBlurColor : nightSolidColor;
    }
}
