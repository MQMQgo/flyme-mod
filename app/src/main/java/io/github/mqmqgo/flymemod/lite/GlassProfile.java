package io.github.mqmqgo.flymemod.lite;

import android.content.SharedPreferences;
import java.util.Map;

/** One set of keys and ranges for the form, provider and SystemUI. */
record GlassProfile(String blur, String refraction, String frostEnabled, String frost,
                    String white, String black, int defaultFrost) {
    static final GlassProfile TILE = new GlassProfile(
            ModuleSettings.TILE_GLASS_BLUR_DP, ModuleSettings.TILE_GLASS_REFRACTION,
            ModuleSettings.TILE_GLASS_FROST_ENABLED, ModuleSettings.TILE_GLASS_FROST,
            ModuleSettings.TILE_GLASS_WHITE, ModuleSettings.TILE_GLASS_BLACK,
            LiquidGlass.SHADE_FROST_DEFAULT);
    static final GlassProfile SHADE = new GlassProfile(
            ModuleSettings.NOTIFICATION_GLASS_BLUR_DP, ModuleSettings.NOTIFICATION_GLASS_REFRACTION,
            ModuleSettings.NOTIFICATION_GLASS_FROST_ENABLED, ModuleSettings.NOTIFICATION_GLASS_FROST,
            ModuleSettings.NOTIFICATION_GLASS_WHITE, ModuleSettings.NOTIFICATION_GLASS_BLACK,
            LiquidGlass.SHADE_FROST_DEFAULT);
    static final GlassProfile POPUP = new GlassProfile(
            ModuleSettings.POPUP_GLASS_BLUR_DP, ModuleSettings.POPUP_GLASS_REFRACTION,
            ModuleSettings.POPUP_GLASS_FROST_ENABLED, ModuleSettings.POPUP_GLASS_FROST,
            ModuleSettings.POPUP_GLASS_WHITE, ModuleSettings.POPUP_GLASS_BLACK,
            LiquidGlass.POPUP_FROST_DEFAULT);

    // Before mq.17 these four sliders were shared. Copy them once on upgrade or
    // legacy import, including explicit zeros, so later shade edits never move the popup.
    static void migratePopup(SharedPreferences prefs) {
        if (prefs.contains(POPUP.blur) && prefs.contains(POPUP.refraction)
                && prefs.contains(POPUP.white) && prefs.contains(POPUP.black)) return;
        var editor = prefs.edit();
        if (!prefs.contains(POPUP.blur)) editor.putInt(POPUP.blur,
                LiquidGlass.clamp(prefs.getInt(SHADE.blur, LiquidGlass.DEFAULT_DP)));
        if (!prefs.contains(POPUP.refraction)) editor.putInt(POPUP.refraction,
                LiquidGlass.clampPercent(prefs.getInt(SHADE.refraction, LiquidGlass.REFRACTION_DEFAULT)));
        if (!prefs.contains(POPUP.white)) editor.putInt(POPUP.white,
                LiquidGlass.clampPercent(prefs.getInt(SHADE.white, LiquidGlass.WHITE_DEFAULT)));
        if (!prefs.contains(POPUP.black)) editor.putInt(POPUP.black,
                LiquidGlass.clampPercent(prefs.getInt(SHADE.black, LiquidGlass.BLACK_DEFAULT)));
        editor.apply();
    }

    void publish(SharedPreferences prefs, Map<String, Integer> row) {
        row.put(blur, LiquidGlass.clamp(prefs.getInt(blur, LiquidGlass.DEFAULT_DP)));
        row.put(refraction, LiquidGlass.clampPercent(prefs.getInt(refraction, LiquidGlass.REFRACTION_DEFAULT)));
        row.put(frostEnabled, prefs.getBoolean(frostEnabled, LiquidGlass.FROST_ENABLED_DEFAULT) ? 1 : 0);
        row.put(frost, LiquidGlass.clampPercent(prefs.getInt(frost, defaultFrost)));
        row.put(white, LiquidGlass.clampPercent(prefs.getInt(white, LiquidGlass.WHITE_DEFAULT)));
        row.put(black, LiquidGlass.clampPercent(prefs.getInt(black, LiquidGlass.BLACK_DEFAULT)));
    }

    int flags(SettingsSnapshot settings) {
        // Older backups only store the amount. Disabling frost never overwrites that amount.
        int amount = settings.enabled(frostEnabled, LiquidGlass.FROST_ENABLED_DEFAULT)
                ? settings.get(frost, defaultFrost) : 0;
        return LiquidGlass.flags(settings.get(blur, LiquidGlass.DEFAULT_DP),
                settings.get(refraction, LiquidGlass.REFRACTION_DEFAULT), amount);
    }

    int color(SettingsSnapshot settings, boolean night) {
        return NotificationBackgroundOpacity.glassColor(settings.get(white, LiquidGlass.WHITE_DEFAULT),
                settings.get(black, LiquidGlass.BLACK_DEFAULT), night);
    }
}
