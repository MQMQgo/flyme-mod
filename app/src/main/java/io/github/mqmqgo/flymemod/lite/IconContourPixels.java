package io.github.mqmqgo.flymemod.lite;

final class IconContourPixels {
    private static final float DIAGONAL = 1.41421356f;

    private IconContourPixels() {}

    static int[] mask(int[] pixels, int width, int height, float stroke) {
        return mask(pixels, width, height, Math.max(.5f, stroke), 64);
    }

    static int[] widgetMask(int[] pixels, int width, int height, float stroke) {
        return mask(pixels, width, height, stroke, 8);
    }

    // One distance transform for both profiles. Red stores the classic 2 dp depth,
    // green the wider glow. Skip transparent holes and treat the image border as exterior.
    private static int[] mask(int[] pixels, int width, int height, float stroke, int threshold) {
        float softStroke = stroke * (ContourInnerLight.SOFT_DEPTH_DP / 2f);
        float cap = softStroke + .5f;
        float[] distance = new float[pixels.length];
        for (int y = 0; y < height; y++) {
            int i = y * width;
            for (int x = 0; x < width; x++, i++) {
                if ((pixels[i] >>> 24) < threshold) continue;
                float d = Math.min(cap, Math.min(Math.min(x + 1, width - x), Math.min(y + 1, height - y)));
                if (x > 0) d = Math.min(d, distance[i - 1] + 1);
                if (y > 0) {
                    d = Math.min(d, distance[i - width] + 1);
                    if (x > 0) d = Math.min(d, distance[i - width - 1] + DIAGONAL);
                    if (x + 1 < width) d = Math.min(d, distance[i - width + 1] + DIAGONAL);
                }
                distance[i] = d;
            }
        }

        int[] result = new int[pixels.length];
        for (int y = height - 1; y >= 0; y--) {
            int i = (y + 1) * width - 1;
            for (int x = width - 1; x >= 0; x--, i--) {
                float d = distance[i];
                if (d == 0f) continue;
                if (x + 1 < width) d = Math.min(d, distance[i + 1] + 1);
                if (y + 1 < height) {
                    d = Math.min(d, distance[i + width] + 1);
                    if (x > 0) d = Math.min(d, distance[i + width - 1] + DIAGONAL);
                    if (x + 1 < width) d = Math.min(d, distance[i + width + 1] + DIAGONAL);
                }
                distance[i] = d;
                if (d >= cap) {
                    result[i] = 0xffffff00;
                } else {
                    float depth = d - .5f;
                    int red = Math.round(255 * Math.min(1, depth / stroke));
                    int green = Math.round(255 * Math.min(1, depth / softStroke));
                    result[i] = 0xff000000 | (red << 16) | (green << 8);
                }
            }
        }
        return result;
    }
}
