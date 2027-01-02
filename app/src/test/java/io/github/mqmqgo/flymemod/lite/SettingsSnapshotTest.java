package io.github.mqmqgo.flymemod.lite;

import java.util.ArrayDeque;

public final class SettingsSnapshotTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void testColumns() {
        String[] keys = {"radius", "removed", "legacy", "off", "spacing"};
        Integer[] row = {105, null, 1, 0, -20};
        SettingsSnapshot snapshot = new SettingsSnapshot(keys, i -> row[i]);
        keys[0] = "changed";
        row[0] = 0;
        check(snapshot.get("radius", 20) == 105, "cursor must be detached");
        check(snapshot.get("removed", 7) == 7, "non-numeric column");
        check(!snapshot.enabled("missing"), "absent boolean");
        check(snapshot.enabled("new", snapshot.enabled("legacy")), "legacy fallback");
        check(!snapshot.enabled("off", true), "explicit false overrides default");
        check(snapshot.bounded("radius", 25, 0, 100) == 100, "upper bound");
        check(snapshot.bounded("spacing", 0, -10, 10) == -10, "lower bound");
        SettingsSnapshot reordered = new SettingsSnapshot(new String[]{"off", "legacy"}, i -> i);
        check(!reordered.enabled("off") && reordered.enabled("legacy"), "column order");
    }

    private final ArrayDeque<Runnable> worker = new ArrayDeque<>();
    private final ArrayDeque<Runnable> owner = new ArrayDeque<>();
    private final ArrayDeque<Runnable> retries = new ArrayDeque<>();
    private long now;
    private int reads, applied, errors;
    private final AsyncSettingsSnapshot<Integer> reader = new AsyncSettingsSnapshot<>(
            worker::add, owner::add, () -> {
                reads++;
                if (reads == 3) return null;
                if (reads == 4) throw new IllegalStateException("provider unavailable");
                return reads;
            }, value -> {
                if (value == 5) throw new IllegalStateException("refresh failed");
                applied = value;
            }, failure -> errors++, (task, delay) -> retries.add(() -> {
                now += delay;
                task.run();
            }));

    private void completeRead() {
        worker.remove().run();
        owner.remove().run();
    }

    private void testRefresh() {
        reader.request();
        reader.request();
        check(worker.size() == 1, "coalesce pending reads");
        worker.remove().run();
        reader.invalidate();
        reader.invalidate();
        owner.remove().run();
        check(applied == 0 && worker.size() == 1, "discard stale read and queue latest");
        completeRead();
        reader.request();
        check(applied == 2 && worker.isEmpty(), "reuse loaded snapshot");

        reader.invalidate();
        for (int i = 0; i < 3; i++) {
            completeRead();
            reader.request();
            check(applied == 2 && retries.size() == 1 && worker.isEmpty(), "single delayed retry");
            retries.remove().run();
        }
        completeRead();
        check(errors == 2 && now == 2000, "backoff for empty result and two exceptions");
        check(applied == 6 && retries.isEmpty(), "refresh recovers");
    }

    private void testInvalidationDuringBackoff() {
        reads = 2;
        reader.request();
        completeRead();
        reader.invalidate();
        check(worker.size() == 1, "new settings bypass old backoff");
        completeRead();
        retries.remove().run();
        check(worker.isEmpty() && retries.size() == 1, "old retry cannot change new backoff");
        retries.remove().run();
        check(worker.size() == 1, "current retry starts a new read");
    }

    public static void main(String[] args) {
        testColumns();
        new SettingsSnapshotTest().testRefresh();
        new SettingsSnapshotTest().testInvalidationDuringBackoff();
        System.out.println("SettingsSnapshotTest PASS");
    }
}
