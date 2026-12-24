package dev.rikumi.flymemod;

import java.util.List;

/** Geometry in the stack host's coordinates. Input is SystemUI's freshly computed list. */
final class NotificationStackLayout {
    static final int DEFAULT_DP = 180, MIN_DP = 80, MAX_DP = 400;

    static class Row {
        float top, alpha;
        int height, collapsed;
        boolean shelf;

        float y, opacity, scale, elevation;
        int displayHeight;
    }

    int first = -1, target;
    float progress, hitTop, hitBottom;

    void clear() {
        first = -1;
        target = 0;
        progress = 1;
        hitTop = hitBottom = 0;
    }

    boolean canExpand() { return first >= 0 && target > 0 && progress < .92f; }

    static int expandDistance(int range, float density) {
        return Math.min(range, Math.round(Math.min(200 * density, Math.max(100 * density, range * .35f))));
    }

    boolean arrange(List<? extends Row> rows, float density, int anchorDp, boolean sinkAll, float top, float bottom,
                    int scroll, int range) {
        clear();
        int count = rows.size();
        if (count < 2 || density <= 0 || !Float.isFinite(top) || !Float.isFinite(bottom)
                || bottom - top < 80 * density || range <= 2 || scroll < 0) return false;
        int distance = expandDistance(range, density);
        if (scroll >= distance) return false;
        float start = top + 8 * density;
        float anchor = Math.max(start, bottom - density * Math.max(MIN_DP, Math.min(MAX_DP, anchorDp)));
        int index = 0;
        // Use resting positions so the first stacked row does not change halfway through a drag.
        while (!sinkAll && index < count) {
            Row row = rows.get(index);
            if (row.shelf || row.top + scroll >= anchor - 8 * density) break;
            index++;
        }
        if (index == count) return false;
        index = Math.min(index, count - 2);
        // Leave the header and any media controls above the first notification intact.
        if (sinkAll) start = Math.max(start, rows.get(0).top + scroll);
        // Make room for a real preview below the first card, including on short landscape hosts.
        float gap = 6 * density;
        float room = 16 * density;
        while (index > 0) {
            Row previous = rows.get(index - 1);
            float minimum = previous.top + scroll + previous.height + gap;
            if (minimum + rows.get(index).collapsed + room <= bottom) {
                start = Math.max(start, minimum);
                break;
            }
            index--;
        }
        float available = bottom - rows.get(index).collapsed;
        if (available - start < room) return false;
        int peeks = Math.min(2, count - 1 - index);
        anchor = Math.max(start, Math.min(anchor, available - room * peeks));
        float step = Math.min(46 * density, (available - anchor) / peeks);
        target = distance;
        first = index;
        progress = (float) scroll / distance;
        float folded = (1 - progress) * (1 - progress);
        hitTop = bottom;
        hitBottom = start;
        for (int i = first; i < count; i++) {
            Row row = rows.get(i);
            int level = i - first;
            float previewAlpha = clamp(1f - Math.max(0f, level - .25f) * .44f);
            row.opacity = mix(row.alpha, previewAlpha * (row.shelf ? 1f : row.alpha), folded);
            row.scale = 1f - Math.min(.16f, level * .05f) * folded;
            row.elevation = Math.max(0, 8 - level * 2) * folded;
            row.displayHeight = Math.max(1, Math.round(mix(row.height, row.collapsed, folded)));
            float visualTop = mix(row.top, anchor + level * step, folded);
            // Android scales around the view center. Keep the visible card edge at the anchor.
            row.y = visualTop - row.displayHeight * (1f - row.scale) * .5f;
            if (previewAlpha > 0f && row.opacity > .01f) {
                hitTop = Math.min(hitTop, visualTop);
                hitBottom = Math.max(hitBottom, Math.min(bottom, visualTop + row.displayHeight * row.scale));
            }
        }
        return true;
    }

    private static float mix(float from, float to, float t) { return from + (to - from) * t; }
    private static float clamp(float x) { return Math.max(0f, Math.min(1f, x)); }
}
