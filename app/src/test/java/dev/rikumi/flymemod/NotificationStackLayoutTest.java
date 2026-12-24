package dev.rikumi.flymemod;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static dev.rikumi.flymemod.NotificationStackLayout.Row;

public final class NotificationStackLayoutTest {
    private static List<Row> rows(int count, float density, float scroll) {
        List<Row> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Row card = new Row();
            card.height = Math.round(84 * density);
            card.collapsed = Math.round(72 * density);
            float y = i * 92 * density - scroll;
            card.shelf = y >= 612 * density;
            card.top = Math.min(y, 612 * density);
            card.alpha = card.shelf ? 0 : 1;
            result.add(card);
        }
        return result;
    }

    private static float edge(Row row) {
        return row.visualTop() + row.displayHeight * row.scale;
    }

    private static void differentHeights() {
        var layout = new NotificationStackLayout();
        var cards = rows(5, 1.5f, 0);
        int[] y = {559, 746, 898, 1055, 1199};
        int[] heights = {168, 134, 141, 128, 202};
        for (int i = 0; i < cards.size(); i++) {
            Row row = cards.get(i);
            row.top = y[i];
            row.height = heights[i];
            row.pivotY = (heights[i] + 40) * .5f;
        }
        // A native scroll range can include other content. Three fitting rows stay untouched.
        assert !layout.arrange(cards.subList(0, 3), 1.5f, 180, false, 540, 1095, 0, 460);
        for (int count : new int[]{4, 5}) {
            assert layout.arrange(cards.subList(0, count), 1.5f, 180, false, 540, 1095, 0, 460);
            assert layout.first == 2;
            Row front = cards.get(2);
            assert front.y == front.top && front.displayHeight == front.height && front.scale == 1;
            assert front.contentAlpha == 1;
            for (int i = 3; i < count; i++) {
                Row current = cards.get(i), previous = cards.get(i - 1);
                float reveal = edge(current) - edge(previous);
                assert reveal >= 9 && reveal <= 18.01f && edge(current) <= 1095;
                assert current.scale < previous.scale && current.opacity < previous.opacity;
                assert current.previewClip > 0 && current.previewClip < current.displayHeight;
                assert current.contentAlpha == 0;
            }
        }
        assert layout.hitTop == 898 && layout.hitBottom <= 1095;
    }

    private static void shortRows() {
        var layout = new NotificationStackLayout();
        var cards = rows(10, 1, 0);
        for (int i = 0; i < cards.size(); i++) {
            Row row = cards.get(i);
            row.shelf = false;
            row.alpha = 1;
            row.height = row.collapsed = 55;
            row.top = i * 60;
        }
        for (int anchor : new int[]{80, 180, 400}) {
            // Eight complete rows take 475px. The old fixed anchor could fold up to six of them.
            assert layout.arrange(cards, 1, anchor, false, 0, 500, 0, 200);
            assert layout.first == 7 && edge(cards.get(7)) == 475;
            assert edge(cards.get(8)) > 475 && edge(cards.get(9)) <= 500;
            assert cards.get(8).contentAlpha == 0 && cards.get(9).contentAlpha == 0;
            assert layout.arrange(cards, 1, anchor, false, 0, 483, 0, 200);
            assert layout.first == 7 && edge(cards.get(8)) == 483 && cards.get(9).opacity == 0;
            assert layout.hitBottom == 483;
        }
        assert layout.arrange(cards, 1, 300, true, 0, 500, 0, 200);
        assert layout.first == 0 && cards.get(0).y == 200;
    }

    public static void main(String[] args) {
        differentHeights();
        shortRows();
        NotificationStackLayout layout = new NotificationStackLayout();
        assert !layout.arrange(rows(1, 1, 0), 1, 180, false, 0, 700, 0, 1000);
        assert !layout.arrange(rows(9, 1, 0), 1, 180, false, 0, 700, 0, 0);
        assert !layout.arrange(rows(3, 1, 0), 1, 180, false, 0, 700, 0, 40);
        assert !layout.arrange(rows(3, 1, 0), 1, 180, false, 0, 75, 0, 40);
        assert !layout.canExpand();
        List<Row> cards = rows(12, 1, 0);
        assert layout.arrange(cards, 1, 180, false, 0, 700, 0, 800);
        assert layout.first == 6 && layout.target == 200 && layout.canExpand();
        Row front = cards.get(6), second = cards.get(7), third = cards.get(8);
        assert front.opacity == 1 && front.scale == 1 && front.displayHeight == front.height;
        assert front.y >= cards.get(5).top + cards.get(5).height;
        assert second.y > front.y && second.scale == .95f && third.scale == .9f;
        assert second.opacity > third.opacity && third.opacity > 0f;
        assert front.elevation > second.elevation && second.elevation > third.elevation;
        assert layout.hitTop == front.y && layout.hitBottom == edge(third) && layout.hitBottom <= 700;
        assert edge(second) - edge(front) == 12 && Math.abs(edge(third) - edge(second) - 9.6f) < .01f;
        for (int i = 9; i < 12; i++) assert cards.get(i).opacity == 0;

        List<Row> all = rows(12, 1, 0);
        assert layout.arrange(all, 1, 180, true, 0, 700, 0, 800);
        assert layout.first == 0 && all.get(0).y == 520 && all.get(1).opacity > .6f;
        assert all.get(3).opacity == 0f;
        assert !layout.arrange(all, 1, 180, true, 0, 700, 0, 0);
        assert !layout.canExpand();
        float last = front.y;
        for (int scroll = 1; scroll < 200; scroll++) {
            cards = rows(12, 1, scroll);
            assert layout.arrange(cards, 1, 180, false, 0, 700, scroll, 800);
            assert layout.first == 6;
            assert layout.canExpand() == (scroll < 184);
            Row moving = cards.get(6);
            assert moving.y <= last + 1 && last - moving.y <= 2;
            assert moving.y == moving.top && moving.contentAlpha == 1;
            assert moving.displayHeight >= 72 && moving.displayHeight <= 84;
            last = moving.y;
        }
        assert !layout.arrange(rows(12, 1, 200), 1, 180, false, 0, 700, 200, 800);
        assert !layout.canExpand() && layout.first == -1;
        assert layout.arrange(rows(12, 1, 0), 1, 180, false, 0, 700, 0, 25);
        assert layout.target == 25;
        layout.clear();
        assert !layout.canExpand() && layout.hitBottom == 0;

        Random random = new Random(5127);
        for (int i = 0; i < 5000; i++) {
            float density = 1 + random.nextFloat() * 3.5f;
            float bottom = (100 + random.nextInt(720)) * density;
            int range = 5 + random.nextInt(2300), scroll = random.nextInt(range);
            cards = rows(2 + random.nextInt(35), density, scroll);
            for (Row row : cards) {
                row.height += random.nextInt(140);
                row.collapsed = Math.min(row.height, 1 + random.nextInt(360));
            }
            if (!layout.arrange(cards, density, random.nextInt(550) - 60, random.nextBoolean(), 0, bottom, scroll, range)) continue;
            assert layout.target <= range && layout.target > scroll;
            assert layout.first >= 0 && layout.first < cards.size() - 1;
            for (int j = layout.first; j < cards.size(); j++) {
                Row row = cards.get(j);
                assert Float.isFinite(row.y);
                assert row.displayHeight >= 1 && row.displayHeight <= row.height;
                assert row.previewClip >= 0 && row.previewClip <= row.displayHeight;
                assert row.scale >= .90f && row.scale <= 1f;
                assert row.opacity >= 0f && row.opacity <= 1f;
                assert row.contentAlpha >= 0f && row.contentAlpha <= 1f;
            }
        }
        System.out.println("PASS: fitted lists, mixed-height preview edges, drag continuity and 5000 stack layouts");
    }
}
