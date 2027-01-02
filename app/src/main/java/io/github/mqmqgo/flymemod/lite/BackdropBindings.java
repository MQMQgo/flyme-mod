package io.github.mqmqgo.flymemod.lite;

import android.graphics.Rect;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Join a UI drawable to its render-thread snapshots without retaining either object. */
final class BackdropBindings {
    static final class Tracker {
        final TileBackdropBatch.Tile tile;
        final Rect position;
        private volatile boolean retired;
        // Only touched by Flyme's queued RenderNode callbacks and composition.
        private long frame = -1;
        private boolean reported;

        Tracker(TileBackdropBatch.Tile tile, Rect position) {
            this.tile = tile;
            this.position = position;
        }

        void moved(long number, int left, int top, int right, int bottom) {
            if (retired || (number > 0 && number < frame)) return;
            reported = true;
            frame = number;
            position.set(left, top, right, bottom);
        }

        void lost(long number) {
            // During reparenting, a late loss from the old display list must
            // not erase a position the new list supplied for the same frame.
            // An actual loss on the next frame still clears immediately.
            if (retired || (number > 0 && number <= frame)) return;
            reported = true;
            frame = number;
            position.setEmpty();
        }

        Rect bounds(Rect snapshot) {
            // Some framework versions snapshot the Rect before RenderThread
            // moves the node. With the native listener, keep its own snapshot.
            return retired ? null : reported ? position : snapshot;
        }
    }

    private final Map<Object, Tracker> drawables = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Object, Tracker> regions = Collections.synchronizedMap(new WeakHashMap<>());

    void attach(Object drawable, TileBackdropBatch.Tile tile, Rect position) {
        drawables.put(drawable, new Tracker(tile, position));
    }

    void detach(Object drawable) {
        Tracker tracker = drawables.remove(drawable);
        if (tracker != null) tracker.retired = true;
    }

    Tracker forDrawable(Object drawable) {
        return drawables.get(drawable);
    }

    void bind(Object drawable, Object region) {
        Tracker tracker = forDrawable(drawable);
        if (tracker != null) regions.put(region, tracker);
    }

    Tracker resolve(Object region, Rect rect) {
        Tracker tracker = regions.get(region);
        if (tracker != null || rect == null) return tracker;
        // Flyme may recreate a region outside the snapshot cache. Recover by
        // identity only. Equal coordinates can belong to a completely different row.
        synchronized (drawables) {
            for (Tracker candidate : drawables.values()) {
                if (candidate.position == rect) {
                    regions.put(region, candidate);
                    return candidate;
                }
            }
        }
        return null;
    }
}
