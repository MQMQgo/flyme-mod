package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.graphics.Rect;
import java.util.Arrays;
import java.util.Collections;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, manifest = Config.NONE, application = Application.class)
public class TileBatchOrderTest {
    private static Rect[] grid(int count) {
        Rect[] boxes = new Rect[count];
        for (int i = 0; i < count; i++) {
            int left = 12 + 90 * (i % 4), top = 95 * (i / 4);
            boxes[i] = new Rect(left, top, left + 78, top + 80);
        }
        return boxes;
    }

    @Test public void interleavedRowsPackIntoSeparateBandsAndTrackWindowTranslation() {
        var sorter = new TileBatchOrder();
        var boxes = grid(24);
        assertNull(sorter.plan(boxes, 24));
        for (int i = 0; i < 12; i += 2) Collections.swap(Arrays.asList(boxes), i, i + 12);
        int[] order = sorter.plan(boxes, 24);
        assertNotNull(order);
        long original = TileBatchOrder.area(boxes, 24, 12, null);
        long packed = TileBatchOrder.area(boxes, 24, 12, order);
        assertEquals(2 * 348 * 555, original);
        assertEquals(2 * 348 * 270, packed);
        int[] saved = Arrays.copyOf(order, 24);
        for (Rect b : boxes) b.offset(-33, -1220);
        assertSame(order, sorter.plan(boxes, 24));
        assertArrayEquals(saved, Arrays.copyOf(order, 24));
        assertEquals(packed, TileBatchOrder.area(boxes, 24, 12, order));
        boxes[0].set(boxes[1]);
        assertNull(sorter.plan(boxes, 24));
        assertNull(sorter.plan(grid(65), 65));
    }

    @Test public void randomGridsNeverDropTilesOrIncreaseRenderedArea() {
        var sorter = new TileBatchOrder();
        var random = new Random(19222);
        for (int iteration = 0; iteration < 1000; iteration++) {
            int count = 1 + random.nextInt(64);
            var boxes = grid(count);
            for (Rect box : boxes) box.offset(random.nextInt(5), random.nextInt(8));
            Collections.shuffle(Arrays.asList(boxes), random);
            int[] order = sorter.plan(boxes, count);
            if (order == null) continue;
            assertTrue(TileBatchOrder.area(boxes, count, 12, order) <= TileBatchOrder.area(boxes, count, 12, null));
            boolean[] used = new boolean[count];
            for (int i = 0; i < count; i++) {
                assertFalse(used[order[i]]);
                used[order[i]] = true;
            }
            boxes[1].set(boxes[0]);
            assertNull(sorter.plan(boxes, count));
        }
    }
}
