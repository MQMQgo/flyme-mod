package io.github.mqmqgo.flymemod.lite;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

final class SystemIconPackCache<K,V> {
    // A completed result with a null value is a confirmed miss. A null result means
    // the provider is temporarily unavailable, including while it rebuilds the index.
    record Result<V>(V value, int bytes, long lifetime) {}
    interface Loader<K,V> { Result<V> load(K key); }
    interface Scheduler { void schedule(Runnable task, long delayMillis); }
    private record Entry<V>(Result<V> result, int bytes, long expires, boolean taskRetried) {}
    private final Map<K,Entry<V>> entries = new LinkedHashMap<>(16, .75f, true);
    // True if a recent task is waiting for a definitive answer, even a miss.
    private final Map<K,Boolean> pending = new HashMap<>();
    private final Scheduler worker;
    private final LongSupplier clock;
    private final Loader<K,V> loader;
    private final Runnable changed;
    private final int maxBytes;
    private int bytes;
    private long generation;
    private boolean queueFull;

    SystemIconPackCache(Scheduler worker, LongSupplier clock, Loader<K,V> loader, Runnable changed, int maxBytes) {
        this.worker = worker;
        this.clock = clock;
        this.loader = loader;
        this.changed = changed;
        this.maxBytes = maxBytes;
    }

    Result<V> resolve(K key, boolean task) {
        Result<V> current;
        long ticket;
        synchronized (this) {
            Entry<V> entry = entries.get(key);
            current = entry == null ? null : entry.result;
            // A transient failure from another surface has not used the task retry budget.
            if (entry != null && entry.expires > clock.getAsLong()
                    && (current != null || !task || entry.taskRetried)) return current;
            if (task) current = null; // an expired entry must not complete a new task binding
            if (pending.containsKey(key)) {
                if (task) pending.put(key, true);
                return current;
            }
            if (pending.size() >= 64) {
                queueFull |= task;
                return current;
            }
            pending.put(key, task);
            ticket = generation;
        }
        schedule(key, ticket, 0);
        return current;
    }

    void invalidate() {
        synchronized (this) {
            generation++;
            entries.clear();
            pending.clear();
            queueFull = false;
            bytes = 0;
        }
        changed.run();
    }

    synchronized long generation() { return generation; }

    private void schedule(K key, long ticket, int attempt) {
        try {
            worker.schedule(() -> load(key, ticket, attempt), attempt * 500L);
        } catch (RuntimeException unavailable) {
            synchronized (this) {
                if (ticket == generation) pending.remove(key);
            }
        }
    }

    private void load(K key, long ticket, int attempt) {
        if (ticket != generation()) return;
        Result<V> result;
        try { result = loader.load(key); }
        catch (RuntimeException | LinkageError unavailable) { result = null; }
        boolean notify;
        synchronized (this) {
            // A late completion must not remove the new generation's request for the same key.
            if (ticket != generation) return;
            boolean task = Boolean.TRUE.equals(pending.get(key));
            if (result == null && task && attempt < 2) {
                schedule(key, ticket, attempt + 1);
                return;
            }
            pending.remove(key);
            Entry<V> old = entries.remove(key);
            if (old != null) bytes -= old.bytes;
            // Throttle repeated errors without declaring that an existing icon has disappeared.
            if (result != null && result.bytes > maxBytes) result = new Result<>(null, 1, 30000);
            int weight = result == null ? 1 : Math.max(1, result.bytes);
            long lifetime = result == null ? 1000 : result.lifetime;
            entries.put(key, new Entry<>(result, weight, clock.getAsLong() + lifetime, attempt > 0));
            bytes += weight;
            while (bytes > maxBytes || entries.size() > 512) {
                K eldest = entries.keySet().iterator().next();
                bytes -= entries.remove(eldest).bytes;
            }
            V previous = old == null || old.result == null ? null : old.result.value;
            notify = queueFull || (result != null && (task || !Objects.equals(previous, result.value)));
            queueFull = false;
        }
        if (notify) changed.run();
    }
}
