package io.github.mqmqgo.flymemod.lite;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Read only. A notification state can be reused as the source of a later system animation. */
final class NotificationStackState {
    private final Field hidden, gone, inShelf, height, alpha, shouldBeVisible;
    private final Method getAlpha, getShouldBeVisible;

    NotificationStackState(Class<?> type) {
        hidden = field(type, "hidden");
        gone = field(type, "gone");
        inShelf = field(type, "inShelf");
        height = field(type, "height");
        alpha = field(type, "mAlpha");
        getAlpha = method(type, "getAlpha");
        shouldBeVisible = field(type, "shouldBeVisible");
        getShouldBeVisible = method(type, "getShouldBeVisible");
    }

    boolean gone(Object state) throws IllegalAccessException {
        return state == null || (gone != null && gone.getBoolean(state));
    }

    boolean shelf(Object state) throws IllegalAccessException {
        return inShelf != null && inShelf.getBoolean(state);
    }

    boolean visible(Object state) throws ReflectiveOperationException {
        if (gone(state) || shelf(state) || (hidden != null && hidden.getBoolean(state))) return false;
        if (getShouldBeVisible != null && Boolean.FALSE.equals(getShouldBeVisible.invoke(state))) return false;
        if (shouldBeVisible != null && Boolean.FALSE.equals(shouldBeVisible.get(state))) return false;
        Object opacity = getAlpha != null ? getAlpha.invoke(state) : alpha != null ? alpha.get(state) : null;
        return !(opacity instanceof Number value) || value.floatValue() > 0f;
    }

    int height(Object state) throws IllegalAccessException {
        return height == null ? 0 : height.getInt(state);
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
}
