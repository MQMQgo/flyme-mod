package io.github.mqmqgo.flymemod.lite;

import android.os.SystemClock;
import android.view.View;
import java.lang.ref.WeakReference;

/**
 * Frame-paced slew-rate limiter with C1-continuous exponential ease-out deceleration.
 * Caps peak velocity at {@code maxRatePerSec} during fast flicks and smoothly eases out
 * as the animated value approaches the target instead of stopping abruptly at constant speed.
 */
final class RateLimitedSmoother {
    private static final float MAX_DT_SEC = 0.05f;
    private static final float INITIAL_STEP_DT_SEC = 0.008f;
    private static final long IDLE_RESET_MS = 64L;
    static final float DEFAULT_EASE_TIME_SEC = 0.060f;
    private static final float MIN_RATE_RATIO = 0.25f;

    private final float epsilon;
    private final float easeTimeSec;
    private boolean initialized;
    private float current;
    private float target;
    private float lastMaxRate;
    private long lastUpdateMs;
    private Frame frame;

    // One token per run. removeCallbacks cannot recall frames already collected
    // for this vsync, so a stopped run must never reuse the next run's callback.
    private final class Frame implements Runnable {
        final WeakReference<View> hostRef;
        boolean posted;
        Runnable onStep;

        Frame(View host) { hostRef = new WeakReference<>(host); }

        @Override
        public void run() {
            if (frame != this || !posted) return;
            posted = false;
            View host = hostRef.get();
            if (host == null || !host.isAttachedToWindow()) {
                cancel(host);
                return;
            }
            // step() retires this frame on arrival. Still deliver the final value.
            Runnable callback = onStep;
            step(host, lastMaxRate);
            if (callback != null) callback.run();
        }
    }

    RateLimitedSmoother(float epsilon) {
        this(epsilon, DEFAULT_EASE_TIME_SEC);
    }

    RateLimitedSmoother(float epsilon, float easeTimeSec) {
        this.epsilon = epsilon;
        this.easeTimeSec = Math.max(0.02f, easeTimeSec);
    }

    float update(View host, float nextTarget, float maxRatePerSec, Runnable onFrame) {
        if (!initialized || !Float.isFinite(nextTarget) || !Float.isFinite(maxRatePerSec)
                || maxRatePerSec <= 0f || Math.abs(nextTarget - current) <= epsilon
                || host == null || !host.isAttachedToWindow()) {
            snap(host, Float.isFinite(nextTarget) ? nextTarget : 0f);
            return current;
        }
        if (frame != null && frame.hostRef.get() != host) cancel(host);
        if (frame == null) frame = new Frame(host);
        frame.onStep = onFrame;
        target = nextTarget;
        lastMaxRate = maxRatePerSec;
        step(host, maxRatePerSec);
        return current;
    }

    private void step(View host, float maxRatePerSec) {
        long now = SystemClock.uptimeMillis();
        float dt;
        if (!frame.posted && (lastUpdateMs == 0L || now - lastUpdateMs > IDLE_RESET_MS)) {
            dt = INITIAL_STEP_DT_SEC;
            lastUpdateMs = now;
        } else if (now <= lastUpdateMs) {
            dt = 0f;
        } else {
            dt = Math.min(MAX_DT_SEC, (now - lastUpdateMs) / 1000f);
            lastUpdateMs = now;
        }
        float diff = target - current;
        float absDiff = Math.abs(diff);
        if (absDiff <= epsilon) {
            current = target;
            cancel(host);
            return;
        }
        if (dt > 0f) {
            // Exponential ease-out bounded between a crisp minimum finishing rate and the peak rate.
            float easedStep = absDiff * (1f - (float) Math.exp(-dt / easeTimeSec));
            float minStep = maxRatePerSec * MIN_RATE_RATIO * dt;
            float maxStep = maxRatePerSec * dt;
            float delta = Math.min(absDiff, Math.min(maxStep, Math.max(easedStep, minStep)));
            if (absDiff - delta <= epsilon) {
                current = target;
                cancel(host);
                return;
            }
            current += Math.copySign(delta, diff);
        }
        if (!frame.posted) {
            frame.posted = true;
            host.postOnAnimation(frame);
        }
    }

    void snap(View host, float value) {
        cancel(host);
        initialized = true;
        current = value;
        target = value;
        lastUpdateMs = SystemClock.uptimeMillis();
    }

    void cancel(View host) {
        // An aborted close has no remaining destination for onFlingEnd to flush.
        target = current;
        Frame previous = frame;
        frame = null;
        if (previous == null) return;
        previous.onStep = null;
        if (previous.posted) {
            View owner = previous.hostRef.get();
            if (owner == null) owner = host;
            if (owner != null) owner.removeCallbacks(previous);
        }
    }

    void reset() {
        cancel(null);
        initialized = false;
        current = 0f;
        target = 0f;
        lastUpdateMs = 0L;
    }

    boolean isSettling() {
        return frame != null;
    }

    float current() {
        return current;
    }

    float target() {
        return target;
    }

    void setMaxRate(float maxRatePerSec) {
        if (Float.isFinite(maxRatePerSec) && maxRatePerSec > 0f) {
            lastMaxRate = maxRatePerSec;
        }
    }
}
