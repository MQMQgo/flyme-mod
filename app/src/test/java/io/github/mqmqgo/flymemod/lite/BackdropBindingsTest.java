package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.graphics.Rect;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, manifest = Config.NONE, application = Application.class)
public class BackdropBindingsTest {
    private final BackdropBindings bindings = new BackdropBindings();
    private final Object drawable = new Object(), region = new Object();
    private final TileBackdropBatch.Tile tile = new TileBackdropBatch.Tile();
    private final Rect live = new Rect();

    private BackdropBindings.Tracker attach() {
        tile.glassFlags = LiquidGlass.flags(3, 47, 60);
        bindings.attach(drawable, tile, live);
        bindings.bind(drawable, region);
        return bindings.forDrawable(drawable);
    }

    @Test public void returningFromControlCenterKeepsTheNewPositionInEitherCallbackOrder() {
        var tracker = attach();
        Rect snapshot = new Rect();
        for (int n = 1; n < 240; n++) {
            long frame = n * 3L;
            tracker.lost(frame - 1);
            assertTrue(tracker.bounds(snapshot).isEmpty());
            if ((n & 1) == 0) tracker.lost(frame);
            tracker.moved(frame, 20, n, 350, n + 80);
            tracker.lost(frame - 1);
            tracker.lost(frame);
            tracker.moved(frame - 1, 20, 0, 350, 80);
            var current = bindings.resolve(region, snapshot);
            assertEquals(new Rect(20, n, 350, n + 80), current.bounds(snapshot));
            assertEquals(tile.glassFlags, current.tile.glassFlags);
            tracker.lost(frame + 1);
            assertTrue(current.bounds(snapshot).isEmpty());
            tracker.moved(frame, 20, 0, 350, 80);
            assertTrue(current.bounds(snapshot).isEmpty());
        }
        assertTrue(snapshot.isEmpty());
    }

    @Test public void nativePositionAndUnnumberedLossAreRespected() {
        var tracker = attach();
        Rect snapshot = new Rect(20, 180, 260, 300);
        assertSame(snapshot, tracker.bounds(snapshot));
        tracker.moved(0, 20, 155, 260, 275);
        tracker.lost(0);
        assertTrue(tracker.bounds(snapshot).isEmpty());
        tracker.moved(1, 0, 14, 52, 64);
        tracker.lost(-1);
        assertTrue(tracker.bounds(snapshot).isEmpty());
    }

    @Test public void newSnapshotsUseIdentityAndRetiredCallbacksCannotTargetAnotherRow() {
        var tracker = attach();
        tracker.moved(24, 0, 0, 100, 100);
        assertSame(tracker, bindings.resolve(new Object(), live));
        assertNull(bindings.resolve(new Object(), new Rect(live)));
        assertNull(bindings.resolve(new Object(), null));
        bindings.detach(drawable);
        assertNull(bindings.forDrawable(drawable));
        assertNull(bindings.resolve(region, live).bounds(live));
        assertNull(bindings.resolve(new Object(), live));
        Object next = new Object();
        bindings.attach(next, tile, live);
        var replacement = bindings.forDrawable(next);
        replacement.moved(1, 10, 15, 90, 95);
        tracker.lost(25);
        tracker.moved(26, 0, 0, 100, 100);
        assertEquals(new Rect(10, 15, 90, 95), live);
        assertSame(replacement, bindings.resolve(new Object(), live));
    }
}
