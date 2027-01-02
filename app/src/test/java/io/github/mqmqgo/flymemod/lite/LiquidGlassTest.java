package io.github.mqmqgo.flymemod.lite;

public final class LiquidGlassTest {
    private static int read(Integer enabled, Integer dp, Integer strength, int fallbackDp) {
        var snapshot = new SettingsSnapshot(new String[]{"enabled", "radius", "strength", "opacity"},
                i -> switch (i) {
                    case 0 -> enabled;
                    case 1 -> dp;
                    case 2 -> strength;
                    default -> Integer.valueOf(0);
                });
        return LiquidGlass.read(snapshot, "enabled", "radius", fallbackDp, "strength");
    }

    public static void main(String[] args) {
        assert read(null, null, null, 3) == LiquidGlass.OFF;
        assert read(0, 6, 45, 3) == LiquidGlass.OFF;
        assert read(1, null, null, 3) == LiquidGlass.flags(3, 45);
        assert read(1, 0, null, 3) == LiquidGlass.flags(0, 45);
        assert read(1, 0, 0, 3) == 8; // refract just the rim
        assert read(1, Integer.MIN_VALUE, Integer.MAX_VALUE, 3) == LiquidGlass.flags(0, 100);
        assert read(1, Integer.MAX_VALUE, Integer.MIN_VALUE, 3) == LiquidGlass.flags(LiquidGlass.MAX_DP, 0);

        // Decode the float4 exactly as the shader does, including all eight shape masks.
        for (int shape = 0; shape < 8; shape++) {
            assert (shape | LiquidGlass.OFF) < 8;
            for (int dp = 0; dp <= LiquidGlass.MAX_DP; dp++) {
                for (int strength = 0; strength <= 100; strength++) {
                    float flags = shape | LiquidGlass.flags(dp, strength);
                    assert flags >= 8f;
                    assert Math.floor(flags / 16f) % 16 == dp;
                    assert Math.floor(flags / 256f) % 128 == strength;
                    for (int frost = 0; frost <= 100; frost++) {
                        int packed = shape | LiquidGlass.flags(dp, strength, frost);
                        float word = packed;
                        assert (int) word == packed;
                        assert Math.floor(word / 32768f) == frost;
                        assert Math.floor(word / 256f) % 128 == strength;
                        assert Math.floor(word / 16f) % 16 == dp;
                        assert (packed & 15) == (shape | 8);
                        if (frost == 0) assert word == flags;
                    }
                    for (int bit = 1; bit <= 4; bit *= 2) {
                        assert Math.floor(flags / bit) % 2 == (shape / bit) % 2;
                    }
                }
            }
        }
        assert LiquidGlass.flags(3, 45, Integer.MIN_VALUE) == LiquidGlass.flags(3, 45);
        assert LiquidGlass.flags(3, 45, Integer.MAX_VALUE) == LiquidGlass.flags(3, 45, 100);
        System.out.println("PASS: all glass radii, central refraction, frost intensity and shape flags");
    }
}
