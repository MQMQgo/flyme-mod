package dev.rikumi.flymemod;

import java.util.List;

/** Geometry in the stack host's coordinates. Input is SystemUI's freshly computed list. */
final class NotificationStackLayout {
    static final int DEFAULT_DP = 180, MIN_DP = 80, MAX_DP = 400;
    static final int PREVIEWS = 2;

    static class Row {
        float top, alpha, pivotY = Float.NaN;
        int height, collapsed;
        boolean shelf;

        float y, opacity, scale, elevation, contentAlpha;
        int displayHeight, previewClip;

        float visualTop() {
            float pivot = Float.isFinite(pivotY) ? pivotY : displayHeight * .5f;
            return y + pivot * (1f - scale);
        }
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

        // Scroll range also includes non-notification content. Only fold actual overflow.
        Row last = rows.get(count - 1);
        if (!last.shelf && last.top + scroll + last.height <= bottom + 1f) return false;
        // A fixed anchor folds short notifications unnecessarily. In normal mode, keep
        // as many complete rows as fit above the preview, using their resting positions.
        int index = 0;
        while (!sinkAll && index < count - 2) {
            Row row = rows.get(index);
            if (row.shelf || row.top + scroll + row.height > bottom) break;
            index++;
        }

        // Keep the front notification at its normal resting position, with its full content.
        // Move the boundary up by a whole card if there isn't room to show the edges behind it.
        float frontTop, room;
        int frontHeight, peeks;
        while (true) {
            Row front = rows.get(index);
            peeks = Math.min(PREVIEWS, count - 1 - index);
            frontHeight = front.shelf ? front.collapsed : front.height;
            frontTop = front.top + scroll;
            if (front.shelf || sinkAll) {
                float start = top + 8 * density;
                if (index > 0) {
                    Row previous = rows.get(index - 1);
                    start = previous.top + scroll + previous.height + 6 * density;
                } else if (!front.shelf) start = Math.max(start, frontTop);
                float anchor = bottom - density * Math.max(MIN_DP, Math.min(MAX_DP, anchorDp));
                frontTop = sinkAll ? Math.max(start, Math.min(anchor, bottom - frontHeight - 12 * density * peeks))
                        : start;
            }
            room = bottom - frontTop - frontHeight;
            if (room >= 6 * density) {
                // A single narrow edge is enough when a second edge would cost a full row.
                if (room < 12 * density) peeks = 1;
                break;
            }
            if (index == 0) return false;
            index--;
        }

        first = index;
        target = distance;
        progress = (float) scroll / distance;
        float folded = (1 - progress) * (1 - progress);
        float step = Math.min(12 * density, room / peeks);
        float frontBottom = frontTop + frontHeight;
        float previousEdge = frontTop;
        hitTop = bottom;
        hitBottom = top;
        for (int i = first; i < count; i++) {
            Row row = rows.get(i);
            int level = i - first;
            int depth = Math.min(PREVIEWS, level);
            float previewAlpha = level > peeks ? 0 : 1f - level * .23f;
            row.opacity = mix(row.alpha, previewAlpha * (row.shelf ? 1f : row.alpha), folded);
            float scale = 1f - depth * .05f;
            row.scale = mix(1f, scale, folded);
            row.elevation = Math.max(0, PREVIEWS + 1 - level) * 2 * density * folded;
            int height = Math.min(frontHeight, row.shelf ? row.collapsed : row.height);
            row.displayHeight = Math.max(1, Math.round(mix(row.height, height, folded)));

            // Align lower edges, not headers: different message heights must reveal the same strip.
            float edge = frontBottom + step * (depth == 2 ? 1.8f : depth);
            float pivot = Float.isFinite(row.pivotY) ? row.pivotY : height * .5f;
            float foldedY = edge - height * scale - pivot * (1 - scale);
            row.y = level == 0 && !row.shelf && !sinkAll ? row.top : mix(row.top, foldedY, folded);
            float visible = row.visualTop();
            float lowerEdge = visible + row.displayHeight * row.scale;
            float exposed = lowerEdge - Math.max(visible, previousEdge);
            if (level == 0) row.contentAlpha = 1;
            else if (scroll == 0) row.contentAlpha = 0;
            else row.contentAlpha = Math.max(0, Math.min(1, (exposed - step) / (.55f * row.displayHeight * row.scale)));
            row.previewClip = level == 0 ? 0 : Math.max(0, Math.min(row.displayHeight,
                    (int) ((previousEdge - visible - 6 * density) / row.scale)));
            previousEdge = lowerEdge;
            if (level <= peeks && row.opacity > .01f) {
                hitTop = Math.min(hitTop, visible + row.previewClip * row.scale);
                hitBottom = Math.max(hitBottom, Math.min(bottom, previousEdge));
            }
        }
        return true;
    }

    private static float mix(float from, float to, float t) { return from + (to - from) * t; }
}
