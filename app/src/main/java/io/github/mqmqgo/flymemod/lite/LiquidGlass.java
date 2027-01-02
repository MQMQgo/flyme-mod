package io.github.mqmqgo.flymemod.lite;

/** The batch passes each tile's optical settings in the exact integer range of a float4. */
final class LiquidGlass {
    static final int OFF = 0;
    static final int TILE_DEFAULT_DP = 3;
    static final int NOTIFICATION_DEFAULT_DP = 3;
    static final int MAX_DP = 10;
    static final int REFRACTION_DEFAULT = 45;
    static final boolean FROST_ENABLED_DEFAULT = true;
    static final int SHADE_FROST_DEFAULT = 40;
    static final int POPUP_FROST_DEFAULT = 50;
    static final int WHITE_DEFAULT = 8;
    static final int BLACK_DEFAULT = 12;

    static int clamp(int dp) {
        return Math.max(0, Math.min(MAX_DP, dp));
    }

    static int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    static int read(SettingsSnapshot snapshot, String enabledKey, String radiusKey, int defaultDp,
            String refractionKey) {
        if (!snapshot.enabled(enabledKey)) return OFF;
        return flags(snapshot.get(radiusKey, defaultDp), snapshot.get(refractionKey, REFRACTION_DEFAULT));
    }

    static int flags(int dp, int refraction) {
        return flags(dp, refraction, 0);
    }

    // pN.w is a 32-bit float. Bits 0..2 specify geometry, bit 3 keeps the rim
    // when all sliders are zero. Depth (4..7), refraction (8..14) and frost
    // (15..21) fit in its 24-bit significand without changing the uniform layout.
    static int flags(int dp, int refraction, int frost) {
        return 8 | (clamp(dp) << 4) | (clampPercent(refraction) << 8) | (clampPercent(frost) << 15);
    }

    private LiquidGlass() {}
}
