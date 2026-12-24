package dev.rikumi.flymemod;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import java.util.WeakHashMap;

/** A preview exposes the card background, never a slice of the message's last line. */
final class NotificationStackContent implements View.OnAttachStateChangeListener {
    private static final class Fade {
        float original, applied;
        boolean used;
    }

    private final WeakHashMap<View, Fade> fades = new WeakHashMap<>();

    private static boolean isContent(View child) {
        // Some skins subclass these containers. Leave backgrounds and swipe menus alone.
        for (Class<?> type = child.getClass(); type != View.class; type = type.getSuperclass()) {
            String name = type.getName();
            if (name.equals("com.android.systemui.statusbar.notification.row.NotificationContentView")
                    || name.equals("com.android.systemui.statusbar.notification.stack.NotificationChildrenContainer"))
                return true;
        }
        return false;
    }

    void fade(View row, float fraction) {
        if (Build.VERSION.SDK_INT < 29 || !(row instanceof ViewGroup group)) return;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!isContent(child)) continue;
            // Keep SystemUI's normal alpha, visibility, redaction and backgrounds independent.
            float current = child.getTransitionAlpha();
            Fade fade = fades.get(child);
            if (fade == null) {
                fade = new Fade();
                fade.original = current;
                fades.put(child, fade);
                child.addOnAttachStateChangeListener(this);
            } else if (current != fade.applied) {
                fade.original = current;
            }
            fade.used = true;
            fade.applied = fade.original * fraction;
            if (current != fade.applied) child.setTransitionAlpha(fade.applied);
        }
    }

    void finishFrame(boolean stacked) {
        if (fades.isEmpty()) return;
        var iterator = fades.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            Fade fade = entry.getValue();
            if (stacked && fade.used) {
                fade.used = false;
            } else {
                restore(entry.getKey(), fade);
                iterator.remove();
            }
        }
    }

    private void restore(View child, Fade fade) {
        child.removeOnAttachStateChangeListener(this);
        if (Build.VERSION.SDK_INT >= 29 && child.getTransitionAlpha() == fade.applied)
            child.setTransitionAlpha(fade.original);
    }

    @Override public void onViewAttachedToWindow(View child) {}
    @Override public void onViewDetachedFromWindow(View child) {
        Fade fade = fades.remove(child);
        if (fade != null) restore(child, fade);
    }
}
