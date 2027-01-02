package io.github.mqmqgo.flymemod.lite;

import java.util.Arrays;
import java.util.Random;

public final class TileBatchGeometryTest {
    public static void main(String[] args) {
        float[][] b = new float[12][4], g = new float[3][4];
        for (int i = 0; i < 12; i++) {
            int x = i % 4 * 90, y = i / 4 * 80;
            b[i] = new float[]{x, y, x + 80, y + 70};
        }
        assert !TileBatchGeometry.update(b, 12, g);
        assert Arrays.equals(g[2], new float[]{0, 160, 350, 230});
        b[4][1] = 69.99f; // any overlap of the two visible clips requires the coverage path
        assert TileBatchGeometry.update(b, 5, g);
        assert Arrays.equals(g[1], b[4]); // slots 5-7 from the previous frame no longer count
        assert !TileBatchGeometry.update(b, 4, g);
        b[4][1] = 70; // half-open clips may share their exact boundary
        assert !TileBatchGeometry.update(b, 5, g);
        Random random = new Random(1043);
        for (int iteration = 0; iteration < 2500; iteration++) {
            int count = 1 + random.nextInt(12);
            boolean overlap = false;
            for (int i = 0; i < count; i++) {
                float x = random.nextInt(600) - 100, y = random.nextInt(1100) - 200;
                b[i] = new float[]{x, y, x + random.nextInt(170) + 1, y + random.nextInt(200) + 1};
                for (int j = 0; j < i; j++) {
                    overlap |= Math.max(x, b[j][0]) < Math.min(b[i][2], b[j][2])
                            && Math.max(y, b[j][1]) < Math.min(b[i][3], b[j][3]);
                }
            }
            assert TileBatchGeometry.update(b, count, g) == overlap;
            for (int i = 0; i < count; i++) {
                float[] group = g[i / 4];
                assert group[0] <= b[i][0] && group[1] <= b[i][1];
                assert group[2] >= b[i][2] && group[3] >= b[i][3];
            }
        }
        System.out.println("PASS: grid/overlap shader selection and group bounds");
    }
}
