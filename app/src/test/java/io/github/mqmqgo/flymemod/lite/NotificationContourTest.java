package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.content.Context;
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
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, application = Application.class, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NotificationContourTest {
    private static final String STYLE = ModuleSettings.NOTIFICATION_CONTOUR_STYLE;
    private static final String ENABLED = ModuleSettings.NOTIFICATION_CONTOUR;

    @After public void reset() {
        ContourInnerLight.setNotificationStyle(ModuleSettings.CONTOUR_CLASSIC);
        ContourInnerLight.setNotificationLiquidGlass(false);
    }

    @Test public void styleIsAnIndependentChoiceAndSurvivesBackup() {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = ModuleSettings.preferences(context);
        var provider = Robolectric.buildContentProvider(SettingsProvider.class)
                .create(ModuleSettings.URI.getAuthority()).get();
        var toggle = (SwitchItem) SettingsCatalogKt.getSETTINGS_GROUPS().get("notification").stream()
                .flatMap(group -> group.getItems().stream())
                .filter(item -> ENABLED.equals(item.getKey())).findFirst().orElseThrow();
        var select = (SelectItem) toggle.getChildren().get(0);
        assertEquals(STYLE, select.getKey());
        assertEquals(List.of("经典", "柔光玻璃"), select.getOptions());
        assertEquals(ModuleSettings.CONTOUR_CLASSIC, select.getDefaultValue());
        prefs.edit().clear().putBoolean(ENABLED, true).commit();
        var backup = SettingsBackup.INSTANCE;
        var previous = backup.encode(context);
        assertEquals(0, read(provider).get(STYLE, -1));
        prefs.edit().putBoolean(ENABLED, false).putInt(STYLE, 1).commit();
        var saved = backup.decode(new ByteArrayInputStream(backup.encode(context).getBytes(StandardCharsets.UTF_8)));
        prefs.edit().clear().commit();
        backup.restore(context, saved);
        assertEquals(1, read(provider).get(STYLE, -1));
        assertFalse(read(provider).enabled(ENABLED));
        prefs.edit().putBoolean(ENABLED, true).commit();
        assertEquals(1, read(provider).get(STYLE, -1));
        for (int unknown : new int[]{-1, 2, 999}) {
            prefs.edit().putInt(STYLE, unknown).commit();
            assertEquals(0, read(provider).get(STYLE, -1));
            assertEquals(Integer.valueOf(0), select.getResolveInitialValue().invoke(prefs, context));
        }
        backup.restore(context, backup.decode(new ByteArrayInputStream(previous.getBytes(StandardCharsets.UTF_8))));
        assertTrue(read(provider).enabled(ENABLED));
        assertEquals(0, read(provider).get(STYLE, -1));
    }

    private static SettingsSnapshot read(SettingsProvider provider) {
        try (Cursor cursor = provider.query(ModuleSettings.URI, null, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            return new SettingsSnapshot(cursor.getColumnNames(), cursor::getInt);
        }
    }

    @Test public void liquidGlassAndOtherScenesAreIndependent() {
        for (boolean glass : new boolean[]{true, false}) {
            ContourInnerLight.setNotificationLiquidGlass(glass);
            for (int style : new int[]{0, 1, 0, 1, -1}) {
                ContourInnerLight.setNotificationStyle(style);
                assertEquals(glass, ContourInnerLight.isLiquidGlassForScene(ContourInnerLight.SCENE_NOTIFICATION));
                assertEquals(style == 1, ContourInnerLight.softForScene(ContourInnerLight.SCENE_NOTIFICATION));
                assertFalse(ContourInnerLight.softForScene(ContourInnerLight.SCENE_TILE));
                assertFalse(ContourInnerLight.softForScene(ContourInnerLight.SCENE_SLIDER));
                assertFalse(ContourInnerLight.softForScene(ContourInnerLight.SCENE_LAUNCHER_CARD));
                assertFalse(ContourInnerLight.softForScene(ContourInnerLight.SCENE_LAUNCHER_ICON));
            }
        }
    }

    private static RuntimeShader shader() throws Exception {
        return new RuntimeShader(Files.readString(Path.of("src/main/assets/coloros_material/contour_soft.agsl")));
    }

    private static Bitmap draw(RuntimeShader shader, int height, boolean night, boolean masked, float... radii) {
        shader.setFloatUniform("u_size", 512, height);
        shader.setFloatUniform("u_notificationCorners", radii);
        ContourInnerLight.configureSoft(shader, 1.5f, night,
                masked ? ContourInnerLight.MASK_PATH : ContourInnerLight.MASK_NONE);
        Bitmap result = Bitmap.createBitmap(512, height, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint();
        paint.setShader(shader);
        // SystemUI uses a hardware canvas. Robolectric's native Skia can evaluate this shader
        // into a bitmap for pixel assertions when the test canvas reports that capability.
        Canvas canvas = new Canvas(result) {
            @Override public boolean isHardwareAccelerated() { return true; }
        };
        canvas.drawRect(0, 0, 512, height, paint);
        return result;
    }

    private static int alpha(Bitmap image, int x, int y) {
        return Color.alpha(image.getPixel(x, y));
    }

    @Test public void allSidesGlowInwardsWithoutFillingTheCard() throws Exception {
        var shader = shader();
        for (int height : new int[]{90, 226}) {
            Bitmap day = draw(shader, height, false, false, 34, 34, 34, 34);
            Bitmap night = draw(shader, height, true, false, 34, 34, 34, 34);
            for (Bitmap image : new Bitmap[]{day, night}) {
                int mid = height / 2;
                int side = alpha(image, 0, mid);
                assertTrue(side > alpha(image, 2, mid));
                assertTrue(alpha(image, 2, mid) > alpha(image, 6, mid));
                assertTrue(alpha(image, 6, mid) > 0);
                assertEquals(0, alpha(image, 12, mid));
                assertEquals(0, alpha(image, 256, mid));
                assertEquals(0, alpha(image, 0, 0));
                assertEquals(side, alpha(image, 511, mid));
                assertEquals(side, alpha(image, 256, 0));
                assertEquals(side, alpha(image, 256, height - 1));
                assertTrue(alpha(image, 10, 10) > side);
            }
            assertTrue(alpha(day, 0, 45) > alpha(night, 0, 45));
        }
    }

    @Test public void respectsIndividualCornersAndSwitchesOutOfNativeMask() throws Exception {
        var shader = shader();
        Bitmap mask = Bitmap.createBitmap(512, 90, Bitmap.Config.ARGB_8888);
        mask.eraseColor(Color.RED);
        mask.setPixel(5, 45, Color.BLACK);
        mask.setPixel(6, 45, Color.TRANSPARENT);
        shader.setInputBuffer("uMask", new BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        Bitmap nativePath = draw(shader, 90, false, true, 34, 34, 0, 0);
        assertEquals(0, alpha(nativePath, 0, 45));
        assertTrue(alpha(nativePath, 5, 45) > 0);
        assertEquals(0, alpha(nativePath, 6, 45));
        assertEquals(0, alpha(nativePath, 256, 45));
        Bitmap group = draw(shader, 90, false, false, 34, 34, 0, 0);
        assertTrue(alpha(group, 0, 45) > 0);
        assertEquals(0, alpha(group, 0, 0));
        assertTrue(alpha(group, 0, 89) > 0);
        assertTrue(alpha(group, 511, 89) > 0);
        assertEquals(0, alpha(group, 511, 0));
    }
}
