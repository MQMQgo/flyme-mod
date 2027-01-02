package io.github.mqmqgo.flymemod.lite;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class NotificationStackMotionTest {
    private static List<NotificationStackLayout.Row> list(int start, int spacing, int... heights) {
        List<NotificationStackLayout.Row> rows = new ArrayList<>();
        for (int h : heights) {
            var row = new NotificationStackLayout.Row();
            row.childIndex = rows.size();
            row.height = h;
            row.top = start;
            start += h + spacing;
            rows.add(row);
        }
        return rows;
    }

    private static void near(float actual, float expected) {
        assert Math.abs(actual - expected) < .002f : actual + " vs " + expected;
    }

    private static void run(List<NotificationStackLayout.Row> rows, NotificationStackLayout layout) {
        var motion = new NotificationStackMotion();
        float previous = -1, opacity = -1;
        float[] widths = new float[layout.peeks + 1];
        float[][] forward = new float[101][layout.peeks + 1];
        for (int frame = 0; frame <= 200; frame++) {
            int i = frame <= 100 ? frame : 200 - frame;
            float scroll = layout.travel * (i / 100f);
            assert motion.seek(layout, scroll) == (i < 100);
            if (frame <= 100) {
                assert motion.progress >= previous && motion.content >= opacity;
                if (frame > 0) assert motion.progress - previous < .016f;
            } else {
                assert motion.progress <= previous && motion.content <= opacity;
            }
            previous = motion.progress;
            opacity = motion.content;
            for (int d = 0; d <= layout.peeks; d++) {
                var nativeRow = rows.get(layout.first + d);
                float y = nativeRow.top - scroll;
                motion.place(layout, d, nativeRow.childIndex, y, nativeRow.height);
                var c = motion.cards[d];
                assert c.child == nativeRow.childIndex;
                near(c.nativeBottom, y + nativeRow.height);
                near(c.bottom - c.top, c.scale * nativeRow.height);
                if (d == 0 || i == 100) {
                    near(c.top, y);
                    near(c.scale, 1);
                }
                if (d > 0) {
                    assert c.bottom > motion.cards[d - 1].bottom : "rear layer inversion at " + d;
                    assert c.scale <= motion.cards[d - 1].scale;
                }
                if (i == 0) {
                    near(c.bottom + motion.offset, layout.edge(d));
                    near(c.scale, NotificationStackLayout.width(d));
                }
                if (frame <= 100) {
                    assert c.scale >= widths[d];
                    forward[i][d] = c.bottom;
                } else {
                    assert c.scale <= widths[d];
                    near(c.bottom, forward[i][d]);
                }
                widths[d] = c.scale;
            }
        }
        assert motion.seek(layout, -1) && motion.content == 0;
        assert !motion.seek(layout, layout.target) && motion.content == 1 && motion.offset == 0;
        assert !motion.seek(layout, Float.NaN);
    }

    private static void settleAndRegrab() {
        var layout = new NotificationStackLayout();
        var rows = list(559, 16, 140, 140, 140, 140, 140, 140);
        assert layout.arrange(rows, 0, 1.5f, 180, false, 1095, 0, 360);
        var motion = new NotificationStackMotion();
        assert motion.update(layout, 32, true, 0);
        float held = motion.progress;
        assert motion.update(layout, 32, true, 10000) && !motion.settling;
        near(motion.progress, held);
        assert motion.update(layout, 32, false, 10008) && motion.settling;
        assert motion.update(layout, 32, false, 10038);
        near(motion.progress, held);
        assert motion.update(layout, 32, false, 10105);
        float half = motion.progress;
        assert half > held && half < 1;
        assert motion.update(layout, 32, true, 10106) && !motion.settling;
        near(motion.progress, half);
        assert motion.update(layout, 25, true, 10124) && motion.progress < half;
        assert motion.update(layout, 25, false, 10125);
        assert !motion.update(layout, 25, false, 10300);
        assert !motion.settling && motion.content == 1;
        assert !motion.update(layout, 25, true, 10320);
        assert motion.update(layout, 12, true, 10340);
        assert motion.update(layout, 0, true, 10360) && motion.content == 0;
        assert motion.update(layout, 32, true, 10368);
        near(motion.progress, held);
    }

    public static void main(String[] args) {
        // A torn frame must not reach the open endpoint before the finger.
        for (int y = 0; y <= 160; y++) {
            assert NotificationStackMotion.distance(y, 0, y + .1f) == y;
            assert NotificationStackMotion.distance(380, y, y - .1f) == y;
            assert NotificationStackMotion.distance(y, y, Float.NaN) == y;
            assert NotificationStackMotion.distance(0, y, 0) == 0;
        }
        settleAndRegrab();
        var layout = new NotificationStackLayout();
        assert !new NotificationStackMotion().seek(layout, 0);
        for (int n = 4; n <= 7; n++) {
            var rows = list(559, 16, 140, 140, 140, 140, 140, 140, 140).subList(0, n);
            int range = Math.round(rows.get(n - 1).bottom()) - 1095;
            assert layout.arrange(rows, 0, 1.5f, 180, false, 1095, 0, range);
            assert layout.first == 2 && layout.peeks == Math.min(3, n - 3);
            assert layout.edge(1) >= layout.bottom + 27 && layout.edge(layout.peeks) <= 1095;
            run(rows, layout);
        }
        var mixed = list(559, 14, 210, 142, 108, 142, 142, 168);
        for (boolean sink : new boolean[]{true, false}) {
            assert layout.arrange(mixed, 0, 1.5f, 180, sink, 1080, 0, 124);
            run(mixed, layout);
        }
        var random = new Random(1512);
        for (int i = 0; i < 500; i++) {
            var rows = list(32, 4 + random.nextInt(52), random.ints(10, 44, 512).toArray());
            float density = 1 + random.nextFloat() * 3.5f;
            int range = 3 + random.nextInt(3000);
            if (layout.arrange(rows, 0, density, 180, random.nextBoolean(), 780, 0, range))
                run(rows, layout);
        }
        System.out.println("PASS: reversible stack, continuous scale, mixed heights, full native endpoints");
    }
}
