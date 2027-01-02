package io.github.mqmqgo.flymemod.lite;

import java.util.List;

/** Resting stack in host coordinates. The native list continues to own every row. */
final class NotificationStackLayout {
    static final int DEFAULT_DP = 180, MIN_DP = 80, MAX_DP = 400;
    static final int PREVIEWS = 3;

    static final class Row {
        int childIndex, height;
        float top;
        float bottom() { return top + height; }
    }

    int first = -1, peeks, target;
    float top, bottom, offset, step, travel;

    void clear() {
        first = -1;
        peeks = target = 0;
        top = bottom = offset = step = travel = 0;
    }

    boolean folded() { return first >= 0; }
    private static float span(int depth) {
        // Each successive layer exposes less of its lower curve.
        return depth == 3 ? 2.4f : depth == 2 ? 1.8f : depth;
    }

    float edge(int depth) { return bottom + step * span(depth); }
    static float width(int depth) { return 1f - .052f * depth; }

    // Pick the front card only at rest. During the gesture it must stay the same
    // even when another full card would now fit above the clear button.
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
            peeks = Math.min(remaining, room < 12 * density ? 1 : room < 30 * density ? 2 : PREVIEWS);
            if (sinkAll) break;
        }
        if (!folded()) return false;
        Row front = rows.get(first);
        float maxStep = (peeks == 1 ? 24 : peeks == 2 ? 20 : 18) * density;
        float span = span(peeks);
        if (sinkAll) {
            float anchor = limit - density * Math.max(MIN_DP, Math.min(MAX_DP, anchorDp));
            offset = Math.max(0, Math.min(anchor - front.top, limit - front.bottom() - maxStep * span));
        }
        top = front.top + offset;
        bottom = front.bottom() + offset;
        step = Math.min(maxStep, (limit - bottom) / span);
        // End within a card stride even on a long list. A short list must finish
        // before the native scroller reaches its end stop.
        float next = first + 1 < count ? rows.get(first + 1).bottom() : front.bottom() + front.height;
        float stride = Math.max(.82f * (next - front.bottom()), .60f * offset);
        float desired = Math.min(stride, range * .35f);
        travel = Math.min(.80f * range, Math.min(144 * density, Math.max(48 * density, desired)));
        float reveal = next - limit;
        float tap = Math.min(200 * density, Math.max(100 * density, reveal));
        target = Math.min(range, (int) Math.ceil(Math.max(tap, travel)));
        return true;
    }
}
