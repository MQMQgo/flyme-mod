package io.github.mqmqgo.flymemod.lite;

/** Derived uniforms for the compositor. Called only after a rectangle or the slot count changes. */
final class TileBatchGeometry {
    private TileBatchGeometry() {}

    static boolean update(float[][] boxes, int count, float[][] groups) {
        boolean overlaps = false;
        for (int i = 0; i < count; i++) {
            float[] b = boxes[i];
            float[] g = groups[i / 4];
            if ((i & 3) == 0) System.arraycopy(b, 0, g, 0, 4);
            else {
                g[0] = Math.min(g[0], b[0]);
                g[1] = Math.min(g[1], b[1]);
                g[2] = Math.max(g[2], b[2]);
                g[3] = Math.max(g[3], b[3]);
            }
            // inside() expands each side by a pixel. Even an antialiasing fringe shared
            // across groups must take the coverage path, never the first-hit shortcut.
            for (int j = 0; j < i && !overlaps; j++) {
                float[] a = boxes[j];
                overlaps = a[0] <= b[2] + 2f && b[0] <= a[2] + 2f
                        && a[1] <= b[3] + 2f && b[1] <= a[3] + 2f;
            }
        }
        return overlaps;
    }
}
