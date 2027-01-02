package io.github.mqmqgo.flymemod.lite;

/**
 * Project the exposed backs into the live list. Native scroll drives both
 * directions. The projection and fade may trail a fast fling, never the native scroll.
 */
final class NotificationStackMotion {
    static final int DEFAULT_SPEED = 100, MIN_SPEED = 50, MAX_SPEED = 200;
    static final int FULL_TRAVEL_MS = 160;
    private static final int MAX_FRAME_MS = 32;

    static int clampSpeed(int percent) {
        return Math.max(MIN_SPEED, Math.min(MAX_SPEED, percent));
    }

    static final class Card {
        int child;
        float top, bottom, scale, nativeBottom;

        void set(int index, float y, float height, float edge, float width) {
            child = index;
            nativeBottom = y + height;
            scale = width;
            bottom = edge;
            top = edge - height * width;
        }
    }

    final Card[] cards = new Card[NotificationStackLayout.PREVIEWS + 1];
    float progress, content, offset;
    private int lastScroll;
    private long idleSince = -1, lastFrame = -1;
    private float idleStart, openAt;
    boolean settling;

    NotificationStackMotion() {
        for (int i = 0; i < cards.length; i++) cards[i] = new Card();
    }

    private static float ease(float value) {
        float x = Math.max(0, Math.min(1, value));
        return x * x * (3 - 2 * x);
    }

    void reset() {
        lastFrame = idleSince = -1;
        lastScroll = 0;
        progress = content = offset = openAt = 0;
        settling = false;
    }

    boolean awayFromRest() { return progress > 0 || content > 0; }

    // During handoff the scroller can already describe the next layout, or
    // AmbientState can still be one frame behind. Follow the sample closest
    // to the front card actually being drawn, including a genuine return to 0.
    static int distance(int own, int ambient, float displacement) {
        if (own == ambient || !Float.isFinite(displacement)) return own;
        return Math.abs(displacement - ambient) < Math.abs(displacement - own) ? ambient : own;
    }

    boolean update(NotificationStackLayout layout, int scroll, boolean held, long now, int speed) {
        if (!layout.folded() || layout.travel <= 0) {
            reset();
            return false;
        }
        // Never bank time while idle or advance twice for two draws at the same vsync.
        long elapsed = Math.max(0, Math.min(MAX_FRAME_MS, now - lastFrame));
        float step = lastFrame < 0 || speed == 0 ? 1f
                : elapsed * clampSpeed(speed) / (100f * FULL_TRAVEL_MS);
        lastFrame = now;
        boolean projecting = position(layout, target(layout, scroll, held, now), step);
        // A reversal on a repeated timestamp may still be exactly at 100%.
        return projecting || settling;
    }

    // A stationary partial scroll can settle to a shorter distance. It uses the
    // same speed limit as gestures, even when a fling jumps past either endpoint.
    private float target(NotificationStackLayout layout, int scroll, boolean held, long now) {
        if (scroll <= 0 || scroll >= layout.travel) {
            lastScroll = scroll;
            idleSince = -1;
            openAt = 0;
            settling = false;
            return scroll <= 0 ? 0 : 1;
        }
        float fraction = scroll / (openAt > 0 ? openAt : layout.travel);
        if (lastScroll != scroll || held || fraction >= 1) idleSince = -1;
        lastScroll = scroll;
        settling = !held && fraction < 1;
        if (settling) {
            if (idleSince < 0) {
                idleSince = now;
                idleStart = fraction;
            }
            float t = Math.max(0, (now - idleSince - 32) / 130f);
            if (t > 0) {
                settling = t < 1;
                fraction = settling ? idleStart + (1 - idleStart) * t : 1;
                openAt = scroll / fraction;
            }
        }
        return fraction;
    }

    boolean seek(NotificationStackLayout layout, float scroll) {
        if (!layout.folded() || layout.travel <= 0 || !Float.isFinite(scroll)) return false;
        return position(layout, scroll / layout.travel, 1);
    }

    private static float approach(float value, float target, float step) {
        return Math.max(value - step, Math.min(value + step, target));
    }

    private boolean position(NotificationStackLayout layout, float fraction, float step) {
        // Bound the displayed values after easing. Capping raw scroll would still
        // let the steeper content curve flash the text and glass in one frame.
        float next = ease(fraction);
        float alpha = ease((fraction - .14f) / .60f);
        progress = approach(progress, next, step);
        content = approach(content, alpha, step);
        settling |= progress != next || content != alpha;
        offset = layout.offset * (1 - progress);
        return progress < 1 || content < 1;
    }

    void place(NotificationStackLayout layout, int depth, int child, float y, float height) {
        if (depth == 0) {
            cards[0].set(child, y, height, y + height, 1);
            return;
        }
        // The front follows the system exactly. Deeper cards trail it slightly,
        // then all reach their own measured baseline at the same scroll position.
        float p = progress - .10f * (depth - 1) * progress * (1 - progress);
        float tucked = cards[0].bottom + (layout.edge(depth) - layout.bottom);
        float edge = tucked + (y + height - tucked) * p;
        float scale = 1 - (1 - NotificationStackLayout.width(depth)) * (1 - p);
        cards[depth].set(child, y, height, edge, scale);
    }

    void retractBacks(NotificationStackLayout layout) {
        float remaining = 1 - content;
        for (int i = 1; i <= layout.peeks; i++) {
            Card card = cards[i];
            float edge = cards[0].bottom + (layout.edge(i) - layout.bottom) * remaining * remaining;
            card.top += edge - card.bottom;
            card.bottom = edge;
        }
    }
}
