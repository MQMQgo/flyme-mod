package dev.rikumi.flymemod;

public final class LiquidGlassTest {
    private static int read(Integer enabled, Integer radius, int fallbackDp) {
        var snapshot = new SettingsSnapshot(new String[]{"enabled", "radius", "opacity"},
                i -> i == 0 ? enabled : i == 1 ? radius : Integer.valueOf(0));
        return LiquidGlass.read(snapshot, "enabled", "radius", fallbackDp);
    }

    public static void main(String[] args) {
        for (int fallback : new int[]{LiquidGlass.TILE_DEFAULT_DP, LiquidGlass.NOTIFICATION_DEFAULT_DP}) {
            assert fallback > 0 && fallback <= LiquidGlass.MAX_DP;
            assert read(null, null, fallback) == LiquidGlass.OFF;
            assert read(0, 6, fallback) == LiquidGlass.OFF;
            assert read(1, null, fallback) == fallback;
            assert read(1, 0, fallback) == 0;
            assert read(1, Integer.MIN_VALUE, fallback) == 0;
            assert read(1, Integer.MAX_VALUE, fallback) == LiquidGlass.MAX_DP;
        }

        // Decode pN.w exactly as the fragment shader does, including mixed batches.
        for (int shape = 0; shape < 8; shape++) {
            for (int dp = LiquidGlass.OFF; dp <= LiquidGlass.MAX_DP; dp++) {
                float flags = shape | LiquidGlass.flags(dp);
                assert (flags >= 8f) == (dp != LiquidGlass.OFF);
                assert (int) Math.floor(flags / 16f) == Math.max(0, dp);
                for (int bit = 1; bit <= 4; bit *= 2) {
                    assert Math.floor(flags / bit) % 2 == (shape / bit) % 2;
                }
            }
        }
        System.out.println("PASS: glass defaults, zero-radius refraction, radius bounds and mixed tile flags");
    }
}
