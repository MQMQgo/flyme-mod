package dev.rikumi.flymemod;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The list records its display list on the UI thread, but Flyme composes glass separately.
 * Both passes must omit exactly the same rows. Only Layer.folded() runs off the UI thread.
 * No token keeps a row or its host alive.
 */
final class NotificationStackLayers {
    final class Layer {
        boolean folded() { return hidden.contains(this); }
    }

    private final WeakHashMap<Object, Layer> byRow = new WeakHashMap<>();
    private final Set<Layer> pending = new HashSet<>();
    private volatile Set<Layer> hidden = Collections.emptySet();

    Layer layer(Object row) {
        Layer token = byRow.get(row);
        if (token == null) {
            token = new Layer();
            byRow.put(row, token);
        }
        return token;
    }

    void fold(Object row) { pending.add(layer(row)); }

    void publish() {
        if (!pending.equals(hidden)) hidden = new HashSet<>(pending);
        pending.clear();
    }

    void clear() {
        pending.clear();
        if (!hidden.isEmpty()) hidden = Collections.emptySet();
    }

    boolean folded(Object row) {
        Layer layer = byRow.get(row);
        return layer != null && layer.folded();
    }
}
