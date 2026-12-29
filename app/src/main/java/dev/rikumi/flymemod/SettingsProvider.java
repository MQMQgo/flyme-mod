package dev.rikumi.flymemod;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

public final class SettingsProvider extends ContentProvider {
    private static final String[] QUERY_PACKAGES = {
            HeadsUpCheck.SYSTEM_UI, "com.meizu.flyme.launcher"
    };
    private static final String[] CONTOUR_STYLES = {
            ModuleSettings.ICON_CONTOUR_STYLE, ModuleSettings.MENU_CONTOUR_STYLE,
            ModuleSettings.WIDGET_CONTOUR_STYLE, ModuleSettings.TILES_CONTOUR_STYLE,
            ModuleSettings.NOTIFICATION_CONTOUR_STYLE
    };
    private static final String[] SWITCH_KEYS = {
            ModuleSettings.SCALE,
            ModuleSettings.LIGHT,
            ModuleSettings.DARKEN,
            ModuleSettings.HEADS_UP_WIDTH,
            ModuleSettings.BLUR_ENABLED,
            ModuleSettings.WALLPAPER_STARTUP_FIX,
            ModuleSettings.FOLDER_PAGING,
            ModuleSettings.FOLDER_CENTER,
            ModuleSettings.FOLDER_RESTORE_COLOR,
            ModuleSettings.FOLDER_RADIUS_ENABLED,
            ModuleSettings.ORIGINAL_NOTIFICATION_ICONS,
            ModuleSettings.MONOCHROME_NOTIFICATION_ACTIONS,
            ModuleSettings.SLIDER_ACTIVE_CORNERS,
            ModuleSettings.COMBINED_PULL_ANIMATION,
            ModuleSettings.COMBINED_COLLAPSE_FIX,
            ModuleSettings.RESTORE_COLLAPSED_CARD_HEIGHT,
            ModuleSettings.QS_TRANSLATION_ORIGIN,
            ModuleSettings.COMBINED_EMPTY_SHADE_KEEP_OPEN,
            ModuleSettings.COMBINED_FILTER_SETTINGS,
            ModuleSettings.COMBINED_COLLAPSED_TILE_ROW,
            ModuleSettings.SECONDARY_EXPANSION_FIX,
            ModuleSettings.ADD_PANEL_NAMES,
            ModuleSettings.STATUS_BAR_LYRIC_AVOID,
            ModuleSettings.HIDE_STATUS_BAR_LYRIC_ICON,
            ModuleSettings.STATUS_BAR_CLOCK_MONOSPACE,
            ModuleSettings.CONTROL_CENTER_CLOCK_MONOSPACE,
            ModuleSettings.HIDE_LUNAR,
            ModuleSettings.CONTROL_CENTER_SINGLE_LINE,
            ModuleSettings.CONTROL_CENTER_CLOCK_DATE_UP,
            ModuleSettings.STATUS_BAR_CLOCK_SPACING_ENABLED,
            ModuleSettings.CIRCLE_SMALL_TILES,
            ModuleSettings.OUTSIDE_SMALL_TILE_LABELS,
            ModuleSettings.COMBINED_NOTIFICATION_WIDTH,
            ModuleSettings.FIX_MEDIA_SWIPE,
            ModuleSettings.BRIGHTNESS_ICON_AUTO_TOGGLE,
            ModuleSettings.EARPHONE_NOISE_CONTROL,
            ModuleSettings.HEYMELODY_NOISE_CONTROL,
            ModuleSettings.NOTIFICATION_SWIPE_SEGMENTS,
            ModuleSettings.OPTIMIZE_2X1_TEXT,
            ModuleSettings.ANIMATED_MUTE_SLASH,
            ModuleSettings.WIFI_LABEL,
            ModuleSettings.NOTIFICATION_LIGHT,
            ModuleSettings.NOTIFICATION_LIGHT_MODE_ENABLED,
            ModuleSettings.NOTIFICATION_DARK_MODE_ENABLED,
            ModuleSettings.NOTIFICATION_BACKGROUND_COLOR,
            ModuleSettings.NOTIFICATION_CUSTOM_CORNERS,
            ModuleSettings.NOTIFICATION_STACK,
            ModuleSettings.NOTIFICATION_READ_LAYER_FIX,
            ModuleSettings.TILE_CORNERS,
            ModuleSettings.TILE_BACKGROUND_COLOR,
            ModuleSettings.CONTROL_CENTER_BUTTON_BACKGROUND,
            ModuleSettings.CONTROL_CENTER_BUTTONS_UP,
            ModuleSettings.NATIVE_NOTIFICATION_EXPANSION,
            ModuleSettings.DISABLE_GOOGLE_NOTIFICATION_SUGGESTIONS,
            ModuleSettings.FOLDER_CLOSE_TARGET,
            ModuleSettings.EDIT_APP_ICON_NAME,
            ModuleSettings.LOCK_WIDGET_STARTUP_FIX,
            ModuleSettings.LAUNCHER_HIDE_APP_MENU,
            ModuleSettings.TILES_CONTOUR,
            ModuleSettings.NOTIFICATION_CONTOUR,
            ModuleSettings.TILE_FOREGROUND_BRIGHTNESS_ENABLED,
            ModuleSettings.FIX_ICON_PACK_PREVIEW,
            ModuleSettings.ICON_CONTOUR,
            ModuleSettings.FOLDER_MENU_ALIGNMENT,
            ModuleSettings.WIDGET_CONTOUR,
            ModuleSettings.MENU_CONTOUR,
            ModuleSettings.SEPARATE_SHADE_SWIPE,
            ModuleSettings.BACKGROUND_SCALE_ENABLED,
            ModuleSettings.LAUNCHER_ICON_LABEL_GAP_ENABLED,
            ModuleSettings.COMBINED_EMPTY_SHADE_ALWAYS_COLLAPSED,
            ModuleSettings.EMPTY_SHADE_SHRINK_FADE_ENABLED,
            ModuleSettings.COMBINED_EXPAND_SINK_ENABLED,
            ModuleSettings.EXPERIMENTAL_LIQUID_GLASS,
            ModuleSettings.NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS,
            ModuleSettings.NOTIFICATION_BLUR_ENABLED,
    };
    private final java.util.concurrent.ConcurrentHashMap<Integer, String> allowedQueryUids =
            new java.util.concurrent.ConcurrentHashMap<>();
    @Override public boolean onCreate() { return true; }

