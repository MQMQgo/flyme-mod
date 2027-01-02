package io.github.mqmqgo.flymemod.lite;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Alpha-only templates. Never use the artwork or colors of an adapted app as a mask. */
final class IconPackShape {
    static final int SAMPLE_LIMIT = 11;
    private final int size;
    private final List<byte[]> samples = new ArrayList<>(SAMPLE_LIMIT);

    IconPackShape(int size) { this.size = size; }

    // ADW packs usually erase opaque pixels (DST_OUT), others supply a positive silhouette.
    // Check a central patch and the corners, not one pixel that might contain a pinhole.
    static boolean normalize(int[] pixels, int size) {
        long center = 0, corners = 0;
        int patch = Math.max(1, size / 10);
        for (int y = 0; y < patch; y++) {
            for (int x = 0; x < patch; x++) {
                int offset = (size - patch) / 2;
                center += pixels[(y + offset) * size + x + offset] >>> 24;
                int bottom = size - 1 - y, right = size - 1 - x;
                corners += (pixels[y * size + x] >>> 24) + (pixels[y * size + right] >>> 24)
                        + (pixels[bottom * size + x] >>> 24) + (pixels[bottom * size + right] >>> 24);
            }
        }
        if (Math.abs(center * 4 - corners) < 4L * patch * patch * 48) return false;
        boolean inverse = center * 4 < corners;
        int area = 0;
        for (int i = 0; i < pixels.length; i++) {
            int a = pixels[i] >>> 24;
            if (inverse) a = 255 - a;
            if (a >= 128) area++;
            pixels[i] = a << 24 | 0xFFFFFF;
        }
        return area >= pixels.length / 5;
    }

    boolean full() { return samples.size() >= SAMPLE_LIMIT; }

    void sample(int[] pixels) {
        if (full()) return;
        int opaque = 0;
        for (int pixel : pixels) if ((pixel >>> 24) >= 128) opaque++;
        // Ignore freestanding glyphs, very sparse illustrations and full-bleed square assets.
        if (opaque < pixels.length * .38f || opaque >= pixels.length * .995f) return;
        byte[] shape = new byte[pixels.length];
        for (int row = 0; row < pixels.length; row += size) {
            // Fill internal holes, retaining the complete antialiasing ramp even where
            // the boundary is almost horizontal and spans several columns.
            int left = 0, right = 0;
            for (int i = row; i < row + size; i++) {
                left = Math.max(left, pixels[i] >>> 24);
                shape[i] = (byte) left;
            }
            for (int i = row + size - 1; i >= row; i--) {
                right = Math.max(right, pixels[i] >>> 24);
                shape[i] = (byte) Math.min(shape[i] & 255, right);
            }
        }
        samples.add(shape);
    }

    int[] consensus() {
        int count = samples.size();
        if (count < 3) return null;
        // Reject mixed collections rather than impose an unrelated stock rounded rectangle.
        int[] mask = new int[size * size], values = new int[count], differences = new int[count];
        for (int i = 0; i < mask.length; i++) {
            for (int j = 0; j < count; j++) values[j] = samples.get(j)[i] & 255;
            Arrays.sort(values);
            int a = values[count / 2];
            mask[i] = a << 24 | 0xFFFFFF;
            for (int j = 0; j < count; j++) {
                if (((samples.get(j)[i] & 255) >= 128) != (a >= 128)) differences[j]++;
            }
        }
        int agree = 0;
        for (int difference : differences) if (difference <= mask.length * .035f) agree++;
        if (agree < 3 || agree * 2 <= count) return null;
        // A hollow center is a logo, not a usable mask.
        int center = size / 2;
        if ((mask[center * size + center] >>> 24) < 128) return null;
        return mask;
    }
}
