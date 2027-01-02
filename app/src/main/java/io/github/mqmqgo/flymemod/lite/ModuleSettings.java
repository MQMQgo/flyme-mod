package io.github.mqmqgo.flymemod.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

public final class ModuleSettings {
    public static final String LAUNCHER_EXTRA_ROW = "launcher_extra_row";
    public static final String LAUNCHER_ICON_LABEL_GAP_ENABLED = "launcher_icon_label_gap_enabled";
    public static final String LAUNCHER_ICON_LABEL_GAP_DP = "launcher_icon_label_gap_dp";
    public static final int LAUNCHER_ICON_LABEL_GAP_DEFAULT = 2;
    public static final int LAUNCHER_ICON_LABEL_GAP_MIN = 0;
    public static final int LAUNCHER_ICON_LABEL_GAP_MAX = 8;
    public static int launcherIconLabelGapDp(int value) {
        return Math.max(LAUNCHER_ICON_LABEL_GAP_MIN, Math.min(LAUNCHER_ICON_LABEL_GAP_MAX, value));
    }
    public static final String SYSTEM_ICON_PACK = "system_application_icon_pack";
    public static final String SYSTEM_ICON_PACK_MASK = "system_application_icon_pack_mask";
    public static final String EDIT_APP_ICON_NAME = "edit_app_icon_name";
    public static final String LOCK_WIDGET_STARTUP_FIX = "lock_widget_startup_fix";
    public static final String LAUNCHER_HIDE_APP_MENU = "launcher_hide_app_menu";
    public static final String SETTINGS_PAGE_EXTRA = "flymemod_settings_page";
    public static final String NOTIFICATION_CONTOUR = "coloros_notification_contour";
    public static final String NOTIFICATION_CONTOUR_STYLE = "notification_contour_style";
    public static final int CONTOUR_CLASSIC = 0;
    public static final int CONTOUR_SOFT = 1;

    public static int contourStyle(SharedPreferences prefs, String key) {
        return prefs.getInt(key, CONTOUR_CLASSIC) == CONTOUR_SOFT
                ? CONTOUR_SOFT : CONTOUR_CLASSIC;
    }

