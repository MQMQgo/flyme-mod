package io.github.mqmqgo.flymemod.lite;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Coordinates shade/control-center swipe motion state and per-frame UI budget.
 * During active drag or expansion/collapse animations, overall translation keeps full frame rate
 * while secondary decorative passes (contour rasterization, clip-bound traversal, repeated tints)
 * run best-effort within a tight time budget and reconcile cleanly once motion settles.
 */
final class ShadeMotionBudget {
    // 120Hz frame interval is 8.33ms. Reserve most of the frame for native translation/layout/sync.
    static final long BACKDROP_BUDGET_NANOS = 1_500_000L;   // 1.5ms max for TileBackdropHooks per motion frame
    static final long DECORATION_BUDGET_NANOS = 2_500_000L; // 2.5ms max for contour/foreground decoration per motion frame
    private static final long SETTLE_DELAY_MS = 220L;
    private static final long FLING_HOLD_MS = 380L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Runnable> SETTLED_LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile long motionUntilMs;
    private static volatile boolean settleScheduled;
    private static volatile boolean deferredWorkPending;

    private static float lastCenterFraction = -1f;
    private static float lastPanelFraction = -1f;
    private static float downX, downY;
    private static int touchSlop;
    private static boolean dragging;
    private static long frameStartNanos;
    private static long frameSeq;

    private static final Runnable SETTLE_TASK = () -> {
        settleScheduled = false;
        long now = SystemClock.uptimeMillis();
        if (now < motionUntilMs) {
            scheduleSettle(Math.max(60L, motionUntilMs - now + 40L));
            return;
        }
        if (!deferredWorkPending) return;
        deferredWorkPending = false;
        for (Runnable listener : SETTLED_LISTENERS) {
            try { listener.run(); } catch (RuntimeException ignored) {}
        }
    };

    static void addSettledListener(Runnable listener) {
        if (listener != null && !SETTLED_LISTENERS.contains(listener)) {
            SETTLED_LISTENERS.add(listener);
        }
    }

    static void install(HookInstaller installer) {
        installer.hook("com.flyme.systemui.controlcenter.phone.CenterController", "setExpandedFraction", chain -> {
            float fraction = (Float) chain.getArg(0);
            onFraction(fraction, false);
            return chain.proceed();
        }, float.class);
        installer.hook("com.android.systemui.shade.NotificationPanelViewController", "setExpandedFraction", chain -> {
            float fraction = (Float) chain.getArg(0);
            onFraction(fraction, true);
            return chain.proceed();
        }, float.class);
        installer.hook("com.android.systemui.shade.NotificationShadeWindowView", "dispatchTouchEvent", chain -> {
            MotionEvent event = (MotionEvent) chain.getArg(0);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                // A tap on an already expanded tile must not change its glass rendering.
                downX = event.getX();
                downY = event.getY();
                dragging = false;
                View window = (View) chain.getThisObject();
                touchSlop = ViewConfiguration.get(window.getContext()).getScaledTouchSlop();
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (!dragging && (Math.abs(event.getX() - downX) > touchSlop
                        || Math.abs(event.getY() - downY) > touchSlop)) dragging = true;
                if (dragging) markMotion(FLING_HOLD_MS);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                dragging = false;
            }
            return chain.proceed();
        }, MotionEvent.class);
    }

    private static void onFraction(float fraction, boolean panel) {
        boolean transit = fraction > 0.002f && fraction < 0.998f;
        float previous = panel ? lastPanelFraction : lastCenterFraction;
        if (panel) lastPanelFraction = fraction;
        else lastCenterFraction = fraction;
        if (previous < 0f ? transit : Math.abs(fraction - previous) > .0005f) {
            markMotion(transit ? FLING_HOLD_MS : SETTLE_DELAY_MS);
        }
    }

    static void pulseMotion(long holdMs) {
        markMotion(holdMs);
    }

    private static void markMotion(long holdMs) {
        long target = SystemClock.uptimeMillis() + holdMs;
        if (target > motionUntilMs) motionUntilMs = target;
        if (deferredWorkPending && !settleScheduled) {
            scheduleSettle(SETTLE_DELAY_MS);
        }
    }

    static void markDeferred() {
        deferredWorkPending = true;
        if (!settleScheduled) {
            scheduleSettle(SETTLE_DELAY_MS);
        }
    }

    private static void scheduleSettle(long delayMs) {
        settleScheduled = true;
        MAIN.removeCallbacks(SETTLE_TASK);
        MAIN.postDelayed(SETTLE_TASK, delayMs);
    }

    static boolean isAnimating() {
        // An interrupted split-shade transition can leave the last fraction between endpoints
        // or lose ACTION_UP. Only fresh input/animation pulses should keep reduced work active.
        return SystemClock.uptimeMillis() < motionUntilMs;
    }

    static long beginFrameIfNeeded() {
        long now = System.nanoTime();
        // A new frame starts whenever >4ms elapsed since the previous frame anchor.
        if (now - frameStartNanos > 4_000_000L) {
            frameStartNanos = now;
            frameSeq++;
        }
        return frameSeq;
    }

    static long currentFrameSeq() {
        return frameSeq;
    }

    static boolean hasBudget(long budgetNanos) {
        return (System.nanoTime() - frameStartNanos) < budgetNanos;
    }

    private ShadeMotionBudget() {}
}
