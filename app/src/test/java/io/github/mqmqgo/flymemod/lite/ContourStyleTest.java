package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static io.github.mqmqgo.flymemod.lite.ContourInnerLight.*;
import static io.github.mqmqgo.flymemod.lite.ModuleSettings.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, application = Application.class, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ContourStyleTest {
    private record Option(String page, String toggle, String style, int... scenes) {}

    private static final List<Option> OPTIONS = List.of(
            new Option("desktop", ICON_CONTOUR, ICON_CONTOUR_STYLE, SCENE_LAUNCHER_ICON, SCENE_LAUNCHER_CARD),
            new Option("desktop", MENU_CONTOUR, MENU_CONTOUR_STYLE, SCENE_LAUNCHER_MENU),
            new Option("desktop", WIDGET_CONTOUR, WIDGET_CONTOUR_STYLE, SCENE_LAUNCHER_WIDGET),
            new Option("quick_settings", TILES_CONTOUR, TILES_CONTOUR_STYLE, SCENE_TILE, SCENE_SLIDER),
            new Option("notification", NOTIFICATION_CONTOUR, NOTIFICATION_CONTOUR_STYLE, SCENE_NOTIFICATION));

    @After public void reset() {
        setNotificationStyle(CONTOUR_CLASSIC);
        setControlCenterStyle(CONTOUR_CLASSIC);
        setLauncherStyles(new SettingsSnapshot(new String[0], i -> null));
    }

    @Test public void everySwitchHasItsOwnSelector() {
        for (Option option : OPTIONS) {
            SwitchItem toggle = (SwitchItem) SettingsCatalogKt.getSETTINGS_GROUPS().get(option.page).stream()
                    .flatMap(group -> group.getItems().stream())
                    .filter(item -> option.toggle.equals(item.getKey())).findFirst().orElseThrow();
            assertEquals(1, toggle.getChildren().size());
            SelectItem selector = (SelectItem) toggle.getChildren().get(0);
            assertEquals(option.style, selector.getKey());
            assertEquals(List.of("经典", "柔光玻璃"), selector.getOptions());
            assertEquals(List.of(CONTOUR_CLASSIC, CONTOUR_SOFT), selector.getValues());
            assertEquals(CONTOUR_CLASSIC, selector.getDefaultValue());
        }
    }

    @Test public void switchingBackToClassicRestoresTheOriginalIconShadow() {
        int size = 64;
        int[] pixels = new int[size * size];
        Arrays.fill(pixels, Color.WHITE);
        for (int y = 16; y < 48; y++) Arrays.fill(pixels, y * size + 16, y * size + 48, 0);
        Arrays.fill(pixels, pixels.length - size, pixels.length, 0x20000000);
        int[] input = pixels.clone();
        setLauncherStyles(new SettingsSnapshot(new String[]{ICON_CONTOUR_STYLE}, i -> CONTOUR_SOFT));
        var layers = new LauncherContourRenderer.IconLayers(input, size, size, 2f, size);
        assertArrayEquals(pixels, input);
        int generation = layers.mask.getGenerationId();
        setLauncherStyles(new SettingsSnapshot(new String[]{ICON_CONTOUR_STYLE}, i -> CONTOUR_CLASSIC));
        for (int i = 0; i < pixels.length; i++) pixels[i] = (pixels[i] >>> 24) >= 64 ? Color.BLACK : 0;
        Bitmap expected = Bitmap.createBitmap(IconInnerShadow.pixels(pixels, size, size, 6f),
                size, size, Bitmap.Config.ARGB_8888);
        Bitmap restored = layers.shadow();
        assertTrue(expected.sameAs(restored));
        assertEquals(generation, layers.mask.getGenerationId());
        assertSame(restored, layers.shadow());
    }

    private static SettingsSnapshot read(SettingsProvider provider) {
        try (Cursor cursor = provider.query(URI, null, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            return new SettingsSnapshot(cursor.getColumnNames(), cursor::getInt);
        }
    }

    @Test public void upgradeAndAllStyleCombinationsRoundTripIndependently() {
        var context = RuntimeEnvironment.getApplication();
        var prefs = ModuleSettings.preferences(context);
        var provider = Robolectric.buildContentProvider(SettingsProvider.class).create(URI.getAuthority()).get();
        prefs.edit().clear().putInt(NOTIFICATION_CONTOUR_STYLE, CONTOUR_SOFT).commit();
        var previous = read(provider);
        for (Option option : OPTIONS)
            assertEquals(option.style.equals(NOTIFICATION_CONTOUR_STYLE) ? 1 : 0, previous.get(option.style, -1));

        var backup = SettingsBackup.INSTANCE;
        for (int bits = 0; bits < 1 << OPTIONS.size(); bits++) {
            var edit = prefs.edit();
            for (int i = 0; i < OPTIONS.size(); i++) {
                Option option = OPTIONS.get(i);
                edit.putInt(option.style, (bits >> i) & 1).putBoolean(option.toggle, (i & 1) == 0);
            }
            edit.commit();
            var saved = backup.decode(new ByteArrayInputStream(backup.encode(context).getBytes(StandardCharsets.UTF_8)));
            prefs.edit().clear().commit();
            backup.restore(context, saved);
            SettingsSnapshot snapshot = read(provider);
            setLauncherStyles(snapshot);
            setControlCenterStyle(snapshot.get(TILES_CONTOUR_STYLE, 0));
            setNotificationStyle(snapshot.get(NOTIFICATION_CONTOUR_STYLE, 0));
            for (int i = 0; i < OPTIONS.size(); i++) {
                Option option = OPTIONS.get(i);
                assertEquals((i & 1) == 0, snapshot.enabled(option.toggle));
                int expected = (bits >> i) & 1;
                assertEquals(expected, snapshot.get(option.style, -1));
                for (int scene : option.scenes) assertEquals(option.style, expected == 1, softForScene(scene));
            }
        }
    }

    @Test public void silhouettesKeepHolesAndSeparateClassicAndSoftDepth() throws Exception {
        int size = 80;
        int[] pixels = new int[size * size];
        Arrays.fill(pixels, Color.WHITE);
        for (int y = 26; y < 54; y++) Arrays.fill(pixels, y * size + 26, y * size + 54, 0);
        pixels[0] = 0x20000000;
        int[] icon = IconContourPixels.mask(pixels, size, size, 4f);
        int[] widget = IconContourPixels.widgetMask(pixels, size, size, 4f);
        assertEquals(0, icon[0]);
        assertEquals(255, Color.alpha(widget[0]));
        for (int[] colors : new int[][]{icon, widget}) {
            assertEquals(255, Color.red(colors[40 * size + 5]));
            assertTrue(Color.green(colors[40 * size + 5]) < 128);
            Bitmap mask = Bitmap.createBitmap(colors, size, size, Bitmap.Config.ARGB_8888);
            var shader = new RuntimeShader(Files.readString(Path.of("src/main/assets/coloros_material/contour_soft.agsl")));
            shader.setInputBuffer("uMask", new BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            shader.setFloatUniform("u_size", size, size);
            shader.setFloatUniform("u_notificationCorners", 0, 0, 0, 0);
            configureSoft(shader, 2f, false, MASK_SILHOUETTE);
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            // Exercise Android's native Skia while retaining the output for pixel checks.
            Canvas canvas = new Canvas(out) {
                @Override public boolean isHardwareAccelerated() { return true; }
            };
            Paint paint = new Paint();
            paint.setShader(shader);
            canvas.drawPaint(paint);
            assertTrue(Color.alpha(out.getPixel(0, 40)) > Color.alpha(out.getPixel(5, 40)));
            assertTrue(Color.alpha(out.getPixel(5, 40)) > 0);
            assertTrue(Color.alpha(out.getPixel(25, 40)) > 0);
            assertEquals(0, out.getPixel(26, 40));
            assertEquals(0, out.getPixel(40, 40));
            assertEquals(0, out.getPixel(15, 15));
        }
    }

    @Test public void nativeMasksRequireMatchingShapeAndStyleDepth() {
        var cache = new ContourMaskCache();
        var path = new android.graphics.Path();
        path.addRoundRect(0, 0, 180, 72, 24, 24, android.graphics.Path.Direction.CW);
        float soft = softMaskDepth(2f);
        cache.remember(path, 180, 72, soft);
        assertTrue(cache.matches(new android.graphics.Path(path), 180, 72, soft));
        assertFalse(cache.matches(path, 180, 72, cardMaskDepth(2f)));
        assertFalse(cache.matches(path, 180, 74, soft));
        assertTrue(cache.matches(path, 180, 72, soft));
        path.reset();
        path.addRoundRect(6, 6, 174, 66, 24, 24, android.graphics.Path.Direction.CW);
        assertFalse(cache.matches(path, 180, 72, soft));
        cache.remember(path, 180, 72, soft);
        assertTrue(cache.matches(path, 180, 72, soft));
    }
}
