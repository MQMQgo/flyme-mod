package dev.rikumi.flymemod;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

/** Run the production backdrop shader over a sharp edge and an opaque foreground mark. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, application = Application.class, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FrostRenderTest {
    private static final int SIZE = 192;
    private static final int MID = SIZE / 2;
    private static final int INSET = 4;

    private static Bitmap bitmap() {
        return Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
    }

    private static BitmapShader input(Bitmap bitmap) {
        var shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return shader;
    }

    private static Bitmap draw(Bitmap backdrop, int dp, int refraction, int frost, int mode)
            throws ReflectiveOperationException {
        var foreground = bitmap();
        foreground.setPixel(MID, MID, Color.MAGENTA);
        var shader = new RuntimeShader(TileBackdropBatch.SHADER);
        shader.setInputShader("sksl_layer", input(foreground));
        shader.setInputShader("sksl_background", input(backdrop));
        shader.setFloatUniform("sksl_alpha", 1);
        shader.setFloatUniform("uMeta", 1, 0, 0, 0);
        shader.setFloatUniform("uMediaMeta", -1, mode, 2, 0);
        for (String key : new String[]{"g0", "b0", "c0"}) {
            shader.setFloatUniform(key, INSET, INSET, SIZE - INSET, SIZE - INSET);
        }
        shader.setFloatUniform("p0", 32, 32, 1, 4 | LiquidGlass.flags(dp, refraction, frost));
        var paint = new Paint();
        paint.setShader(shader);
        paint.setBlendMode(BlendMode.SRC);
        var out = bitmap();
        var canvas = new Canvas(out);
        // Enable Android's hardware shader API on Robolectric's native Skia test canvas.
        Canvas.class.getMethod("setHwFeaturesInSwModeEnabled", boolean.class).invoke(canvas, true);
        canvas.drawPaint(paint);
        return out;
    }

    @Test public void frostSoftensOnlyTheBackdropEvenWithoutCentralBlur() throws Exception {
        var step = bitmap();
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) step.setPixel(x, y, x < MID ? Color.BLACK : Color.WHITE);
        }
        for (int mode = 0; mode < 4; mode++) {
            for (int dp : new int[]{0, 3, 10}) {
                int previous = -1;
                for (int frost : new int[]{0, 40, 100}) {
                    var card = draw(step, dp, 45, frost, mode);
                    assertEquals(Color.TRANSPARENT, card.getPixel(INSET, INSET));
                    assertEquals(Color.MAGENTA, card.getPixel(MID, MID));
                    int spread = 0;
                    for (int y = MID - 16; y <= MID + 16; y++) {
                        for (int x = MID - 40; x < MID + 40; x++) {
                            if (x == MID && y == MID) continue;
                            int pixel = card.getPixel(x, y);
                            assertEquals(255, Color.alpha(pixel));
                            assertEquals(Color.red(pixel), Color.green(pixel));
                            assertEquals(Color.red(pixel), Color.blue(pixel));
                            spread += Math.abs(Color.green(step.getPixel(x, y)) - Color.green(pixel));
                        }
                    }
                    assertTrue("Expected more diffusion at " + frost + "%", spread > previous);
                    previous = spread;
                }
            }
        }
    }

    @Test public void frostRetainsTheRimAndLensDisplacement() throws Exception {
        var gradient = bitmap();
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) gradient.setPixel(x, y, Color.rgb(x, y, 0));
        }
        for (int mode = 0; mode < 4; mode++) {
            var clear = draw(gradient, 0, 100, 0, mode);
            var frosted = draw(gradient, 0, 100, 100, mode);
            var flat = draw(gradient, 0, 0, 100, mode);
            for (int x = INSET + 1; x <= INSET + 5; x++) {
                assertEquals(clear.getPixel(x, MID), frosted.getPixel(x, MID));
                assertTrue(Color.red(frosted.getPixel(x, MID)) > x + 4);
            }
            int interior = MID - 40;
            int bent = Color.red(frosted.getPixel(interior, MID));
            assertTrue(bent > Color.red(flat.getPixel(interior, MID)) + 4);
            assertEquals(Color.red(clear.getPixel(interior, MID)), bent, 1);
        }
    }
}
