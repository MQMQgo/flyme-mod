package io.github.mqmqgo.flymemod.lite;

import android.graphics.Rect;

/** Pack disjoint QS controls into short bands instead of several screen-sized regions. */
final class TileBatchOrder {
    private static final int LIMIT = 64;
    private final int[] order = new int[LIMIT];
    private final int[] previous = new int[LIMIT * 4];
    private int previousCount;
    private boolean packed;

    // The caller holds the compositor lock. Only the relative layout matters on
    // a drag. Reuse the permutation across translations without sorting again.
    int[] plan(Rect[] boxes, int count) {
        if (count <= 4 || count > LIMIT) return null;
        boolean same = count == previousCount;
        int x = boxes[0].left, y = boxes[0].top;
        for (int i = 0; i < count; i++) {
            Rect b = boxes[i];
            int j = 4 * i;
            if (previous[j] != b.left - x || previous[j + 1] != b.top - y
                    || previous[j + 2] != b.right - x || previous[j + 3] != b.bottom - y) {
                same = false;
                previous[j] = b.left - x;
                previous[j + 1] = b.top - y;
                previous[j + 2] = b.right - x;
                previous[j + 3] = b.bottom - y;
            }
        }
        if (!same) {
            previousCount = count;
            packed = pack(boxes, count);
        }
        return packed ? order : null;
    }

    private boolean pack(Rect[] boxes, int count) {
        boolean changed = false;
        for (int i = 0; i < count; i++) {
            Rect box = boxes[i];
            int j = i;
            while (j > 0) {
                Rect prev = boxes[order[j - 1]];
                if (prev.top < box.top || (prev.top == box.top && prev.left <= box.left)) break;
                order[j] = order[j - 1];
                j--;
            }
            order[j] = i;
            changed |= j != i;
        }
        if (!changed) return false;
        int capacity = TileBackdropBatch.MAX_TILES;
        long original = area(boxes, count, capacity, null);
        long sorted = area(boxes, count, capacity, order);
        if (sorted > original || (sorted == original &&
                area(boxes, count, 4, order) >= area(boxes, count, 4, null))) return false;

        // Even a single overlap could change the winning tile or split a
        // shared coverage calculation across two regions. Preserve native order.
        for (int i = 1; i < count; i++) {
            for (int j = i - 1; j >= 0; j--) {
                if (Rect.intersects(boxes[i], boxes[j])) return false;
            }
        }
        return true;
    }

    static long area(Rect[] boxes, int count, int capacity, int[] order) {
        long total = 0;
        for (int start = 0; start < count; start += capacity) {
            Rect b = boxes[order == null ? start : order[start]];
            int left = b.left, top = b.top, right = b.right, bottom = b.bottom;
            int end = Math.min(start + capacity, count);
            for (int i = start + 1; i < end; i++) {
                b = boxes[order == null ? i : order[i]];
                left = Math.min(left, b.left);
                top = Math.min(top, b.top);
                right = Math.max(right, b.right);
                bottom = Math.max(bottom, b.bottom);
            }
            total += (long) (right - left) * (bottom - top);
        }
        return total;
    }
}
