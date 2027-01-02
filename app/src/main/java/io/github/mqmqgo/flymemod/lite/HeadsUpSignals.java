package io.github.mqmqgo.flymemod.lite;

import static io.github.mqmqgo.flymemod.lite.NotificationStackState.field;
import static io.github.mqmqgo.flymemod.lite.NotificationStackState.method;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Resolve optional Flyme heads-up state once, including private members of the row's base class. */
final class HeadsUpSignals {
    private final Method pinned, away, headsUp, headsUpState, mustStay, pulsing, onKeyguard, showingLayout;
    private final Field active, animating, status, contentHeadsUp, headsHeight;

    HeadsUpSignals(Class<?> row) {
        pinned = method(row, "isPinned");
        away = method(row, "isHeadsUpAnimatingAway");
        headsUp = method(row, "isHeadsUp");
        headsUpState = method(row, "isHeadsUpState");
        mustStay = method(row, "mustStayOnScreen");
        pulsing = method(row, "showingPulsing");
        onKeyguard = method(row, "isOnKeyguard");
        active = field(row, "mIsHeadsUp");
        animating = field(row, "mIsHeadsUpAnimation");
        status = field(row, "mIsHeadsUpStatus");
        showingLayout = method(row, "getShowingLayout");
        Class<?> content = showingLayout == null ? null : showingLayout.getReturnType();
        contentHeadsUp = field(content, "mIsHeadsUp");
        headsHeight = field(content, "mHeadsUpHeight");
    }

    Object showingHeadsUp(Object row) {
        if (showingLayout == null || contentHeadsUp == null) return null;
        try {
            Object content = showingLayout.invoke(row);
            return content != null && yes(content, contentHeadsUp) ? content : null;
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }

    int contentHeight(Object content) {
        if (content == null || headsHeight == null) return 0;
        try { return headsHeight.getInt(content); }
        catch (IllegalAccessException | RuntimeException unavailable) { return 0; }
    }

    private static boolean yes(Object row, Method method) {
        if (method == null) return false;
        try { return Boolean.TRUE.equals(method.invoke(row)); }
        catch (ReflectiveOperationException | RuntimeException ignored) { return false; }
    }

    private static boolean yes(Object row, Field field) {
        if (field == null) return false;
        try { return Boolean.TRUE.equals(field.get(row)); }
        catch (IllegalAccessException | RuntimeException ignored) { return false; }
    }

    boolean pinnedOrLeaving(Object row) {
        return yes(row, pinned) || yes(row, away);
    }

    boolean standalone(Object row, boolean hasSurface) {
        if (yes(row, onKeyguard) || yes(row, pulsing)) return false;
        return pinnedOrLeaving(row) || showingHeadsUp(row) != null
                || hasSurface && (yes(row, headsUpState) || yes(row, headsUp) || yes(row, status));
    }

    // Notification entries can have several simultaneous row presentations. Only
    // accept weak signals on a desktop stack, never on a locked or expanded copy.
    boolean floating(Object row, boolean expanded, int barState, boolean hasSurface) {
        if (expanded || barState > 0 || yes(row, pulsing)) return false;
        if (pinnedOrLeaving(row)) return true;
        return barState == 0 && (hasSurface || yes(row, headsUpState) || yes(row, headsUp)
                || yes(row, mustStay) || yes(row, active) || yes(row, animating) || yes(row, status)
                || showingHeadsUp(row) != null);
    }
}
