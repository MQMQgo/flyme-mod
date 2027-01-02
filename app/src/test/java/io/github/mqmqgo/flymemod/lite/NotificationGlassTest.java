package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static io.github.mqmqgo.flymemod.lite.ModuleSettings.*;
import static io.github.mqmqgo.flymemod.lite.GlassProfile.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, application = Application.class, manifest = Config.NONE)
public class NotificationGlassTest {
    private Context context;
    private SharedPreferences prefs;
    private SettingsProvider provider;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        provider = Robolectric.buildContentProvider(SettingsProvider.class).create(URI.getAuthority()).get();
        prefs = context.createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    private SettingsSnapshot read() {
        try (var cursor = provider.query(URI, null, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            return new SettingsSnapshot(cursor.getColumnNames(), cursor::getInt);
        }
    }

    @Test public void bothTabsExposeTheirOwnFrostSwitchAndSliders() {
        var rows = SettingsCatalogKt.getSETTINGS_GROUPS().get("notification").stream()
                .flatMap(group -> group.getItems().stream()).toList();
        var glass = (SwitchItem) rows.stream()
                .filter(row -> row.getKey().equals(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS)).findFirst().orElseThrow();
        var tabs = (GlassProfilesItem) glass.getChildren().get(0);
        assertTrue(glass.getCollapsibleChildren());
        assertEquals("heads_up_check", glass.getChildren().get(1).getKey());
        var keys = new HashSet<String>();
        for (var profile : List.of(SHADE, POPUP)) {
            var controls = profile == SHADE ? tabs.getShade() : tabs.getPopup();
            var frost = (SwitchItem) controls.get(0);
            assertEquals(profile.frostEnabled(), frost.getKey());
            assertTrue(keys.add(frost.getKey()));
            assertTrue(frost.getDefaultEnabled());
            assertTrue(frost.getNotifyChange());
            assertTrue(read().enabled(frost.getKey()));
            assertEquals(1, frost.getChildren().size());
            var sliders = new ArrayList<>(frost.getChildren());
            sliders.addAll(controls.subList(1, controls.size()));
            assertEquals(List.of(profile.frost(), profile.blur(), profile.refraction(), profile.white(), profile.black()),
                    sliders.stream().map(SettingsItem::getKey).toList());
            for (SettingsItem slider : sliders) {
                var row = (SliderItem) slider;
                assertTrue(keys.add(row.getKey()));
                assertEquals(0, row.getSlider().getMin());
                assertEquals(row.getKey().equals(profile.blur()) ? 10 : 100, row.getSlider().getMax());
                assertEquals(read().get(row.getKey(), -1), row.getSlider().getDefault());
            }
        }
        assertEquals(12, keys.size());
        for (SettingsItem item : rows) {
            assertTrue(SettingsItemsKt.visibleForGlass(item, false));
            assertEquals(!List.of(NOTIFICATION_LIGHT_MODE_ENABLED, NOTIFICATION_DARK_MODE_ENABLED).contains(item.getKey()),
                    SettingsItemsKt.visibleForGlass(item, true));
        }
    }

    @Test public void frostSwitchesKeepSeparateAmountsThroughBackupAndReenable() {
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true)
                .putInt(SHADE.frost(), 78).putInt(SHADE.blur(), 6).putInt(SHADE.refraction(), 19)
                .putInt(POPUP.frost(), 33).putInt(POPUP.blur(), 0).putInt(POPUP.refraction(), 0)
                .putInt(POPUP.white(), 7).putInt(SHADE.black(), 21).commit();
        var legacy = NotificationFill.from(read());
        assertEquals(LiquidGlass.flags(6, 19, 78), legacy.shadeFlags);
        assertEquals(LiquidGlass.flags(0, 0, 33), legacy.popupFlags);
        for (boolean shade : new boolean[]{true, false}) {
            for (boolean popup : new boolean[]{true, false}) {
                prefs.edit().putBoolean(SHADE.frostEnabled(), shade)
                        .putBoolean(POPUP.frostEnabled(), popup).commit();
                var backup = SettingsBackup.INSTANCE;
                var bytes = backup.encode(context).getBytes(StandardCharsets.UTF_8);
                prefs.edit().clear().commit();
                backup.restore(context, backup.decode(new ByteArrayInputStream(bytes)));
                var snapshot = read();
                assertEquals(shade, snapshot.enabled(SHADE.frostEnabled()));
                assertEquals(popup, snapshot.enabled(POPUP.frostEnabled()));
                assertEquals(78, snapshot.get(SHADE.frost(), -1));
                assertEquals(33, snapshot.get(POPUP.frost(), -1));
                var fill = NotificationFill.from(snapshot);
                assertTrue(fill.glass);
                assertEquals(shade ? legacy.shadeFlags : LiquidGlass.flags(6, 19), fill.shadeFlags);
                assertEquals(popup ? legacy.popupFlags : LiquidGlass.flags(0, 0), fill.popupFlags);
                assertEquals(legacy.color(false, true, true), fill.color(false, true, true));
                assertEquals(legacy.color(true, true), fill.color(true, true));
            }
        }
        prefs.edit().putBoolean(SHADE.frostEnabled(), true).putBoolean(POPUP.frostEnabled(), true).commit();
        var resumed = NotificationFill.from(read());
        assertEquals(legacy.shadeFlags, resumed.shadeFlags);
        assertEquals(legacy.popupFlags, resumed.popupFlags);
    }

