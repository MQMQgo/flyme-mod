package dev.rikumi.flymemod;

/** The batch passes each tile's optical settings in the exact integer range of a float4. */
final class LiquidGlass {
    static final int OFF = 0;
    static final int TILE_DEFAULT_DP = 3;
    static final int NOTIFICATION_DEFAULT_DP = 3;
    static final int MAX_DP = 10;
    static final int REFRACTION_DEFAULT = 45;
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

    // pN.w bits 0..2 belong to the shape. Bit 3 preserves the rim even with both
    // sliders at zero. Bits 4..7 store blur dp, bits 8..14 store refraction percent.
    static int flags(int dp, int refraction) {
        return 8 | (clamp(dp) << 4) | (clampPercent(refraction) << 8);
    }

    private LiquidGlass() {}
}
