package io.github.mqmqgo.flymemod.lite;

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
        return draw(backdrop, dp, refraction, frost, mode, true);
    }

    private static Bitmap draw(Bitmap backdrop, int dp, int refraction, int frost, int mode, boolean notification)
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
        shader.setFloatUniform("p0", 32, 32, 1, (notification ? 4 : 0) | LiquidGlass.flags(dp, refraction, frost));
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

    @Test public void restingButtonsMatchTheShadeAndMotionPreservesTheLensCenter() throws Exception {
        var gradient = bitmap();
        var noise = bitmap();
        var random = new java.util.Random(518);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                gradient.setPixel(x, y, Color.rgb(x, x, y));
                noise.setPixel(x, y, random.nextInt() | 0xff000000);
            }
        }
        for (int mode : new int[]{0, 2}) {
            for (int frost : new int[]{0, 40, 100}) {
                var tile = draw(noise, 4, 64, frost, mode, false);
                assertTrue(tile.sameAs(draw(noise, 4, 64, frost, mode, true)));
                var moving = draw(gradient, 4, 64, frost, mode + 1, false);
                var shade = draw(gradient, 4, 64, frost, mode + 1, true);
                assertEquals(Color.MAGENTA, moving.getPixel(MID, MID));
                assertEquals(Color.TRANSPARENT, moving.getPixel(INSET, INSET));
                for (int i = INSET; i < MID; i++) {
                    assertEquals(Color.green(shade.getPixel(i, MID)), Color.green(moving.getPixel(i, MID)), 1);
                    assertEquals(Color.blue(shade.getPixel(MID, i)), Color.blue(moving.getPixel(MID, i)), 1);
                }
            }
        }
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

    @Test public void frostReachesAllFourRimsEvenWithZeroCentralBlur() throws Exception {
        for (boolean vertical : new boolean[]{true, false}) {
            var step = bitmap();
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    step.setPixel(x, y, (vertical ? x : y) < MID ? Color.BLACK : Color.WHITE);
                }
            }
            for (int mode = 0; mode < 4; mode++) {
                int previous = -1;
                for (int frost : new int[]{0, 40, 100}) {
                    var card = draw(step, 0, 0, frost, mode);
                    int spread = 0;
                    for (int edge : new int[]{INSET, INSET + 4, SIZE - INSET - 1, SIZE - INSET - 5}) {
                        int band = 0;
                        for (int i = MID - 20; i < MID + 20; i++) {
                            int pixel = vertical ? card.getPixel(i, edge) : card.getPixel(edge, i);
                            assertEquals(255, Color.alpha(pixel));
                            band += Math.abs((i < MID ? 0 : 255) - Color.green(pixel));
                        }
                        if (frost == 0) assertEquals(0, band);
                        else assertTrue("Sharp edge at " + edge, band > 120);
                        spread += band;
                    }
                    assertTrue(spread > previous);
                    previous = spread;
                }
            }
        }
    }

    @Test public void roundedCornersDiffuseWithoutSpreadingOutsideTheCard() throws Exception {
        var diagonal = bitmap();
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                diagonal.setPixel(x, y, Math.abs(x - MID) < Math.abs(y - MID) ? Color.BLACK : Color.WHITE);
            }
        }
        for (int mode = 0; mode < 4; mode++) {
            var clear = draw(diagonal, 0, 0, 0, mode);
            var frost = draw(diagonal, 0, 0, 50, mode);
            for (int sx : new int[]{1, -1}) {
                for (int sy : new int[]{1, -1}) {
                    int clearContrast = 0, frostContrast = 0;
                    for (int i = 8; i <= 20; i++) {
                        for (int j = 8; j <= 20; j++) {
                            int x = sx == 1 ? i : SIZE - 1 - i;
                            int y = sy == 1 ? j : SIZE - 1 - j;
                            int before = clear.getPixel(x, y), after = frost.getPixel(x, y);
                            assertEquals(Color.alpha(before), Color.alpha(after));
                            if (Color.alpha(before) != 255) continue;
                            clearContrast += Math.abs(2 * Color.green(before) - 255);
                            frostContrast += Math.abs(2 * Color.green(after) - 255);
                        }
                    }
                    assertTrue(frostContrast < 0.8 * clearContrast);
                }
            }
        }
    }

    @Test public void frostRetainsTheRimAndLensDisplacement() throws Exception {
        var gradient = bitmap();
        for (int y = 0; y < SIZE; y++) {
            // Green samples the lens center without the red/blue chromatic offsets.
            for (int x = 0; x < SIZE; x++) gradient.setPixel(x, y, Color.rgb(x, x, y));
        }
        for (int mode = 0; mode < 4; mode++) {
            var clear = draw(gradient, 0, 100, 0, mode);
            var frosted = draw(gradient, 0, 100, 100, mode);
            var flat = draw(gradient, 0, 0, 100, mode);
            for (int x = INSET + 1; x <= INSET + 5; x++) {
                int bent = Color.green(frosted.getPixel(x, MID));
                assertEquals(Color.green(clear.getPixel(x, MID)), bent, 1);
                assertTrue(bent > x + 4);
            }
            int interior = MID - 40;
            int bent = Color.red(frosted.getPixel(interior, MID));
            assertTrue(bent > Color.red(flat.getPixel(interior, MID)) + 4);
            assertEquals(Color.red(clear.getPixel(interior, MID)), bent, 1);
        }
    }
}
