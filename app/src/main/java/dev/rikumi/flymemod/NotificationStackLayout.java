package dev.rikumi.flymemod;

import java.util.List;

/** A crop and up to two decorative edges, in the notification host's local coordinates. */
final class NotificationStackLayout {
    static final int DEFAULT_DP = 180, MIN_DP = 80, MAX_DP = 400;
    static final int PREVIEWS = 2;

    static final class Row {
        int childIndex, height;
        float top;
        float bottom() { return top + height; }
    }

    int first = -1, peeks, target;
    float top, bottom, offset, step;

    void clear() {
        first = -1;
        peeks = target = 0;
        top = bottom = offset = step = 0;
    }

    boolean folded() { return first >= 0; }
    float edge(int depth) { return bottom + step * (depth == 2 ? 1.8f : depth); }
    static float width(int depth) { return 1f - .05f * depth; }

    // Never project a resting layout into a scroll. A single native list is responsible
    // for all card positions, including a fling, a cancelled swipe and a return to the top.
    boolean arrange(List<Row> rows, int shelfCount, float density, int anchorDp, boolean sinkAll,
                    float limit, int scroll, int range) {
        clear();
        int count = rows.size();
        if (scroll != 0 || range <= 2 || count == 0 || count + shelfCount < 2
                || !Float.isFinite(limit) || !Float.isFinite(density) || density <= 0
                || rows.get(0).top < -1f) return false;
        if (shelfCount == 0 && rows.get(count - 1).bottom() <= limit + 1f) return false;

        // Keep the maximum number of full-size cards. One narrow edge is preferable
        // to removing a complete row just to fit a second edge.
        for (int i = 0; i < count; i++) {
            Row row = rows.get(i);
            int remaining = count + shelfCount - i - 1;
            if (remaining <= 0 || row.height <= 0 || !Float.isFinite(row.top)) break;
            float room = limit - row.bottom();
            if (room < 6 * density) break;
            first = i;
            peeks = Math.min(remaining, room < 12 * density ? 1 : PREVIEWS);
            if (sinkAll) break;
        }
        if (!folded()) return false;
        Row front = rows.get(first);
        if (sinkAll) {
            float anchor = limit - density * Math.max(MIN_DP, Math.min(MAX_DP, anchorDp));
            offset = Math.max(0, Math.min(anchor - front.top, limit - front.bottom() - 12 * density * peeks));
        }
        top = front.top + offset;
        bottom = front.bottom() + offset;
        step = Math.min(12 * density, (limit - bottom) / peeks);
        float reveal = first + 1 < count ? rows.get(first + 1).bottom() - limit : front.height;
        target = Math.min(range, Math.round(Math.min(200 * density, Math.max(100 * density, reveal))));
        return true;
    }
}
