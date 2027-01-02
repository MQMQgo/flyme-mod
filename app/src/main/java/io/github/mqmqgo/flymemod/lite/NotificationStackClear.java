package io.github.mqmqgo.flymemod.lite;

/**
 * Keep the last displayed stack while SystemUI removes notifications. The
 * button callback can precede the flag, and the flag can drop before the last
 * layout pass. Neither transition should expose a frame of the complete list.
 */
final class NotificationStackClear {
    private static final int FADE_MS = 120;
    private static final int QUIET_MS = 48;
    private static final int MAX_TAIL_MS = 500;

    private long start = -1;
    private long fading = -1;
    private long released = -1;
    private long quiet = -1;

    void begin(long now) {
        if (!active()) start = now;
        released = quiet = -1;
    }

    void reset() { start = fading = released = quiet = -1; }

    boolean active() { return start >= 0; }

    boolean fading() { return fading >= 0; }

    boolean hold(boolean clearing, boolean animating, long now) {
        if (clearing) {
            begin(now);
        }
        if (!active()) return false;
        // A button request with no removable rows is a no-op. Do not blink
        // the preview while waiting for SystemUI to confirm a removal.
        if (fading < 0 && (clearing || animating)) fading = now;
        if (clearing) return true;
        if (released < 0) released = now;
        if (animating) quiet = -1;
        else if (quiet < 0) quiet = now;
        // A running animation may be unrelated. Never wait for it indefinitely.
        if (now - released >= MAX_TAIL_MS
                || (quiet >= 0 && now - quiet >= QUIET_MS && now - start >= FADE_MS)) {
            reset();
            return false;
        }
        return true;
    }

    float edgeAlpha(long now) {
        if (fading < 0) return 1;
        float t = Math.min(1f, Math.max(0f, (now - fading) / (float) FADE_MS));
        return 1 - t * t * (3 - 2 * t);
    }
}
