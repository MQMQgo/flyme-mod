package io.github.mqmqgo.flymemod.lite;

import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** No provider work or snapshot application while holding the scheduling lock. */
final class AsyncSettingsSnapshot<T> {
    interface RetryScheduler {
        void schedule(Runnable task, long delayMs);
    }

    private final Executor worker, owner;
    private final Supplier<T> read;
    private final Consumer<T> apply;
    private final Consumer<Throwable> error;
    private final RetryScheduler retryScheduler;
    private boolean pending, retryScheduled, loaded;
    private long generation;
    private int consecutiveFailures;

    AsyncSettingsSnapshot(Executor worker, Executor owner, Supplier<T> read, Consumer<T> apply,
                          Consumer<Throwable> error, RetryScheduler retryScheduler) {
        this.worker = worker;
        this.owner = owner;
        this.read = read;
        this.apply = apply;
        this.error = error;
        this.retryScheduler = retryScheduler;
    }

    void invalidate() {
        synchronized (this) {
            generation++;
            loaded = false;
            retryScheduled = false;
            consecutiveFailures = 0;
        }
        request();
    }

    void request() {
        long ticket;
        synchronized (this) {
            if (pending || loaded || retryScheduled) return;
            pending = true;
            ticket = generation;
        }
        worker.execute(() -> {
            T snapshot;
            try {
                snapshot = read.get();
            } catch (RuntimeException failure) {
                owner.execute(() -> complete(ticket, null, failure));
                return;
            }
            owner.execute(() -> complete(ticket, snapshot, null));
        });
    }

    private void retry(long ticket) {
        synchronized (this) {
            // A preference change starts a fresh read and supersedes any delayed retry.
            if (ticket != generation) return;
            retryScheduled = false;
        }
        request();
    }

    private void complete(long ticket, T snapshot, RuntimeException failure) {
        boolean stale;
        synchronized (this) { stale = ticket != generation; }
        if (!stale && snapshot != null) {
            try {
                apply.accept(snapshot);
            } catch (RuntimeException e) {
                failure = e;
            }
        }
        int failures = 0;
        synchronized (this) {
            pending = false;
            stale = ticket != generation;
            if (!stale) {
                loaded = snapshot != null && failure == null;
                retryScheduled = !loaded;
                if (loaded) consecutiveFailures = 0;
                else failures = ++consecutiveFailures;
            }
        }
        if (stale) {
            request();
        } else if (failures > 0) {
            long delay = failures <= 2 ? 500L : (failures <= 5 ? 1000L : 2000L);
            retryScheduler.schedule(() -> retry(ticket), delay);
            if (failure != null) error.accept(failure);
        }
    }
}
