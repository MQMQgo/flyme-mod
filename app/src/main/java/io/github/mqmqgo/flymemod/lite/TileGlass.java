package io.github.mqmqgo.flymemod.lite;

/** Resolve the optical flags and both fills together when settings change. */
record TileGlass(int flags, int day, int night) {
    static final TileGlass OFF = new TileGlass(LiquidGlass.OFF, 0, 0);

    static TileGlass from(SettingsSnapshot settings) {
        if (!settings.enabled(ModuleSettings.EXPERIMENTAL_LIQUID_GLASS)) return OFF;
        // Linking follows the shade sliders, never its master switch or heads-up tab.
        // The original tile keys stay intact while the controls are linked.
        GlassProfile profile = settings.enabled(ModuleSettings.TILE_GLASS_CUSTOM)
                ? GlassProfile.TILE : GlassProfile.SHADE;
        return new TileGlass(profile.flags(settings), profile.color(settings, false), profile.color(settings, true));
    }

    boolean enabled() { return flags != LiquidGlass.OFF; }
}
