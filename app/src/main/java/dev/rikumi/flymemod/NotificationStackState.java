package dev.rikumi.flymemod;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Only touch the layout model between StackScrollAlgorithm and SystemUI's own animator. */
final class NotificationStackState {
    private final Field hidden, gone, inShelf, height, clipBottom, clipTop;
    private final FloatProperty y, z, scaleX, scaleY, alpha;

    NotificationStackState(Class<?> type) throws ReflectiveOperationException {
        hidden = required(type, "hidden");
        gone = required(type, "gone");
        inShelf = required(type, "inShelf");
        height = required(type, "height");
        clipBottom = field(type, "clipBottomAmount");
        clipTop = field(type, "clipTopAmount");
        y = new FloatProperty(type, "YTranslation");
        z = new FloatProperty(type, "ZTranslation");
        scaleX = new FloatProperty(type, "ScaleX");
        scaleY = new FloatProperty(type, "ScaleY");
        alpha = new FloatProperty(type, "Alpha");
    }

    static Field field(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field result = c.getDeclaredField(name);
                result.setAccessible(true);
                return result;
            } catch (NoSuchFieldException ignored) {}
        }
        return null;
    }

    static Field required(Class<?> type, String name) throws NoSuchFieldException {
        Field result = field(type, name);
        if (result == null) throw new NoSuchFieldException(type.getName() + "." + name);
        return result;
    }

    static Method method(Class<?> type, String name, Class<?>... parameters) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method result = c.getDeclaredMethod(name, parameters);
                result.setAccessible(true);
                return result;
            } catch (NoSuchMethodException ignored) {}
        }
        return null;
    }

    private static final class FloatProperty {
        private final Method get, set;
        private final Field backing;
        FloatProperty(Class<?> type, String name) throws NoSuchFieldException {
            get = method(type, "get" + name);
            set = method(type, "set" + name, float.class);
            Field f = field(type, "m" + name);
            if (f == null && (get == null || set == null))
                f = required(type, Character.toLowerCase(name.charAt(0)) + name.substring(1));
            backing = f;
        }
        float read(Object owner) throws ReflectiveOperationException {
            return get != null ? ((Number) get.invoke(owner)).floatValue() : backing.getFloat(owner);
        }
        void write(Object owner, float value) throws ReflectiveOperationException {
            if (set != null) set.invoke(owner, value);
            else backing.setFloat(owner, value);
        }
    }

    static final class Card extends NotificationStackLayout.Row {
        int childIndex;
        private WeakReference<Object> state;
        private boolean wasHidden, changed, clipped;
        private float originalAlpha, originalZ, originalXScale, originalYScale;
        private int originalHeight, originalClip, originalTopClip;

        boolean matches(Object viewState) { return state != null && state.get() == viewState; }
    }

    // ExpandableView.resetViewState() seeds scale from the displayed View, including
    // intermediate animation values. Track ownership by native state, never by list index.
    final class PreviewScales {
        private final WeakHashMap<Object, BaseScale> applied = new WeakHashMap<>();

        void remember(Card card) {
            if (card.scale >= 1 || !card.changed || card.opacity <= .001f) return;
            Object state = card.state.get();
            if (state == null || card.originalXScale <= 0 || card.originalYScale <= 0) return;
            BaseScale base = applied.get(state);
            if (base == null) {
                base = new BaseScale(card.originalXScale, card.originalYScale);
                applied.put(state, base);
            }
            base.minimum = Math.min(base.minimum, card.scale);
        }

        void afterReset() throws ReflectiveOperationException {
            if (applied.isEmpty()) return;
            var iterator = applied.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                Object state = entry.getKey();
                BaseScale base = entry.getValue();
                float x = scaleX.read(state) / base.x;
                float y = scaleY.read(state) / base.y;
                // Stop once restored or when a different system animation owns the transform.
                if (x >= 1f || x < base.minimum - .001f || Math.abs(x - y) > .001f) {
                    iterator.remove();
                    continue;
                }
                scaleX.write(state, base.x);
                scaleY.write(state, base.y);
            }
        }
    }

    private static final class BaseScale {
        final float x, y;
        float minimum = 1;
        BaseScale(float x, float y) { this.x = x; this.y = y; }
    }

    boolean read(Card card, Object state, boolean keyguard) throws ReflectiveOperationException {
        if (state == null || gone.getBoolean(state)) return false;
        boolean shelf = inShelf.getBoolean(state);
        boolean invisible = hidden.getBoolean(state);
        float opacity = alpha.read(state);
        // Only ordinary shade overflow may be promoted from the shelf. Never promote
        // notifications hidden or redacted by the lockscreen or the current shade state.
        if ((invisible || opacity <= 0f) && !shelf) return false;
        if (keyguard && (invisible || shelf || opacity <= 0f)) return false;
        card.top = y.read(state);
        card.originalHeight = card.height = height.getInt(state);
        if ((card.height <= 0 && !shelf) || !Float.isFinite(card.top) || !Float.isFinite(opacity)) return false;
        if (card.state == null || card.state.get() != state) card.state = new WeakReference<>(state);
        card.shelf = shelf;
        card.wasHidden = invisible;
        card.originalAlpha = opacity;
        card.alpha = invisible ? 0f : opacity;
        return true;
    }

    void apply(Card card, float progress) throws ReflectiveOperationException {
        Object state = card.state.get();
        if (state == null) return;
        if (card.opacity <= .001f) {
            card.changed = true;
            hidden.setBoolean(state, true);
            alpha.write(state, 0f);
            return;
        }
        card.originalZ = z.read(state);
        card.originalXScale = scaleX.read(state);
        card.originalYScale = scaleY.read(state);
        card.originalClip = clipBottom == null ? 0 : clipBottom.getInt(state);
        card.originalTopClip = clipTop == null ? 0 : clipTop.getInt(state);
        card.changed = true;
        y.write(state, card.y);
        z.write(state, card.originalZ + card.elevation);
        scaleX.write(state, card.originalXScale * card.scale);
        scaleY.write(state, card.originalYScale * card.scale);
        alpha.write(state, card.opacity);
        height.setInt(state, card.displayHeight);
        if (card.shelf) {
            hidden.setBoolean(state, false);
            inShelf.setBoolean(state, false);
        }
        if (clipTop != null && (card.shelf || card.previewClip > 0))
            clipTop.setInt(state, Math.max(card.shelf ? 0 : card.originalTopClip, card.previewClip));
        if (clipBottom != null && card.originalClip > 0)
            clipBottom.setInt(state, Math.round(card.originalClip * progress));
    }

    void clipAtButton(Card card, float bottom) throws ReflectiveOperationException {
        if (clipBottom == null) return;
        Object state = card.state.get();
        if (state == null || hidden.getBoolean(state) || inShelf.getBoolean(state)) return;
        float scale = card.changed ? card.scale : 1f;
        float top = card.changed ? card.visualTop() : card.top;
        int size = card.changed ? card.displayHeight : card.height;
        int overflow = Math.min(size, (int) Math.ceil(size - (bottom - top) / scale));
        if (overflow <= 0) return;
        int before = clipBottom.getInt(state);
        if (overflow <= before) return;
        if (!card.changed) {
            card.originalClip = before;
            card.clipped = true;
        }
        clipBottom.setInt(state, overflow);
    }

    void restore(Card card) throws ReflectiveOperationException {
        if (card.clipped) {
            card.clipped = false;
            Object state = card.state.get();
            if (state != null) clipBottom.setInt(state, card.originalClip);
        }
        if (!card.changed) return;
        card.changed = false;
        Object state = card.state.get();
        if (state == null) return;
        hidden.setBoolean(state, card.wasHidden);
        alpha.write(state, card.originalAlpha);
        if (card.opacity <= .001f) return;
        y.write(state, card.top);
        z.write(state, card.originalZ);
        scaleX.write(state, card.originalXScale);
        scaleY.write(state, card.originalYScale);
        height.setInt(state, card.originalHeight);
        inShelf.setBoolean(state, card.shelf);
        if (clipTop != null && (card.shelf || card.previewClip > 0)) clipTop.setInt(state, card.originalTopClip);
        if (clipBottom != null) clipBottom.setInt(state, card.originalClip);
    }
}
