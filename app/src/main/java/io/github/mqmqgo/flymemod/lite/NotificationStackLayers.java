package io.github.mqmqgo.flymemod.lite;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The list records its display list on the UI thread, but Flyme composes glass separately.
 * Both passes must fade the same rows. Only Layer.opacity() runs off the UI thread.
 * No token keeps a row or its host alive.
 */
final class NotificationStackLayers {
    final class Layer {
        float opacity() {
            Visibility current = visibility;
            float alpha = current.alpha;
            return alpha < 1 && current.rear.contains(this) ? alpha : 1f;
        }
        boolean folded() { return opacity() <= 0; }
    }

    private static final class Visibility {
        final Set<Layer> rear;
        volatile float alpha;

        Visibility(Set<Layer> rear) { this.rear = rear; }
    }

    private final WeakHashMap<Object, Layer> byRow = new WeakHashMap<>();
    private final Set<Layer> pending = new HashSet<>();
    private volatile Visibility visibility = new Visibility(Collections.emptySet());

    Layer layer(Object row) {
        Layer token = byRow.get(row);
        if (token == null) {
            token = new Layer();
            byRow.put(row, token);
        }
        return token;
    }

    // A scan can end early, for example when a later row is a heads-up.
    void begin() { pending.clear(); }

    void fold(Object row) { pending.add(layer(row)); }

    boolean matches(Object row, Layer token) { return token != null && byRow.get(row) == token; }

    void publish() {
        if (!pending.equals(visibility.rear)) visibility = new Visibility(new HashSet<>(pending));
        else visibility.alpha = 0;
        pending.clear();
    }

    // Retain the resting membership for a reverse scroll. Only one scalar is
    // published per frame, independent of the number of offscreen rows.
    void reveal(float alpha) { visibility.alpha = alpha; }

    void clear() {
        pending.clear();
        if (!visibility.rear.isEmpty()) visibility = new Visibility(Collections.emptySet());
    }

    boolean behind(Object row) {
        Layer layer = byRow.get(row);
        return layer != null && visibility.rear.contains(layer);
    }

    boolean folded(Object row) {
        Layer layer = byRow.get(row);
        return layer != null && layer.folded();
    }
}
