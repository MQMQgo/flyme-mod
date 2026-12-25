package dev.rikumi.flymemod;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static dev.rikumi.flymemod.NotificationStackLayout.Row;

public final class NotificationStackLayoutTest {
    private static List<Row> rows(int start, int gap, int... heights) {
        List<Row> result = new ArrayList<>();
        for (int height : heights) {
            Row row = new Row();
            row.childIndex = result.size();
            row.top = start;
            row.height = height;
            result.add(row);
            start += height + gap;
        }
        return result;
    }

    private static void mixedHeights() {
        var layout = new NotificationStackLayout();
        var rows = rows(559, 18, 168, 134, 141, 128, 166);
        rows.get(1).top = 746;
        rows.get(2).top = 898;
        rows.get(3).top = 1055;
        assert !layout.arrange(rows.subList(0, 3), 0, 1.5f, 180, false, 1095, 0, 460);
        for (int count : new int[]{4, 5}) {
            assert layout.arrange(rows.subList(0, count), 0, 1.5f, 180, false, 1095, 0, 88);
            assert layout.first == 2 && layout.target == 88;
            assert layout.top == 898 && layout.bottom == 1039 && layout.offset == 0;
            assert layout.peeks == count - 3;
            assert layout.edge(1) == 1057 && layout.edge(layout.peeks) <= 1095;
            assert NotificationStackLayout.width(1) == .95f && NotificationStackLayout.width(2) == .90f;
        }
        // The first pixel of a swipe, not a distance threshold, returns the list to SystemUI.
        for (int scroll : new int[]{1, 2, 88, 170, 670, 862, 743, 36, 1, -1}) {
            assert !layout.arrange(rows, 0, 1.5f, 180, false, 1095, scroll, 880);
            assert !layout.folded() && layout.peeks == 0 && layout.offset == 0 && layout.target == 0;
        }
        assert layout.arrange(rows, 0, 1.5f, 180, false, 1095, 0, 460);
        assert layout.first == 2;
    }

    private static void manyRows() {
        var layout = new NotificationStackLayout();
        var rows = rows(559, 16, 140, 140, 140, 140, 140, 140, 140, 140, 140);
        for (int round = 0; round < 200; round++) {
            for (int scroll : new int[]{0, 5, 120, 281, 862, 535, 60, 1}) {
                for (int i = 0; i < 9; i++) rows.get(i).top = 559 + i * 156 - scroll;
                boolean folded = layout.arrange(rows, 0, 1.5f, 180, false, 1095, scroll, 900);
                assert folded == (scroll == 0);
                if (folded) assert layout.first == 2 && layout.peeks == 2;
                for (int i = 0; i < 9; i++) {
                    Row row = rows.get(i);
                    assert row.childIndex == i && row.height == 140 && row.top == 559 + i * 156 - scroll;
                }
            }
        }
    }

    public static void main(String[] args) {
        mixedHeights();
        manyRows();
        var layout = new NotificationStackLayout();
        var shortRows = rows(0, 5, 55, 55, 55, 55, 55, 55, 55, 55, 55, 55);
        for (int anchor : new int[]{80, 180, 400}) {
            assert layout.arrange(shortRows, 0, 1, anchor, false, 500, 0, 200);
            assert layout.first == 7 && layout.bottom == 475 && layout.peeks == 2;
            assert layout.arrange(shortRows, 0, 1, anchor, false, 483, 0, 200);
            assert layout.first == 7 && layout.edge(1) == 483 && layout.peeks == 1;
        }
        assert layout.arrange(shortRows, 0, 1, 300, true, 500, 0, 200);
        assert layout.first == 0 && layout.top == 200 && layout.offset == 200;
        assert !layout.arrange(shortRows, 0, 1, 180, true, 500, 1, 200);
        assert !layout.arrange(shortRows, 0, 1, 180, false, 500, 0, 0);
        assert !layout.arrange(shortRows, 0, 1, 180, false, 60, 0, 60);
        assert !layout.arrange(shortRows.subList(0, 1), 0, 1, 180, false, 200, 0, 200);
        assert layout.arrange(shortRows.subList(0, 2), 4, 1, 180, false, 200, 0, 200);
        assert layout.first == 1 && layout.peeks == 2;

        Random random = new Random(5127);
        for (int i = 0; i < 5000; i++) {
            float density = 1 + random.nextFloat() * 3.5f;
            float limit = (100 + random.nextInt(720)) * density;
            int range = 5 + random.nextInt(2300);
            int[] heights = random.ints(2 + random.nextInt(35), 45, 320).toArray();
            var list = rows(0, 1 + random.nextInt(50), heights);
            boolean sinkAll = random.nextBoolean();
            if (!layout.arrange(list, 0, density, random.nextInt(550) - 60, sinkAll, limit, 0, range)) continue;
            assert layout.target <= range && layout.target > 0;
            assert layout.first >= 0 && layout.first < list.size() - 1;
            assert sinkAll || (layout.offset == 0 && layout.top == list.get(layout.first).top);
            assert layout.peeks > 0 && layout.peeks <= 2;
            assert layout.edge(layout.peeks) <= limit + .001f;
            assert layout.edge(layout.peeks) > layout.bottom;
            if (!sinkAll) assert list.get(layout.first + 1).bottom() + 6 * density > limit;
        }
        System.out.println("PASS: overflow-only preview, instant release, 200 scroll cycles and 5000 layouts");
    }
}
