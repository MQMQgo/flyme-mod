package dev.rikumi.flymemod;

import java.util.ArrayDeque;

public final class SystemIconPackCacheTest {
    public static void main(String[] args) {
        var queue = new ArrayDeque<Runnable>();
        int[] loads = {0}, delivered = {0};
        long[] clock = {0};
        var cache = new SystemIconPackCache<String, String>(queue::add, () -> clock[0], key -> {
            loads[0]++;
            return new SystemIconPackCache.Result<>(key + loads[0], 2, 10);
        }, () -> delivered[0]++, 4);
        assert cache.get("a") == null;
        assert cache.get("a") == null && queue.size() == 1;
        long generation = cache.generation();
        cache.invalidate();
        assert cache.generation() != generation;
        queue.remove().run(); // a read queued before changing packs must not publish
        assert loads[0] == 0;
        generation = cache.generation();
        for (String name : new String[]{"a", "b", "c"}) {
            assert cache.get(name) == null;
            queue.remove().run();
        }
        assert cache.generation() == generation; // LRU eviction doesn't invalidate live icons
        assert cache.get("b").equals("b2");
        assert cache.get("c").equals("c3");
        assert cache.get("a") == null;
        queue.remove().run();
        clock[0] = 11;
        assert cache.get("c").equals("c3") && queue.size() == 1;
        queue.remove().run();
        assert cache.get("c").equals("c5") && delivered[0] >= 5;
        System.out.println("PASS: icon request coalescing, invalidation, eviction and expiry");
    }
}
