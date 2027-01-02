package io.github.mqmqgo.flymemod.lite;

import java.util.Arrays;
import java.util.List;

public final class IconPackShapeTest {
    static final int SIZE = 96;

    static int[] shape(int radius, boolean square) {
        int[] pixels = new int[SIZE * SIZE];
        for (int i = 0; i < pixels.length; i++) {
            double dx = Math.abs(i % SIZE + .5 - SIZE / 2), dy = Math.abs(i / SIZE + .5 - SIZE / 2);
            double distance = square ? Math.max(dx, dy) : Math.hypot(dx, dy);
            int a = (int) Math.round(255 * Math.max(0, Math.min(1, radius - distance + .5)));
            pixels[i] = a << 24 | 0x306080;
        }
        return pixels;
    }

    public static void main(String[] args) {
        int[] circle = shape(41, false), erased = circle.clone();
        for (int i = 0; i < erased.length; i++) erased[i] ^= 0xFF000000;
        assert IconPackShape.normalize(circle, SIZE);
        assert IconPackShape.normalize(erased, SIZE);
        assert Arrays.equals(circle, erased);
        assert circle[0] == 0x00FFFFFF && circle[48 * SIZE + 48] == 0xFFFFFFFF;
        assert !IconPackShape.normalize(new int[SIZE * SIZE], SIZE);
        assert !IconPackShape.normalize(shape(70, true), SIZE);

        IconPackShape inferred = new IconPackShape(SIZE);
        inferred.sample(new int[SIZE * SIZE]);
        inferred.sample(shape(41, true));
        inferred.sample(shape(41, false));
        assert inferred.consensus() == null;
        for (int i = 0; i < 5; i++) {
            int[] app = shape(41, false);
            Arrays.fill(app, SIZE * 48 + 26, SIZE * 48 + 60, 0); // a cutout in a logo
            inferred.sample(app);
        }
        int[] consensus = inferred.consensus();
        assert consensus != null && Arrays.equals(circle, consensus);
        IconPackShape mixed = new IconPackShape(SIZE);
        mixed.sample(shape(36, true));
        mixed.sample(shape(43, false));
        mixed.sample(shape(47, true));
        assert mixed.consensus() == null;

        SystemIconPackIndex index = new SystemIconPackIndex();
        index.add("ComponentInfo{a.b/.Other}", "first");
        index.add("a.b/a.b.Main", "main");
        index.add("alias.pkg/Activity", "first");
        index.add("c.d/.Entry", "second");
        var app = index.resolve("a.b", List.of("a.b/Main", "a.b/Other", "a.b/Alt"));
        assert app.defaultIcon().equals("main");
        assert app.forComponent("a.b/.Other").equals("first");
        assert app.forComponent("a.b/.Alt").equals("first");
        assert app.forComponent(null).equals("main");
        assert !index.contains("unmatched.app");
        assert index.sampleNames(3).size() == 2;
        var cache = new SystemIconPackIndex.Generation<String>();
        long old = cache.invalidate(), current = cache.invalidate();
        assert !cache.publish(old, "stale") && cache.publish(current, "new");
        assert cache.get().equals("new");
        System.out.println("PASS: mask polarity, inferred shape, mixed packs, aliases and pack changes");
    }
}
