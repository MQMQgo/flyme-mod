package dev.rikumi.flymemod;

/** Local optical radius. It is independent of both Flyme's panel blur and the card tint. */
final class LiquidGlass {
    static final int OFF = -1; // 0 still refracts the rim.
    static final int TILE_DEFAULT_DP = 3;
    static final int NOTIFICATION_DEFAULT_DP = 6;
    static final int MAX_DP = 10;

    static int clamp(int dp) {
        return Math.max(0, Math.min(MAX_DP, dp));
    }

    static int read(SettingsSnapshot snapshot, String enabledKey, String radiusKey, int defaultDp) {
        return snapshot.enabled(enabledKey) ? clamp(snapshot.get(radiusKey, defaultDp)) : OFF;
    }

    // The low three bits in pN.w belong to smooth corners, cutout and notification.
    // Keep the radius on the hit tile, including media cards in a mixed batch.
    static int flags(int dp) {
        return dp == OFF ? 0 : 8 | (clamp(dp) << 4);
    }

    private LiquidGlass() {}
}