    public static final String NOTIFICATION_STACK = "notification_stack";
    public static final String NOTIFICATION_STACK_LIMIT = "notification_stack_limit_speed";
    public static final String NOTIFICATION_STACK_SPEED = "notification_stack_max_speed_percent";
    public static final String NOTIFICATION_STACK_ALL = "notification_stack_all";
    public static final String NOTIFICATION_STACK_ANCHOR = "notification_stack_anchor_dp";
    public static final String SECONDARY_EXPANSION_FIX = "combined_secondary_expansion_fix";
    public static final String QS_TRANSLATION_ORIGIN = "control_center_translation_origin_fix";
    public static final String SEPARATE_SHADE_SWIPE = "separate_shade_bidirectional_swipe";
    public static final String ADD_PANEL_NAMES = "add_panel_names";
    public static final String COMBINED_EMPTY_SHADE_KEEP_OPEN = "combined_empty_shade_keep_open";
    public static final String COMBINED_EMPTY_SHADE_ALWAYS_COLLAPSED = "combined_empty_shade_always_collapsed";
    public static final String COMBINED_EXPAND_SINK_ENABLED = "combined_expand_sink_enabled";
    public static final String COMBINED_EXPAND_SINK_DP = "combined_expand_sink_dp";
    public static final int COMBINED_EXPAND_SINK_DEFAULT = 24;
    public static final int COMBINED_EXPAND_SINK_MIN = 0;
    public static final int COMBINED_EXPAND_SINK_MAX = 48;
    public static int combinedExpandSinkDp(int value) {
        return Math.max(COMBINED_EXPAND_SINK_MIN, Math.min(COMBINED_EXPAND_SINK_MAX, value));
    }
    public static final String COMBINED_FILTER_SETTINGS = "combined_filter_button_settings";
    public static final String COMBINED_NOTIFICATION_WIDTH = "combined_notification_width";
    public static final String RESTORE_COLLAPSED_CARD_HEIGHT = "restore_combined_collapsed_card_height";
    public static final String COMBINED_COLLAPSED_TILE_ROW = "combined_collapsed_tile_row";
    public static final String FILE = "control_center";
    public static final String BRIGHTNESS_ICON_AUTO_TOGGLE = "brightness_icon_auto_toggle";
    public static final String PSEUDO_TRUE_TONE = "pseudo_true_tone";
    public static final String TRUE_TONE_MODE = "true_tone_mode";
    public static final int TRUE_TONE_OFF = 0;
    public static final int TRUE_TONE_BRIGHTNESS = 1;
    public static final int TRUE_TONE_SENSOR = 2;
    public static int trueToneMode(SharedPreferences preferences) {
        int raw = preferences.getInt(TRUE_TONE_MODE,
                preferences.getBoolean(PSEUDO_TRUE_TONE, false) ? TRUE_TONE_BRIGHTNESS : TRUE_TONE_OFF);
        return Math.max(TRUE_TONE_OFF, Math.min(TRUE_TONE_SENSOR, raw));
    }
    public static final String EARPHONE_NOISE_CONTROL = "earphone_noise_control";
    public static final String HEYMELODY_NOISE_CONTROL = "heymelody_noise_control";
    public static final String VOLUME_FIRST_FOUR = "volume_first_four_steps";
    public static final String STATUS_BAR_CLOCK_FONT = "status_bar_clock_font";
    public static final String HIDE_STATUS_BAR_LYRIC_ICON = "hide_status_bar_lyric_icon";
    public static final String STATUS_BAR_LYRIC_AVOID = "status_bar_lyric_avoid";
    public static final boolean STATUS_BAR_LYRIC_AVOID_DEFAULT = false;
    public static final String CONTROL_CENTER_CLOCK_FONT = "control_center_clock_font";
    public static final String STATUS_BAR_CLOCK_MONOSPACE = "status_bar_clock_monospace";
    public static final String CONTROL_CENTER_CLOCK_MONOSPACE = "control_center_clock_monospace";
    public static final String STATUS_BAR_CLOCK_WEIGHT = "status_bar_clock_weight";
    public static final String CONTROL_CENTER_CLOCK_WEIGHT = "control_center_clock_weight";
    public static final String CONTROL_CENTER_SINGLE_LINE = "control_center_date_time_single_line";
    public static final String CONTROL_CENTER_SINGLE_LINE_SIZE = "control_center_date_time_single_line_size";
    public static final int CONTROL_CENTER_SINGLE_LINE_SIZE_DEFAULT = 16;
    public static final int CONTROL_CENTER_SINGLE_LINE_SIZE_MIN = 10;
    public static final int CONTROL_CENTER_SINGLE_LINE_SIZE_MAX = 24;
    public static final String CONTROL_CENTER_CLOCK_DATE_UP = "control_center_clock_date_up";
    public static final String CONTROL_CENTER_CLOCK_DATE_UP_DISTANCE = "control_center_clock_date_up_distance";
    public static final int CONTROL_CENTER_CLOCK_DATE_UP_DISTANCE_DEFAULT = 8;
    public static final String CONTROL_CENTER_BUTTON_BACKGROUND = "control_center_button_background";
    public static final String CONTROL_CENTER_BUTTONS_UP = "control_center_buttons_up";
    public static final String CONTROL_CENTER_BUTTONS_UP_DISTANCE = "control_center_buttons_up_distance";
    public static final String STATUS_BAR_CLOCK_SPACING = "status_bar_clock_spacing";
    public static final String STATUS_BAR_CLOCK_SPACING_ENABLED = "status_bar_clock_spacing_enabled";
    public static final String[] CLOCK_FONT_NAMES = {"系统默认", "Inter", "Manrope", "Rubik", "Lato"};
    public static final String COMBINED_COLLAPSE_FIX = "combined_control_center_collapse_fix";
    public static final String COMBINED_PULL_ANIMATION = "combined_control_center_pull_animation";
    public static final String SCALE = "operation_area_scale";
    public static final String TILES_CONTOUR = "coloros_control_center_contour";
    public static final String TILES_CONTOUR_STYLE = "control_center_contour_style";
    public static final String EXPERIMENTAL_LIQUID_GLASS = "experimental_liquid_glass";
    public static final String NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS = "notification_experimental_liquid_glass";
    public static final String TILE_GLASS_BLUR_DP = "tile_glass_blur_dp";
    public static final String TILE_GLASS_CUSTOM = "tile_glass_custom";
    public static final String TILE_GLASS_FROST_ENABLED = "tile_glass_frost_enabled";
    public static final String TILE_GLASS_FROST = "tile_glass_frost_percent";
    public static final String TILE_GLASS_WHITE = "tile_glass_white_percent";
    public static final String TILE_GLASS_BLACK = "tile_glass_black_percent";
    public static final String NOTIFICATION_GLASS_BLUR_DP = "notification_glass_blur_dp";
    public static final String TILE_GLASS_REFRACTION = "tile_glass_refraction_percent";
    public static final String NOTIFICATION_GLASS_REFRACTION = "notification_glass_refraction_percent";
    public static final String NOTIFICATION_GLASS_WHITE = "notification_glass_white_percent";
    public static final String NOTIFICATION_GLASS_BLACK = "notification_glass_black_percent";
    public static final String NOTIFICATION_GLASS_FROST_ENABLED = "notification_glass_frost_enabled";
    public static final String NOTIFICATION_GLASS_FROST = "notification_glass_frost_percent";
    public static final String POPUP_GLASS_FROST_ENABLED = "popup_glass_frost_enabled";
    public static final String POPUP_GLASS_FROST = "popup_glass_frost_percent";
    public static final String POPUP_GLASS_BLUR_DP = "popup_glass_blur_dp";
    public static final String POPUP_GLASS_REFRACTION = "popup_glass_refraction_percent";
    public static final String POPUP_GLASS_WHITE = "popup_glass_white_percent";
    public static final String POPUP_GLASS_BLACK = "popup_glass_black_percent";
    public static final String LIGHT = "light_tile_background";
    public static final String LIGHT_OPACITY = "light_tile_background_opacity";
    public static final int LIGHT_OPACITY_DEFAULT = 15;
    public static final int LIGHT_OPACITY_MAX = 40;
    public static final String TILE_CORNERS = "control_center_tile_corners";
    public static final String TILE_FOREGROUND_BRIGHTNESS_ENABLED = "tile_foreground_brightness_enabled";
    public static final String TILE_FOREGROUND_BRIGHTNESS = "tile_foreground_brightness";
    public static final int TILE_FOREGROUND_BRIGHTNESS_DEFAULT = 100;
    public static int tileForegroundBrightness(int value) {
        return Math.round(Math.max(50, Math.min(100, value)) / 5f) * 5;
    }
    public static final String TILE_CORNER_PERCENT = "control_center_tile_corner_percent";
    public static final int TILE_CORNER_PERCENT_DEFAULT = 30;
    public static final int TILE_CORNER_PERCENT_MIN = 10;
    public static final int TILE_CORNER_PERCENT_MAX = 50;
    public static final String TILE_BACKGROUND_COLOR = "tile_background_color";
    public static final String TILE_BACKGROUND_SATURATION = "tile_background_saturation";
    public static final int TILE_BACKGROUND_SATURATION_DEFAULT = 50;
    public static final int TILE_BACKGROUND_SATURATION_MIN = 0;
    public static final int TILE_BACKGROUND_SATURATION_MAX = 100;
    public static final String DARKEN = "dark_mode_background_darken";
    public static final String CONTROL_CENTER_STYLE = "coloros_control_center_style";
    public static final String CONTROL_CENTER_ACTIVE_COLOR = "coloros_control_center_active_color";
    public static final int CONTROL_CENTER_ACTIVE_COLOR_DEFAULT = 0x80E6F2FF;
    public static int controlCenterStyle(SharedPreferences preferences) {
        return Math.max(0, Math.min(2, preferences.getInt(CONTROL_CENTER_STYLE,
                preferences.getBoolean(WHITE_ACTIVE, false) ? 1 : 0)));
    }
    public static final String WHITE_ACTIVE = "white_active_tiles";
    public static final String WHITE_ACTIVE_OPACITY = "white_active_opacity";
    public static final int RADIANT_ACTIVE_OPACITY = 90;
    public static final String HEADS_UP_WIDTH = "wider_heads_up_notifications";
    public static final String NOTIFICATION_LIGHT = "notification_light_background";
    public static final String NOTIFICATION_LIGHT_MODE_ENABLED = "notification_light_background_light_enabled";
    public static final String NOTIFICATION_DARK_MODE_ENABLED = "notification_light_background_dark_enabled";
    public static final String NOTIFICATION_LIGHT_OPACITY_LIGHT = "notification_light_background_opacity_light";
    public static final String NOTIFICATION_LIGHT_OPACITY_DARK = "notification_light_background_opacity_dark";
    public static final int NOTIFICATION_LIGHT_OPACITY_LIGHT_DEFAULT = 70;
    public static final int NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT = 15;
    public static final String NOTIFICATION_LIGHT_OPACITY = "notification_light_background_opacity";
    public static final String NOTIFICATION_BACKGROUND_COLOR = "notification_background_color";
    public static final String NOTIFICATION_BACKGROUND_SATURATION = "notification_background_saturation";
    public static final String NOTIFICATION_CUSTOM_CORNERS = "notification_custom_corners";
    public static final String NOTIFICATION_CORNER_PERCENT = "notification_corner_percent";
    public static final String NOTIFICATION_CORNERS = "larger_notification_corners";
    public static final String EMPTY_SHADE_SHRINK_FADE_ENABLED = "empty_shade_shrink_fade_enabled";
    public static final String EMPTY_SHADE_SHRINK_FADE_PERCENT = "empty_shade_shrink_fade_percent";
    public static final int EMPTY_SHADE_SHRINK_FADE_DEFAULT = 75;
    public static final int EMPTY_SHADE_SHRINK_FADE_MIN = 0;
    public static final int EMPTY_SHADE_SHRINK_FADE_MAX = 100;
    public static int emptyShadeShrinkFadePercent(int value) {
        return Math.max(EMPTY_SHADE_SHRINK_FADE_MIN, Math.min(EMPTY_SHADE_SHRINK_FADE_MAX, value));
    }
    public static final String NOTIFICATION_READ_LAYER_FIX = "notification_read_animation_layer_fix";
    public static final String ORIGINAL_NOTIFICATION_ICONS = "original_third_party_notification_icons";
    public static final String NATIVE_NOTIFICATION_EXPANSION = "native_notification_pull_expansion";
    public static final String MONOCHROME_NOTIFICATION_ACTIONS = "monochrome_notification_actions";
    public static final String DISABLE_GOOGLE_NOTIFICATION_SUGGESTIONS = "disable_google_notification_suggestions";
    public static final String BLUR_ENABLED = "qs_blur_radius_enabled";
    public static final String BLUR_RADIUS = "qs_blur_radius";
    public static final String NOTIFICATION_BLUR_ENABLED = "notification_blur_radius_enabled";
    public static final String NOTIFICATION_BLUR_RADIUS = "notification_blur_radius";
    public static final int NOTIFICATION_BLUR_DEFAULT = 15;
    public static final String BACKGROUND_SCALE_ENABLED = "qs_blur_scale_enabled";
    public static final String BACKGROUND_SCALE = "qs_blur_scale";
    public static final int BACKGROUND_SCALE_DEFAULT = 50;
    public static final int BACKGROUND_SCALE_MAX = 100;
    public static final String WALLPAPER_STARTUP_FIX = "wallpaper_startup_dim_fix";
    public static final String FOLDER_PAGING = "folder_horizontal_paging";
    public static final String FIX_ICON_PACK_PREVIEW = "fix_icon_pack_preview";
    public static final String ICON_CONTOUR = "launcher_icon_contour";
    public static final String ICON_CONTOUR_STYLE = "launcher_icon_contour_style";
    public static final String FOLDER_MENU_ALIGNMENT = "launcher_folder_menu_alignment";
    public static final String WIDGET_CONTOUR = "launcher_widget_contour";
    public static final String WIDGET_CONTOUR_STYLE = "launcher_widget_contour_style";
    public static final String MENU_CONTOUR = "launcher_menu_contour";
    public static final String MENU_CONTOUR_STYLE = "launcher_menu_contour_style";
    public static final String FOLDER_RESTORE_COLOR = "folder_restore_background_color";
    public static final String FOLDER_RADIUS_ENABLED = "folder_custom_radius_enabled";
    public static final String FOLDER_RADIUS = "folder_corner_radius_dp";
    public static final int FOLDER_RADIUS_DEFAULT = 12;
    public static final int FOLDER_RADIUS_MAX = 32;
    public static final String FOLDER_CENTER = "folder_vertical_center";
    public static final String FOLDER_CLOSE_TARGET = "folder_restore_close_animation_target";
    public static final String HIDE_LUNAR = "hide_control_center_lunar_date";
    public static final String WIFI_LABEL = "control_center_wifi_label";
    public static final String OPTIMIZE_2X1_TEXT = "optimize_2x1_text";
    public static final String ANIMATED_MUTE_SLASH = "animated_mute_slash";
    public static final String NETWORK_SPLIT_STYLE = "network_split_style";
    public static final String SPLIT_NETWORK_CARD = "split_network_card";
    public static final String FOLD_IDLE_MEDIA = "fold_idle_media";
    public static final String NETWORK_CARD_FOLD_MODE = "network_card_fold_mode";
    public static int networkCardFoldMode(SharedPreferences preferences) {
        return Math.max(0, Math.min(2, preferences.getInt(NETWORK_CARD_FOLD_MODE,
                preferences.getBoolean(FOLD_IDLE_MEDIA, false) ? 1 : 0)));
    }
    public static final String FIX_MEDIA_STARTUP = "fix_media_startup";
    public static final String FIX_MEDIA_SWIPE = "fix_media_swipe";
    public static final String NOTIFICATION_SWIPE_SEGMENTS = "notification_swipe_segments";
    public static final String CIRCLE_SMALL_TILES = "circle_small_tiles";
    public static final String OUTSIDE_SMALL_TILE_LABELS = "outside_small_tile_labels";
    public static final String SLIDER_ACTIVE_CORNERS = "slider_active_top_corners";
    public static final int BLUR_DEFAULT = 15;
    public static final int BLUR_MAX = 30;
    public static final int BLUR_SCALE = 10;
    public static final Uri URI = Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".settings/control_center");
    private static final String CLOCK_SPACING_FORMAT_VERSION = "clock_spacing_format_version";

    private ModuleSettings() {}

    public static int networkSplitStyle(SharedPreferences preferences) {
        return preferences.getBoolean(SPLIT_NETWORK_CARD, false)
                ? 1 : 0;
    }

    public static SharedPreferences preferences(Context context) {
        SharedPreferences preferences = context.createDeviceProtectedStorageContext()
                .getSharedPreferences(FILE, Context.MODE_PRIVATE);
        GlassProfile.migratePopup(preferences);
        if (!preferences.contains(NETWORK_CARD_FOLD_MODE)) {
            preferences.edit().putInt(NETWORK_CARD_FOLD_MODE,
                    preferences.getBoolean(FOLD_IDLE_MEDIA, false) ? 1 : 0).commit();
        }
        if (!preferences.contains(NOTIFICATION_LIGHT_OPACITY_LIGHT) || !preferences.contains(NOTIFICATION_LIGHT_OPACITY_DARK)) {
            boolean legacy = preferences.contains(NOTIFICATION_LIGHT_OPACITY);
            int value = preferences.getInt(NOTIFICATION_LIGHT_OPACITY, NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT);
            SharedPreferences.Editor editor = preferences.edit();
            if (!preferences.contains(NOTIFICATION_LIGHT_OPACITY_LIGHT)) {
                editor.putInt(NOTIFICATION_LIGHT_OPACITY_LIGHT, legacy
                        ? LightBackgroundOpacity.effective(value, false) : NOTIFICATION_LIGHT_OPACITY_LIGHT_DEFAULT);
            }
            if (!preferences.contains(NOTIFICATION_LIGHT_OPACITY_DARK)) {
                editor.putInt(NOTIFICATION_LIGHT_OPACITY_DARK, legacy
                        ? LightBackgroundOpacity.effective(value, true) : NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT);
            }
            editor.commit();
        }
        if (!preferences.contains(NOTIFICATION_LIGHT_MODE_ENABLED) || !preferences.contains(NOTIFICATION_DARK_MODE_ENABLED)) {
            boolean enabled = preferences.getBoolean(NOTIFICATION_LIGHT, false);
            SharedPreferences.Editor editor = preferences.edit();
            if (!preferences.contains(NOTIFICATION_LIGHT_MODE_ENABLED)) editor.putBoolean(NOTIFICATION_LIGHT_MODE_ENABLED, enabled);
            if (!preferences.contains(NOTIFICATION_DARK_MODE_ENABLED)) editor.putBoolean(NOTIFICATION_DARK_MODE_ENABLED, enabled);
            editor.commit();
        }
        if (!preferences.contains(NOTIFICATION_BLUR_ENABLED) || !preferences.contains(NOTIFICATION_BLUR_RADIUS)) {
            SharedPreferences.Editor editor = preferences.edit();
            if (!preferences.contains(NOTIFICATION_BLUR_ENABLED)) {
                editor.putBoolean(NOTIFICATION_BLUR_ENABLED, preferences.getBoolean(BLUR_ENABLED, false));
            }
            if (!preferences.contains(NOTIFICATION_BLUR_RADIUS)) {
                editor.putInt(NOTIFICATION_BLUR_RADIUS, preferences.getInt(BLUR_RADIUS, BLUR_DEFAULT));
            }
            editor.commit();
        }
        if(preferences.contains("launcher_folder_contour")) {
            preferences.edit().putBoolean(ICON_CONTOUR,preferences.getBoolean(ICON_CONTOUR,false)
                    ||preferences.getBoolean("launcher_folder_contour",false)).remove("launcher_folder_contour").commit();
        }
        if (!preferences.contains(CONTROL_CENTER_STYLE)) {
            preferences.edit().putInt(CONTROL_CENTER_STYLE,
                    preferences.getBoolean(WHITE_ACTIVE, false) ? 1 : 0).commit();
        }
        if (!preferences.contains(TRUE_TONE_MODE)) {
            preferences.edit().putInt(TRUE_TONE_MODE,
                    preferences.getBoolean(PSEUDO_TRUE_TONE, false) ? TRUE_TONE_BRIGHTNESS : TRUE_TONE_OFF).commit();
        }
        if (!preferences.contains(SPLIT_NETWORK_CARD)) {
            int oldStyle = preferences.getInt(NETWORK_SPLIT_STYLE, 0);
            preferences.edit().putBoolean(SPLIT_NETWORK_CARD, oldStyle != 0).commit();
        }
        int formatVersion = preferences.getInt(CLOCK_SPACING_FORMAT_VERSION, 0);
        if (formatVersion < 2) {
            SharedPreferences.Editor editor = preferences.edit();
            int oldTenths = preferences.getInt(STATUS_BAR_CLOCK_SPACING, 0);
            editor.putInt(STATUS_BAR_CLOCK_SPACING, Math.max(-10, Math.min(10, oldTenths * 10)));
            editor.putInt(CLOCK_SPACING_FORMAT_VERSION, 2).commit();
        }
        if (preferences.contains(NOTIFICATION_CORNERS)) {
            SharedPreferences.Editor editor = preferences.edit();
            if (!preferences.contains(NOTIFICATION_CUSTOM_CORNERS))
                editor.putBoolean(NOTIFICATION_CUSTOM_CORNERS, preferences.getBoolean(NOTIFICATION_CORNERS, false));
            if (!preferences.contains(NOTIFICATION_CORNER_PERCENT))
                editor.putInt(NOTIFICATION_CORNER_PERCENT, TILE_CORNER_PERCENT_DEFAULT);
            editor.remove(NOTIFICATION_CORNERS).commit();
        }
        return preferences;
    }
}