    // Use the Binder identity, including when the caller uses a system attribution context.
    private String allowedCaller(int uid) {
        if (uid == Process.myUid()) return getContext().getPackageName();
        String cached = allowedQueryUids.get(uid);
        if (cached != null) return cached;
        android.content.pm.PackageManager pm = getContext().getPackageManager();
        for (String pkg : QUERY_PACKAGES) {
            try {
                if (uid == pm.getPackageUid(pkg, 0)) {
                    allowedQueryUids.put(uid, pkg);
                    return pkg;
                }
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
                // An absent launcher must not prevent SystemUI reading settings.
            }
        }
        return null;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!HeadsUpCheck.ACTION.equals(method)) return super.call(method, arg, extras);
        if (!HeadsUpCheck.SYSTEM_UI.equals(allowedCaller(Binder.getCallingUid())))
            throw new SecurityException("Only SystemUI may report heads-up status");
        HeadsUpCheck.receive(arg, extras);
        return Bundle.EMPTY;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        String caller = allowedCaller(Binder.getCallingUid());
        if (caller == null) {
            throw new SecurityException("Only supported system apps may read module settings");
        }
        if (!ModuleSettings.URI.equals(uri)) throw new IllegalArgumentException("Unknown URI");
        SharedPreferences prefs = ModuleSettings.preferences(getContext());
        int trueToneMode = ModuleSettings.trueToneMode(prefs);
        // Build column names and values together so removing an option cannot shift the others.
        java.util.Map<String, Integer> row = new java.util.LinkedHashMap<>();
        for (String key : SWITCH_KEYS) row.put(key, prefs.getBoolean(key, false) ? 1 : 0);
        for (String key : CONTOUR_STYLES) row.put(key, ModuleSettings.contourStyle(prefs, key));
        row.put(ModuleSettings.WHITE_ACTIVE, ModuleSettings.controlCenterStyle(prefs) != 0 ? 1 : 0);
        row.put(ModuleSettings.BLUR_RADIUS, prefs.getInt(ModuleSettings.BLUR_RADIUS, ModuleSettings.BLUR_DEFAULT));
        row.put(ModuleSettings.TILE_GLASS_BLUR_DP, LiquidGlass.clamp(prefs.getInt(
                ModuleSettings.TILE_GLASS_BLUR_DP, LiquidGlass.TILE_DEFAULT_DP)));
        row.put(ModuleSettings.NOTIFICATION_GLASS_BLUR_DP, LiquidGlass.clamp(prefs.getInt(
                ModuleSettings.NOTIFICATION_GLASS_BLUR_DP, LiquidGlass.NOTIFICATION_DEFAULT_DP)));
        row.put(ModuleSettings.TILE_GLASS_REFRACTION, LiquidGlass.clampPercent(prefs.getInt(
                ModuleSettings.TILE_GLASS_REFRACTION, LiquidGlass.REFRACTION_DEFAULT)));
        row.put(ModuleSettings.NOTIFICATION_GLASS_REFRACTION, LiquidGlass.clampPercent(prefs.getInt(
                ModuleSettings.NOTIFICATION_GLASS_REFRACTION, LiquidGlass.REFRACTION_DEFAULT)));
        row.put(ModuleSettings.NOTIFICATION_GLASS_WHITE, LiquidGlass.clampPercent(prefs.getInt(
                ModuleSettings.NOTIFICATION_GLASS_WHITE, LiquidGlass.WHITE_DEFAULT)));
        row.put(ModuleSettings.NOTIFICATION_GLASS_BLACK, LiquidGlass.clampPercent(prefs.getInt(
                ModuleSettings.NOTIFICATION_GLASS_BLACK, LiquidGlass.BLACK_DEFAULT)));
        row.put(ModuleSettings.FOLDER_RADIUS, prefs.getInt(ModuleSettings.FOLDER_RADIUS, ModuleSettings.FOLDER_RADIUS_DEFAULT));
        row.put(ModuleSettings.VOLUME_FIRST_FOUR, prefs.getInt(ModuleSettings.VOLUME_FIRST_FOUR, 0));
        row.put(ModuleSettings.STATUS_BAR_CLOCK_FONT, prefs.getInt(ModuleSettings.STATUS_BAR_CLOCK_FONT, 0));
        row.put(ModuleSettings.CONTROL_CENTER_CLOCK_FONT, prefs.getInt(ModuleSettings.CONTROL_CENTER_CLOCK_FONT, 0));
        row.put(ModuleSettings.STATUS_BAR_CLOCK_WEIGHT, prefs.getInt(ModuleSettings.STATUS_BAR_CLOCK_WEIGHT, 0));
        row.put(ModuleSettings.CONTROL_CENTER_CLOCK_WEIGHT, prefs.getInt(ModuleSettings.CONTROL_CENTER_CLOCK_WEIGHT, 0));
        row.put(ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE, Math.max(ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE_MIN, Math.min(ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE_MAX,
                prefs.getInt(ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE, ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE_DEFAULT))));
        row.put(ModuleSettings.STATUS_BAR_CLOCK_SPACING, prefs.getInt(ModuleSettings.STATUS_BAR_CLOCK_SPACING, 0));
        row.put(ModuleSettings.CONTROL_CENTER_CLOCK_DATE_UP_DISTANCE, Math.max(0, Math.min(40, prefs.getInt(ModuleSettings.CONTROL_CENTER_CLOCK_DATE_UP_DISTANCE,
                ModuleSettings.CONTROL_CENTER_CLOCK_DATE_UP_DISTANCE_DEFAULT))));
        row.put(ModuleSettings.SPLIT_NETWORK_CARD, ModuleSettings.networkSplitStyle(prefs) != 0 ? 1 : 0);
        row.put(ModuleSettings.WHITE_ACTIVE_OPACITY, ModuleSettings.RADIANT_ACTIVE_OPACITY);
        row.put(ModuleSettings.NETWORK_CARD_FOLD_MODE, ModuleSettings.networkCardFoldMode(prefs));
        row.put(ModuleSettings.NETWORK_SPLIT_STYLE, ModuleSettings.networkSplitStyle(prefs));
        row.put(ModuleSettings.LIGHT_OPACITY, Math.max(0, Math.min(ModuleSettings.LIGHT_OPACITY_MAX, prefs.getInt(ModuleSettings.LIGHT_OPACITY, ModuleSettings.LIGHT_OPACITY_DEFAULT))));
        row.put(ModuleSettings.NOTIFICATION_LIGHT_OPACITY, Math.max(0, Math.min(ModuleSettings.LIGHT_OPACITY_MAX,
                prefs.getInt(ModuleSettings.NOTIFICATION_LIGHT_OPACITY, ModuleSettings.LIGHT_OPACITY_DEFAULT))));
        row.put(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT, NotificationBackgroundOpacity.clamp(prefs.getInt(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT,
                ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT_DEFAULT)));
        row.put(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK, NotificationBackgroundOpacity.clamp(prefs.getInt(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK,
                ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT)));
        row.put(ModuleSettings.NOTIFICATION_BACKGROUND_SATURATION, Math.max(ModuleSettings.TILE_BACKGROUND_SATURATION_MIN,
                Math.min(ModuleSettings.TILE_BACKGROUND_SATURATION_MAX,
                        prefs.getInt(ModuleSettings.NOTIFICATION_BACKGROUND_SATURATION, ModuleSettings.TILE_BACKGROUND_SATURATION_DEFAULT))));
        row.put(ModuleSettings.NOTIFICATION_CORNER_PERCENT, Math.max(ModuleSettings.TILE_CORNER_PERCENT_MIN, Math.min(ModuleSettings.TILE_CORNER_PERCENT_MAX,
                prefs.getInt(ModuleSettings.NOTIFICATION_CORNER_PERCENT, ModuleSettings.TILE_CORNER_PERCENT_DEFAULT))));
        row.put(ModuleSettings.NOTIFICATION_STACK_ANCHOR, Math.max(NotificationStackLayout.MIN_DP,
                Math.min(NotificationStackLayout.MAX_DP, prefs.getInt(ModuleSettings.NOTIFICATION_STACK_ANCHOR,
                        NotificationStackLayout.DEFAULT_DP))));
        row.put(ModuleSettings.NOTIFICATION_STACK_ALL, prefs.getBoolean(ModuleSettings.NOTIFICATION_STACK_ALL, false) ? 1 : 0);
        row.put(ModuleSettings.TILE_CORNER_PERCENT, Math.max(ModuleSettings.TILE_CORNER_PERCENT_MIN, Math.min(ModuleSettings.TILE_CORNER_PERCENT_MAX,
                prefs.getInt(ModuleSettings.TILE_CORNER_PERCENT, ModuleSettings.TILE_CORNER_PERCENT_DEFAULT))));
        row.put(ModuleSettings.TILE_BACKGROUND_SATURATION, Math.max(ModuleSettings.TILE_BACKGROUND_SATURATION_MIN,
                Math.min(ModuleSettings.TILE_BACKGROUND_SATURATION_MAX,
                        prefs.getInt(ModuleSettings.TILE_BACKGROUND_SATURATION, ModuleSettings.TILE_BACKGROUND_SATURATION_DEFAULT))));
        row.put(ModuleSettings.CONTROL_CENTER_BUTTONS_UP_DISTANCE, Math.max(0, Math.min(40, prefs.getInt(ModuleSettings.CONTROL_CENTER_BUTTONS_UP_DISTANCE, 8))));
        row.put(ModuleSettings.CONTROL_CENTER_STYLE, ModuleSettings.controlCenterStyle(prefs));
        row.put(ModuleSettings.CONTROL_CENTER_ACTIVE_COLOR, prefs.getInt(ModuleSettings.CONTROL_CENTER_ACTIVE_COLOR, ModuleSettings.CONTROL_CENTER_ACTIVE_COLOR_DEFAULT));
        row.put(ModuleSettings.TILE_FOREGROUND_BRIGHTNESS, ModuleSettings.tileForegroundBrightness(prefs.getInt(ModuleSettings.TILE_FOREGROUND_BRIGHTNESS,
                ModuleSettings.TILE_FOREGROUND_BRIGHTNESS_DEFAULT)));
        row.put(ModuleSettings.BACKGROUND_SCALE, prefs.getInt(ModuleSettings.BACKGROUND_SCALE, ModuleSettings.BACKGROUND_SCALE_DEFAULT));
        row.put(ModuleSettings.LAUNCHER_ICON_LABEL_GAP_DP, ModuleSettings.launcherIconLabelGapDp(prefs.getInt(
                ModuleSettings.LAUNCHER_ICON_LABEL_GAP_DP,
                ModuleSettings.LAUNCHER_ICON_LABEL_GAP_DEFAULT)));
        row.put(ModuleSettings.PSEUDO_TRUE_TONE, trueToneMode != ModuleSettings.TRUE_TONE_OFF ? 1 : 0);
        row.put(ModuleSettings.TRUE_TONE_MODE, trueToneMode);
        row.put(ModuleSettings.EMPTY_SHADE_SHRINK_FADE_PERCENT, ModuleSettings.emptyShadeShrinkFadePercent(prefs.getInt(
                ModuleSettings.EMPTY_SHADE_SHRINK_FADE_PERCENT,
                ModuleSettings.EMPTY_SHADE_SHRINK_FADE_DEFAULT)));
        row.put(ModuleSettings.COMBINED_EXPAND_SINK_DP, ModuleSettings.combinedExpandSinkDp(prefs.getInt(
                ModuleSettings.COMBINED_EXPAND_SINK_DP,
                ModuleSettings.COMBINED_EXPAND_SINK_DEFAULT)));
        row.put(ModuleSettings.NOTIFICATION_BLUR_RADIUS, prefs.getInt(ModuleSettings.NOTIFICATION_BLUR_RADIUS, ModuleSettings.NOTIFICATION_BLUR_DEFAULT));
        for (StatusIcon icon : StatusIcon.values()) row.put(icon.key, prefs.getBoolean(icon.key, false) ? 1 : 0);
        if (HeadsUpCheck.SYSTEM_UI.equals(caller)) {
            Integer id = HeadsUpCheck.fallbackId();
            if (id != null) row.put(HeadsUpCheck.COLUMN, id);
        }
        MatrixCursor cursor = new MatrixCursor(row.keySet().toArray(new String[0]), 1);
        cursor.addRow(row.values());
        return cursor;
    }

    @Override public String getType(Uri uri) { return "vnd.android.cursor.item/vnd.flymemod.settings"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
