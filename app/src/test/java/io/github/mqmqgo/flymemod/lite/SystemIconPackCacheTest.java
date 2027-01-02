package io.github.mqmqgo.flymemod.lite;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public final class SystemIconPackCacheTest {
    private static final class Fixture {
        final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
        final List<Long> delays = new ArrayList<>();
        int reads, updates;
        long now;
        Function<String, SystemIconPackCache.Result<String>> load = name -> hit(name + reads);
        final SystemIconPackCache<String, String> cache = new SystemIconPackCache<>(
                (job, delay) -> { jobs.add(job); delays.add(delay); },
                () -> now, name -> { reads++; return load.apply(name); }, () -> updates++, 4);

        String get(String key) {
            var result = cache.resolve(key, false);
            return result == null ? null : result.value();
        }

        void runNext() { jobs.remove().run(); }
    }

    private static SystemIconPackCache.Result<String> hit(String icon) {
        return new SystemIconPackCache.Result<>(icon, 2, 10);
    }

    private static void evictionAndExpiry() {
        Fixture f = new Fixture();
        assert f.get("a") == null;
        assert f.get("a") == null && f.jobs.size() == 1;
        long generation = f.cache.generation();
        f.cache.invalidate();
        assert f.cache.generation() != generation;
        f.runNext();
        assert f.reads == 0;
        generation = f.cache.generation();
        for (String name : List.of("a", "b", "c")) {
            assert f.get(name) == null;
            f.runNext();
        }
        assert f.cache.generation() == generation;
        assert f.get("b").equals("b2");
        assert f.get("c").equals("c3");
        assert f.get("a") == null;
        f.runNext();
        f.now = 11;
        assert f.get("c").equals("c3") && f.jobs.size() == 1;
        f.runNext();
        assert f.get("c").equals("c5") && f.updates >= 5;
    }

    private static void pendingVersusMissing() {
        Fixture f = new Fixture();
        f.load = name -> f.reads < 3 ? null : hit("mask");
        // An ordinary lookup can precede a task binding, including its cloned drawable.
        assert f.get("app") == null;
        assert f.cache.resolve("app", true) == null;
        f.runNext();
        assert f.cache.resolve("app", true) == null;
        f.runNext();
        assert f.jobs.size() == 1 && f.updates == 0;
        f.runNext();
        assert f.delays.equals(List.of(0L, 500L, 1000L));
        assert f.cache.resolve("app", true).value().equals("mask");
        assert f.updates == 1;

        f.cache.invalidate();
        f.load = name -> new SystemIconPackCache.Result<>(null, 1, 100);
        assert f.cache.resolve("app", true) == null; // keep the displayed mask while waiting
        f.runNext();
        assert f.updates == 3; // invalidation, then a confirmed miss to restore the native icon
        assert f.cache.resolve("app", true).value() == null;
        assert f.jobs.isEmpty();
    }

    private static void lateResultCannotClearNewRequest() {
        Fixture f = new Fixture();
        f.load = name -> {
            f.cache.invalidate();
            assert f.cache.resolve(name, true) == null;
            return hit("old");
        };
        assert f.cache.resolve("same task", true) == null;
        f.runNext();
        assert f.cache.resolve("same task", true) == null && f.jobs.size() == 1;
        f.load = name -> hit("new");
        f.runNext();
        assert f.get("same task").equals("new") && f.jobs.isEmpty();
    }

    private static void retryBudgetAndCancel() {
        Fixture f = new Fixture();
        f.load = name -> { throw new IllegalStateException("provider restarting"); };
        assert f.cache.resolve("app", true) == null;
        f.runNext();
        f.runNext();
        f.runNext();
        assert f.reads == 3 && f.jobs.isEmpty();
        assert f.cache.resolve("app", true) == null && f.jobs.isEmpty();

        f.cache.invalidate();
        assert f.cache.resolve("app", true) == null;
        f.runNext();
        f.cache.invalidate();
        assert f.cache.resolve("app", true) == null;
        f.runNext(); // retry for the previous generation
        assert f.reads == 4 && f.jobs.size() == 1;
        f.load = name -> hit("fresh");
        f.runNext();
        assert f.get("app").equals("fresh");
    }

    private static void ordinaryReadFailureDoesNotSuppressTask() {
        Fixture f = new Fixture();
        f.load = name -> f.reads == 1 ? null : hit("mask");
        assert f.get("app") == null;
        f.runNext();
        assert f.get("app") == null && f.jobs.isEmpty();
        assert f.cache.resolve("app", true) == null && f.jobs.size() == 1;
        f.runNext();
        assert f.cache.resolve("app", true).value().equals("mask");
    }

    private static void saturatedQueueWakesTask() {
        Fixture f = new Fixture();
        f.load = name -> new SystemIconPackCache.Result<>(null, 1, 100);
        for (int i = 0; i < 64; i++) assert f.get("other" + i) == null;
        assert f.cache.resolve("visible", true) == null && f.jobs.size() == 64;
        f.runNext();
        assert f.updates == 1; // even a non-task miss must release a slot for the visible card
        assert f.cache.resolve("visible", true) == null && f.jobs.size() == 64;
    }

    public static void main(String[] args) {
        evictionAndExpiry();
        pendingVersusMissing();
        lateResultCannotClearNewRequest();
        retryBudgetAndCancel();
        ordinaryReadFailureDoesNotSuppressTask();
        saturatedQueueWakesTask();
        System.out.println("PASS: icon cache, task refresh, transient failures and pack changes");
    }
}
