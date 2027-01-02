package io.github.mqmqgo.flymemod.lite;

/**
 * Project the exposed backs into the live list. Native scroll drives both
 * directions. Only a list that actually stops between the ends needs settling.
 */
final class NotificationStackMotion {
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
    private long idleSince;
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
        idleSince = -1;
        lastScroll = 0;
        openAt = 0;
        settling = false;
    }

    // During handoff the scroller can already describe the next layout, or
    // AmbientState can still be one frame behind. Follow the sample closest
    // to the front card actually being drawn, including a genuine return to 0.
    static int distance(int own, int ambient, float displacement) {
        if (own == ambient || !Float.isFinite(displacement)) return own;
        return Math.abs(displacement - ambient) < Math.abs(displacement - own) ? ambient : own;
    }

    // After release, let a stationary partial scroll finish visually in 130ms.
    // Remember the shorter distance, so grabbing again cannot jump back.
    boolean update(NotificationStackLayout layout, int scroll, boolean held, long now) {
        if (scroll <= 0 || scroll >= layout.travel || !layout.folded()) {
            reset();
            return seek(layout, scroll);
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
        return position(layout, fraction);
    }

    boolean seek(NotificationStackLayout layout, float scroll) {
        if (!layout.folded() || layout.travel <= 0 || !Float.isFinite(scroll)) return false;
        return position(layout, scroll / layout.travel);
    }

    private boolean position(NotificationStackLayout layout, float fraction) {
        progress = ease(fraction);
        // Keep letters and action buttons out of the narrow resting lips.
        content = ease((fraction - .14f) / .60f);
        offset = layout.offset * (1 - progress);
        return fraction < 1;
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
