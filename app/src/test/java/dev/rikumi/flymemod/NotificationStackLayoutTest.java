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

    public static void main(String[] args) {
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
        assert front.opacity == 1 && front.scale == 1 && front.displayHeight == 72;
        assert front.y >= cards.get(5).top + cards.get(5).height;
        assert second.y > front.y && second.scale == .95f && third.scale == .9f;
        assert second.opacity > third.opacity && third.opacity > 0f;
        assert front.elevation > second.elevation && second.elevation > third.elevation;
        assert layout.hitTop == front.y && layout.hitBottom > second.y && layout.hitBottom <= 700;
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
                assert row.displayHeight >= row.collapsed && row.displayHeight <= row.height;
                assert row.scale >= .84f && row.scale <= 1f;
                assert row.opacity >= 0f && row.opacity <= 1f;
            }
        }
        System.out.println("PASS: overflow, shelf previews, drag continuity, expansion and 5000 stack layouts");
    }
}
