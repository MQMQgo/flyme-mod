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
        assert motion.update(layout, 32, true, 0, 0);
        float held = motion.progress;
        assert motion.update(layout, 32, true, 10000, 0) && !motion.settling;
        near(motion.progress, held);
        assert motion.update(layout, 32, false, 10008, 0) && motion.settling;
        assert motion.update(layout, 32, false, 10038, 0);
        near(motion.progress, held);
        assert motion.update(layout, 32, false, 10105, 0);
        float half = motion.progress;
        assert half > held && half < 1;
        assert motion.update(layout, 32, true, 10106, 0) && !motion.settling;
        near(motion.progress, half);
        assert motion.update(layout, 25, true, 10124, 0) && motion.progress < half;
        assert motion.update(layout, 25, false, 10125, 0);
        assert !motion.update(layout, 25, false, 10300, 0);
        assert !motion.settling && motion.content == 1;
        assert !motion.update(layout, 25, true, 10320, 0);
        assert motion.update(layout, 12, true, 10340, 0);
        assert motion.update(layout, 0, true, 10360, 0) && motion.content == 0;
        assert motion.update(layout, 32, true, 10368, 0);
        near(motion.progress, held);
    }

    private static void speedLimit() {
        var layout = new NotificationStackLayout();
        var rows = list(80, 10, 100, 100, 100, 100, 100, 100);
        assert layout.arrange(rows, 0, 1, 180, false, 430, 0, 400);
        assert NotificationStackMotion.clampSpeed(Integer.MIN_VALUE) == 50;
        assert NotificationStackMotion.clampSpeed(Integer.MAX_VALUE) == 200;
        for (int hz : new int[]{60, 90, 120, 144}) {
            for (int speed : new int[]{50, 100, 200}) {
                var motion = new NotificationStackMotion();
                int duration = 16000 / speed;
                long now = 0;
                assert motion.update(layout, 0, false, now, speed);
                for (int direction : new int[]{1, -1}) {
                    long start = now;
                    for (int frame = 1; now - start < duration + 20; frame++) {
                        now = start + Math.round(frame * 1000f / hz);
                        int distance = direction == 1 ? 999 : 0;
                        motion.update(layout, distance, false, now, speed);
                        float fraction = Math.min(1, (now - start) / (float) duration);
                        float expected = direction == 1 ? fraction : 1 - fraction;
                        near(motion.progress, expected);
                        near(motion.content, expected);
                    }
                    assert !motion.settling;
                }
                // A pause, a second draw on the same vsync, and an immediate reversal.
                now += 2000;
                assert motion.update(layout, 500, true, now, speed);
                near(motion.progress, 32f / duration);
                assert motion.update(layout, 0, true, now, speed);
                near(motion.progress, 32f / duration);
                assert motion.update(layout, 0, true, now + 8, speed);
                near(motion.progress, 24f / duration);
                near(motion.content, 24f / duration);
                motion.reset();
                assert !motion.awayFromRest() && !motion.settling;
                assert motion.update(layout, 0, true, now + 9, speed);
                assert !motion.update(layout, 500, true, now + 10, 0);
            }
        }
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
        speedLimit();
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
