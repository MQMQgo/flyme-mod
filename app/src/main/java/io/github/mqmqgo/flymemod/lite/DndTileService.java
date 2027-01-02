package io.github.mqmqgo.flymemod.lite;

/** Discovery entry; SystemUI uses its native 2x1 DndTile when active, and falls back gracefully otherwise. */
public final class DndTileService extends FocusDndTileService {
    static final String SPEC = "custom(" + BuildConfig.APPLICATION_ID + "/.DndTileService)";
    static final String FULL_SPEC = "custom(" + BuildConfig.APPLICATION_ID + "/" + BuildConfig.APPLICATION_ID + ".DndTileService)";
}
