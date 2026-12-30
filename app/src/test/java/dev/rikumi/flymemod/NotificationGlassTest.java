package dev.rikumi.flymemod;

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
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static dev.rikumi.flymemod.ModuleSettings.*;
import static dev.rikumi.flymemod.NotificationGlassProfile.*;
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

    @Test public void bothTabsExposeAllTheirOwnSliders() {
        var rows = SettingsCatalogKt.getSETTINGS_GROUPS().get("notification").stream()
                .flatMap(group -> group.getItems().stream()).toList();
        var glass = (SwitchItem) rows.stream()
                .filter(row -> row.getKey().equals(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS)).findFirst().orElseThrow();
        var tabs = (GlassProfilesItem) glass.getChildren().get(0);
        assertTrue(glass.getCollapsibleChildren());
        assertEquals("heads_up_check", glass.getChildren().get(1).getKey());
        var keys = new HashSet<String>();
        for (var profile : List.of(SHADE, POPUP)) {
            var sliders = profile == SHADE ? tabs.getShade() : tabs.getPopup();
            assertEquals(List.of(profile.frost(), profile.blur(), profile.refraction(), profile.white(), profile.black()),
                    sliders.stream().map(SliderItem::getKey).toList());
            for (SliderItem row : sliders) {
                assertTrue(keys.add(row.getKey()));
                assertEquals(0, row.getSlider().getMin());
                assertEquals(row.getKey().equals(profile.blur()) ? 10 : 100, row.getSlider().getMax());
                assertEquals(read().get(row.getKey(), -1), row.getSlider().getDefault());
            }
        }
        assertEquals(10, keys.size());
        for (SettingsItem item : rows) {
            assertTrue(SettingsItemsKt.visibleForGlass(item, false));
            assertEquals(!List.of(NOTIFICATION_LIGHT_MODE_ENABLED, NOTIFICATION_DARK_MODE_ENABLED).contains(item.getKey()),
                    SettingsItemsKt.visibleForGlass(item, true));
        }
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
        assertEquals(LiquidGlass.flags(4, 23), LiquidGlass.read(snapshot, EXPERIMENTAL_LIQUID_GLASS,
                TILE_GLASS_BLUR_DP, 3, TILE_GLASS_REFRACTION));
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, false).commit();
        var off = NotificationFill.from(read());
        assertEquals(0, off.popupFlags);
        assertEquals(0, off.shadeFlags);
        assertFalse(off.enabled(false));
        assertFalse(off.enabled(true));
        prefs.edit().putBoolean(NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, true).commit();
        assertEquals(fill.popupFlags, NotificationFill.from(read()).popupFlags);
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