    @Test public void importingMq17WithoutSwitchesPreservesZeroAndRestoresNonzeroFrost() {
        prefs.edit().putBoolean(SHADE.frostEnabled(), false).putBoolean(POPUP.frostEnabled(), false).commit();
        SettingsBackup.INSTANCE.restore(context, Map.of(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true,
                SHADE.frost(), 0, POPUP.frost(), 73));
        var snapshot = read();
        assertTrue(snapshot.enabled(SHADE.frostEnabled()));
        assertTrue(snapshot.enabled(POPUP.frostEnabled()));
        var fill = NotificationFill.from(snapshot);
        assertEquals(LiquidGlass.flags(3, 45, 0), fill.shadeFlags);
        assertEquals(LiquidGlass.flags(3, 45, 73), fill.popupFlags);
    }

    @Test public void oldValuesSeedThePopupOnlyOnceEvenWhenZero() {
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true)
                .putInt(SHADE.blur(), 0).putInt(SHADE.refraction(), 72)
                .putInt(SHADE.white(), 0).putInt(SHADE.black(), 13).commit();
        var first = read();
        assertEquals(0, first.get(POPUP.blur(), -1));
        assertEquals(0, first.get(POPUP.white(), -1));
        assertEquals(72, first.get(POPUP.refraction(), -1));
        assertEquals(13, first.get(POPUP.black(), -1));
        prefs.edit().putInt(SHADE.blur(), 7).putInt(SHADE.refraction(), 4)
                .putInt(SHADE.frost(), 91).putInt(SHADE.white(), 100).putInt(SHADE.black(), 0).commit();
        NotificationFill next = NotificationFill.from(read());
        assertEquals(LiquidGlass.flags(7, 4, 91), next.shadeFlags);
        assertEquals(LiquidGlass.flags(0, 72, POPUP.defaultFrost()), next.popupFlags);
        assertEquals(0xffffffff, next.color(false, true));
        assertEquals(0x00ffffff, next.color(true, true));
        assertEquals(0x00ffffff, next.color(false, true, true));
        assertEquals(0x21000000, next.color(true, true, true));
    }

    @Test public void independentOpticsAndTintsRoundTripWithoutTouchingTheControlCenter() {
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true)
                .putBoolean(EXPERIMENTAL_LIQUID_GLASS, true).putInt(TILE_GLASS_BLUR_DP, 4)
                .putBoolean(TILE_GLASS_CUSTOM, true).putBoolean(TILE_GLASS_FROST_ENABLED, false)
                .putInt(TILE_GLASS_FROST, 61).putInt(TILE_GLASS_WHITE, 0).putInt(TILE_GLASS_BLACK, 17)
                .putInt(TILE_GLASS_REFRACTION, 23)
                .putInt(SHADE.blur(), 1).putInt(SHADE.refraction(), 12).putInt(SHADE.frost(), 0)
                .putInt(SHADE.white(), 8).putInt(SHADE.black(), 0)
                .putInt(POPUP.blur(), 0).putInt(POPUP.refraction(), 94).putInt(POPUP.frost(), 100)
                .putInt(POPUP.white(), 0).putInt(POPUP.black(), 20).commit();
        var backup = SettingsBackup.INSTANCE;
        var saved = backup.decode(new ByteArrayInputStream(backup.encode(context).getBytes(StandardCharsets.UTF_8)));
        prefs.edit().clear().commit();
        backup.restore(context, saved);
        var snapshot = read();
        var fill = NotificationFill.from(snapshot);
        assertEquals(LiquidGlass.flags(1, 12), fill.shadeFlags);
        assertEquals(LiquidGlass.flags(0, 94, 100), fill.popupFlags);
        for (boolean blur : new boolean[]{true, false}) {
            assertEquals(0x14ffffff, fill.color(false, blur));
            assertEquals(0x00ffffff, fill.color(true, blur));
            assertEquals(0x00ffffff, fill.color(false, blur, true));
            assertEquals(0x33000000, fill.color(true, blur, true));
        }
        assertEquals(new TileGlass(LiquidGlass.flags(4, 23), 0x00ffffff, 0x2b000000), TileGlass.from(snapshot));
        prefs.edit().putBoolean(TILE_GLASS_FROST_ENABLED, true).commit();
        assertEquals(LiquidGlass.flags(4, 23, 61), TileGlass.from(read()).flags());
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, false).commit();
        var off = NotificationFill.from(read());
        assertEquals(0, off.popupFlags);
        assertEquals(0, off.shadeFlags);
        assertFalse(off.enabled(false));
        assertFalse(off.enabled(true));
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true).commit();
        assertEquals(fill.popupFlags, NotificationFill.from(read()).popupFlags);
    }

    @Test public void tilesFollowOnlyTheShadeAndRetainOldExplicitZeros() {
        assertSame(TileGlass.OFF, TileGlass.from(read()));
        prefs.edit().putBoolean(EXPERIMENTAL_LIQUID_GLASS, true)
                .putInt(TILE_GLASS_BLUR_DP, 0).putInt(TILE_GLASS_REFRACTION, 0).commit();
        var initial = TileGlass.from(read());
        assertEquals(LiquidGlass.flags(3, 45, 40), initial.flags());
        prefs.edit().putInt(SHADE.frost(), 86).putInt(SHADE.blur(), 7)
                .putInt(SHADE.refraction(), 24).putInt(SHADE.white(), 27).putInt(SHADE.black(), 100)
                .putInt(POPUP.frost(), 51).putInt(POPUP.white(), 80).commit();
        var linked = TileGlass.from(read());
        assertEquals(LiquidGlass.flags(7, 24, 86), linked.flags());
        assertEquals(0x45ffffff, linked.day());
        assertEquals(0xff000000, linked.night());
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true).commit();
        var notification = NotificationFill.from(read());
        assertEquals(linked, TileGlass.from(read()));
        assertEquals(notification.shadeFlags, linked.flags());
        assertEquals(notification.color(false, true), linked.day());
        assertEquals(notification.color(true, true), linked.night());
        prefs.edit().putBoolean(TILE_GLASS_CUSTOM, true).commit();
        assertEquals(LiquidGlass.flags(0, 0, 40), TileGlass.from(read()).flags());
        prefs.edit().putBoolean(TILE_GLASS_FROST_ENABLED, false).commit();
        assertEquals(8, TileGlass.from(read()).flags());
        prefs.edit().putBoolean(TILE_GLASS_CUSTOM, false).putBoolean(SHADE.frostEnabled(), false).commit();
        assertEquals(LiquidGlass.flags(7, 24, 0), TileGlass.from(read()).flags());
        prefs.edit().putBoolean(EXPERIMENTAL_LIQUID_GLASS, false).commit();
        assertSame(TileGlass.OFF, TileGlass.from(read()));
        assertTrue(NotificationFill.from(read()).glass);
    }

    @Test public void tileOpticsUseTheSameFormAndRangesWithSeparateKeys() {
        var glass = (SwitchItem) SettingsCatalogKt.getSETTINGS_GROUPS().get("quick_settings").stream()
                .flatMap(group -> group.getItems().stream())
                .filter(row -> row.getKey().equals(EXPERIMENTAL_LIQUID_GLASS)).findFirst().orElseThrow();
        var custom = (SwitchItem) glass.getChildren().get(0);
        assertEquals(TILE_GLASS_CUSTOM, custom.getKey());
        assertFalse(custom.getDefaultEnabled());
        var frost = (SwitchItem) custom.getChildren().get(0);
        assertEquals(TILE.frostEnabled(), frost.getKey());
        assertTrue(frost.getDefaultEnabled());
        var controls = new ArrayList<>(frost.getChildren());
        controls.addAll(custom.getChildren().subList(1, custom.getChildren().size()));
        assertEquals(List.of(TILE.frost(), TILE.blur(), TILE.refraction(), TILE.white(), TILE.black()),
                controls.stream().map(SettingsItem::getKey).toList());
        var defaults = read();
        for (SettingsItem item : controls) {
            var slider = ((SliderItem) item).getSlider();
            assertEquals(0, slider.getMin());
            assertEquals(item.getKey().equals(TILE.blur()) ? 10 : 100, slider.getMax());
            assertEquals(defaults.get(item.getKey(), -1), slider.getDefault());
        }
    }

    @Test public void legacyImportResetsStalePopupValuesAndClampsInvalidRanges() {
        prefs.edit().putInt(POPUP.refraction(), 10).putInt(POPUP.frost(), 99).commit();
        SettingsBackup.INSTANCE.restore(context, Map.of(
                NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true, SHADE.blur(), 71,
                SHADE.refraction(), 0, SHADE.black(), 101, SHADE.white(), -10));
        var restored = read();
        assertEquals(LiquidGlass.flags(10, 0, POPUP.defaultFrost()), NotificationFill.from(restored).popupFlags);
        for (var p : List.of(SHADE, POPUP)) {
            assertEquals(0, restored.get(p.white(), -1));
            assertEquals(100, restored.get(p.black(), -1));
            assertEquals(10, restored.get(p.blur(), -1));
        }
        prefs.edit().putInt(SHADE.frost(), Integer.MIN_VALUE).putInt(POPUP.frost(), Integer.MAX_VALUE).commit();
        var bounded = read();
        assertEquals(0, bounded.get(SHADE.frost(), -1));
        assertEquals(100, bounded.get(POPUP.frost(), -1));
    }
}
